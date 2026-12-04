#include "achievements.hpp"
#include "rc_error.h"
namespace retros {
Achievements::~Achievements(){
    if(client_){
        // Resolve outstanding HTTP operations on the owner thread before destroying the client.
        rc_client_unload_game(client_);
        while(!pending_.empty())answer(pending_.begin()->first,-2,"",0);
        rc_client_destroy(client_);
    }
    rc_libretro_memory_destroy(&memory_);
}
bool Achievements::map(unsigned system,const retro_memory_map* memory,rc_libretro_get_core_memory_info_func get){
    console=system;rc_libretro_memory_destroy(&memory_);
    return rc_libretro_memory_init(&memory_,memory,get,system)!=0;
}
uint32_t Achievements::read(uint32_t address,uint8_t* out,uint32_t length,rc_client_t* client){
    return rc_libretro_memory_read(&self(client).memory_,address,out,length);
}
void Achievements::request(const rc_api_request_t* req,rc_client_server_callback_t callback,void* data,rc_client_t* client){
    auto& s=self(client);int id=++s.serial_;s.pending_[id]={callback,data};
    s.events_.push_back({"http",std::to_string(id),req->url?req->url:"",req->post_data?req->post_data:""});
}
void Achievements::start(const std::string& hash,const std::string& user,const std::string& secret,bool token){
    if(client_ || !memory_.total_size || hash.size()!=32 || user.empty() || secret.empty())return;
    hash_=hash;client_=rc_client_create(read,request);rc_client_set_userdata(client_,this);
    rc_client_set_hardcore_enabled(client_,0);rc_client_set_event_handler(client_,event);
    if(token)rc_client_begin_login_with_token(client_,user.c_str(),secret.c_str(),login,nullptr);
    else rc_client_begin_login_with_password(client_,user.c_str(),secret.c_str(),login,nullptr);
}
void Achievements::login(int result,const char*,rc_client_t* c,void*){
    auto& s=self(c);if(result!=RC_OK){s.events_.push_back({"status","RetroAchievements sign-in failed. Check your emulator login in Accounts."});return;}
    if(auto* user=rc_client_get_user_info(c);user && user->token)s.events_.push_back({"token",user->token});
    rc_client_begin_load_game(c,s.hash_.c_str(),loaded,nullptr);
}
void Achievements::loaded(int result,const char*,rc_client_t* c,void*){
    auto& s=self(c);
    if(result!=RC_OK){s.events_.push_back({"status","RetroAchievements could not load this set."});return;}
    const auto* g=rc_client_get_game_info(c);
    if(!g || !g->id)return;
    rc_client_user_game_summary_t summary{};
    rc_client_get_user_game_summary(c,&summary);
    if(summary.num_core_achievements<=summary.num_unsupported_achievements){
        s.events_.push_back({"status","This game has no supported achievements in its active set."});
        return;
    }
    s.events_.push_back({"connected",std::to_string(g->id),g->title?g->title:"Game",
        std::to_string(summary.num_unlocked_achievements),std::to_string(summary.num_core_achievements)});
}
void Achievements::event(const rc_client_event_t* e,rc_client_t* c){
    if(e->type==RC_CLIENT_EVENT_ACHIEVEMENT_TRIGGERED && e->achievement){
        const auto& a=*e->achievement;
        self(c).events_.push_back({"award",std::to_string(a.id),a.title?a.title:"Achievement",
            a.description?a.description:"",a.badge_name,std::to_string(a.points),a.badge_url?a.badge_url:""});
    }
}
std::vector<std::string> Achievements::poll(){
    if(events_.empty())return {};auto item=std::move(events_.front());events_.pop_front();return item;
}
void Achievements::answer(int id,int status,const char* body,size_t size){
    auto found=pending_.find(id);if(found==pending_.end())return;auto p=found->second;pending_.erase(found);
    const rc_api_server_response_t response{body,size,status};p.callback(&response,p.data);
}
}
