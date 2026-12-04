#include "libretro_host.hpp"
#include "frame_presenter.hpp"
#include "egl_renderer.hpp"
#include "cemu_vulkan.hpp"
#include "azahar_inputs.hpp"
#include <jni.h>
#include <android/native_window.h>
#include <android/native_window_jni.h>
#include <atomic>
#include <algorithm>
#include <cstring>
#include <memory>
#include <mutex>
#include <stdexcept>
#include <unordered_map>
#include <dlfcn.h>

namespace {
struct Session {
    EglRenderer graphics;
    std::unique_ptr<CemuVulkanRenderer> vulkan;
    std::unique_ptr<AzaharInputs> inputs;
    std::unique_ptr<retros::Host> host;
    std::atomic<uint16_t> buttons{0};
    std::array<std::atomic<int16_t>,4> axes{};
    std::shared_ptr<FramePresenter> presenter=FramePresenter::create();
    ~Session(){presenter->stop();}
    void present(const uint32_t* pixels,unsigned w,unsigned h){presenter->offer(pixels,w,h);}
};
std::mutex registryMutex;
std::unordered_map<jlong,std::shared_ptr<Session>> sessions;
jlong nextId=1;
std::shared_ptr<Session> get(jlong id) {
    std::lock_guard<std::mutex> lock(registryMutex);
    auto it=sessions.find(id);if(it==sessions.end())throw std::runtime_error("Native session is closed");return it->second;
}
void error(JNIEnv* env,const char* message){env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),message);}
std::string string(JNIEnv* env,jstring value) {
    if(!value)throw std::runtime_error("Missing session field");
    if(env->GetStringUTFLength(value)>4096)throw std::runtime_error("Session field is too long");
    const char* chars=env->GetStringUTFChars(value,nullptr);
    if(!chars)throw std::runtime_error("Could not read session field");
    std::string result(chars);env->ReleaseStringUTFChars(value,chars);return result;
}
std::vector<uint8_t> bytes(JNIEnv* env,jbyteArray value,size_t limit) {
    if(!value)throw std::runtime_error("Missing content");
    auto size=env->GetArrayLength(value);if(size<0 || size_t(size)>limit)throw std::runtime_error("Content exceeds native limit");
    std::vector<uint8_t> result(size);if(size)env->GetByteArrayRegion(value,0,size,reinterpret_cast<jbyte*>(result.data()));return result;
}
jbyteArray array(JNIEnv* env,const std::vector<uint8_t>& value) {
    auto result=env->NewByteArray(static_cast<jsize>(value.size()));
    if(result && !value.empty())env->SetByteArrayRegion(result,0,static_cast<jsize>(value.size()),reinterpret_cast<const jbyte*>(value.data()));return result;
}
}
#define JNI(name) Java_org_retros_console_emulation_runtime_NativeCore_##name
extern "C" JNIEXPORT jlongArray JNICALL JNI(arcadeChecksums)(JNIEnv* env,jobject,jstring library,jstring path) {
    try {
        auto name=string(env,library);auto file=string(env,path);
        if(name.size()<19 || name.substr(name.find_last_of('/')+1)!="libretros_arcade.so")throw std::runtime_error("Invalid arcade reader");
        std::unique_ptr<void,decltype(&dlclose)> module(dlopen(name.c_str(),RTLD_NOW|RTLD_LOCAL),dlclose);
        if(!module)throw std::runtime_error("Arcade reader is unavailable");
        auto read=reinterpret_cast<int(*)(const char*,uint32_t*,size_t)>(dlsym(module.get(),"retro_retros_archive_crcs"));
        if(!read)throw std::runtime_error("Update the arcade core to read this archive");
        std::array<uint32_t,2048> checksums{};int count=read(file.c_str(),checksums.data(),checksums.size());
        if(count<=0 || count>2048)throw std::runtime_error("Arcade archive is corrupt, encrypted or too large");
        std::vector<jlong> values(checksums.begin(),checksums.begin()+count);
        auto result=env->NewLongArray(count);if(result)env->SetLongArrayRegion(result,0,count,values.data());return result;
    }catch(const std::exception& e){error(env,e.what());return nullptr;}
}
extern "C" JNIEXPORT jlong JNICALL JNI(create)(JNIEnv* env,jobject,jstring library,jstring system,jstring saves) {
    try {
        auto session=std::make_shared<Session>();
        std::weak_ptr<Session> weak=session;
        auto name=string(env,library);
        const auto filename=name.substr(name.find_last_of('/')+1);
        if(filename=="libretros_3ds.so" || filename=="libretros_wiiu.so")session->inputs=std::make_unique<AzaharInputs>();
        retros::HardwareRenderer* renderer=&session->graphics;
        if(filename=="libretros_wiiu.so") {
            session->vulkan=std::make_unique<CemuVulkanRenderer>();
            renderer=session->vulkan.get();
        }
        session->host=std::make_unique<retros::Host>(name,string(env,system),string(env,saves),[weak](const uint32_t* p,unsigned w,unsigned h){if(auto s=weak.lock())s->present(p,w,h);},renderer,session->inputs?AzaharInputs::environment:nullptr);
        std::lock_guard<std::mutex> lock(registryMutex);auto id=nextId++;sessions.emplace(id,session);return id;
    }catch(const std::exception& e){error(env,e.what());return 0;}
}
extern "C" JNIEXPORT void JNICALL JNI(option)(JNIEnv* env,jobject,jlong id,jstring key,jstring value) {
    try{get(id)->host->option(string(env,key),string(env,value));}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(running)(JNIEnv* env,jobject,jlong id,jboolean value) {
    try{auto session=get(id);session->host->running(value);if(session->inputs)session->inputs->running(value);}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(load)(JNIEnv* env,jobject,jlong id,jstring path,jbyteArray data) {
    try{get(id)->host->load(string(env,path),bytes(env,data,64u*1024u*1024u));}catch(const std::exception& e){error(env,e.what());}
}
#include "achievements_jni.inc"
extern "C" JNIEXPORT jlong JNICALL JNI(titleId)(JNIEnv* env,jobject,jlong id,jstring path) {
    try{return static_cast<jlong>(get(id)->host->titleId(string(env,path)));}catch(const std::exception& e){error(env,e.what());return 0;}
}
extern "C" JNIEXPORT jdoubleArray JNICALL JNI(info)(JNIEnv* env,jobject,jlong id) {
    try {
        const auto session=get(id);
        const auto& av=session->host->av();
        const jdouble values[]{static_cast<jdouble>(av.geometry.base_width),static_cast<jdouble>(av.geometry.base_height),
            av.geometry.aspect_ratio,av.timing.fps,av.timing.sample_rate,
            session->vulkan ? static_cast<jdouble>(session->vulkan->presentedFrames()) : 0.0};
        const jsize count=session->vulkan ? 6 : 5;
        auto result=env->NewDoubleArray(count);
        if(result)env->SetDoubleArrayRegion(result,0,count,values);
        return result;
    }catch(const std::exception& e){error(env,e.what());return nullptr;}
}
extern "C" JNIEXPORT jint JNICALL JNI(frame)(JNIEnv* env,jobject,jlong id,jshortArray destination) {
    try {
        auto session=get(id);session->host->input(session->buttons.load(std::memory_order_relaxed));
        std::array<int16_t,4> axes{};for(unsigned i=0;i<4;++i)axes[i]=session->axes[i].load(std::memory_order_relaxed);
        session->host->analog(axes);session->host->run();
        const auto& audio=session->host->audio();
        if(!destination || size_t(env->GetArrayLength(destination))<audio.size())throw std::runtime_error("Audio destination is too small");
        if(!audio.empty())env->SetShortArrayRegion(destination,0,static_cast<jsize>(audio.size()),audio.data());
        return session->host->shutdown() ? -1 : static_cast<jint>(audio.size());
    }catch(const std::exception& e){error(env,e.what());return 0;}
}
extern "C" JNIEXPORT void JNICALL JNI(buttons)(JNIEnv*,jobject,jlong id,jint value) {
    try{get(id)->buttons.store(static_cast<uint16_t>(value),std::memory_order_relaxed);}catch(...){}
}
extern "C" JNIEXPORT void JNICALL JNI(analog)(JNIEnv*,jobject,jlong id,jint lx,jint ly,jint rx,jint ry) {
    try {auto session=get(id);const jint values[]={lx,ly,rx,ry};for(unsigned i=0;i<4;++i)session->axes[i].store(static_cast<int16_t>(std::max(-32767,std::min(32767,values[i]))),std::memory_order_relaxed);}catch(...){}
}
extern "C" JNIEXPORT void JNICALL JNI(triggers)(JNIEnv* env,jobject,jlong id,jint left,jint right) {
    try{get(id)->host->triggers(static_cast<int16_t>(std::clamp(left,0,32767)),static_cast<int16_t>(std::clamp(right,0,32767)));}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(pointer)(JNIEnv* env,jobject,jlong id,jint x,jint y,jboolean pressed) {
    try{get(id)->host->pointer(static_cast<int16_t>(std::clamp(x,-32767,32767)),static_cast<int16_t>(std::clamp(y,-32767,32767)),pressed);}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(mouse)(JNIEnv* env,jobject,jlong id,jboolean pressed) {
    try{get(id)->host->mouse(pressed);}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(surface)(JNIEnv* env,jobject,jlong id,jobject surface) {
    try {
        auto session=get(id);auto* window=surface ? ANativeWindow_fromSurface(env,surface) : nullptr;
        if(session->vulkan)session->vulkan->surface(window);
        else if(session->host->hardwareRendering())session->graphics.surface(window);else session->presenter->surface(window);
    }catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT jbyteArray JNICALL JNI(saveState)(JNIEnv* env,jobject,jlong id) {
    try{return array(env,get(id)->host->serialize());}catch(const std::exception& e){error(env,e.what());return nullptr;}
}
extern "C" JNIEXPORT jintArray JNICALL JNI(preview)(JNIEnv* env,jobject,jlong id) {
    try {
        const auto pixels=get(id)->host->preview();
        auto result=env->NewIntArray(static_cast<jsize>(pixels.size()));
        if(result && !pixels.empty())env->SetIntArrayRegion(result,0,static_cast<jsize>(pixels.size()),pixels.data());
        return result;
    }catch(const std::exception& e){error(env,e.what());return nullptr;}
}
extern "C" JNIEXPORT void JNICALL JNI(loadState)(JNIEnv* env,jobject,jlong id,jbyteArray value) {
    try{get(id)->host->unserialize(bytes(env,value,128u*1024u*1024u));}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT jbyteArray JNICALL JNI(saveMemory)(JNIEnv* env,jobject,jlong id,jint type) {
    try{return array(env,get(id)->host->memory(type));}catch(const std::exception& e){error(env,e.what());return nullptr;}
}
extern "C" JNIEXPORT void JNICALL JNI(loadMemory)(JNIEnv* env,jobject,jlong id,jint type,jbyteArray value) {
    try{get(id)->host->memory(type,bytes(env,value,32u*1024u*1024u));}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(reset)(JNIEnv* env,jobject,jlong id) {
    try{get(id)->host->reset();}catch(const std::exception& e){error(env,e.what());}
}
extern "C" JNIEXPORT void JNICALL JNI(close)(JNIEnv* env,jobject,jlong id) {
    try {
        auto session=get(id);session->host.reset();
        std::lock_guard<std::mutex> lock(registryMutex);sessions.erase(id);
    }catch(const std::exception& e){error(env,e.what());}
}
