// SPDX-License-Identifier: Apache-2.0
#include "libretro_host.hpp"
#include "contracts_fixture.h"
#include "../cores/dolphin/adapter/wii_input.hpp"
#include <dlfcn.h>
#include <iostream>
#include <stdexcept>
#include <string>

namespace {
void require(bool condition, const char* message) {
    if (!condition) throw std::runtime_error(message);
}

template <typename Action> void rejects(Action action, const char* message) {
    try { action(); } catch (const std::runtime_error&) { return; }
    throw std::runtime_error(message);
}

void exports(const char* library) {
    void* handle = dlopen(library, RTLD_NOW | RTLD_LOCAL);
    require(handle != nullptr, "Fixture library did not load");
    // The current host resolves 21 functions; expose/check all 25 standard ABI functions.
    const char* names[] = {
        "retro_set_environment", "retro_set_video_refresh", "retro_set_audio_sample", "retro_set_audio_sample_batch",
        "retro_set_input_poll", "retro_set_input_state", "retro_init", "retro_deinit", "retro_api_version",
        "retro_get_system_info", "retro_get_system_av_info", "retro_set_controller_port_device", "retro_reset", "retro_run",
        "retro_serialize_size", "retro_serialize", "retro_unserialize", "retro_cheat_reset", "retro_cheat_set",
        "retro_load_game", "retro_load_game_special", "retro_unload_game", "retro_get_region", "retro_get_memory_data", "retro_get_memory_size"
    };
    for (const char* name : names) {
        if (!dlsym(handle, name)) { dlclose(handle); throw std::runtime_error(std::string("Fixture export missing: ") + name); }
    }
    dlclose(handle);
}

void ram_roundtrip(retros::Host& host) {
    const auto original = host.memory(RETRO_MEMORY_SAVE_RAM);
    require(original.size() == RETROS_CONTRACT_RAM_BYTES, "Fixture SRAM size differs");
    auto changed = original;
    for (auto& byte : changed) byte ^= 0x69;
    host.memory(RETRO_MEMORY_SAVE_RAM, changed);
    require(host.memory(RETRO_MEMORY_SAVE_RAM) == changed, "SRAM round trip failed");
    rejects([&] { host.memory(RETRO_MEMORY_SAVE_RAM, std::vector<uint8_t>(original.size() - 1)); }, "Short SRAM write was accepted");
    rejects([&] { host.memory(RETRO_MEMORY_SAVE_RAM, std::vector<uint8_t>(original.size() + 1)); }, "Long SRAM write was accepted");
    require(host.memory(RETRO_MEMORY_SAVE_RAM) == changed, "Rejected SRAM write changed memory");
    host.memory(RETRO_MEMORY_SAVE_RAM, original);
    require(host.memory(RETRO_MEMORY_SAVE_RAM) == original, "SRAM restore failed");
    (void)host.serialize(); // Fixture serializer also checks guards around both exposed regions.
}

void denied_memory(retros::Host& host, unsigned id) {
    const auto before = host.serialize();
    rejects([&] { (void)host.memory(id); }, "Invalid memory read was accepted");
    rejects([&] { host.memory(id, {}); }, "Invalid empty memory write was accepted");
    rejects([&] { host.memory(id, std::vector<uint8_t>(8, 0x7b)); }, "Invalid memory write was accepted");
    require(host.serialize() == before, "Rejected memory operation changed backing storage");
}

class FixtureRenderer final : public retros::HardwareRenderer {
public:
    bool configure(const retro_hw_render_callback&) override {return true;}
    void geometry(unsigned,unsigned) override {}
    uintptr_t framebuffer() const override {return 1;}
    retro_proc_address_t procedure(const char*) const override {return nullptr;}
    void present(unsigned,unsigned) override {}
    std::vector<int32_t> preview() override {return {};}
    void invalidatePreview() override {}
};

void gpu_lifetime(const char* library) {
    void* module=dlopen(library,RTLD_NOW|RTLD_LOCAL);
    require(module!=nullptr,"GPU fixture could not load");
    const auto lifecycle=reinterpret_cast<unsigned(*)()>(dlsym(module,"retros_fixture_lifecycle"));
    require(lifecycle!=nullptr,"GPU fixture status unavailable");
    FixtureRenderer renderer;
    {
        retros::Host host(library,".",".",[](const uint32_t*,unsigned,unsigned){},&renderer);
        host.load("gpu.fixture",{RETROS_CONTRACT_GPU_LIFETIME});
        require(lifecycle()==1,"GPU context did not initialize after content");
    }
    require(lifecycle()==4,"GPU teardown must precede game unload and core deinit");
    dlclose(module);
}

void expanded_contracts(const char* library) {
    void* module=dlopen(library,RTLD_NOW|RTLD_LOCAL);
    require(module!=nullptr,"Expanded fixture could not load");
    const auto expanded=reinterpret_cast<void(*)(unsigned)>(dlsym(module,"retros_fixture_expanded"));
    const auto input=reinterpret_cast<int16_t(*)(unsigned)>(dlsym(module,"retros_fixture_input"));
    require(expanded && input,"Expanded fixture controls unavailable");
    expanded(1);
    {
        retros::Host host(library,".",".",[](const uint32_t*,unsigned,unsigned){});
        host.load("expanded.fixture",{RETROS_CONTRACT_ABSENT_RTC});
        const auto original=host.memory(RETRO_MEMORY_SAVE_RAM);
        const auto saved=host.serialize();
        require(saved.size()<1024*1024,"Large compressible state was not compressed");
        host.memory(RETRO_MEMORY_SAVE_RAM,std::vector<uint8_t>(original.size(),0x33));
        host.unserialize(saved);
        require(host.memory(RETRO_MEMORY_SAVE_RAM)==original,"Expanded state roundtrip failed");
        auto broken=saved;broken[8]=0xff;broken[9]=0xff;broken[10]=0xff;broken[11]=0xff;
        rejects([&]{host.unserialize(broken);},"Oversized expanded state was accepted");
        broken=saved;broken.push_back(0);
        rejects([&]{host.unserialize(broken);},"Trailing compressed bytes were accepted");
        broken=saved;broken.resize(broken.size()-1);
        rejects([&]{host.unserialize(broken);},"Truncated compressed state was accepted");
        require(host.memory(RETRO_MEMORY_SAVE_RAM)==original,"Invalid state changed SRAM");
        host.pointer(-1234,2345,true);host.triggers(12345,23456);host.run();
        require(input(0)==-1234 && input(1)==2345 && input(2)==1 && input(3)==12345 && input(4)==23456,"Pointer/analogue trigger routing failed");
        host.reset();host.run();
        require(input(2)==0 && input(3)==0 && input(4)==0,"Reset retained pressed pointer or triggers");
        host.pointer(1,2,true);host.triggers(123,456);host.unserialize(saved);host.run();
        require(input(2)==0 && input(3)==0 && input(4)==0,"Restore retained pressed pointer or triggers");
    }
    expanded(0);dlclose(module);
}

void wii_motion_contract() {
    retros::WiiInput input{1u<<8,{32767,0,0,0},{.5f,0},true,false,0,0};
    require(input("Buttons","2",0)==1.0,"Sideways primary button was not routed");
    require(input("Buttons","1",0)==0.0,"Released button must explicitly clear its input");
    require(input("Buttons","Z",1)==.5,"Nunchuk trigger lost analogue pressure");
    require(input("Stick","X",1)==1.0,"Nunchuk stick was not routed");
    for(unsigned extension : {0u,1u}) {
        for(const char* group : {"IMUAccelerometer","IMUGyroscope","Shake","Tilt"}) {
            require(input(group,"X",extension).value_or(9.81)==9.81,"Dolphin's computed motion was overwritten");
        }
    }
    require(!input("Future control group","X",0),"Unknown Dolphin control must retain its default");
}

void check(const char* library, unsigned scenario) {
    unsigned rendered = 0;
    retros::Host host(library, ".", ".", [&](const uint32_t*, unsigned width, unsigned height) {
        require(width == 1 && height == 1, "Unexpected fixture frame"); ++rendered;
    });
    host.load("retros-authored-memory.fixture", {static_cast<uint8_t>(scenario)});
    host.run();
    require(rendered == 1 && host.audio().size() == 2, "Fixture callback ABI was not exercised");
    switch (scenario) {
        case RETROS_CONTRACT_ABSENT_RTC: {
            const auto original = host.serialize();
            require(host.memory(RETRO_MEMORY_RTC).empty(), "Optional absent RTC was not empty");
            host.memory(RETRO_MEMORY_RTC, {});
            rejects([&] { host.memory(RETRO_MEMORY_RTC, {1}); }, "Data was accepted for absent RTC");
            ram_roundtrip(host);
            require(host.serialize() == original, "Absent RTC path changed unrelated storage");
            break;
        }
        case RETROS_CONTRACT_OVERSIZED_ABSENT_RTC:
            denied_memory(host, RETRO_MEMORY_RTC);
            ram_roundtrip(host);
            break;
        case RETROS_CONTRACT_NULL_SAVE_RAM:
            denied_memory(host, RETRO_MEMORY_SAVE_RAM);
            break;
        case RETROS_CONTRACT_PRESENT_RTC: {
            const auto ram = host.memory(RETRO_MEMORY_SAVE_RAM);
            const auto original = host.memory(RETRO_MEMORY_RTC);
            require(original.size() == RETROS_CONTRACT_RTC_BYTES, "Present RTC size differs");
            auto changed = original;
            for (auto& byte : changed) byte ^= 0x3c;
            host.memory(RETRO_MEMORY_RTC, changed);
            require(host.memory(RETRO_MEMORY_RTC) == changed, "RTC round trip failed");
            rejects([&] { host.memory(RETRO_MEMORY_RTC, std::vector<uint8_t>(original.size() - 1)); }, "Short RTC write was accepted");
            rejects([&] { host.memory(RETRO_MEMORY_RTC, std::vector<uint8_t>(original.size() + 1)); }, "Long RTC write was accepted");
            require(host.memory(RETRO_MEMORY_RTC) == changed, "Rejected RTC write changed memory");
            require(host.memory(RETRO_MEMORY_SAVE_RAM) == ram, "RTC write changed SRAM");
            host.memory(RETRO_MEMORY_RTC, original);
            ram_roundtrip(host);
            require(host.memory(RETRO_MEMORY_RTC) == original, "SRAM write changed RTC");
            break;
        }
        case RETROS_CONTRACT_OVERSIZED_SAVE_RAM:
            denied_memory(host, RETRO_MEMORY_SAVE_RAM);
            break;
        default: throw std::runtime_error("Unknown contract scenario");
    }
}
}

