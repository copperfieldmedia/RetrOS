#include "libretro_host.hpp"
#include <fstream>
#include <iostream>
#include <stdexcept>
#include <iterator>
#include <cmath>

int main(int argc,char** argv) {
    if(argc!=4 && argc!=5){std::cerr<<"Usage: smoke CORE ROM SAVE_DIRECTORY [BUTTON_ID]\n";return 2;}
    try {
        std::ifstream input(argv[2],std::ios::binary);
        std::vector<uint8_t> rom((std::istreambuf_iterator<char>(input)),{});
        if(rom.empty())throw std::runtime_error("Test ROM missing");
        const unsigned button=argc==5?std::stoul(argv[4]):RETRO_DEVICE_ID_JOYPAD_A;
        if(button>15)throw std::runtime_error("Invalid button ID");
        uint64_t rendered=0, samples=0, nonzero=0, checksum=0;
        for(unsigned launch=0;launch<3;launch++) {
            retros::Host host(argv[1],argv[3],argv[3],[&](const uint32_t* p,unsigned w,unsigned h){
                rendered++;for(size_t i=0;i<size_t(w)*h;i+=101)checksum=checksum*33+p[i];
            });
            host.option("sameboy_model","Game Boy");
            host.option("mame_rotation_mode","internal");
            host.option("geolith_system_type","mvs");
            host.load(argv[2],rom);
            auto frame=[&] {host.run();samples+=host.audio().size();for(auto sample:host.audio())if(sample)nonzero++;};
            for(unsigned n=0;n<120;n++)frame();
            host.input(1u<<RETRO_DEVICE_ID_JOYPAD_START);frame();host.input(0);
            for(unsigned n=0;n<119;n++)frame();
            auto saved=host.serialize();auto ram=host.memory(RETRO_MEMORY_SAVE_RAM);
            auto clock=host.memory(RETRO_MEMORY_RTC);
            if (!clock.empty()) {
                host.memory(RETRO_MEMORY_RTC,clock);
                if (host.memory(RETRO_MEMORY_RTC)!=clock) throw std::runtime_error("RTC round trip failed");
            }
            host.input(1u<<button);
            for(unsigned n=0;n<120;n++)frame();
            auto changed=host.memory(RETRO_MEMORY_SAVE_RAM);
            host.input(0);host.unserialize(saved);
            if(host.memory(RETRO_MEMORY_SAVE_RAM)!=ram)throw std::runtime_error("Save state did not restore SRAM");
            host.memory(RETRO_MEMORY_SAVE_RAM,changed);
            if(host.memory(RETRO_MEMORY_SAVE_RAM)!=changed)throw std::runtime_error("SRAM round trip failed");
            // With the authored diagnostic, A changes persistent SRAM.
            if(std::string(argv[2]).find("retros-diagnostic")!=std::string::npos && (ram.empty() || ram==changed))
                throw std::runtime_error("Game input did not change SRAM");
            for(unsigned n=0;n<30;n++)frame();
            host.reset();for(unsigned n=0;n<30;n++)frame();
            std::cout<<"{\"launch\":"<<launch+1<<",\"frames\":"<<host.frames()<<",\"stateBytes\":"<<saved.size()
                     <<",\"sramBytes\":"<<ram.size()<<",\"rtcBytes\":"<<clock.size()<<",\"fps\":"<<host.av().timing.fps<<",\"sampleRate\":"<<host.av().timing.sample_rate<<"}\n";
        }
        if(!rendered || !samples || !checksum)throw std::runtime_error("Video/audio callbacks missing");
        if(std::string(argv[2]).find("retros-diagnostic")!=std::string::npos && !nonzero)throw std::runtime_error("No audible samples generated");
        std::cout<<"{\"passed\":true,\"rendered\":"<<rendered<<",\"audioSamples\":"<<samples<<",\"nonzeroSamples\":"<<nonzero<<",\"videoChecksum\":"<<checksum<<"}\n";
    }catch(const std::exception& e){std::cerr<<e.what()<<"\n";return 1;}
}
