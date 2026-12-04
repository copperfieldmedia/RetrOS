#pragma once
#include <android/native_window.h>
#include <condition_variable>
#include <cstring>
#include <memory>
#include <mutex>
#include <thread>
#include <vector>

// The core never waits for SurfaceFlinger. A bounded latest-frame mailbox drops
// stale presentation frames on slow outputs while emulation/audio keep their rate.
class FramePresenter final: public std::enable_shared_from_this<FramePresenter> {
public:
    static std::shared_ptr<FramePresenter> create() {
        auto self=std::shared_ptr<FramePresenter>(new FramePresenter());
        std::thread([self]{self->loop();}).detach();return self;
    }
    ~FramePresenter(){if(window_)ANativeWindow_release(window_);}
    void offer(const uint32_t* pixels,unsigned width,unsigned height) {
        std::lock_guard<std::mutex> lock(mutex_);
        if(stopping_)return;
        latest_.assign(pixels,pixels+size_t(width)*height);width_=width;height_=height;generation_++;
        changed_.notify_one();
    }
    void surface(ANativeWindow* window) {
        std::lock_guard<std::mutex> lock(mutex_);
        if(window_)ANativeWindow_release(window_);
        window_=window;surfaceGeneration_++;changed_.notify_one();
    }
    void stop() {
        std::lock_guard<std::mutex> lock(mutex_);stopping_=true;
        if(window_)ANativeWindow_release(window_);window_=nullptr;changed_.notify_one();
    }
private:
    std::mutex mutex_;std::condition_variable changed_;
    ANativeWindow* window_=nullptr;
    std::vector<uint32_t> latest_;
    unsigned width_=0,height_=0;
    uint64_t generation_=0,surfaceGeneration_=0;
    bool stopping_=false;
    void loop() {
        std::vector<uint32_t> frame;uint64_t seen=0,seenSurface=0;
        while(true) {
            ANativeWindow* window;unsigned width,height;uint64_t surfaceGeneration;
            {
                std::unique_lock<std::mutex> lock(mutex_);
                changed_.wait(lock,[&]{return stopping_ || (window_ && !latest_.empty() && (generation_!=seen || surfaceGeneration_!=seenSurface));});
                if(stopping_)return;
                frame=latest_;width=width_;height=height_;seen=generation_;
                window=window_;ANativeWindow_acquire(window);surfaceGeneration=surfaceGeneration_;seenSurface=surfaceGeneration;
            }
            // These calls may block at the device's refresh rate; they never own
            // the mailbox lock, the Libretro thread or a JNI/core pointer.
            if(ANativeWindow_setBuffersGeometry(window,static_cast<int>(width),static_cast<int>(height),WINDOW_FORMAT_RGBA_8888)==0) {
                ANativeWindow_Buffer buffer{};
                if(ANativeWindow_lock(window,&buffer,nullptr)==0) {
                    if(buffer.bits && buffer.width>=static_cast<int>(width) && buffer.height>=static_cast<int>(height) && buffer.stride>=static_cast<int>(width))
                        for(unsigned y=0;y<height;y++)std::memcpy(static_cast<uint32_t*>(buffer.bits)+size_t(y)*buffer.stride,frame.data()+size_t(y)*width,size_t(width)*4);
                    ANativeWindow_unlockAndPost(window);
                }
            }
            ANativeWindow_release(window);
        }
    }
};
