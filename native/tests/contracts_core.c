// SPDX-License-Identifier: Apache-2.0
// Original test fixture, not an emulator. Deliberately inconsistent memory reports
// exercise the production Host boundary using all standard Libretro entry points.
#include "libretro.h"
#include "contracts_fixture.h"
#include <stdint.h>
#include <string.h>

struct fixture_memory {
    uint8_t before[4];
    uint8_t ram[RETROS_CONTRACT_RAM_BYTES];
    uint8_t between[4];
    uint8_t rtc[RETROS_CONTRACT_RTC_BYTES];
    uint8_t after[4];
};

static struct fixture_memory memory;
static unsigned scenario;
static bool loaded;
static unsigned lifecycle;
static unsigned expanded;
static int16_t inputs[5];
RETRO_API void retros_fixture_expanded(unsigned mode) { expanded = mode; }
RETRO_API int16_t retros_fixture_input(unsigned index) { return index < 5 ? inputs[index] : -1; }
RETRO_API unsigned retros_fixture_lifecycle(void) { return lifecycle; }
static void context_reset(void) { lifecycle = loaded ? 1 : 99; }
static void context_destroy(void) { lifecycle = loaded && lifecycle == 1 ? 2 : 99; }
static retro_environment_t environment;
static retro_video_refresh_t video;
static retro_audio_sample_t audio;
static retro_audio_sample_batch_t audio_batch;
static retro_input_poll_t poll_input;
static retro_input_state_t input_state;

static bool guards_intact(void) {
    for (size_t index = 0; index < 4; ++index) {
        if (memory.before[index] != 0xa5 || memory.between[index] != 0x5a || memory.after[index] != 0xc3) return false;
    }
    return true;
}

RETRO_API void retro_set_environment(retro_environment_t callback) { environment = callback; }
RETRO_API void retro_set_video_refresh(retro_video_refresh_t callback) { video = callback; }
RETRO_API void retro_set_audio_sample(retro_audio_sample_t callback) { audio = callback; }
RETRO_API void retro_set_audio_sample_batch(retro_audio_sample_batch_t callback) { audio_batch = callback; }
RETRO_API void retro_set_input_poll(retro_input_poll_t callback) { poll_input = callback; }
RETRO_API void retro_set_input_state(retro_input_state_t callback) { input_state = callback; }
RETRO_API unsigned retro_api_version(void) { return RETRO_API_VERSION; }