int main(int argc, char** argv) {
    if (argc != 2) { std::cerr << "Usage: retros_native_contracts FIXTURE_LIBRARY\n"; return 2; }
    const char* names[] = {"absent_optional_rtc_with_sram", "oversized_null_rtc", "null_save_ram", "present_rtc_roundtrip", "oversized_save_ram"};
    try {
        exports(argv[1]);
        for (unsigned scenario = 0; scenario <= RETROS_CONTRACT_OVERSIZED_SAVE_RAM; ++scenario) {
            std::cerr << "Checking " << names[scenario] << std::endl;
            check(argv[1], scenario);
            std::cout << "{\"case\":\"" << names[scenario] << "\",\"passed\":true}" << std::endl;
        }
        gpu_lifetime(argv[1]);
        std::cout << "{\"case\":\"gpu_lifetime\",\"passed\":true}\n";
        expanded_contracts(argv[1]);
        std::cout << "{\"case\":\"expanded_states_pointer_and_triggers\",\"passed\":true}\n";
        wii_motion_contract();
        std::cout << "{\"case\":\"wii_motion_fallback_and_bindings\",\"passed\":true}\n";
        std::cout << "{\"passed\":true,\"cases\":8,\"abiExports\":25}\n";
    } catch (const std::exception& failure) {
        std::cerr << "Contract failure: " << failure.what() << '\n'; return 1;
    }
}
