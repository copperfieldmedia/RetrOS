#pragma once
#include "libretro.h"
#include <cstdint>
#include <vector>

namespace retros {
// All methods run on the core owner thread. Platform windows are replaceable;
// a lost Android surface must not destroy the emulator's graphics context.
class HardwareRenderer {
public:
    virtual ~HardwareRenderer() = default;
    virtual bool configure(const retro_hw_render_callback& callback) = 0;
    virtual unsigned preferredContext() const {return RETRO_HW_CONTEXT_OPENGLES_VERSION;}
    virtual bool environment(unsigned, void*) {return false;}
    virtual void geometry(unsigned width, unsigned height) = 0;
    virtual uintptr_t framebuffer() const = 0;
    virtual retro_proc_address_t procedure(const char* name) const = 0;
    virtual void present(unsigned width, unsigned height) = 0;
    virtual std::vector<int32_t> preview() = 0;
    virtual void invalidatePreview() = 0;
};
}
