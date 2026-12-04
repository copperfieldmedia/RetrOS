#include <zlib.h>
namespace {
struct CsoFile {
    FILE* file=nullptr;
    uint64_t size=0,cursor=0,physical=0;
    uint32_t block=0,header=0,last=UINT32_MAX;
    unsigned align=0;
    std::vector<uint8_t> plain,input;
    ~CsoFile(){if(file)fclose(file);}
    bool blockAt(uint32_t id){
        if(id==last)return true;
        uint32_t offsets[2]{};
        if(fseeko64(file,header+uint64_t(id)*4,SEEK_SET) || fread(offsets,4,2,file)!=2)return false;
        const uint64_t from=uint64_t(offsets[0]&0x7fffffff)<<align,to=uint64_t(offsets[1]&0x7fffffff)<<align;
        if(to<from || to>physical || to-from>block+(1u<<align)+4096 || fseeko64(file,from,SEEK_SET))return false;
        if(offsets[0]&0x80000000){
            if(to-from<block || fread(plain.data(),1,block,file)!=block)return false;
        }else{
            input.resize(to-from);if(input.empty() || fread(input.data(),1,input.size(),file)!=input.size())return false;
            z_stream z{};z.next_in=input.data();z.avail_in=input.size();z.next_out=plain.data();z.avail_out=block;
            if(inflateInit2(&z,-15)!=Z_OK)return false;
            const int result=inflate(&z,Z_FINISH);inflateEnd(&z);
            if(result!=Z_STREAM_END || z.total_out!=block)return false;
        }
        last=id;return true;
    }
};
void* csoOpen(const char* path){
    auto c=std::make_unique<CsoFile>();c->file=static_cast<FILE*>(hashOpen(path));if(!c->file)return nullptr;
    uint8_t header[24]{};
    if(fread(header,1,sizeof(header),c->file)!=sizeof(header) || memcmp(header,"CISO",4) || header[20]>1 || header[21]>16)return nullptr;
    memcpy(&c->header,header+4,4);memcpy(&c->size,header+8,8);memcpy(&c->block,header+16,4);c->align=header[21];
    if(c->header==0)c->header=24;
    if(c->header<24 || !c->size || c->size>(1ull<<35) || c->block<2048 || c->block>1048576 || (c->block&(c->block-1)))return nullptr;
    if(fseeko64(c->file,0,SEEK_END))return nullptr;
    c->physical=ftello64(c->file);c->plain.resize(c->block);return c.release();
}
void csoSeek(void* f,int64_t offset,int whence){auto& c=*static_cast<CsoFile*>(f);int64_t base=whence==SEEK_END?int64_t(c.size):whence==SEEK_CUR?int64_t(c.cursor):0;c.cursor=offset< -base || offset>INT64_MAX-base?c.size:uint64_t(base+offset);}
int64_t csoTell(void* f){return static_cast<CsoFile*>(f)->cursor;}
size_t csoRead(void* f,void* target,size_t bytes){
    auto& c=*static_cast<CsoFile*>(f);size_t done=0;
    while(done<bytes && c.cursor<c.size){uint32_t id=c.cursor/c.block;if(!c.blockAt(id))break;
        const uint32_t off=c.cursor%c.block;auto n=std::min<uint64_t>(std::min<size_t>(bytes-done,c.block-off),c.size-c.cursor);
        memcpy(static_cast<uint8_t*>(target)+done,c.plain.data()+off,n);c.cursor+=n;done+=n;
    }return done;
}
void csoClose(void* f){delete static_cast<CsoFile*>(f);}
}
