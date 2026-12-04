// SPDX-License-Identifier: GPL-2.0-or-later
// RetrOS host for official Dolphin. The standalone Dolphin Android UI is not used.
#include <jni.h>
#include <android/native_window_jni.h>
#include <android/log.h>
#include <algorithm>
#include <array>
#include <atomic>
#include <chrono>
#include <cmath>
#include <map>
#include <memory>
#include <mutex>
#include <optional>
#include <stdexcept>
#include <string>
#include <thread>
#include <vector>
#include <zstd.h>
#include "wii_input.hpp"
#include "AudioCommon/AudioCommon.h"
#include "Common/Config/Config.h"
#include "Common/FileUtil.h"
#include "Common/MsgHandler.h"
#include "Common/WindowSystemInfo.h"
#include "Core/Boot/Boot.h"
#include "Core/BootManager.h"
#include "Core/Config/MainSettings.h"
#include "Core/Config/GraphicsSettings.h"
#include "Core/Core.h"
#include "Core/DolphinAnalytics.h"
#include "Core/Host.h"
#include "Core/HW/GCPad.h"
#include "Core/HW/Wiimote.h"
#include "Core/HW/WiimoteEmu/WiimoteEmu.h"
#include "Core/HW/WiimoteEmu/ExtensionPort.h"
#include "Core/Config/WiimoteSettings.h"
#include "DiscIO/Volume.h"
#include "InputCommon/ControllerEmu/ControlGroup/Attachments.h"
#include "InputCommon/ControllerEmu/ControlGroup/ControlGroup.h"
#include "Common/IniFile.h"
#include "Core/HW/GCPadEmu.h"
#include "Core/HW/ProcessorInterface.h"
#include "Core/HW/SI/SI_Device.h"
#include "Core/HW/VideoInterface.h"
#include "Core/State.h"
#include "Core/System.h"
#include "Core/HW/Memmap.h"
#include "InputCommon/InputConfig.h"
#include "InputCommon/ControllerInterface/ControllerInterface.h"
#include "UICommon/UICommon.h"
#include "VideoCommon/Present.h"
#include "VideoCommon/VideoBackendBase.h"
#include "VideoCommon/VideoConfig.h"
#include "VideoCommon/VideoEvents.h"

