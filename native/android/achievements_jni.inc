#include <sys/stat.h>
#include <unistd.h>
#include <cerrno>
namespace {
thread_local std::unique_ptr<retros::Achievements> externalAchievements;
retros::Achievements& achievementClient(jlong id) {
    if(id!=-1)return get(id)->host->achievements;
    if(!externalAchievements)throw std::runtime_error("Achievement session closed");
    return *externalAchievements;
}
thread_local std::map<std::string,int> hashFiles;
// A Storage Access Framework grant belongs to the open descriptor. Reopening
// /proc/self/fd can recheck path permissions and reject a perfectly readable ROM.
struct HashStream { int fd; int64_t cursor, length; };
int hashStreamRead(void* opaque,char* buffer,int length){
    auto& s=*static_cast<HashStream*>(opaque);
    ssize_t n;
    do { n=pread64(s.fd,buffer,length,s.cursor); } while(n<0 && errno==EINTR);
    if(n>0)s.cursor+=n;
    return static_cast<int>(n);
}
fpos64_t hashStreamSeek(void* opaque,fpos64_t offset,int origin){
    auto& s=*static_cast<HashStream*>(opaque);
    const int64_t base=origin==SEEK_SET?0:origin==SEEK_CUR?s.cursor:origin==SEEK_END?s.length:-1;
    if(base<0 || offset < -base || offset > INT64_MAX-base){errno=EINVAL;return -1;}
    return s.cursor=base+offset;
}
int hashStreamClose(void* opaque){delete static_cast<HashStream*>(opaque);return 0;}
void* hashOpen(const char* name) {
    auto i=hashFiles.find(name);if(i==hashFiles.end())return nullptr;
    struct stat64 info{};
    if(fstat64(i->second,&info) || info.st_size<0)return nullptr;
    auto stream=std::make_unique<HashStream>(HashStream{i->second,0,info.st_size});
    auto* f=funopen64(stream.get(),hashStreamRead,nullptr,hashStreamSeek,hashStreamClose);
    if(f)stream.release();
    return f;
}
void hashSeek(void* f,int64_t offset,int origin){fseeko64(static_cast<FILE*>(f),offset,origin);}
int64_t hashTell(void* f){return ftello64(static_cast<FILE*>(f));}
size_t hashRead(void* f,void* data,size_t size){return fread(data,1,size,static_cast<FILE*>(f));}
void hashClose(void* f){fclose(static_cast<FILE*>(f));}
struct DolphinDisc {
    void* module=nullptr;
    void* volume=nullptr;
    uint64_t cursor=0,length=0;
    size_t (*read)(void*,uint64_t,void*,size_t)=nullptr;
    void (*close)(void*)=nullptr;
    ~DolphinDisc(){if(volume && close)close(volume);if(module)dlclose(module);}
};
void* dolphinOpen(const char* name){
    const auto file=hashFiles.find(name);if(file==hashFiles.end())return nullptr;
    auto disc=std::make_unique<DolphinDisc>();disc->module=dlopen("libretros_dolphin.so",RTLD_NOW|RTLD_LOCAL);
    if(!disc->module)return nullptr;
    auto open=reinterpret_cast<void*(*)(const char*)>(dlsym(disc->module,"retros_dolphin_disc_open"));
    auto size=reinterpret_cast<uint64_t(*)(void*)>(dlsym(disc->module,"retros_dolphin_disc_size"));
    disc->read=reinterpret_cast<decltype(disc->read)>(dlsym(disc->module,"retros_dolphin_disc_read"));
    disc->close=reinterpret_cast<decltype(disc->close)>(dlsym(disc->module,"retros_dolphin_disc_close"));
    if(!open || !size || !disc->read || !disc->close)return nullptr;
    disc->volume=open(("retros-fd:"+std::to_string(file->second)).c_str());if(!disc->volume)return nullptr;
    disc->length=size(disc->volume);return disc.release();
}
void dolphinSeek(void* f,int64_t offset,int whence){
    auto& d=*static_cast<DolphinDisc*>(f);
    int64_t base=whence==SEEK_CUR?int64_t(d.cursor):whence==SEEK_END?int64_t(d.length):0;
    d.cursor=(offset< -base || offset>INT64_MAX-base)?d.length:uint64_t(base+offset);
}
int64_t dolphinTell(void* f){return static_cast<DolphinDisc*>(f)->cursor;}
size_t dolphinRead(void* f,void* target,size_t n){auto& d=*static_cast<DolphinDisc*>(f);auto read=d.read(d.volume,d.cursor,target,n);d.cursor+=read;return read;}
void dolphinClose(void* f){delete static_cast<DolphinDisc*>(f);}
}
#include "achievement_cso.inc"
#ifdef RETROS_HASH_CHD
#include "achievement_disc.inc"
#endif
extern "C" JNIEXPORT jstring JNICALL JNI(achievementHash)(JNIEnv* env,jobject,jint console,jobjectArray names,jintArray desc){
    try {
        const int n=env->GetArrayLength(names);if(n<1 || n>128 || env->GetArrayLength(desc)!=n)return nullptr;
        std::vector<jint> fds(n);env->GetIntArrayRegion(desc,0,n,fds.data());hashFiles.clear();
        std::string main;
        for(int i=0;i<n;i++){auto value=static_cast<jstring>(env->GetObjectArrayElement(names,i));auto name=string(env,value);env->DeleteLocalRef(value);hashFiles[name]=fds[i];if(i==0)main=name;}
        char hash[33]{};rc_hash_iterator_t iter{};rc_hash_initialize_iterator(&iter,main.c_str(),nullptr,0);
        iter.callbacks.filereader={hashOpen,hashSeek,hashTell,hashRead,hashClose};rc_hash_get_default_cdreader(&iter.callbacks.cdreader);
        auto suffix=main.substr(main.find_last_of('.')+1);std::transform(suffix.begin(),suffix.end(),suffix.begin(),[](unsigned char c){return char(std::tolower(c));});
        if((console==21 || console==41) && suffix=="cso")iter.callbacks.filereader={csoOpen,csoSeek,csoTell,csoRead,csoClose};
        if((console==16 || console==19) && suffix!="wad")iter.callbacks.filereader={dolphinOpen,dolphinSeek,dolphinTell,dolphinRead,dolphinClose};
#ifdef RETROS_HASH_CHD
        auto ext=main.substr(main.find_last_of('.')+1);
        std::transform(ext.begin(),ext.end(),ext.begin(),[](unsigned char c){return char(std::tolower(c));});
        if(ext=="chd")iter.callbacks.cdreader={nullptr,readAchievementSector,closeAchievementTrack,firstAchievementSector,openAchievementTrack};
#endif
        const int ok=rc_hash_generate(hash,console,&iter);rc_hash_destroy_iterator(&iter);hashFiles.clear();
        return ok?env->NewStringUTF(hash):nullptr;
    }catch(...){hashFiles.clear();return nullptr;}
}
extern "C" JNIEXPORT jboolean JNICALL JNI(achievementStart)(JNIEnv* env,jobject,jlong id,jint console,jstring hash,jstring user,jstring secret,jboolean token){
    try{auto host=get(id)->host.get();if(!host->achievementMemory(console))return false;
        host->achievements.start(string(env,hash),string(env,user),string(env,secret),token);return true;
    }catch(...){return false;}
}
extern "C" JNIEXPORT jboolean JNICALL JNI(achievementStartDolphin)(JNIEnv* env,jobject,jint console,jlongArray data,jstring hash,jstring user,jstring secret,jboolean token){
    try{
        if((console!=16 && console!=19) || !data || env->GetArrayLength(data)!=4)return false;
        jlong banks[4];env->GetLongArrayRegion(data,0,4,banks);
        if(!banks[0] || banks[1]<=0 || banks[1]>0x8000000 || banks[3]<0 || banks[3]>0x8000000)return false;
        retro_memory_descriptor regions[2]{};
        for(unsigned i=0;i<2;i++){
            regions[i].ptr=reinterpret_cast<void*>(banks[i*2]);regions[i].len=banks[i*2+1];
            regions[i].start=i==0?0x80000000u:0x90000000u;
        }
        const retro_memory_map map{regions,(regions[1].ptr && regions[1].len)?2u:1u};
        auto client=std::make_unique<retros::Achievements>();
        if(!client->map(console,&map,[](uint32_t,rc_libretro_core_memory_info_t* out){*out={};}))return false;
        client->start(string(env,hash),string(env,user),string(env,secret),token);
        externalAchievements=std::move(client);return true;
    }catch(...){return false;}
}
extern "C" JNIEXPORT void JNICALL JNI(achievementDolphinFrame)(JNIEnv*,jobject){if(externalAchievements)externalAchievements->frame();}
extern "C" JNIEXPORT void JNICALL JNI(achievementDolphinReset)(JNIEnv*,jobject){if(externalAchievements)externalAchievements->reset();}
extern "C" JNIEXPORT void JNICALL JNI(achievementDolphinClose)(JNIEnv*,jobject){externalAchievements.reset();}
extern "C" JNIEXPORT jobjectArray JNICALL JNI(achievementPoll)(JNIEnv* env,jobject,jlong id){
    try{auto v=achievementClient(id).poll();if(v.empty())return nullptr;
        auto cls=env->FindClass("java/lang/String");
        auto arr=env->NewObjectArray(v.size(),cls,nullptr);
        // The service sends standard UTF-8, including four-byte characters in titles and descriptions.
        const auto constructor=env->GetMethodID(cls,"<init>","([BLjava/lang/String;)V");
        const auto charset=env->NewStringUTF("UTF-8");
        for(size_t i=0;i<v.size();++i){
            const auto length=static_cast<jsize>(v[i].size());
            auto data=env->NewByteArray(length);
            if(!data)return nullptr;
            env->SetByteArrayRegion(data,0,length,reinterpret_cast<const jbyte*>(v[i].data()));
            auto s=env->NewObject(cls,constructor,data,charset);
            env->DeleteLocalRef(data);
            if(!s)return nullptr;
            env->SetObjectArrayElement(arr,i,s);env->DeleteLocalRef(s);
        }
        env->DeleteLocalRef(charset);env->DeleteLocalRef(cls);return arr;
    }catch(...){return nullptr;}
}
extern "C" JNIEXPORT void JNICALL JNI(achievementAnswer)(JNIEnv* env,jobject,jlong id,jint req,jint status,jbyteArray result){
    try{auto body=bytes(env,result,16u*1024u*1024u);body.push_back(0);achievementClient(id).answer(req,status,reinterpret_cast<const char*>(body.data()),body.size()-1);}catch(...){}
}
