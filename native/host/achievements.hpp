#pragma once
#include "rc_client.h"
#include "rc_libretro.h"
#include <deque>
#include <map>
#include <string>
#include <vector>

namespace retros {
class Achievements {
public:
    unsigned console=0;
    ~Achievements();
    bool map(unsigned system,const retro_memory_map*,rc_libretro_get_core_memory_info_func);
    void start(const std::string& hash,const std::string& user,const std::string& secret,bool token);
    void frame(){if(client_)rc_client_do_frame(client_);}
    void reset(){if(client_)rc_client_reset(client_);}
    std::vector<std::string> poll();
    void answer(int id,int status,const char* body,size_t size);
private:
    struct Pending {rc_client_server_callback_t callback;void* data;};
    rc_client_t* client_=nullptr;
    rc_libretro_memory_regions_t memory_{};
    std::string hash_;
    int serial_=0;
    std::map<int,Pending> pending_;
    std::deque<std::vector<std::string>> events_;
    static Achievements& self(rc_client_t* c){return *static_cast<Achievements*>(rc_client_get_userdata(c));}
    static uint32_t read(uint32_t address,uint8_t* out,uint32_t length,rc_client_t*);
    static void request(const rc_api_request_t*,rc_client_server_callback_t,void*,rc_client_t*);
    static void login(int,const char*,rc_client_t*,void*);
    static void loaded(int,const char*,rc_client_t*,void*);
    static void event(const rc_client_event_t*,rc_client_t*);
};
}