namespace {
constexpr size_t MaxState=128u*1024u*1024u;
struct Session;
std::atomic<Session*> published{nullptr};
struct Session {
    std::string path;
    std::map<std::string,std::string> options;
    std::atomic<unsigned> buttons{0};
    std::array<std::atomic<int>,4> axes{};
    std::array<std::atomic<float>,2> triggers{};
    std::atomic<uint64_t> frames{0};
    std::atomic<unsigned> width{640},height{480};
    std::atomic<double> aspect{4.0/3.0},fps{60.0};
    std::atomic<bool> requestedStop{false};
    bool booted=false,initialized=false,padInitialized=false,wiimoteInitialized=false,isWii=false;
    std::string wiiController="Auto",wiiResolved="Nunchuk";
    double pointerSpeed=1.0;
    std::atomic<double> pointerX{0},pointerY{0};
    std::atomic<bool> pointerTouch{false};
    std::array<float,5> motionValues{-2,-2,-2,-2,-2};
    std::atomic<bool> running{false};
    ANativeWindow* window=nullptr;
    std::vector<ANativeWindow*> retiredWindows;
    Common::EventHook frameHook,presentHook;
    std::vector<u8> pendingState;
    void restore(std::span<u8> data) {
        const int result=State::LoadFrontendBuffer(Core::System::GetInstance(),data);
        if(result<0){requestedStop.store(true);throw std::runtime_error("Dolphin could not restore this state safely. Close and reopen the game.");}
        if(!result)throw std::runtime_error("Dolphin rejected this state; the previous game state was restored");
    }
    void apply(const std::string& key,const std::string& value,bool inherit=false) {
        if(key=="RetrOS.Wii.Controller") {
            if(value!="Auto" && value!="Remote" && value!="Nunchuk" && value!="Sideways" && value!="Classic")throw std::runtime_error("Invalid Wii controller");
            wiiController=value;if(wiimoteInitialized)configureWii();return;
        }
        if(key=="RetrOS.Wii.PointerSpeed") {
            const double speed=std::stod(value);if(!std::isfinite(speed) || speed<.25 || speed>4)throw std::runtime_error("Invalid pointer speed");pointerSpeed=speed;return;
        }
        const auto first=key.find('.'),second=key.find('.',first+1);
        if(first==std::string::npos || second==std::string::npos || key.size()>128 || value.size()>256)
            throw std::runtime_error("Invalid Dolphin setting");
        Config::System system;
        if(key.substr(0,first)=="Main")system=Config::System::Main;
        else if(key.substr(0,first)=="GFX")system=Config::System::GFX;
        else throw std::runtime_error("This Dolphin setting belongs to another subsystem");
        const Config::Location location{system,key.substr(first+1,second-first-1),key.substr(second+1)};
        // Explicit RetrOS profiles override the game's compatibility INI; upstream defaults do not.
        auto layer=Config::GetLayer(Config::LayerType::CurrentRun);
        if(inherit)layer->DeleteKey(location);
        else layer->Set(location,value);
        Config::OnConfigChanged();
    }
    std::optional<ControlState> input(std::string_view group,std::string_view key) const {
        auto pressed=[this](unsigned bit){return (buttons.load(std::memory_order_relaxed)&(1u<<bit))?1.0:0.0;};
        if(group=="Buttons") {
            if(key=="A")return pressed(8);if(key=="B")return pressed(0);
            if(key=="X")return pressed(9);if(key=="Y")return pressed(1);
            if(key=="Z")return pressed(13);if(key=="Start")return pressed(3);
        }
        if(group=="D-Pad") {
            if(key=="Up")return pressed(4);if(key=="Down")return pressed(5);
            if(key=="Left")return pressed(6);if(key=="Right")return pressed(7);
        }
        if(group=="Triggers") {
            // Physical trigger pressure remains analogue; touch/shoulder buttons
            // supply a full pull. The click engages only near the end of travel.
            const auto left=std::max(pressed(10),double(triggers[0].load()));
            const auto right=std::max(pressed(11),double(triggers[1].load()));
            if(key=="L")return left>=.95?1.0:0.0;if(key=="R")return right>=.95?1.0:0.0;
            if(key=="L-Analog")return left;if(key=="R-Analog")return right;
        }
        if(group=="Main Stick" || group=="C-Stick") {
            const unsigned offset=group=="Main Stick"?0:2;
            if(key=="X")return axes[offset].load(std::memory_order_relaxed)/32767.0;
            if(key=="Y")return -axes[offset+1].load(std::memory_order_relaxed)/32767.0;
        }
        return 0.0;
    }
    void configureWii() {
        auto lock=ControllerEmu::EmulatedController::GetStateLock();
        auto* remote=static_cast<WiimoteEmu::Wiimote*>(Wiimote::GetConfig()->GetController(0));
        wiiResolved=wiiController;
        if(wiiResolved=="Auto") {
            auto disc=DiscIO::CreateVolume(path);
            wiiResolved=disc && disc->GetGameID().starts_with("SMN")?"Sideways":"Nunchuk";
        }
        Common::IniFile::Section section;
        section.Set("Extension",wiiResolved=="Nunchuk"?"Nunchuk":wiiResolved=="Classic"?"Classic":"None");
        section.Set("Options/Sideways Wiimote",wiiResolved=="Sideways");
        remote->LoadConfig(&section);
        remote->SetInputOverrideFunction([this](std::string_view group,std::string_view key,ControlState){return wiiInput(group,key,0);});
        auto& attachments=static_cast<ControllerEmu::Attachments*>(remote->GetWiimoteGroup(WiimoteEmu::WiimoteGroup::Attachments))->GetAttachmentList();
        attachments[WiimoteEmu::NUNCHUK]->SetInputOverrideFunction([this](std::string_view group,std::string_view key,ControlState){return wiiInput(group,key,1);});
        attachments[WiimoteEmu::CLASSIC]->SetInputOverrideFunction([this](std::string_view group,std::string_view key,ControlState){return wiiInput(group,key,2);});
        // Wii ES title/IOS changes reload WiimoteNew.ini after BootCore. Keep the
        // generated profile in this game's private Dolphin directory so those
        // reloads retain the selected attachment and orientation. Save before
        // updating transient shake/tilt expressions. IniFile::Save is atomic.
        const auto filename=File::GetUserPath(D_CONFIG_IDX)+"WiimoteNew.ini";
        Common::IniFile persisted;persisted.Load(filename);
        remote->SaveConfig(persisted.GetOrCreateSection(remote->GetName()));
        if(!persisted.Save(filename))throw std::runtime_error("Could not save the Wii controller profile. Free some device storage and try again.");
        motionValues.fill(-2);updateWiiMotion();
    }
    std::optional<ControlState> wiiInput(std::string_view group,std::string_view key,unsigned extension) const {
        const retros::WiiInput input{buttons.load(),{axes[0].load(),axes[1].load(),axes[2].load(),axes[3].load()},
            {triggers[0].load(),triggers[1].load()},wiiResolved=="Sideways",pointerTouch.load(),pointerX.load(),pointerY.load()};
        return input(group,key,extension);
    }
    void updateWiiMotion() {
        if(!wiimoteInitialized)return;
        auto lock=ControllerEmu::EmulatedController::GetStateLock();
        const auto bits=buttons.load();
        auto* remote=static_cast<WiimoteEmu::Wiimote*>(Wiimote::GetConfig()->GetController(0));
        const bool tilt=wiiResolved=="Sideways";
        const float x=tilt?axes[2].load()/32767.f:0.f,y=tilt?axes[3].load()/32767.f:0.f;
        std::array<float,5> values{bits&(1u<<14)?1.f:0.f,std::max(0.f,-y),std::max(0.f,y),std::max(0.f,-x),std::max(0.f,x)};
        if(values!=motionValues) {
            auto* shake=remote->GetWiimoteGroup(WiimoteEmu::WiimoteGroup::Shake);
            auto* angles=remote->GetWiimoteGroup(WiimoteEmu::WiimoteGroup::Tilt);
            for(int i=0;i<3;++i)shake->SetControlExpression(i,std::to_string(values[0]));
            for(int i=0;i<4;++i)angles->SetControlExpression(i,std::to_string(values[i+1]));
            motionValues=values;
        }
        if(bits&(1u<<15)){pointerX=0;pointerY=0;}
        else if(!pointerTouch.load() && !tilt && wiiResolved!="Classic") {
            pointerX=std::clamp(pointerX.load()+axes[2].load()/32767.0*.035*pointerSpeed,-1.0,1.0);
            pointerY=std::clamp(pointerY.load()+axes[3].load()/32767.0*.035*pointerSpeed,-1.0,1.0);
        }
    }
    void boot() {
        if(booted || !window || path.empty())return;
        auto& system=Core::System::GetInstance();
        WindowSystemInfo wsi(WindowSystemType::Android,nullptr,window,window);
        g_controller_interface.Initialize(wsi);Pad::Initialize();padInitialized=true;
        Pad::GetConfig()->GetController(0)->SetInputOverrideFunction([this](std::string_view group,std::string_view key,ControlState){return input(group,key);});
        Config::SetBase(Config::GetInfoForSIDevice(0),isWii?SerialInterface::SIDEVICE_NONE:SerialInterface::SIDEVICE_GC_CONTROLLER);
        for(int i=1;i<4;++i)Config::SetBase(Config::GetInfoForSIDevice(i),SerialInterface::SIDEVICE_NONE);
        if(isWii) {
            Config::SetBase(Config::WIIMOTE_1_SOURCE,WiimoteSource::Emulated);
            for(int i=1;i<5;++i)Config::SetBase(Config::GetInfoForWiimoteSource(i),WiimoteSource::None);
            Wiimote::Initialize(Wiimote::InitializeMode::DO_NOT_WAIT_FOR_WIIMOTES);wiimoteInitialized=true;configureWii();
        }
        frameHook=system.GetVideoEvents().vi_end_field_event.Register([this]{
            frames.fetch_add(1,std::memory_order_relaxed);
            // VI timing is configured by the game after boot; read it on its owning CPU thread.
            fps.store(Core::System::GetInstance().GetVideoInterface().GetTargetRefreshRate());
        });
        presentHook=system.GetVideoEvents().after_present_event.Register([this](const PresentInfo& frame){
            if(frame.frame_buffer_width && frame.frame_buffer_height){width.store(frame.frame_buffer_width);height.store(frame.frame_buffer_height);}
            if(g_presenter)aspect.store(g_presenter->CalculateDrawAspectRatio());
        });
        auto parameters=BootParameters::GenerateFromFile(path);
        if(!parameters || !BootManager::BootCore(system,std::move(parameters),wsi))throw std::runtime_error("Dolphin could not boot this game");
        booted=true;
        const auto deadline=std::chrono::steady_clock::now()+std::chrono::seconds(30);
        while(Core::GetState(system)==Core::State::Starting) {
            Core::HostDispatchJobs(system);
            if(std::chrono::steady_clock::now()>deadline)throw std::runtime_error("Dolphin startup timed out");
            std::this_thread::sleep_for(std::chrono::milliseconds(10));
        }
        if(!Core::IsRunning(system))throw std::runtime_error("Dolphin stopped during startup");
        Core::SetState(system,Core::State::Paused);
        fps.store(system.GetVideoInterface().GetTargetRefreshRate());
        if(!pendingState.empty()) {
            restore(pendingState);
            pendingState.clear();
        }
    }
    void pause(bool run) {
        if(run)boot();
        if(booted && Core::IsRunning(Core::System::GetInstance())) {
            Core::SetState(Core::System::GetInstance(),run?Core::State::Running:Core::State::Paused);
            if(!run){buttons.store(0);pointerTouch=false;for(auto& axis:axes)axis.store(0);for(auto& trigger:triggers)trigger.store(0);updateWiiMotion();UICommon::FlushUnsavedData();}
        }
        running=run;
    }
    ~Session() {
        auto& system=Core::System::GetInstance();
        if(booted){Core::Stop(system);Core::Shutdown(system);}
        published.store(nullptr);
        frameHook.reset();presentHook.reset();
        if(wiimoteInitialized)Wiimote::Shutdown();
        if(padInitialized){Pad::Shutdown();g_controller_interface.Shutdown();}
        if(initialized){UICommon::FlushUnsavedData();UICommon::Shutdown();}
        if(window)ANativeWindow_release(window);
        for(auto* retired:retiredWindows)ANativeWindow_release(retired);
    }
};
std::unique_ptr<Session> session;
// Dolphin caches its immutable Sys path for the process, unlike its per-game
// user directory. A normal exit/relaunch can reuse this emulation process.
std::string systemDirectory;
jlong activeId=0,nextId=0;
Session& get(jlong id){if(!session || id!=activeId)throw std::runtime_error("Dolphin session is closed");return *session;}
std::string text(JNIEnv* env,jstring value) {
    if(!value || env->GetStringUTFLength(value)>4096)throw std::runtime_error("Invalid Dolphin session field");
    const char* chars=env->GetStringUTFChars(value,nullptr);if(!chars)throw std::runtime_error("Could not read Dolphin session field");
    std::string result(chars);env->ReleaseStringUTFChars(value,chars);return result;
}
void error(JNIEnv* env,const char* message){env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),message);}
bool alert(const char*,const char* message,bool,Common::MsgType) {
    __android_log_print(ANDROID_LOG_WARN,"RetrOSDolphin","%s",message);return false;
}
}

