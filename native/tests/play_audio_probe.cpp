// SPDX-License-Identifier: Apache-2.0
#include "SH_LibreAudio.h"
#include "ext/libretro.h"
#include <algorithm>
#include <atomic>
#include <cstdio>
#include <cstdlib>
#include <thread>
#include <vector>

static CSH_LibreAudio queue;
static std::vector<int16> received;
static int mode = 0;
static size_t receive(const int16_t* samples, size_t frames) {
    if(mode == 1) { // A producer must be able to write during a partial callback.
        int16 next[] = {7, 8}; queue.Write(next, 2, 44100); mode = 0;
        received.insert(received.end(), samples, samples + 2); return 1;
    }
    if(mode == 2) {queue.Reset(); mode = 0; return 0;}
    received.insert(received.end(), samples, samples + frames * 2); return frames;
}
retro_audio_sample_batch_t g_set_audio_sample_batch_cb = receive;
static void require(bool result) {if(!result) std::abort();}
int main() {
    int16 a[] = {1,2,3,4}, b[] = {5,6};
    queue.Write(a,4,44100);queue.Write(b,2,44100);queue.ProcessBuffer();
    require(received == std::vector<int16>({1,2,3,4,5,6})); // Both writes survive.
    received.clear();queue.Write(a,4,44100);mode=1;queue.ProcessBuffer();queue.ProcessBuffer();
    require(received == std::vector<int16>({1,2,3,4,7,8})); // Ordered partial delivery.
    received.clear();queue.Write(a,4,44100);mode=2;queue.ProcessBuffer();queue.ProcessBuffer();
    require(received.empty()); // Reset must not resurrect an in-flight remainder.
    std::vector<int16> large(30000,9);queue.Write(large.data(),large.size(),44100);
    require(!queue.HasFreeBuffers());queue.ProcessBuffer();
    require(received.size()==22050 && queue.HasFreeBuffers()); // Bounded, stereo-aligned.
    received.clear();queue.Write(a,4,44100);queue.Reset();queue.ProcessBuffer();require(received.empty());
    std::atomic<bool> done=false;
    std::thread producer([&] {for(int i=0;i<2000;++i)queue.Write(a,4,44100);done=true;});
    while(!done)queue.ProcessBuffer();producer.join();queue.ProcessBuffer();
    require(received.size()%4==0);
    for(size_t i=0;i<received.size();++i)require(received[i]==a[i%4]);
    std::puts("PASS: Play audio FIFO, partial callbacks, reset, bounded backlog and concurrent producer");
}
