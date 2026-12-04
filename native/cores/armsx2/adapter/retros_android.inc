// SPDX-License-Identifier: GPL-3.0-or-later
// Included by the pinned ARMSX2 libretro frontend. All JNI calls come from the RetrOS session owner.
#include <android/native_window_jni.h>
#include "pcsx2/GS/GS.h"
#include "pcsx2/Patch.h"
#include "pcsx2/SIO/Memcard/MemoryCardFile.h"

namespace RetrosAndroid
{
    static std::atomic_bool booted{false};
    static std::mutex window_mutex;
    static ANativeWindow* pending_window = nullptr;
    static ANativeWindow* acquired_window = nullptr;
    static std::atomic<int> frame_width{0}, frame_height{0};
    static std::atomic<float> speed{0}, internal_fps{0}, auto_aspect{4.0f / 3.0f};

    // The GS can outlive a Surface callback during HDMI handoff. Each side owns its own reference.
    static WindowInfo acquireWindow()
    {
        std::lock_guard lock(window_mutex);
        if (acquired_window) ANativeWindow_release(acquired_window);
        acquired_window = pending_window;
        WindowInfo info{};
        info.pending_type = WindowInfo::Type::Android;
        info.surface_scale = 1.0f;
        if (!acquired_window) {
            info.type = WindowInfo::Type::Surfaceless;
            return info;
        }
        ANativeWindow_acquire(acquired_window);
        info.type = WindowInfo::Type::Android;
        info.window_handle = acquired_window;
        info.surface_width = std::max(1, ANativeWindow_getWidth(acquired_window));
        info.surface_height = std::max(1, ANativeWindow_getHeight(acquired_window));
        info.surface_scale = std::max(1.0f, static_cast<float>(info.surface_width) / 800.0f);
        return info;
    }

    static void releaseWindow()
    {
        std::lock_guard lock(window_mutex);
        if (acquired_window) ANativeWindow_release(acquired_window);
        acquired_window = nullptr;
    }

    static void shutdown()
    {
        booted = false;
        releaseWindow();
        std::lock_guard lock(window_mutex);
        if (pending_window) ANativeWindow_release(pending_window);
        pending_window = nullptr;
        frame_width = 0;
        frame_height = 0;
        speed = 0;
        internal_fps = 0;
        auto_aspect = 4.0f / 3.0f;
    }

    static void presented()
    {
        int width, height;
        GSgetInternalResolution(&width, &height);
        frame_width = width;
        frame_height = height;
        if (width > 0 && height > 0)
            auto_aspect = EmuConfig.CurrentCustomAspectRatio > 0.f ? EmuConfig.CurrentCustomAspectRatio :
                (GSgetDisplayMode() == GSVideoMode::SDTV_480P ? 1.5f : 4.0f / 3.0f);
        speed = PerformanceMetrics::GetSpeed();
        internal_fps = PerformanceMetrics::IsInternalFPSValid() ?
            PerformanceMetrics::GetInternalFPS() : PerformanceMetrics::GetFPS();
    }
}

#define ARMSX_JNI(name) Java_org_retros_console_emulation_runtime_ArmsxNative_##name
extern "C" JNIEXPORT void JNICALL ARMSX_JNI(surface)(JNIEnv* env, jobject, jobject surface)
{
    ANativeWindow* next = surface ? ANativeWindow_fromSurface(env, surface) : nullptr;
    {
        std::lock_guard lock(RetrosAndroid::window_mutex);
        if (RetrosAndroid::pending_window) ANativeWindow_release(RetrosAndroid::pending_window);
        RetrosAndroid::pending_window = next;
    }
    if (RetrosAndroid::booted.load())
        Host::RunOnCPUThread([] {
            if (MTGS::IsOpen()) { MTGS::UpdateDisplayWindow(); MTGS::WaitGS(false); }
        }, true);
}

extern "C" RETRO_API void retro_retros_running(bool running)
{
    if (RetrosAndroid::booted.load())
        Host::RunOnCPUThread([running] {
            const auto state = VMManager::GetState();
            if (state == VMState::Running || state == VMState::Paused)
                VMManager::SetState(running ? VMState::Running : VMState::Paused);
        }, true);
}

extern "C" JNIEXPORT void JNICALL ARMSX_JNI(cardAccess)(JNIEnv* env, jobject, jint operation)
{
    if (!RetrosAndroid::booted.load()) {
        env->ThrowNew(env->FindClass("java/lang/IllegalStateException"), "The PS2 memory cards are unavailable.");
        return;
    }
    Host::RunOnCPUThread([operation] {
        if (operation == 2) FileMcd_EmuOpen();
        else {
            FileMcd_Flush();
            if (operation == 1) FileMcd_EmuClose();
        }
    }, true);
}