std::vector<std::string> Host_GetPreferredLocales(){return {"en"};}
bool Host_UIBlocksControllerState(){auto* active=published.load();return !active || !active->running.load();}
bool Host_RendererHasFocus(){return true;}
bool Host_RendererHasFullFocus(){return true;}
bool Host_RendererIsFullscreen(){return true;}
bool Host_TASInputHasFocus(){return false;}
void Host_Message(HostMessageID id){auto* active=published.load();if(id==HostMessageID::WMUserStop && active)active->requestedStop.store(true);}
void Host_PPCSymbolsChanged(){} void Host_PPCBreakpointsChanged(){}
void Host_RequestRenderWindowSize(int,int){} void Host_UpdateDisasmDialog(){}
void Host_JitCacheInvalidation(){} void Host_JitProfileDataWiped(){}
void Host_UpdateTitle(const std::string&){} void Host_YieldToUI(){} void Host_TitleChanged(){}
void Host_UpdateDiscordClientID(const std::string&){}
bool Host_UpdateDiscordPresenceRaw(const std::string&,const std::string&,const std::string&,const std::string&,const std::string&,const std::string&,int64_t,int64_t,int,int){return false;}
std::unique_ptr<GBAHostInterface> Host_CreateGBAHost(std::weak_ptr<HW::GBA::Core>){return {};}

