#pragma once
#include <atomic>
#include <array>
#include <cstdint>
#include <functional>
#include <map>
#include <string>
#include <thread>
#include <vector>
#include "libretro.h"
#include "achievements.hpp"
#include "hardware_renderer.hpp"

namespace retros {
// One host per isolated session process. All core calls use its owner thread;
// only input() is deliberately callable from the Android UI thread.
class Host final {
public:
    using Video = std::function<void(const uint32_t*, unsigned, unsigned)>;
    using EnvironmentExtension = bool(*)(unsigned,void*);
    Host(std::string library, std::string system, std::string saves, Video video, HardwareRenderer* hardware=nullptr, EnvironmentExtension extension=nullptr);
    ~Host();
    Host(const Host&) = delete;
    Host& operator=(const Host&) = delete;
    void option(std::string key, std::string value);
    void load(std::string path, std::vector<uint8_t> content);
    void run();
    Achievements achievements;
    bool achievementMemory(unsigned console);
    std::vector<retro_memory_descriptor> memoryDescriptors_;
    void running(bool value);
    void reset();
    void input(uint16_t buttons) { buttons_.store(buttons, std::memory_order_relaxed); }
    void analog(const std::array<int16_t,4>& values) {for(unsigned i=0;i<4;++i)analog_[i].store(values[i],std::memory_order_relaxed);}
    void triggers(int16_t left,int16_t right) {triggers_[0]=left;triggers_[1]=right;}
    void pointer(int16_t x,int16_t y,bool pressed) {pointerX_=x;pointerY_=y;pointerPressed_=pressed;}
    void mouse(bool pressed) {mousePressed_=pressed;}
    bool hardwareRendering() const {return hardwareReady_;}
    uint64_t titleId(const std::string& path) const;
    std::vector<uint8_t> serialize();
    void unserialize(const std::vector<uint8_t>& data);
    std::vector<uint8_t> memory(unsigned id);
    void memory(unsigned id, const std::vector<uint8_t>& data);
    const std::vector<int16_t>& audio() const { return audio_; }
    const retro_system_av_info& av() const { return av_; }
    const std::string& name() const { return name_; }
    const std::string& version() const { return version_; }
    bool shutdown() const { return shutdown_; }
    uint64_t frames() const { return frames_; }
    // Captured on the core owner thread, so previews describe the serialized frame.
    std::vector<int32_t> preview() const;
private:
    static Host* active_;
    void* library_ = nullptr;
    std::thread::id owner_;
    std::string system_, saves_, path_, name_, version_;
    std::vector<uint8_t> content_;
    void* mappedContent_=nullptr;
    size_t mappedContentSize_=0;
    bool expandedState_=false;
    bool variableState_=false;
    std::string loadMessage_;
    std::map<std::string, std::string> options_;
    std::vector<uint32_t> pixels_;
    std::vector<int16_t> audio_;
    std::atomic<uint16_t> buttons_{0};
    std::array<std::atomic<int16_t>,4> analog_{};
    std::array<std::atomic<int16_t>,2> triggers_{};
    std::atomic<int16_t> pointerX_{0},pointerY_{0};
    std::atomic<bool> pointerPressed_{false};
    std::atomic<bool> mousePressed_{false};
    Video video_;
    HardwareRenderer* hardware_=nullptr;
    EnvironmentExtension extension_=nullptr;
    retro_hw_render_callback hardwareCallback_{};
    bool hardwareReady_=false;
    unsigned controllerDevice_=RETRO_DEVICE_JOYPAD;
    retro_system_av_info av_{};
    retro_pixel_format format_ = RETRO_PIXEL_FORMAT_0RGB1555;
    bool initialized_ = false, loaded_ = false, optionsChanged_ = false, shutdown_ = false;
    bool callbackFailed_ = false, hardwareRequested_ = false;
    uint64_t frames_ = 0;
    unsigned frameWidth_ = 0, frameHeight_ = 0;
    void checkOwner() const;
    void close() noexcept;
    void validateAv() const;
    void hardwareGeometry();
    static uintptr_t framebuffer() noexcept;
    static retro_proc_address_t procedure(const char* name) noexcept;
    void defaults(const retro_core_option_definition* defs);
    void defaults(const retro_core_option_v2_definition* defs);
    static bool environment(unsigned cmd, void* data) noexcept;
    static void video(const void* data, unsigned width, unsigned height, size_t pitch) noexcept;
    static size_t audioBatch(const int16_t* data, size_t frames) noexcept;
    static void audioSample(int16_t left, int16_t right) noexcept;
    static void poll() noexcept {}
    static int16_t state(unsigned port, unsigned device, unsigned index, unsigned id) noexcept;
    static void log(retro_log_level, const char*, ...) noexcept;
    void (*setEnvironment_)(retro_environment_t) = nullptr;
    void (*setVideo_)(retro_video_refresh_t) = nullptr;
    void (*setAudio_)(retro_audio_sample_t) = nullptr;
    void (*setAudioBatch_)(retro_audio_sample_batch_t) = nullptr;
    void (*setInputPoll_)(retro_input_poll_t) = nullptr;
    void (*setInputState_)(retro_input_state_t) = nullptr;
    unsigned (*apiVersion_)() = nullptr;
    void (*init_)() = nullptr;
    void (*deinit_)() = nullptr;
    void (*systemInfo_)(retro_system_info*) = nullptr;
    void (*avInfo_)(retro_system_av_info*) = nullptr;
    void (*controller_)(unsigned, unsigned) = nullptr;
    bool (*load_)(const retro_game_info*) = nullptr;
    void (*unload_)() = nullptr;
    void (*run_)() = nullptr;
    void (*running_)(bool) = nullptr;
    void (*reset_)() = nullptr;
    size_t (*serializeSize_)() = nullptr;
    bool (*serialize_)(void*, size_t) = nullptr;
    bool (*unserialize_)(const void*, size_t) = nullptr;
    void* (*memoryData_)(unsigned) = nullptr;
    size_t (*memorySize_)(unsigned) = nullptr;
};
}