extern "C" JNIEXPORT jdoubleArray JNICALL ARMSX_JNI(metrics)(JNIEnv* env, jobject)
{
    const jdouble values[]{static_cast<double>(RetrosAndroid::frame_width.load()),
        static_cast<double>(RetrosAndroid::frame_height.load()), RetrosAndroid::speed.load(),
        RetrosAndroid::internal_fps.load(), RetrosAndroid::auto_aspect.load()};
    auto result = env->NewDoubleArray(5);
    if (result) env->SetDoubleArrayRegion(result, 0, 5, values);
    return result;
}

// Query or change the matched game's PNACH groups on the CPU thread, where patch state is owned.
// The first line is the running serial, CRC and actual active-group counts. Each extra line is one group.
extern "C" JNIEXPORT jbyteArray JNICALL ARMSX_JNI(patches)(JNIEnv* env, jobject, jbyteArray requested,
                                                            jboolean cheat_request, jboolean enable)
{
    std::string change, report;
    if (requested && env->GetArrayLength(requested) <= 1024) {
        change.resize(env->GetArrayLength(requested));
        env->GetByteArrayRegion(requested, 0, change.size(), reinterpret_cast<jbyte*>(change.data()));
    }
    if (RetrosAndroid::booted.load()) Host::RunOnCPUThread([&] {
        const std::string serial = VMManager::GetDiscSerial();
        const u32 crc = VMManager::GetCurrentCRC();
        std::string rows;
        for (const bool cheats : {false, true}) {
            const auto info = Patch::GetPatchInfo(serial, crc, cheats, false, nullptr);
            const char* section = cheats ? Patch::CHEATS_CONFIG_SECTION : Patch::PATCHES_CONFIG_SECTION;
            for (const auto& group : info) {
                const std::string& name = group.name;
                if (name.empty() || name.size() > 1024 || name.find_first_of("\r\n\t") != std::string::npos) continue;
                const bool automatic = !cheats && Patch::IsGloballyToggleablePatch(group);
                if (!automatic && !change.empty() && change == name && cheats == bool(cheat_request)) {
                    {
                        auto lock = Host::GetSettingsLock();
                        if (enable) s_base_settings->AddToStringList(section, Patch::PATCH_ENABLE_CONFIG_KEY, name.c_str());
                        else s_base_settings->RemoveFromStringList(section, Patch::PATCH_ENABLE_CONFIG_KEY, name.c_str());
                    }
                    Host::CommitBaseSettingChanges();
                    Patch::UpdateActivePatches(true, false, false, true);
                }
                const auto selected = Host::GetStringListSetting(section, Patch::PATCH_ENABLE_CONFIG_KEY);
                const bool on = automatic ? (name == "Widescreen 16:9" ? EmuConfig.EnableWideScreenPatches : EmuConfig.EnableNoInterlacingPatches)
                    : (std::find(selected.begin(), selected.end(), name) != selected.end() && (!cheats || EmuConfig.EnableCheats));
                rows += fmt::format("{}\t{}\t{}\t{}\n", cheats ? 1 : 0, automatic ? 1 : 0, on ? 1 : 0, name);
            }
        }
        report = fmt::format("{}\t{:08X}\t{}\t{}\n", serial, crc, Patch::GetActivePatchesCount(), Patch::GetActiveCheatsCount()) + rows;
    }, true);
    auto data = env->NewByteArray(static_cast<jsize>(report.size()));
    if (data) env->SetByteArrayRegion(data, 0, report.size(), reinterpret_cast<const jbyte*>(report.data()));
    return data;
}

extern "C" JNIEXPORT jintArray JNICALL ARMSX_JNI(preview)(JNIEnv* env, jobject)
{
    std::vector<u32> pixels;
    u32 width = 0, height = 0;
    if (RetrosAndroid::booted.load())
        Host::RunOnCPUThread([&] {
            MTGS::SaveMemorySnapshot(320, 240, true, true, &width, &height, &pixels);
        }, true);
    if (!width || !height || width > 320 || height > 320 || pixels.size() != size_t(width) * height)
        return env->NewIntArray(0);
    std::vector<jint> result{static_cast<jint>(width), static_cast<jint>(height)};
    result.reserve(2 + pixels.size());
    for (const u32 p : pixels)
        result.push_back(static_cast<jint>(0xff000000u | ((p & 255) << 16) | (p & 0xff00) | ((p >> 16) & 255)));
    auto array = env->NewIntArray(static_cast<jsize>(result.size()));
    if (array) env->SetIntArrayRegion(array, 0, static_cast<jsize>(result.size()), result.data());
    return array;
}
