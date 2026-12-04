#include "libretro_host.hpp"
#include <cstdarg>
#include <cstdio>
#ifdef __ANDROID__
#include <android/log.h>
#include <sys/system_properties.h>
#endif
#include <algorithm>
#include <cmath>
#include <cstring>
#include <dlfcn.h>
#include <stdexcept>
#include <fcntl.h>
#include <sys/mman.h>
#include <sys/stat.h>
#include <unistd.h>
#include <zlib.h>

namespace retros {
void Host::log(retro_log_level level,const char* format,...) noexcept {
#ifdef __ANDROID__
    // Explicit ADB-only diagnostic opt-in. Off by default; never capture account data.
    if(level<RETRO_LOG_WARN || !format)return;
    char enabled[PROP_VALUE_MAX]{};
    if(__system_property_get("debug.retros.corelogs",enabled)<=0 || enabled[0]!='1')return;
    char message[1024]{};va_list args;va_start(args,format);vsnprintf(message,sizeof(message),format,args);va_end(args);
    __android_log_write(ANDROID_LOG_WARN,"RetrOSCore",message);
#else
    (void)level;(void)format;
#endif
}
Host* Host::active_ = nullptr;
static constexpr size_t MaxContent = 64u * 1024u * 1024u;
static constexpr size_t MaxState = 32u * 1024u * 1024u;
static constexpr size_t MaxExpandedState = 128u * 1024u * 1024u;
static constexpr uint8_t CompressedStateMagic[8]={'R','T','S','Z',1,0,0,0};
static constexpr size_t MaxAudioSamples = 32768u;
static std::string bounded(const char* value, size_t limit) {
    if (!value) return {};
    const auto size = strnlen(value, limit + 1);
    if (size > limit) throw std::runtime_error("Core text exceeds host limit");
    return std::string(value, size);
}
template <typename T> static T symbol(void* library, const char* name) {
    auto value = reinterpret_cast<T>(dlsym(library, name));
    if (!value) throw std::runtime_error("Core is missing a required Libretro entry point");
    return value;
}
Host::Host(std::string library, std::string system, std::string saves, Video video,HardwareRenderer* hardware,EnvironmentExtension extension)
    : owner_(std::this_thread::get_id()), system_(std::move(system)), saves_(std::move(saves)), video_(std::move(video)),hardware_(hardware),extension_(extension) {
    if (active_) throw std::runtime_error("A core session is already active");
    library_ = dlopen(library.c_str(), RTLD_NOW | RTLD_LOCAL);
    if (!library_) throw std::runtime_error("Packaged core could not be loaded");
    try {
#define LOAD(field, name) field = symbol<decltype(field)>(library_, name)
        LOAD(setEnvironment_, "retro_set_environment"); LOAD(setVideo_, "retro_set_video_refresh");
        LOAD(setAudio_, "retro_set_audio_sample"); LOAD(setAudioBatch_, "retro_set_audio_sample_batch");
        LOAD(setInputPoll_, "retro_set_input_poll"); LOAD(setInputState_, "retro_set_input_state");
        LOAD(apiVersion_, "retro_api_version"); LOAD(init_, "retro_init"); LOAD(deinit_, "retro_deinit");
        LOAD(systemInfo_, "retro_get_system_info"); LOAD(avInfo_, "retro_get_system_av_info");
        LOAD(controller_, "retro_set_controller_port_device"); LOAD(load_, "retro_load_game");
        LOAD(unload_, "retro_unload_game"); LOAD(run_, "retro_run"); LOAD(reset_, "retro_reset");
        LOAD(serializeSize_, "retro_serialize_size"); LOAD(serialize_, "retro_serialize");
        LOAD(unserialize_, "retro_unserialize"); LOAD(memoryData_, "retro_get_memory_data");
        LOAD(memorySize_, "retro_get_memory_size");
#undef LOAD
        running_=reinterpret_cast<decltype(running_)>(dlsym(library_,"retro_retros_running"));
        if (apiVersion_() != RETRO_API_VERSION) throw std::runtime_error("Unsupported Libretro API version");
        active_ = this;
        audio_.reserve(MaxAudioSamples);
        pixels_.reserve(1024u * 1024u);
        setEnvironment_(environment); setVideo_(Host::video); setAudio_(audioSample); setAudioBatch_(audioBatch);
        setInputPoll_(poll); setInputState_(state);
        retro_system_info info{};
        systemInfo_(&info);
        name_ = bounded(info.library_name, 128); version_ = bounded(info.library_version, 128);
        expandedState_=name_=="PPSSPP" || name_=="Flycast" || name_=="melonDS DS" || name_=="Play!" || name_=="ARMSX2";
        init_(); initialized_ = true;
        if (callbackFailed_ || hardwareRequested_) throw std::runtime_error("Core requires an unsupported host capability");
    } catch (...) { close(); throw; }
}
Host::~Host() { close(); }
void Host::close() noexcept {
    // GPU teardown may serialize/switch the emulated GPU. The game must still
    // exist (SwanStation recreates a software GPU in context_destroy).
    if(hardwareReady_ && hardwareCallback_.context_destroy)hardwareCallback_.context_destroy();
    hardwareReady_=false;
    if (loaded_ && unload_) unload_();
    loaded_ = false;
    if (initialized_ && deinit_) deinit_();
    initialized_ = false;
    if(mappedContent_){munmap(mappedContent_,mappedContentSize_);mappedContent_=nullptr;mappedContentSize_=0;}
    if (active_ == this) active_ = nullptr;
    if (library_) dlclose(library_);
    library_ = nullptr;
}
void Host::checkOwner() const {
    if (owner_ != std::this_thread::get_id()) throw std::runtime_error("Core operation used a non-owner thread");
}
void Host::running(bool value) {checkOwner();if(running_ && loaded_)running_(value);}
void Host::option(std::string key, std::string value) {
    checkOwner();
    if (key.empty() || key.size() > 128 || value.size() > 256 || options_.size() > 256)
        throw std::runtime_error("Invalid core option");
    if(key=="retros_controller_device") {
        if(value=="Digital")controllerDevice_=RETRO_DEVICE_JOYPAD;
        else if(value=="DualShock")controllerDevice_=RETRO_DEVICE_SUBCLASS(RETRO_DEVICE_ANALOG,0);
        else if(value=="Analog Joystick")controllerDevice_=RETRO_DEVICE_SUBCLASS(RETRO_DEVICE_ANALOG,1);
        else throw std::runtime_error("Unsupported emulated controller");
        if(loaded_)controller_(0,controllerDevice_);
        return;
    }
    options_[std::move(key)] = std::move(value); optionsChanged_ = true;
}
void Host::load(std::string path, std::vector<uint8_t> content) {
    checkOwner();
    retro_system_info info{}; systemInfo_(&info);
    const bool mappedDs=name_=="melonDS DS" && content.empty();
    if (loaded_ || (!info.need_fullpath && content.empty() && !mappedDs) || content.size() > MaxContent || path.empty() || path.size() > 4096)
        throw std::runtime_error("Invalid content or session transition");
    path_ = std::move(path); content_ = std::move(content);
    if(mappedDs) {
        const int fd=open(path_.c_str(),O_RDONLY|O_CLOEXEC);
        if(fd<0)throw std::runtime_error("DS content could not be opened");
        struct stat info{};
        if(fstat(fd,&info)!=0 || !S_ISREG(info.st_mode) || info.st_size<=0 || info.st_size>512ll*1024ll*1024ll) {::close(fd);throw std::runtime_error("DS content exceeds the 512 MiB limit");}
        auto* mapping=mmap(nullptr,static_cast<size_t>(info.st_size),PROT_READ,MAP_PRIVATE,fd,0);::close(fd);
        if(mapping==MAP_FAILED)throw std::runtime_error("Not enough address space to prepare this DS game");
        mappedContent_=mapping;mappedContentSize_=static_cast<size_t>(info.st_size);
    }
    retro_game_info game{path_.c_str(), info.need_fullpath ? nullptr : content_.data(), info.need_fullpath ? 0 : content_.size(), nullptr};
    if(mappedDs){game.data=mappedContent_;game.size=mappedContentSize_;}
    loadMessage_.clear();
    if (!load_(&game)) throw std::runtime_error(loadMessage_.empty() ? "Core rejected this game or a required asset is missing" : loadMessage_);
    loaded_ = true;
    if (callbackFailed_ || hardwareRequested_) throw std::runtime_error("Core requested unsupported rendering");
    controller_(0, controllerDevice_); avInfo_(&av_); validateAv();
    if(hardwareCallback_.context_reset) {
        hardwareGeometry();hardwareReady_=true;hardwareCallback_.context_reset();
        if(callbackFailed_ || shutdown_)throw std::runtime_error(loadMessage_.empty() ? "Core graphics initialization failed" : loadMessage_);
        avInfo_(&av_);validateAv();hardwareGeometry();
    }
}
uint64_t Host::titleId(const std::string& path) const {
    checkOwner();
    auto query=reinterpret_cast<uint64_t(*)(const char*)>(dlsym(library_,"retro_retros_title_id"));
    return query ? query(path.c_str()) : 0;
}
void Host::hardwareGeometry() {
    if(hardware_ && hardwareCallback_.context_reset)hardware_->geometry(std::max(av_.geometry.base_width,av_.geometry.max_width),std::max(av_.geometry.base_height,av_.geometry.max_height));
}
uintptr_t Host::framebuffer() noexcept {return active_ && active_->hardware_?active_->hardware_->framebuffer():0;}
retro_proc_address_t Host::procedure(const char* name) noexcept {return active_ && active_->hardware_ && name?active_->hardware_->procedure(name):nullptr;}
void Host::validateAv() const {
    if (!std::isfinite(av_.timing.fps) || av_.timing.fps < 10 || av_.timing.fps > 240 ||
        !std::isfinite(av_.timing.sample_rate) || av_.timing.sample_rate < 8000 || av_.timing.sample_rate > 192000 ||
        !av_.geometry.base_width || !av_.geometry.base_height ||
        av_.geometry.base_width > 4096 || av_.geometry.base_height > 4096)
        throw std::runtime_error("Core reported unsupported video or audio timing");
}
bool Host::achievementMemory(unsigned console) {
    retro_memory_map map{memoryDescriptors_.data(),static_cast<unsigned>(memoryDescriptors_.size())};
    return achievements.map(console,&map,[](uint32_t id,rc_libretro_core_memory_info_t* info){
        info->data=static_cast<uint8_t*>(active_->memoryData_(id));info->size=active_->memorySize_(id);
    });
}

void Host::run() {
    checkOwner();
    if (!loaded_ || shutdown_) throw std::runtime_error("No running core session");
    hardwareGeometry();audio_.clear(); run_(); frames_++; achievements.frame();
    if (callbackFailed_) throw std::runtime_error("Core callback exceeded host limits");
    validateAv();
}
void Host::reset() { checkOwner(); if (!loaded_) throw std::runtime_error("No core session"); buttons_=0;analog({0,0,0,0});triggers(0,0);pointer(0,0,false);reset_();achievements.reset(); frameWidth_=frameHeight_=0;if(hardware_)hardware_->invalidatePreview(); }
std::vector<uint8_t> Host::serialize() {
    checkOwner(); if (!loaded_) throw std::runtime_error("No core session");
    auto size = serializeSize_();
    if (!size || size > (expandedState_ || name_=="Azahar" ? MaxExpandedState : MaxState)) throw std::runtime_error("Core does not provide a supported save state");
    std::vector<uint8_t> data(size);
    if (!serialize_(data.data(), data.size())) throw std::runtime_error("Core could not save its state");
    if(expandedState_) {
        std::vector<uint8_t> compressed(std::min<size_t>(compressBound(size)+12,MaxState));
        std::copy(std::begin(CompressedStateMagic),std::end(CompressedStateMagic),compressed.begin());
        for(unsigned i=0;i<4;++i)compressed[8+i]=static_cast<uint8_t>(size>>(8*i));
        uLongf length=compressed.size()-12;
        if(compress2(compressed.data()+12,&length,data.data(),data.size(),Z_BEST_SPEED)!=Z_OK)throw std::runtime_error("Compressed state exceeds the 32 MiB storage limit");
        compressed.resize(length+12);return compressed;
    }
    return data;
}
void Host::unserialize(const std::vector<uint8_t>& data) {
    checkOwner();
    if (!loaded_ || data.empty() || data.size() > (name_=="Azahar" ? MaxExpandedState : MaxState))
        throw std::runtime_error("Save state size is incompatible with this core");
    if(expandedState_) {
        if(data.size()<=12 || !std::equal(std::begin(CompressedStateMagic),std::end(CompressedStateMagic),data.begin()))throw std::runtime_error("Invalid compressed state header");
        size_t size=0;for(unsigned i=0;i<4;++i)size|=size_t(data[8+i])<<(8*i);
        if(!size || size>MaxExpandedState)throw std::runtime_error("Invalid expanded state size");
        std::vector<uint8_t> raw(size);z_stream stream{};
        stream.next_in=const_cast<Bytef*>(data.data()+12);stream.avail_in=static_cast<uInt>(data.size()-12);
        stream.next_out=raw.data();stream.avail_out=static_cast<uInt>(raw.size());
        if(inflateInit(&stream)!=Z_OK)throw std::runtime_error("State decoder could not start");
        const int result=inflate(&stream,Z_FINISH);const bool valid=result==Z_STREAM_END && stream.total_out==size && stream.avail_in==0;inflateEnd(&stream);
        if(!valid)throw std::runtime_error("Compressed state is damaged");
        if(!unserialize_(raw.data(),raw.size()))throw std::runtime_error("Core rejected the save state");
    } else {
        if(!variableState_ && data.size()!=serializeSize_())throw std::runtime_error("Save state size is incompatible with this core");
        if(!unserialize_(data.data(),data.size()))throw std::runtime_error("Core rejected the save state");
    }
    achievements.reset();buttons_=0;pointer(0,0,false);triggers(0,0);
    analog({0,0,0,0});if(hardware_)hardware_->invalidatePreview();
    frameWidth_=frameHeight_=0; // The old image no longer describes the restored state.
}
std::vector<uint8_t> Host::memory(unsigned id) {
    checkOwner(); if (!loaded_ || (id != RETRO_MEMORY_SAVE_RAM && id != RETRO_MEMORY_RTC)) throw std::runtime_error("Unsupported save memory");
    auto size = memorySize_(id); auto* data = static_cast<uint8_t*>(memoryData_(id));
    if (size > MaxState) throw std::runtime_error("Invalid core save memory");
    // SameBoy 1.0.4 reports an RTC size for any battery cartridge, including MBC1,
    // while correctly returning no RTC pointer. An absent optional clock is not SRAM.
    if (id == RETRO_MEMORY_RTC && !data) return {};
    if (size && !data) throw std::runtime_error("Invalid core save memory");
    return size ? std::vector<uint8_t>(data, data + size) : std::vector<uint8_t>();
}
void Host::memory(unsigned id, const std::vector<uint8_t>& data) {
    checkOwner(); auto current = memory(id);
    if (data.size() != current.size()) throw std::runtime_error("Save memory belongs to a different cartridge or core");
    if (!data.empty()) std::memcpy(memoryData_(id), data.data(), data.size());
}
void Host::defaults(const retro_core_option_definition* defs) {
    if (!defs) return;
    for (unsigned i=0; i<256 && defs[i].key; i++) {
        auto key=bounded(defs[i].key,128);
        if (!options_.count(key)) options_[key]=bounded(defs[i].default_value ? defs[i].default_value : defs[i].values[0].value,256);
    }
}
void Host::defaults(const retro_core_option_v2_definition* defs) {
    if (!defs) return;
    for (unsigned i=0; i<256 && defs[i].key; i++) {
        auto key=bounded(defs[i].key,128);
        if (!options_.count(key)) options_[key]=bounded(defs[i].default_value ? defs[i].default_value : defs[i].values[0].value,256);
    }
}
bool Host::environment(unsigned cmd, void* data) noexcept {
    auto* h=active_; if (!h) return false;
    try {
        if(h->extension_ && h->extension_(cmd,data))return true;
        if(h->hardware_ && h->hardware_->environment(cmd,data))return true;
        switch (cmd) {
#if RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS != 44
        case 44: // Older libretro headers assigned the unflagged command 44 to serialization quirks.
#endif
        case RETRO_ENVIRONMENT_SET_SERIALIZATION_QUIRKS:
            if(!data)return false;
            h->variableState_=(*static_cast<uint64_t*>(data) & RETRO_SERIALIZATION_QUIRK_CORE_VARIABLE_SIZE)!=0;
            *static_cast<uint64_t*>(data)|=RETRO_SERIALIZATION_QUIRK_FRONT_VARIABLE_SIZE;
            return true;
        case RETRO_ENVIRONMENT_SET_MESSAGE:
            if(!data)return false;
            if(const char* msg=static_cast<const retro_message*>(data)->msg)h->loadMessage_.assign(msg,strnlen(msg,240));
            return true;
        case RETRO_ENVIRONMENT_SET_MEMORY_MAPS: {
            const auto* map=static_cast<const retro_memory_map*>(data);
            if(!map || map->num_descriptors>8192 || (map->num_descriptors && !map->descriptors))return false;
            h->memoryDescriptors_.clear();
            if(map->num_descriptors)h->memoryDescriptors_.assign(map->descriptors,map->descriptors+map->num_descriptors);
            if(h->achievements.console)h->achievementMemory(h->achievements.console);
            return true;
        }
        case RETRO_ENVIRONMENT_SHUTDOWN: h->shutdown_=true; return true;
        case RETRO_ENVIRONMENT_SET_HW_RENDER: {
            auto* callback=static_cast<retro_hw_render_callback*>(data);
            if(!callback || !callback->context_reset || !h->hardware_ || !h->hardware_->configure(*callback)) {h->hardwareRequested_=true;return false;}
            callback->get_current_framebuffer=framebuffer;callback->get_proc_address=procedure;
            h->hardwareCallback_=*callback;h->hardwareRequested_=false;return true;
        }
        case RETRO_ENVIRONMENT_GET_PREFERRED_HW_RENDER:
            if(!data || !h->hardware_)return false;
            *static_cast<unsigned*>(data)=h->hardware_->preferredContext();return true;
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT: {
            if (!data) return false; auto value=*static_cast<retro_pixel_format*>(data);
            if (value!=RETRO_PIXEL_FORMAT_XRGB8888 && value!=RETRO_PIXEL_FORMAT_RGB565 && value!=RETRO_PIXEL_FORMAT_0RGB1555) return false;
            h->format_=value; return true;
        }
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY: if(data)*static_cast<const char**>(data)=h->system_.c_str(); return data;
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY: if(data)*static_cast<const char**>(data)=h->saves_.c_str(); return data;
        case RETRO_ENVIRONMENT_GET_CORE_ASSETS_DIRECTORY: if(data)*static_cast<const char**>(data)=h->system_.c_str(); return data;
        case RETRO_ENVIRONMENT_GET_JIT_CAPABLE: if(data)*static_cast<bool*>(data)=true; return data;
        case RETRO_ENVIRONMENT_GET_CAN_DUPE: if(data)*static_cast<bool*>(data)=true; return data;
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS: return true;
        case RETRO_ENVIRONMENT_GET_TARGET_SAMPLE_RATE: if(data)*static_cast<unsigned*>(data)=48000; return data;
        case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION: if(data)*static_cast<unsigned*>(data)=2; return data;
        case RETRO_ENVIRONMENT_GET_LANGUAGE: if(data)*static_cast<unsigned*>(data)=RETRO_LANGUAGE_ENGLISH; return data;
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE: if(data)static_cast<retro_log_callback*>(data)->log=log; return data;
        case RETRO_ENVIRONMENT_GET_VARIABLE: {
            if(!data)return false; auto* v=static_cast<retro_variable*>(data); auto it=h->options_.find(bounded(v->key,128));
            v->value=it==h->options_.end() ? nullptr : it->second.c_str(); return v->value!=nullptr;
        }
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE: if(data){*static_cast<bool*>(data)=h->optionsChanged_;h->optionsChanged_=false;} return data;
        case RETRO_ENVIRONMENT_SET_VARIABLES: {
            auto* v=static_cast<retro_variable*>(data);if(!v)return false;
            for(unsigned i=0;i<256 && v[i].key;i++) {
                auto key=bounded(v[i].key,128), value=bounded(v[i].value,4096); auto split=value.find("; ");
                if(split!=std::string::npos && !h->options_.count(key)){value=value.substr(split+2);h->options_[key]=value.substr(0,value.find('|'));}
            } return true;
        }
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS: h->defaults(static_cast<retro_core_option_definition*>(data)); return true;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL: if(data)h->defaults(static_cast<retro_core_options_intl*>(data)->us); return data;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2: if(data)h->defaults(static_cast<retro_core_options_v2*>(data)->definitions); return data;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL: if(data && static_cast<retro_core_options_v2_intl*>(data)->us)h->defaults(static_cast<retro_core_options_v2_intl*>(data)->us->definitions); return data;
        case RETRO_ENVIRONMENT_SET_GEOMETRY: if(data){h->av_.geometry=*static_cast<retro_game_geometry*>(data);if(h->hardwareReady_)h->hardwareGeometry();} return data;
        case RETRO_ENVIRONMENT_SET_SYSTEM_AV_INFO: if(data){h->av_=*static_cast<retro_system_av_info*>(data);h->validateAv();if(h->hardwareReady_)h->hardwareGeometry();} return data;
        case RETRO_ENVIRONMENT_SET_INPUT_DESCRIPTORS:
        case RETRO_ENVIRONMENT_SET_CONTROLLER_INFO:
        case RETRO_ENVIRONMENT_SET_SUPPORT_NO_GAME:
        case RETRO_ENVIRONMENT_SET_PERFORMANCE_LEVEL: return true;
        case RETRO_ENVIRONMENT_SET_ROTATION: return data && *static_cast<unsigned*>(data)==0;
        default: return false;
        }
    } catch(...) { h->callbackFailed_=true; return false; }
}
void Host::video(const void* data, unsigned width, unsigned height, size_t pitch) noexcept {
    auto* h=active_;if(!h || !data)return; // null duplicates the last displayed frame
    try {
        if(data==RETRO_HW_FRAME_BUFFER_VALID) {
            if(!h->hardwareReady_)throw std::runtime_error("No hardware renderer is active");
            h->hardware_->present(width,height);h->frameWidth_=width;h->frameHeight_=height;return;
        }
        size_t bytes=h->format_==RETRO_PIXEL_FORMAT_XRGB8888 ? 4 : 2;
        if(data==RETRO_HW_FRAME_BUFFER_VALID || !width || !height || width>4096 || height>4096 || pitch<size_t(width)*bytes || pitch>32768)
            throw std::runtime_error("Invalid software frame");
        h->pixels_.resize(size_t(width)*height);
        for(unsigned y=0;y<height;y++) {
            auto* row=static_cast<const uint8_t*>(data)+size_t(y)*pitch;
            for(unsigned x=0;x<width;x++) {
                uint32_t r,g,b;
                if(bytes==4){uint32_t p;std::memcpy(&p,row+x*4,4);r=(p>>16)&255;g=(p>>8)&255;b=p&255;}
                else {uint16_t p;std::memcpy(&p,row+x*2,2);b=(p&31)*255/31;
                    if(h->format_==RETRO_PIXEL_FORMAT_RGB565){r=((p>>11)&31)*255/31;g=((p>>5)&63)*255/63;}
                    else {r=((p>>10)&31)*255/31;g=((p>>5)&31)*255/31;}}
                h->pixels_[size_t(y)*width+x]=r|(g<<8)|(b<<16)|0xff000000;
            }
        }
        h->frameWidth_=width;h->frameHeight_=height;
        if(h->video_)h->video_(h->pixels_.data(),width,height);
    } catch(...) {h->callbackFailed_=true;}
}
size_t Host::audioBatch(const int16_t* data, size_t frames) noexcept {
    auto* h=active_;if(!h || !frames)return 0;
    if(!data || frames>MaxAudioSamples/2 || h->audio_.size()+frames*2>MaxAudioSamples){h->callbackFailed_=true;return 0;}
    // Capacity is reserved at initialization; no audio-callback allocations or I/O.
    h->audio_.insert(h->audio_.end(),data,data+frames*2); return frames;
}
void Host::audioSample(int16_t left,int16_t right) noexcept {const int16_t sample[]{left,right};audioBatch(sample,1);}
std::vector<int32_t> Host::preview() const {
    checkOwner();
    if(hardwareReady_)return hardware_->preview();
    if(!frameWidth_ || !frameHeight_ || pixels_.empty())return {};
    const unsigned w=std::min(frameWidth_,320u),h=std::max(1u,frameHeight_*w/frameWidth_);
    std::vector<int32_t> result(2+size_t(w)*h);result[0]=w;result[1]=h;
    for(unsigned y=0;y<h;y++)for(unsigned x=0;x<w;x++) {
        const auto p=pixels_[size_t(y*frameHeight_/h)*frameWidth_+x*frameWidth_/w];
        result[2+size_t(y)*w+x]=static_cast<int32_t>(0xff000000u|((p&255)<<16)|(p&0xff00)|((p>>16)&255));
    }
    return result;
}
int16_t Host::state(unsigned port,unsigned device,unsigned index,unsigned id) noexcept {
    auto* h=active_;if(!h || port)return 0;
    if((device&RETRO_DEVICE_MASK)==RETRO_DEVICE_MOUSE && index==0 && id==RETRO_DEVICE_ID_MOUSE_LEFT)return h->mousePressed_?1:0;
    if((device&RETRO_DEVICE_MASK)==RETRO_DEVICE_POINTER && index==0) {
        if(id==RETRO_DEVICE_ID_POINTER_X)return h->pointerX_.load();
        if(id==RETRO_DEVICE_ID_POINTER_Y)return h->pointerY_.load();
        if(id==RETRO_DEVICE_ID_POINTER_PRESSED || id==RETRO_DEVICE_ID_POINTER_COUNT)return h->pointerPressed_.load()?1:0;
        return 0;
    }
    if((device&RETRO_DEVICE_MASK)==RETRO_DEVICE_ANALOG && index==RETRO_DEVICE_INDEX_ANALOG_BUTTON && (id==RETRO_DEVICE_ID_JOYPAD_L2 || id==RETRO_DEVICE_ID_JOYPAD_R2)) {
        const auto value=h->triggers_[id==RETRO_DEVICE_ID_JOYPAD_L2?0:1].load();
        return h->buttons_.load()&(1u<<id)?32767:value;
    }
    if((device&RETRO_DEVICE_MASK)==RETRO_DEVICE_ANALOG && index<2 && id<2)return h->analog_[index*2+id].load(std::memory_order_relaxed);
    if(index || (device&RETRO_DEVICE_MASK)!=RETRO_DEVICE_JOYPAD)return 0;
    auto buttons=h->buttons_.load(std::memory_order_relaxed);
    return id==RETRO_DEVICE_ID_JOYPAD_MASK ? static_cast<int16_t>(buttons) : id<16 ? (buttons>>id)&1 : 0;
}
}
