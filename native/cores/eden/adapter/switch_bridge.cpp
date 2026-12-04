// SPDX-License-Identifier: GPL-3.0-or-later
// RetrOS session adapter for the pinned Eden core. No external Android activities or input injection.
#define VMA_IMPLEMENTATION
#include "video_core/vulkan_common/vma.h"
#include <android/native_window_jni.h>
#include <android/log.h>
#include <jni.h>
#include <algorithm>
#include <atomic>
#include <filesystem>
#include <memory>
#include <mutex>
#include <sstream>
#include <stdexcept>
#include <string>
#include <vector>
#include "common/android/android_common.h"
#include "common/android/id_cache.h"
#include "common/dynamic_library.h"
#include "common/frontend/emu_window.h"
#include "common/frontend/graphics_context.h"
#include "common/fs/path_util.h"
#include "common/logging.h"
#include "common/settings.h"
#include "core/core.h"
#include "core/cpu_manager.h"
#include "core/file_sys/registered_cache.h"
#include "core/file_sys/vfs/vfs_real.h"
#include "core/hle/service/am/applet_manager.h"
#include "core/hle/service/am/frontend/applets.h"
#include "core/hle/service/filesystem/filesystem.h"
#include "hid_core/hid_core.h"
#include "input_common/main.h"
#include "input_common/drivers/virtual_gamepad.h"
#include "input_common/drivers/touch_screen.h"
#include "video_core/gpu.h"
extern "C" {
#include <libavcodec/jni.h>
}
std::atomic<int> g_battery_percentage{100};
std::atomic<bool> g_is_charging{false},g_has_battery{true};

