/* SPDX-License-Identifier: MIT */
/* Standalone development utility; reads only compiled option defaults. */
#include <dlfcn.h>
#include <stdio.h>
int main(int argc,char** argv) {
    if(argc!=2)return 2;
    void* lib=dlopen(argv[1],RTLD_NOW|RTLD_LOCAL);
    if(!lib){fprintf(stderr,"%s\n",dlerror());return 3;}
    const char* (*options)(void)=(const char*(*)(void))dlsym(lib,"retros_dolphin_options");
    if(!options)return 4;
    puts(options());
    return 0;
}
