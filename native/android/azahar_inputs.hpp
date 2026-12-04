#pragma once
#include "libretro.h"
#include <android/looper.h>
#include <android/sensor.h>
#include <aaudio/AAudio.h>
#include <algorithm>
#include <array>
#include <mutex>

// The native session process hosts one core. Callbacks may also arrive on its DSP thread.
class AzaharInputs final {
    inline static AzaharInputs* current_=nullptr;
    std::mutex mutex_;
    ASensorManager* manager_=nullptr;
    ASensorEventQueue* queue_=nullptr;
    std::array<const ASensor*,2> sensors_{};
    std::array<unsigned,2> rates_{};
    std::array<float,6> values_{0,0,1,0,0,0};
    AAudioStream* mic_=nullptr;
    bool micRequested_=false, active_=false;

    void updateSensor(unsigned i) {
        if (!queue_ || !sensors_[i]) return;
        if (active_ && rates_[i]) {
            ASensorEventQueue_enableSensor(queue_,sensors_[i]);
            ASensorEventQueue_setEventRate(queue_,sensors_[i],1000000/static_cast<int>(rates_[i]));
        } else ASensorEventQueue_disableSensor(queue_,sensors_[i]);
    }
    static bool sensorState(unsigned port,retro_sensor_action action,unsigned rate) {
        if (!current_ || port || action>RETRO_SENSOR_GYROSCOPE_DISABLE) return false;
        auto& s=*current_; std::lock_guard lock(s.mutex_);
        unsigned i=static_cast<unsigned>(action)/2;
        if (!s.queue_ || !s.sensors_[i]) return false;
        s.rates_[i]=static_cast<unsigned>(action)%2 ? 0 : std::clamp(rate,1u,120u);
        s.updateSensor(i);return true;
    }
    static float sensorValue(unsigned port,unsigned id) {
        if (!current_ || port || id>=6) return 0;
        auto& s=*current_;std::lock_guard lock(s.mutex_);
        ASensorEvent events[16];
        if (s.queue_) {
            ssize_t count=ASensorEventQueue_getEvents(s.queue_,events,16);
            for(ssize_t n=0;n<count;++n) {
                bool gyro=events[n].type==ASENSOR_TYPE_GYROSCOPE;
                if (!gyro && events[n].type!=ASENSOR_TYPE_ACCELEROMETER) continue;
                for(unsigned a=0;a<3;++a)s.values_[(gyro?3:0)+a]=events[n].data[a]/(gyro?1.f:9.80665f);
            }
        }
        return s.values_[id];
    }
    static retro_microphone_t* openMic(const retro_microphone_params_t* params) {
        if(!current_)return nullptr;
        auto& s=*current_;std::lock_guard lock(s.mutex_);
        if(s.mic_)return nullptr;
        AAudioStreamBuilder* builder=nullptr;
        if(AAudio_createStreamBuilder(&builder)!=AAUDIO_OK)return nullptr;
        AAudioStreamBuilder_setDirection(builder,AAUDIO_DIRECTION_INPUT);
        AAudioStreamBuilder_setChannelCount(builder,1);
        AAudioStreamBuilder_setFormat(builder,AAUDIO_FORMAT_PCM_I16);
        AAudioStreamBuilder_setSampleRate(builder,params?static_cast<int32_t>(params->rate):48000);
        auto result=AAudioStreamBuilder_openStream(builder,&s.mic_);
        AAudioStreamBuilder_delete(builder);
        return result==AAUDIO_OK?reinterpret_cast<retro_microphone_t*>(s.mic_):nullptr;
    }
    static void closeMic(retro_microphone_t* mic) {
        if(!current_)return;
        auto& s=*current_;std::lock_guard lock(s.mutex_);
        if(mic && reinterpret_cast<AAudioStream*>(mic)==s.mic_) {
            AAudioStream_close(s.mic_);s.mic_=nullptr;s.micRequested_=false;
        }
    }
    static bool micParams(const retro_microphone_t* mic,retro_microphone_params_t* params) {
        if(!mic || !params)return false;
        params->rate=AAudioStream_getSampleRate(reinterpret_cast<AAudioStream*>(const_cast<retro_microphone_t*>(mic)));return true;
    }
    void updateMic() {
        if(!mic_)return;
        if(active_ && micRequested_)AAudioStream_requestStart(mic_);
        else AAudioStream_requestStop(mic_);
    }
    static bool micState(retro_microphone_t* mic,bool enabled) {
        if(!current_ || !mic)return false;
        auto& s=*current_;std::lock_guard lock(s.mutex_);
        s.micRequested_=enabled;s.updateMic();return true;
    }
    static bool micActive(const retro_microphone_t* mic) {
        if(!mic || !current_)return false;
        std::lock_guard lock(current_->mutex_);return current_->active_ && current_->micRequested_;
    }
    static int readMic(retro_microphone_t* mic,int16_t* samples,size_t count) {
        if(!current_ || !mic || !samples || count>65536)return -1;
        auto& s=*current_;std::lock_guard lock(s.mutex_);
        if(!s.mic_ || !s.active_ || !s.micRequested_)return 0;
        return AAudioStream_read(s.mic_,samples,static_cast<int32_t>(count),0);
    }
public:
    AzaharInputs() {
        manager_=ASensorManager_getInstanceForPackage("org.retros.console");
        auto* looper=ALooper_prepare(ALOOPER_PREPARE_ALLOW_NON_CALLBACKS);
        if(manager_ && looper) {
            queue_=ASensorManager_createEventQueue(manager_,looper,1,nullptr,nullptr);
            sensors_={ASensorManager_getDefaultSensor(manager_,ASENSOR_TYPE_ACCELEROMETER),
                      ASensorManager_getDefaultSensor(manager_,ASENSOR_TYPE_GYROSCOPE)};
        }
        current_=this;
    }
    ~AzaharInputs() {
        if(mic_)AAudioStream_close(mic_);
        if(queue_)ASensorManager_destroyEventQueue(manager_,queue_);
        current_=nullptr;
    }
    void running(bool run) {
        std::lock_guard lock(mutex_);active_=run;updateSensor(0);updateSensor(1);updateMic();
    }
    static bool environment(unsigned cmd,void* data) {
        if(!current_ || !data)return false;
        if(cmd==RETRO_ENVIRONMENT_GET_SENSOR_INTERFACE) {
            *static_cast<retro_sensor_interface*>(data)={sensorState,sensorValue};return true;
        }
        if(cmd==RETRO_ENVIRONMENT_GET_MICROPHONE_INTERFACE) {
            auto* mic=static_cast<retro_microphone_interface*>(data);
            if(mic->interface_version!=RETRO_MICROPHONE_INTERFACE_VERSION)return false;
            *mic={RETRO_MICROPHONE_INTERFACE_VERSION,openMic,closeMic,micParams,micState,micActive,readMic};return true;
        }
        return false;
    }
};