namespace {
class Graphics final: public Core::Frontend::GraphicsContext {
    std::shared_ptr<Common::DynamicLibrary> driver;
public:
    explicit Graphics(std::shared_ptr<Common::DynamicLibrary> value):driver(std::move(value)){}
    std::shared_ptr<Common::DynamicLibrary> GetDriverLibrary() override{return driver;}
};
class Window final: public Core::Frontend::EmuWindow {
    std::shared_ptr<Common::DynamicLibrary> driver=std::make_shared<Common::DynamicLibrary>("libvulkan.so");
public:
    std::atomic<unsigned long long> frames{0};
    explicit Window(ANativeWindow* surface){if(!driver->IsOpen())throw std::runtime_error("Vulkan is unavailable on this device.");window_info.type=Core::Frontend::WindowSystemType::Android;set(surface);}
    void set(ANativeWindow* surface){window_info.render_surface=surface;if(surface)UpdateCurrentFramebufferLayout(std::max(1,ANativeWindow_getWidth(surface)),std::max(1,ANativeWindow_getHeight(surface)));}
    std::unique_ptr<Core::Frontend::GraphicsContext> CreateSharedContext()const override{return std::make_unique<Graphics>(driver);}
    bool IsShown()const override{return window_info.render_surface!=nullptr;}
    void OnFrameDisplayed()override{frames++;}
};
struct Session {
    std::unique_ptr<Core::System> system;
    InputCommon::InputSubsystem input;
    std::shared_ptr<FileSys::RealVfsFilesystem> vfs;
    std::unique_ptr<FileSys::ManualContentProvider> provider;
    std::unique_ptr<Window> window;
    ANativeWindow* surface=nullptr;
    std::vector<ANativeWindow*> retired;
    std::string path;
    bool booted=false,running=false;
    std::atomic<bool> stopped{false};
    explicit Session(const std::string& root,const std::string& saves) {
        Common::FS::SetAppDirectory(root);Common::FS::CreateEdenPaths();
        std::filesystem::create_directories(saves+"/switch");
        Common::FS::SetEdenPath(Common::FS::EdenPath::SaveDir,std::filesystem::path(saves+"/switch"));
        static std::once_flag logging;std::call_once(logging,[]{Common::Log::Initialize();Common::Log::Start();});
        for(auto& [key,value]:Settings::values.linkage.by_key){value->SetGlobal(true);value->LoadString(key.ends_with("_applet_mode")?"0":value->DefaultToString());}
        Settings::values.renderer_backend=Settings::RendererBackend::Vulkan;
        Settings::values.sink_id=Settings::AudioEngine::Cubeb;
        Settings::values.use_docked_mode=Settings::ConsoleMode::Handheld;
        Settings::values.players.GetValue()={};
        auto& player=Settings::values.players.GetValue()[0];player.connected=true;player.controller_type=Settings::ControllerType::ProController;
        input.Initialize();system=std::make_unique<Core::System>();
        vfs=std::make_shared<FileSys::RealVfsFilesystem>();system->SetFilesystem(vfs);
        provider=std::make_unique<FileSys::ManualContentProvider>();system->SetContentProvider(std::make_unique<FileSys::ContentProviderUnion>());
        system->RegisterContentProvider(FileSys::ContentProviderUnionSlot::FrontendManual,provider.get());
        system->GetFileSystemController().CreateFactories(*vfs);
    }
    void boot() {
        if(booted)return;
        if(!surface || path.empty())throw std::runtime_error("The game display is not ready.");
        window=std::make_unique<Window>(surface);system->SetShuttingDown(false);system->ApplySettings();
        system->HIDCore().ReloadInputDevices();
        if(auto file=vfs->OpenFile(path,FileSys::OpenMode::Read))provider->AddEntriesFromContainer(file);
        Service::AM::FrontendAppletParameters params{.applet_id=Service::AM::AppletId::Application,.applet_type=Service::AM::AppletType::Application,.launch_type=Service::AM::LaunchType::FrontendInitiated};
        const auto result=system->Load(*window,path,params);
        if(result!=Core::SystemResultStatus::Success)throw std::runtime_error("Switch game could not load ("+std::to_string(static_cast<unsigned>(result))+"). Check game compatibility and your own required system files.");
        booted=true;system->GPU().Start();system->GetCpuManager().OnGpuReady();
        system->RegisterExitCallback([this]{stopped=true;});
        system->RegisterExecuteProgramCallback([this](std::size_t){stopped=true;});
    }
    void run(bool value) {
        if(value){boot();system->Run();}else if(booted)system->Pause();
        running=value;
        if(!value)input.GetVirtualGamepad()->ResetControllers();
    }
    ~Session() {
        __android_log_print(ANDROID_LOG_INFO,"RetrOS Switch","Closing session");
        if(system){if(booted){system->Pause();system->HIDCore().UnloadInputDevices();system->ShutdownMainProcess();}
            __android_log_print(ANDROID_LOG_INFO,"RetrOS Switch","Guest shutdown complete");system.reset();}
        __android_log_print(ANDROID_LOG_INFO,"RetrOS Switch","System released");
        input.Shutdown();
        __android_log_print(ANDROID_LOG_INFO,"RetrOS Switch","Input released");
        window.reset();if(surface)ANativeWindow_release(surface);
        for(auto* previous:retired)ANativeWindow_release(previous);
        __android_log_print(ANDROID_LOG_INFO,"RetrOS Switch","Session closed");
    }
};
std::unique_ptr<Session> active;
Session& get(jlong id){if(id!=1 || !active)throw std::runtime_error("Switch session is unavailable.");return *active;}
void error(JNIEnv* env,const char* message){env->ThrowNew(env->FindClass("java/lang/IllegalStateException"),message);}
std::string text(JNIEnv* env,jstring value){return Common::Android::GetJString(env,value);}
std::string quote(const std::string& value){std::ostringstream out;out<<'"';for(unsigned char ch:value){if(ch=='"' || ch=='\\')out<<'\\'<<ch;else if(ch<32)out<<' ';else out<<ch;}out<<'"';return out.str();}
}
#define JNI(name) Java_org_retros_console_emulation_runtime_NativeSwitch_##name
extern "C" JNIEXPORT jint JNICALL JNI_OnLoad(JavaVM* vm,void*){Common::Android::InitializeEmbedded(vm);av_jni_set_java_vm(vm,nullptr);return JNI_VERSION_1_6;}
extern "C" JNIEXPORT jlong JNICALL JNI(create)(JNIEnv* env,jobject,jstring root,jstring saves){try{if(active)throw std::runtime_error("A Switch session is already open.");active=std::make_unique<Session>(text(env,root),text(env,saves));return 1;}catch(const std::exception& e){error(env,e.what());return 0;}}
extern "C" JNIEXPORT void JNICALL JNI(load)(JNIEnv* env,jobject,jlong id,jstring path){try{auto& s=get(id);if(!s.path.empty())throw std::runtime_error("Switch content is already loaded.");s.path=text(env,path);}catch(const std::exception& e){error(env,e.what());}}
extern "C" JNIEXPORT void JNICALL JNI(option)(JNIEnv* env,jobject,jlong id,jstring key,jstring value){try{auto& s=get(id);const auto found=Settings::values.linkage.by_key.find(text(env,key));if(found==Settings::values.linkage.by_key.end())throw std::runtime_error("Unknown Switch setting.");if(s.booted && !found->second->RuntimeModifiable())throw std::runtime_error("Restart the game to apply this setting.");found->second->LoadString(text(env,value));if(s.booted)s.system->ApplySettings();}catch(const std::exception& e){error(env,e.what());}}
extern "C" JNIEXPORT void JNICALL JNI(surface)(JNIEnv* env,jobject,jlong id,jobject surface){try{auto& s=get(id);auto* next=surface?ANativeWindow_fromSurface(env,surface):nullptr;if(next==s.surface){if(next)ANativeWindow_release(next);if(s.window)s.window->set(s.surface);return;}const bool wasRunning=s.running;if(wasRunning)s.run(false);if(s.surface)s.retired.push_back(s.surface);s.surface=next;if(s.window)s.window->set(next);if(next && wasRunning)s.run(true);}catch(const std::exception& e){error(env,e.what());}}
extern "C" JNIEXPORT void JNICALL JNI(running)(JNIEnv* env,jobject,jlong id,jboolean running){try{get(id).run(running);}catch(const std::exception& e){error(env,e.what());}}
extern "C" JNIEXPORT jint JNICALL JNI(poll)(JNIEnv* env,jobject,jlong id){try{return get(id).stopped?-1:0;}catch(const std::exception& e){error(env,e.what());return -1;}}
extern "C" JNIEXPORT jdoubleArray JNICALL JNI(info)(JNIEnv* env,jobject,jlong id){try{auto& s=get(id);double data[]={1280,720,16.0/9.0,60,48000,s.window?double(s.window->frames.load()):0.0};auto result=env->NewDoubleArray(6);env->SetDoubleArrayRegion(result,0,6,data);return result;}catch(const std::exception& e){error(env,e.what());return nullptr;}}
extern "C" JNIEXPORT void JNICALL JNI(input)(JNIEnv* env,jobject,jlong id,jint mask,jint lx,jint ly,jint rx,jint ry,jfloat lt,jfloat rt){try{auto& s=get(id);auto* gamepad=s.input.GetVirtualGamepad();constexpr int bits[]={8,0,9,1,14,15,10,11,12,13,3,2,6,4,7,5};for(unsigned i=0;i<16;i++)gamepad->SetButtonState(0,i,((mask>>bits[i])&1) || (i==8 && lt>.5f) || (i==9 && rt>.5f));gamepad->SetStickPosition(0,0,std::clamp(lx/32767.f,-1.f,1.f),std::clamp(-ly/32767.f,-1.f,1.f));gamepad->SetStickPosition(0,1,std::clamp(rx/32767.f,-1.f,1.f),std::clamp(-ry/32767.f,-1.f,1.f));}catch(const std::exception& e){error(env,e.what());}}
extern "C" JNIEXPORT void JNICALL JNI(volume)(JNIEnv* env,jobject,jlong id,jfloat volume){try{get(id);Settings::values.volume=static_cast<u8>(std::clamp(volume,0.f,1.f)*100);}catch(const std::exception& e){error(env,e.what());}}
extern "C" JNIEXPORT void JNICALL JNI(close)(JNIEnv* env,jobject,jlong id){try{get(id);active.reset();}catch(const std::exception& e){error(env,e.what());}}
extern "C" __attribute__((visibility("default"))) const char* retros_switch_settings(){
    std::ostringstream out;out<<"[";bool first=true;
    for(auto& [key,setting]:Settings::values.linkage.by_key){if(!first)out<<",";first=false;
        out<<"{\"key\":"<<quote(key)<<",\"default\":"<<quote(setting->DefaultToString())<<",\"group\":"<<quote(Settings::TranslateCategory(setting->GetCategory()))<<",\"type\":"<<quote(std::string(setting->TypeId()))<<",\"runtime\":"<<(setting->RuntimeModifiable()?"true":"false")<<",\"save\":"<<(setting->Save()?"true":"false")<<",\"enum\":"<<(setting->IsEnum()?"true":"false")<<",\"integer\":"<<(setting->IsIntegral()?"true":"false")<<",\"float\":"<<(setting->IsFloatingPoint()?"true":"false")<<",\"minimum\":"<<quote(setting->MinVal())<<",\"maximum\":"<<quote(setting->MaxVal());
        if(setting->IsEnum()) {out<<",\"choices\":[";const auto old=setting->ToString();bool firstChoice=true;for(long value=0;value<128;value++){const auto encoded=std::to_string(value);setting->LoadString(encoded);if(setting->ToString()!=encoded)continue;if(!firstChoice)out<<",";firstChoice=false;out<<"{\"value\":"<<quote(encoded)<<",\"label\":"<<quote(setting->Canonicalize())<<"}";}setting->LoadString(old);out<<"]";}
        out<<"}";
    }out<<"]";static std::string result;result=out.str();return result.c_str();
}
extern "C" JNIEXPORT jstring JNICALL JNI(settings)(JNIEnv* env,jobject){try{return Common::Android::ToJString(env,retros_switch_settings());}catch(const std::exception& e){error(env,e.what());return nullptr;}}