#define JNI(name) Java_org_retros_console_emulation_runtime_NativeDolphin_##name
extern "C" JNIEXPORT jlong JNICALL JNI(create)(JNIEnv* env,jobject,jstring system,jstring saves) {
    try {
        if(session)throw std::runtime_error("A Dolphin game is already open");
        auto next=std::make_unique<Session>();
        const auto requestedSystem=text(env,system)+"/";
        if(systemDirectory.empty()){File::SetSysDirectory(requestedSystem);systemDirectory=requestedSystem;}
        else if(systemDirectory!=requestedSystem)throw std::runtime_error("Dolphin resources changed. Close and reopen RetrOS to continue.");
        UICommon::SetUserDirectory(text(env,saves)+"/dolphin/");
        UICommon::CreateDirectories();Common::RegisterMsgAlertHandler(alert);UICommon::Init();next->initialized=true;
        // Android's core constructs its analytics singleton even when reporting
        // is disabled. Supply the required platform callback without device data.
        DolphinAnalytics::AndroidSetGetValFunc([](std::string){return std::string{};});
        Config::SetBase(Config::MAIN_ANALYTICS_ENABLED,false);
        Config::SetBase(Config::MAIN_GFX_BACKEND,std::string("Vulkan"));
        Config::SetBase(Config::MAIN_AUDIO_BACKEND,std::string(BACKEND_CUBEB));
        Config::SetBase(Config::MAIN_SKIP_IPL,true);Config::SetBase(Config::MAIN_DSP_HLE,true);
        Config::SetBase(Config::GFX_VSYNC,false);Config::SetBase(Config::GFX_EFB_SCALE,1);
        session=std::move(next);published.store(session.get());activeId=++nextId;return activeId;
    }catch(const std::exception& e){error(env,e.what());return 0;}
}
extern "C" JNIEXPORT void JNICALL JNI(option)(JNIEnv* env,jobject,jlong id,jstring key,jstring value) {
    try{auto& s=get(id);auto k=text(env,key),v=text(env,value);s.options[k]=v;s.apply(k,v);}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(inheritOption)(JNIEnv* env,jobject,jlong id,jstring key,jstring fallback) {
    try {
        auto& s=get(id);auto k=text(env,key);
        s.apply(k,text(env,fallback),true);s.options.erase(k);
    }catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(load)(JNIEnv* env,jobject,jlong id,jstring path) {
    try{auto& s=get(id);if(!s.path.empty())throw std::runtime_error("Dolphin already has a game");s.path=text(env,path);auto disc=DiscIO::CreateVolume(s.path);s.isWii=disc && DiscIO::IsWii(disc->GetVolumeType());}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(surface)(JNIEnv* env,jobject,jlong id,jobject surface) {
    try {
        auto& s=get(id);auto* window=surface?ANativeWindow_fromSurface(env,surface):nullptr;
        if(window==s.window){if(window)ANativeWindow_release(window);if(g_presenter)g_presenter->ResizeSurface();return;}
        const bool wasRunning=s.running.load();
        if(s.booted){s.pause(false);if(g_presenter)g_presenter->ChangeSurface(window);}
        // GPU ownership can outlive ChangeSurface; retain old handles until core shutdown.
        if(s.window)s.retiredWindows.push_back(s.window);
        s.window=window;
        // A state selected in the library opens paused. Boot/restore once a
        // surface exists so menu operations work without starting the game clock.
        if(window && !s.booted && !s.pendingState.empty())s.boot();
        if(window && wasRunning)s.pause(true);
    }catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(running)(JNIEnv* env,jobject,jlong id,jboolean run) {
    try{get(id).pause(run);}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT jint JNICALL JNI(poll)(JNIEnv* env,jobject,jlong id) {
    try{auto& s=get(id);Core::HostDispatchJobs(Core::System::GetInstance());return s.requestedStop.load() || (s.booted && !Core::IsRunning(Core::System::GetInstance()))?-1:0;}catch(const std::exception& e){error(env,e.what());return -1;}
}
// A logical disc view lets rcheevos hash the same sectors in RVZ, WBFS and ISO.
extern "C" __attribute__((visibility("default"))) void* retros_dolphin_disc_open(const char* file) {
    try{return DiscIO::CreateVolume(file).release();}catch(...){return nullptr;}
}
extern "C" __attribute__((visibility("default"))) size_t retros_dolphin_disc_read(void* handle,uint64_t at,void* target,size_t size) {
    auto* volume=static_cast<DiscIO::Volume*>(handle);
    if(at>=volume->GetDataSize())return 0;
    size=std::min<uint64_t>(size,volume->GetDataSize()-at);
    return volume->Read(at,size,static_cast<u8*>(target),DiscIO::PARTITION_NONE)?size:0;
}
extern "C" __attribute__((visibility("default"))) uint64_t retros_dolphin_disc_size(void* handle){return static_cast<DiscIO::Volume*>(handle)->GetDataSize();}
extern "C" __attribute__((visibility("default"))) void retros_dolphin_disc_close(void* handle){delete static_cast<DiscIO::Volume*>(handle);}
extern "C" JNIEXPORT jlongArray JNICALL JNI(achievementBanks)(JNIEnv* env,jobject,jlong id) {
    try {
        if(!get(id).booted)return nullptr;
        auto& memory=Core::System::GetInstance().GetMemory();
        const jlong banks[]={reinterpret_cast<jlong>(memory.GetRAM()),memory.GetRamSizeReal(),
                             reinterpret_cast<jlong>(memory.GetEXRAM()),memory.GetExRamSizeReal()};
        auto result=env->NewLongArray(4);
        if(result)env->SetLongArrayRegion(result,0,4,banks);
        return result;
    }catch(const std::exception& e){error(env,e.what());return nullptr;}
}
extern "C" JNIEXPORT jdoubleArray JNICALL JNI(info)(JNIEnv* env,jobject,jlong id) {
    try{auto& s=get(id);double data[]={double(s.width.load()),double(s.height.load()),s.aspect.load(),s.fps.load(),48000,double(s.frames.load()),s.isWii?(s.wiiResolved=="Sideways"?2.0:s.wiiResolved=="Classic"?3.0:s.wiiResolved=="Remote"?4.0:1.0):0.0};auto result=env->NewDoubleArray(7);if(result)env->SetDoubleArrayRegion(result,0,7,data);return result;}catch(const std::exception& e){error(env,e.what());return nullptr;}
}
extern "C" JNIEXPORT void JNICALL JNI(input)(JNIEnv* env,jobject,jlong id,jint buttons,jint lx,jint ly,jint rx,jint ry,jfloat lt,jfloat rt) {
    try{auto& s=get(id);s.buttons.store(buttons&65535);s.triggers[0].store(std::clamp(lt,0.f,1.f));s.triggers[1].store(std::clamp(rt,0.f,1.f));const int values[]={lx,ly,rx,ry};for(unsigned i=0;i<4;++i)s.axes[i].store(std::clamp(values[i],-32767,32767));s.updateWiiMotion();}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(pointer)(JNIEnv* env,jobject,jlong id,jint x,jint y,jboolean pressed) {
    try {auto& s=get(id);s.pointerTouch=pressed;if(pressed){s.pointerX=std::clamp(x/32767.0,-1.0,1.0);s.pointerY=std::clamp(y/32767.0,-1.0,1.0);}}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(volume)(JNIEnv* env,jobject,jlong id,jfloat value) {
    try{get(id);Config::SetBaseOrCurrent(Config::MAIN_AUDIO_VOLUME,int(std::clamp(value,0.f,1.f)*100));AudioCommon::UpdateSoundStream(Core::System::GetInstance());}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT jbyteArray JNICALL JNI(saveState)(JNIEnv* env,jobject,jlong id) {
    try {
        auto& s=get(id);if(!s.booted)throw std::runtime_error("Wait for the game to start");
        auto data=State::SaveFrontendBuffer(Core::System::GetInstance());
        if(data.empty())throw std::runtime_error("Dolphin could not create a bounded save state");
        std::vector<u8> compressed(ZSTD_compressBound(data.size()));
        const auto length=ZSTD_compress(compressed.data(),compressed.size(),data.data(),data.size(),3);
        if(ZSTD_isError(length) || length>32u*1024u*1024u)throw std::runtime_error("Dolphin state compression exceeded the save limit");
        auto result=env->NewByteArray(length);if(result)env->SetByteArrayRegion(result,0,length,reinterpret_cast<jbyte*>(compressed.data()));return result;
    }catch(const std::exception& e){error(env,e.what());return nullptr;}
}
extern "C" JNIEXPORT void JNICALL JNI(loadState)(JNIEnv* env,jobject,jlong id,jbyteArray bytes) {
    try {
        auto& s=get(id);if(!bytes)throw std::runtime_error("Missing save state");auto size=env->GetArrayLength(bytes);
        if(size<=0 || size_t(size)>32u*1024u*1024u)throw std::runtime_error("Invalid save state size");
        std::vector<u8> encoded(size);env->GetByteArrayRegion(bytes,0,size,reinterpret_cast<jbyte*>(encoded.data()));
        const auto rawSize=ZSTD_getFrameContentSize(encoded.data(),encoded.size());
        if(!rawSize || rawSize>MaxState)throw std::runtime_error("Invalid compressed save state");
        std::vector<u8> data(rawSize);
        const auto decoded=ZSTD_decompress(data.data(),data.size(),encoded.data(),encoded.size());
        if(ZSTD_isError(decoded) || decoded!=rawSize)throw std::runtime_error("The save state is incomplete");
        if(!s.booted)s.pendingState=std::move(data);else s.restore(data);
    }catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(reset)(JNIEnv* env,jobject,jlong id) {
    try{if(get(id).booted)Core::System::GetInstance().GetProcessorInterface().ResetButton_Tap();}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(flush)(JNIEnv* env,jobject,jlong id) {
    try{get(id);UICommon::FlushUnsavedData();}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(close)(JNIEnv* env,jobject,jlong id) {
    try{get(id);session.reset();activeId=0;}catch(const std::exception& e){error(env,e.what());}
}
