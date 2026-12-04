// Sector access for CD/DVD CHDs. rcheevos supplies the platform-specific hash algorithm.
#include <libchdr/chd.h>
namespace {
struct AchievementTrack {
    FILE* file=nullptr;
    chd_file* chd=nullptr;
    std::vector<uint8_t> buffer;
    uint64_t base=0,first=0,sectors=0;
    uint32_t unit=0,cached=UINT32_MAX;
    bool audio=false;
    ~AchievementTrack(){if(chd)chd_close(chd);if(file)fclose(file);}
};
void* openAchievementTrack(const char* path,uint32_t wanted,const rc_hash_iterator_t*){
    auto file=hashFiles.find(path);if(file==hashFiles.end())return nullptr;
    auto t=std::make_unique<AchievementTrack>();
    t->file=static_cast<FILE*>(hashOpen(path));
    static const core_file_callbacks callbacks{
        [](void* p)->uint64_t {auto f=static_cast<FILE*>(p);return fseeko64(f,0,SEEK_END)==0?uint64_t(ftello64(f)):UINT64_MAX;},
        [](void* dest,size_t size,size_t count,void* p){return fread(dest,size,count,static_cast<FILE*>(p));},
        [](void*){return 0;}, // The track owns the stream on both success and failure.
        [](void* p,int64_t pos,int whence){return fseeko64(static_cast<FILE*>(p),pos,whence);}
    };
    if(!t->file || chd_open_core_file_callbacks(&callbacks,t->file,CHD_OPEN_READ,nullptr,&t->chd)!=CHDERR_NONE)return nullptr;
    const auto* h=chd_get_header(t->chd);
    if(!h->hunkbytes || h->hunkbytes>16*1024*1024 || !h->unitbytes || h->hunkbytes%h->unitbytes)return nullptr;
    t->buffer.resize(h->hunkbytes);t->unit=h->unitbytes;
    if(t->unit==2048){if(wanted>1 && wanted<RC_HASH_CDTRACK_FIRST_OF_SECOND_SESSION)return nullptr;t->sectors=h->logicalbytes/2048;return t.release();}
    if(t->unit!=2448 && t->unit!=2352)return nullptr;
    uint64_t disc=0,physical=0,best=0;
    for(uint32_t i=0;i<99;i++){
        char meta[512]{},mode[32]{},sub[32]{},pg[32]{},psub[32]{};
        int number=0,frames=0,pregap=0,postgap=0,pad=0;
        auto getMeta=[&](uint32_t tag){return chd_get_metadata(t->chd,tag,i,meta,sizeof(meta)-1,nullptr,nullptr,nullptr)==CHDERR_NONE;};
        if(getMeta(CDROM_TRACK_METADATA2_TAG)){
            if(sscanf(meta,"TRACK:%d TYPE:%31s SUBTYPE:%31s FRAMES:%d PREGAP:%d PGTYPE:%31s PGSUB:%31s POSTGAP:%d",&number,mode,sub,&frames,&pregap,pg,psub,&postgap)!=8)return nullptr;
        }else if(getMeta(GDROM_TRACK_METADATA_TAG)){
            if(sscanf(meta,"TRACK:%d TYPE:%31s SUBTYPE:%31s FRAMES:%d PAD:%d PREGAP:%d PGTYPE:%31s PGSUB:%31s POSTGAP:%d",&number,mode,sub,&frames,&pad,&pregap,pg,psub,&postgap)!=9)return nullptr;
        }else if(getMeta(CDROM_TRACK_METADATA_TAG)){
            if(sscanf(meta,"TRACK:%d TYPE:%31s SUBTYPE:%31s FRAMES:%d",&number,mode,sub,&frames)!=4)return nullptr;
        }else break;
        if(number!=int(i+1) || frames<=0 || pregap<0 || pregap>=frames || postgap<0)return nullptr;
        const bool audio=std::string(mode)=="AUDIO";
        const auto storedGap=pg[0]=='V'?pregap:0;
        const uint64_t count=frames-storedGap;
        const bool match=wanted==unsigned(number) || wanted==RC_HASH_CDTRACK_LAST ||
            (wanted==RC_HASH_CDTRACK_FIRST_DATA && !audio && !best) ||
            ((wanted==RC_HASH_CDTRACK_LARGEST || !wanted) && !audio && count>best) ||
            (wanted==RC_HASH_CDTRACK_FIRST_OF_SECOND_SESSION && number==3);
        if(match){t->base=physical+storedGap;t->first=disc+pregap;t->sectors=count;t->audio=audio;best=count;}
        disc+=count+pregap+postgap;physical+=(uint64_t(frames)+3)&~uint64_t(3);
    }
    return best?t.release():nullptr;
}
size_t readAchievementSector(void* handle,uint32_t sector,void* target,size_t size){
    auto& t=*static_cast<AchievementTrack*>(handle);
    if(sector<t.first)return 0;
    size_t done=0;
    uint64_t relative=sector-t.first;
    while(done<size && relative<t.sectors){
        const uint64_t offset=(t.base+relative)*t.unit;
        const uint64_t hunk=offset/t.buffer.size();if(hunk>UINT32_MAX)break;
        if(hunk!=t.cached){if(chd_read(t.chd,uint32_t(hunk),t.buffer.data())!=CHDERR_NONE)break;t.cached=uint32_t(hunk);}
        const uint8_t* bytes=t.buffer.data()+offset%t.buffer.size();
        unsigned header=0;
        if(!t.audio && t.unit>=2352 && bytes[0]==0 && bytes[1]==255 && bytes[11]==0)header=bytes[15]==2?24:16;
        const auto n=std::min<size_t>(size-done,t.audio?2352:2048);
        memcpy(static_cast<uint8_t*>(target)+done,bytes+header,n);done+=n;relative++;
    }
    return done;
}
uint32_t firstAchievementSector(void* h){return uint32_t(static_cast<AchievementTrack*>(h)->first);}
void closeAchievementTrack(void* h){delete static_cast<AchievementTrack*>(h);}
}
