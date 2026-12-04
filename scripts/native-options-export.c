/* Export the option table from a trusted, locally built core without loading a game. */
#include <stdio.h>
#include <stdlib.h>
#include <dlfcn.h>
#include "libretro.h"
static FILE *output;
static int exported;
static void quote(const char *text) {
    fputc('"', output);
    if (text) for (const unsigned char *p=(const unsigned char*)text; *p; ++p) {
        if (*p=='"' || *p=='\\') {fputc('\\',output);fputc(*p,output);}
        else if (*p<32) fprintf(output,"\\u%04x",*p); else fputc(*p,output);
    }
    fputc('"', output);
}
static bool environment(unsigned cmd, void *data) {
    switch(cmd) {
    case RETRO_ENVIRONMENT_GET_CORE_OPTIONS_VERSION: *(unsigned*)data=2; return true;
    case RETRO_ENVIRONMENT_GET_LANGUAGE: *(unsigned*)data=RETRO_LANGUAGE_ENGLISH; return true;
    case RETRO_ENVIRONMENT_GET_SYSTEM_DIRECTORY:
    case RETRO_ENVIRONMENT_GET_SAVE_DIRECTORY: *(const char**)data="/data/local/tmp/retros-core-audit"; return true;
    case RETRO_ENVIRONMENT_SET_CORE_OPTIONS_V2: {
        const struct retro_core_option_v2_definition *defs=((struct retro_core_options_v2*)data)->definitions;
        fputc('[',output);
        for (unsigned i=0;i<256 && defs[i].key;++i) {
            const struct retro_core_option_v2_definition *d=defs+i;
            if(i)fputc(',',output);
            fprintf(output,"{\"key\":");quote(d->key);
            fprintf(output,",\"label\":");quote(d->desc_categorized?d->desc_categorized:d->desc);
            fprintf(output,",\"help\":");quote(d->info);
            fprintf(output,",\"group\":");quote(d->category_key);
            fprintf(output,",\"default\":");quote(d->default_value?d->default_value:d->values[0].value);
            fprintf(output,",\"choices\":[");
            for(unsigned j=0;j<128 && d->values[j].value;++j) {if(j)fputc(',',output);quote(d->values[j].value);}
            fprintf(output,"]}");
        }
        fprintf(output,"]\n");fflush(output);exported=1;return true;
    }
    default: return false;
    }
}
int main(int argc,char **argv) {
    if(argc!=3)return 2;
    output=fopen(argv[2],"w");if(!output)return 3;
    void *library=dlopen(argv[1],RTLD_NOW|RTLD_LOCAL);
    if(!library){fprintf(stderr,"%s\n",dlerror());return 4;}
    void (*set_environment)(retro_environment_t)=dlsym(library,"retro_set_environment");
    if(!set_environment)return 5;
    set_environment(environment);
    fclose(output);
    return exported?0:6;
}