RETRO_API void retro_init(void) {
    memset(&memory, 0, sizeof(memory));
    memset(memory.before, 0xa5, sizeof(memory.before));
    memset(memory.between, 0x5a, sizeof(memory.between));
    memset(memory.after, 0xc3, sizeof(memory.after));
    for (size_t index = 0; index < sizeof(memory.ram); ++index) memory.ram[index] = (uint8_t)(0x10 + index);
    for (size_t index = 0; index < sizeof(memory.rtc); ++index) memory.rtc[index] = (uint8_t)(0x80 + index);
    scenario = RETROS_CONTRACT_ABSENT_RTC;
    loaded = false;
    lifecycle = 0;
    if (environment) {
        enum retro_pixel_format format = RETRO_PIXEL_FORMAT_XRGB8888;
        environment(RETRO_ENVIRONMENT_SET_PIXEL_FORMAT, &format);
    }
}
RETRO_API void retro_deinit(void) { if (scenario == RETROS_CONTRACT_GPU_LIFETIME) lifecycle = lifecycle == 3 ? 4 : 99; loaded = false; }
RETRO_API void retro_get_system_info(struct retro_system_info* info) {
    memset(info, 0, sizeof(*info));
    info->library_name = expanded == 2 ? "melonDS DS" : expanded ? "PPSSPP" : "RetrOS authored memory-contract fixture";
    info->library_version = "1";
    info->valid_extensions = "fixture";
    info->need_fullpath = false;
    info->block_extract = true;
}
RETRO_API void retro_get_system_av_info(struct retro_system_av_info* info) {
    memset(info, 0, sizeof(*info));
    info->geometry.base_width = 1;
    info->geometry.base_height = 1;
    info->geometry.max_width = 1;
    info->geometry.max_height = 1;
    info->geometry.aspect_ratio = 1.f;
    info->timing.fps = 60.0;
    info->timing.sample_rate = 48000.0;
}
RETRO_API void retro_set_controller_port_device(unsigned port, unsigned device) { (void)port; (void)device; }
RETRO_API bool retro_load_game(const struct retro_game_info* game) {
    if (!game || !game->data || game->size != 1) return false;
    scenario = *(const uint8_t*)game->data;
    loaded = scenario <= RETROS_CONTRACT_GPU_LIFETIME;
    if (scenario == RETROS_CONTRACT_GPU_LIFETIME) {
        struct retro_hw_render_callback callback = {0};
        callback.context_type = RETRO_HW_CONTEXT_OPENGLES3;
        callback.context_reset = context_reset;
        callback.context_destroy = context_destroy;
        if (!environment(RETRO_ENVIRONMENT_SET_HW_RENDER, &callback)) return false;
    }
    return loaded;
}
RETRO_API bool retro_load_game_special(unsigned type, const struct retro_game_info* games, size_t count) {
    (void)type; (void)games; (void)count; return false;
}
RETRO_API void retro_unload_game(void) { if (scenario == RETROS_CONTRACT_GPU_LIFETIME) lifecycle = lifecycle == 2 ? 3 : 99; loaded = false; }
RETRO_API void retro_reset(void) { }
RETRO_API void retro_run(void) {
    static const uint32_t pixel = 0x00123456;
    static const int16_t samples[2] = { 17, -17 };
    if (poll_input) poll_input();
    if (input_state) (void)input_state(0, RETRO_DEVICE_JOYPAD, 0, RETRO_DEVICE_ID_JOYPAD_A);
    if (input_state) {
        inputs[0] = input_state(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_X);
        inputs[1] = input_state(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_Y);
        inputs[2] = input_state(0, RETRO_DEVICE_POINTER, 0, RETRO_DEVICE_ID_POINTER_PRESSED);
        inputs[3] = input_state(0, RETRO_DEVICE_ANALOG, RETRO_DEVICE_INDEX_ANALOG_BUTTON, RETRO_DEVICE_ID_JOYPAD_L2);
        inputs[4] = input_state(0, RETRO_DEVICE_ANALOG, RETRO_DEVICE_INDEX_ANALOG_BUTTON, RETRO_DEVICE_ID_JOYPAD_R2);
    }
    if (video) video(&pixel, 1, 1, sizeof(pixel));
    if (audio_batch) audio_batch(samples, 1);
    else if (audio) audio(samples[0], samples[1]);
}
RETRO_API size_t retro_serialize_size(void) { return expanded ? 40u * 1024u * 1024u : sizeof(memory); }
RETRO_API bool retro_serialize(void* data, size_t length) {
    if (!loaded || !data || length != retro_serialize_size() || !guards_intact()) return false;
    memset(data, 0, length);
    memcpy(data, &memory, sizeof(memory));
    return true;
}
RETRO_API bool retro_unserialize(const void* data, size_t length) {
    if (!loaded || !data || length != retro_serialize_size()) return false;
    memcpy(&memory, data, sizeof(memory));
    return guards_intact();
}
RETRO_API void retro_cheat_reset(void) { }
RETRO_API void retro_cheat_set(unsigned index, bool enabled, const char* code) { (void)index; (void)enabled; (void)code; }
RETRO_API unsigned retro_get_region(void) { return RETRO_REGION_NTSC; }
RETRO_API void* retro_get_memory_data(unsigned id) {
    if (!loaded) return NULL;
    if (id == RETRO_MEMORY_SAVE_RAM) return scenario == RETROS_CONTRACT_NULL_SAVE_RAM ? NULL : memory.ram;
    if (id == RETRO_MEMORY_RTC && scenario == RETROS_CONTRACT_PRESENT_RTC) return memory.rtc;
    return NULL;
}
RETRO_API size_t retro_get_memory_size(unsigned id) {
    // The host contract caps any save memory at 32 MiB, even an optional null RTC.
    const size_t oversize = (size_t)32 * 1024 * 1024 + 1;
    if (!loaded) return 0;
    if (id == RETRO_MEMORY_SAVE_RAM) return scenario == RETROS_CONTRACT_OVERSIZED_SAVE_RAM ? oversize : sizeof(memory.ram);
    if (id == RETRO_MEMORY_RTC) {
        if (scenario == RETROS_CONTRACT_ABSENT_RTC) return RETROS_CONTRACT_ABSENT_RTC_BYTES;
        if (scenario == RETROS_CONTRACT_OVERSIZED_ABSENT_RTC) return oversize;
        if (scenario == RETROS_CONTRACT_PRESENT_RTC) return sizeof(memory.rtc);
    }
    return 0;
}
