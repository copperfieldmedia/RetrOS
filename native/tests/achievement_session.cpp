#include "libretro.h"
#include "achievements.hpp"
#include <array>
#include <cstdio>
#include <stdexcept>

// Offline contract for the exact runtime embedded in the APK. No network transport.
int main(){
    setvbuf(stdout,nullptr,_IONBF,0);
    std::array<uint8_t,8192> ram{};
    retro_memory_descriptor region{};
    region.start=0xc000;region.len=ram.size();region.ptr=ram.data();
    const retro_memory_map map{&region,1};
    retros::Achievements session;
    if(!session.map(4,&map,[](uint32_t,rc_libretro_core_memory_info_t* o){*o={};}))return 1;
    session.start(std::string(32,'a'),"Fixture","fixture",false);
    bool logged=false,loaded=false,award=false,submitted=false;
    auto pump=[&]{
        for(auto e=session.poll();!e.empty();e=session.poll()){
            if(e[0]=="token"){logged=true;continue;}
            if(e[0]=="status"){puts(e[1].c_str());continue;}
            if(e[0]=="connected"){loaded=(e==std::vector<std::string>{"connected","1","Fixture","0","1"});continue;}
            if(e[0]=="award"){award=(e.size()==7 && e[1]=="1" && e[2]=="Fixture win" && e[3]=="Fixture condition" &&
                e[4]=="00001" && e[5]=="5" && e[6].find("/Badge/00001.png")!=std::string::npos);continue;}
            if(e[0]!="http")continue;
            auto r=e[3].substr(0,e[3].find('&'));std::string json;
            if(r=="r=login2")json=R"({"Success":true,"User":"Fixture","Token":"offline-token","Score":0})";
            else if(r=="r=achievementsets")json=R"({"Success":true,"GameId":1,"ConsoleId":4,"Title":"Fixture","ImageIconUrl":"https://example.invalid/1.png","Sets":[{"AchievementSetId":1,"GameId":1,"Title":"Fixture","Type":"core","ImageIconUrl":"https://example.invalid/1.png","Achievements":[{"ID":1,"Title":"Fixture win","Description":"Fixture condition","Flags":3,"Points":5,"MemAddr":"0xH00c000=1","Author":"Fixture","BadgeName":"00001","Created":1,"Modified":1}],"Leaderboards":[]}]})";
            else if(r=="r=startsession")json=R"({"Success":true,"Unlocks":[],"HardcoreUnlocks":[]})";
            else if(r=="r=awardachievement"){submitted=e[3].find("&h=0")!=std::string::npos;json=R"({"Success":true,"AchievementID":1,"Score":0,"SoftcoreScore":5,"AchievementsRemaining":0})";}
            else if(r=="r=ping")json=R"({"Success":true})";
            else {printf("Unexpected fixture request %s\n",r.c_str());throw std::runtime_error("Unknown fixture request");}
            session.answer(std::stoi(e[1]),200,json.c_str(),json.size());
        }
    };
    pump();session.frame();session.frame();ram[0]=1;session.frame();pump();
    printf("login=%d loaded=%d award=%d softcore_submission=%d\n",logged,loaded,award,submitted);
    return logged && loaded && award && submitted?0:1;
}
