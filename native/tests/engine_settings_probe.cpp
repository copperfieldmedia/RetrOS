// SPDX-License-Identifier: Apache-2.0
#include <dlfcn.h>
#include <cstdio>
#include <exception>
int main(int argc,char** argv) {
    if(argc!=2)return 2;
    void* core=dlopen(argv[1],RTLD_NOW|RTLD_LOCAL);
    if(!core){std::fprintf(stderr,"%s\n",dlerror());return 3;}
    auto settings=reinterpret_cast<const char*(*)()>(dlsym(core,"retros_switch_settings"));
    if(!settings)return 4;
    try {std::puts(settings());}catch(const std::exception& error){std::fprintf(stderr,"%s\n",error.what());return 5;}
    dlclose(core);return 0;
}
