// SPDX-License-Identifier: GPL-3.0-or-later
// Development-only: enumerate the compiled libretro option contract, without loading a game.
#include "libretro.h"
#include <dlfcn.h>
#include <cstdio>
#include <cstdarg>
#include <string>
#include <vector>
#include <map>
#include <stdexcept>
#include <fstream>
#include <iterator>
struct Option {std::string key,label,info,category,initial;std::vector<std::string> values;};
static std::map<std::string,Option> options;
static std::map<std::string,std::map<std::string,std::string>> labels;
static std::map<std::string,std::string> categories;
static const char* directory="/data/local/tmp/retros-core-probe";
static std::string quote(const std::string& s){std::string out="\"";for(unsigned char c:s){if(c=='"'||c=='\\'){out+='\\';out+=c;}else if(c<32){char code[7];std::snprintf(code,sizeof(code),"\\u%04x",c);out+=code;}else out+=c;}return out+'"';}
static std::string string(const char* s){return s?s:"";}
static void log(retro_log_level,const char*,...){}
static bool environment(unsigned cmd,void* data){
    switch(cmd){
        case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION:*static_cast<unsigned*>(data)=2;return true;
        case RETRO_ENVIRONMENT_SET_PIXEL_FORMAT:return true;
        case RETRO_ENVIRONMENT_GET_LANGUAGE:*static_cast<unsigned*>(data)=RETRO_LANGUAGE_ENGLISH;return true;
        case RETRO_ENVIRONMENT_GET_LOG_INTERFACE:static_cast<retro_log_callback*>(data)->log=log;return true;
        case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
        case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY:*static_cast<const char**>(data)=directory;return true;
        case RETRO_ENVIRONMENT_GET_VARIABLE:{auto* v=static_cast<retro_variable*>(data);auto found=options.find(v->key);v->value=found==options.end()?nullptr:found->second.initial.c_str();return v->value;}
        case RETRO_ENVIRONMENT_GET_VARIABLE_UPDATE:*static_cast<bool*>(data)=false;return true;
        case RETRO_ENVIRONMENT_GET_CAN_DUPE:*static_cast<bool*>(data)=true;return true;
        case RETRO_ENVIRONMENT_GET_INPUT_BITMASKS:return true;
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2_INTL:return environment(RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2,static_cast<retro_core_options_v2_intl*>(data)->us);
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2:{auto* all=static_cast<retro_core_options_v2*>(data);if(!all)return false;
            if(all->categories)for(auto* c=all->categories;c->key;++c)categories[c->key]=string(c->desc);
            for(auto* d=all->definitions;d && d->key;++d){Option o{d->key,string(d->desc),string(d->info),string(d->category_key),string(d->default_value),{}};for(auto& v:d->values){if(!v.value)break;o.values.emplace_back(v.value);if(v.label && *v.label)labels[o.key][v.value]=v.label;}if(o.initial.empty()&&!o.values.empty())o.initial=o.values.front();options[o.key]=o;}return true;}
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_INTL:return environment(RETRO_ENVIRONMENT_SET_CORE_OPTIONS,static_cast<retro_core_options_intl*>(data)->us);
        case RETRO_ENVIRONMENT_SET_CORE_OPTIONS:{for(auto* d=static_cast<retro_core_option_definition*>(data);d && d->key;++d){Option o{d->key,string(d->desc),string(d->info),"",string(d->default_value),{}};for(auto& v:d->values){if(!v.value)break;o.values.emplace_back(v.value);if(v.label && *v.label)labels[o.key][v.value]=v.label;}if(o.initial.empty()&&!o.values.empty())o.initial=o.values.front();options[o.key]=o;}return true;}
        case RETRO_ENVIRONMENT_SET_VARIABLES:{for(auto* d=static_cast<retro_variable*>(data);d && d->key;++d){std::string raw=string(d->value);auto split=raw.find(';');if(split==std::string::npos)continue;Option o{d->key,raw.substr(0,split),"","","",{}};raw=raw.substr(split+1);while(!raw.empty()&&raw.front()==' ')raw.erase(0,1);size_t start=0;do{auto end=raw.find('|',start);o.values.push_back(raw.substr(start,end==std::string::npos?end:end-start));if(end==std::string::npos)break;start=end+1;}while(true);if(!o.values.empty())o.initial=o.values.front();options[o.key]=o;}return true;}
        default:return false;
    }
}
static void video(const void*,unsigned,unsigned,size_t){}
static void audio(int16_t,int16_t){}
static size_t batch(const int16_t*,size_t frames){return frames;}
static void poll(){}
static int16_t input(unsigned,unsigned,unsigned,unsigned){return 0;}
template<class T> T symbol(void* lib,const char* name){auto value=dlsym(lib,name);if(!value)throw std::runtime_error(name);return reinterpret_cast<T>(value);}
int main(int argc,char** argv){
    try{if(argc<2 || argc>3)return 2;void* lib=dlopen(argv[1],RTLD_NOW|RTLD_LOCAL);if(!lib){std::fprintf(stderr,"%s\n",dlerror());return 3;}
        symbol<void(*)(retro_environment_t)>(lib,"retro_set_environment")(environment);
        symbol<void(*)(retro_video_refresh_t)>(lib,"retro_set_video_refresh")(video);
        symbol<void(*)(retro_audio_sample_t)>(lib,"retro_set_audio_sample")(audio);
        symbol<void(*)(retro_audio_sample_batch_t)>(lib,"retro_set_audio_sample_batch")(batch);
        symbol<void(*)(retro_input_poll_t)>(lib,"retro_set_input_poll")(poll);
        symbol<void(*)(retro_input_state_t)>(lib,"retro_set_input_state")(input);
        bool initialized=argc!=3 || std::string(argv[2])!="--no-init";
        if(initialized)symbol<void(*)()>(lib,"retro_init")();
        std::vector<char> content;
        if(argc==3 && initialized){std::ifstream f(argv[2],std::ios::binary);content={std::istreambuf_iterator<char>(f),{}};retro_game_info g{argv[2],content.data(),content.size(),nullptr};symbol<bool(*)(const retro_game_info*)>(lib,"retro_load_game")(&g);}
        retro_system_info info{};symbol<void(*)(retro_system_info*)>(lib,"retro_get_system_info")(&info);
        std::printf("{\"name\":%s,\"version\":%s,\"extensions\":%s,\"fullpath\":%s,\"options\":[",quote(string(info.library_name)).c_str(),quote(string(info.library_version)).c_str(),quote(string(info.valid_extensions)).c_str(),info.need_fullpath?"true":"false");
        bool first=true;for(auto& [key,o]:options){if(!first)std::printf(",");first=false;std::printf("{\"key\":%s,\"label\":%s,\"description\":%s,\"category\":%s,\"default\":%s,\"values\":[",quote(key).c_str(),quote(o.label).c_str(),quote(o.info).c_str(),quote(categories.count(o.category)?categories[o.category]:o.category).c_str(),quote(o.initial).c_str());for(size_t i=0;i<o.values.size();++i)std::printf("%s%s",i?",":"",quote(o.values[i]).c_str());std::printf("],\"labels\":{");bool firstLabel=true;for(const auto& [value,label]:labels[key]){if(!firstLabel)std::printf(",");firstLabel=false;std::printf("%s:%s",quote(value).c_str(),quote(label).c_str());}std::printf("}}");}std::printf("]}\n");
        if(argc==3 && initialized)symbol<void(*)()>(lib,"retro_unload_game")();
        if(!initialized){std::fflush(stdout);std::_Exit(0);} // Metadata-only probes never started the core's lifecycle.
        symbol<void(*)()>(lib,"retro_deinit")();dlclose(lib);return 0;
    }catch(const std::exception& e){std::fprintf(stderr,"%s\n",e.what());return 4;}
}
