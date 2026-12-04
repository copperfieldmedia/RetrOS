#pragma once
#include "hardware_renderer.hpp"
#include <EGL/egl.h>
#include <GLES3/gl3.h>
#include <android/native_window.h>

// Separate shared presentation context leaves the core's cached GL state intact.
// Only state thumbnails read pixels back to the CPU.
class EglRenderer final : public retros::HardwareRenderer {
public:
    ~EglRenderer() override;
    bool configure(const retro_hw_render_callback& callback) override;
    void geometry(unsigned width,unsigned height) override;
    uintptr_t framebuffer() const override {return framebuffer_;}
    retro_proc_address_t procedure(const char* name) const override;
    void present(unsigned width,unsigned height) override;
    std::vector<int32_t> preview() override;
    void invalidatePreview() override {frameWidth_=frameHeight_=0;}
    void surface(ANativeWindow* window); // Takes the supplied native-window reference.
    bool configured() const {return context_!=EGL_NO_CONTEXT;}
private:
    EGLDisplay display_=EGL_NO_DISPLAY;
    EGLConfig config_=nullptr;
    EGLContext context_=EGL_NO_CONTEXT,presentation_=EGL_NO_CONTEXT;
    EGLSurface offscreen_=EGL_NO_SURFACE,windowSurface_=EGL_NO_SURFACE;
    ANativeWindow* window_=nullptr;
    GLuint framebuffer_=0,texture_=0,depthBuffer_=0,program_=0,vao_=0;
    GLint cropUniform_=-1,flipUniform_=-1;
    unsigned width_=0,height_=0,frameWidth_=0,frameHeight_=0;
    bool depth_=false,stencil_=false,bottomLeft_=true;
    void current();
    void discardWindow();
    void createWindow();
    void createProgram();
};
