#include "egl_renderer.hpp"
#include <algorithm>
#include <dlfcn.h>
#include <stdexcept>

namespace {
GLuint compile(GLenum type,const char* source) {
    GLuint shader=glCreateShader(type);glShaderSource(shader,1,&source,nullptr);glCompileShader(shader);
    GLint ok=0;glGetShaderiv(shader,GL_COMPILE_STATUS,&ok);
    if(!ok){glDeleteShader(shader);throw std::runtime_error("The device could not compile the game display shader");}
    return shader;
}
}
void EglRenderer::current() {
    if(!eglMakeCurrent(display_,offscreen_,offscreen_,context_))throw std::runtime_error("The game graphics context was lost");
}
bool EglRenderer::configure(const retro_hw_render_callback& cb) {
    if(cb.context_type!=RETRO_HW_CONTEXT_OPENGLES3 && cb.context_type!=RETRO_HW_CONTEXT_OPENGLES_VERSION && cb.context_type!=RETRO_HW_CONTEXT_OPENGLES2)return false;
    if(cb.context_type==RETRO_HW_CONTEXT_OPENGLES_VERSION && (cb.version_major>3 || cb.version_minor>2))return false;
    if(configured())return true;
    depth_=cb.depth;stencil_=cb.stencil;bottomLeft_=cb.bottom_left_origin;
    display_=eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if(display_==EGL_NO_DISPLAY || !eglInitialize(display_,nullptr,nullptr))throw std::runtime_error("OpenGL ES is unavailable on this device");
    const EGLint attributes[]={EGL_RENDERABLE_TYPE,EGL_OPENGL_ES3_BIT,EGL_SURFACE_TYPE,EGL_WINDOW_BIT|EGL_PBUFFER_BIT,
        EGL_RED_SIZE,8,EGL_GREEN_SIZE,8,EGL_BLUE_SIZE,8,EGL_ALPHA_SIZE,8,EGL_NONE};
    EGLint count=0;
    if(!eglChooseConfig(display_,attributes,&config_,1,&count) || count!=1)throw std::runtime_error("No compatible OpenGL ES 3 display configuration");
    eglBindAPI(EGL_OPENGL_ES_API);
    const EGLint contextAttributes[]={EGL_CONTEXT_CLIENT_VERSION,3,EGL_NONE};
    context_=eglCreateContext(display_,config_,EGL_NO_CONTEXT,contextAttributes);
    if(context_==EGL_NO_CONTEXT)throw std::runtime_error("The device could not create the game graphics context");
    presentation_=eglCreateContext(display_,config_,context_,contextAttributes);
    const EGLint size[]={EGL_WIDTH,16,EGL_HEIGHT,16,EGL_NONE};
    offscreen_=eglCreatePbufferSurface(display_,config_,size);
    if(presentation_==EGL_NO_CONTEXT || offscreen_==EGL_NO_SURFACE)throw std::runtime_error("The device could not create the game presentation context");
    current();
    glGenFramebuffers(1,&framebuffer_);glGenTextures(1,&texture_);
    if(depth_ || stencil_)glGenRenderbuffers(1,&depthBuffer_);
    return true;
}
void EglRenderer::geometry(unsigned width,unsigned height) {
    if(!configured() || !width || !height || width>8192 || height>8192 || uint64_t(width)*height>32u*1024u*1024u)throw std::runtime_error("The requested game resolution exceeds the framebuffer limit. Lower the core resolution.");
    if(width==width_ && height==height_)return;
    current();
    GLint textureLimit=0,renderbufferLimit=0;glGetIntegerv(GL_MAX_TEXTURE_SIZE,&textureLimit);glGetIntegerv(GL_MAX_RENDERBUFFER_SIZE,&renderbufferLimit);
    if(width>unsigned(textureLimit) || height>unsigned(textureLimit) || (depthBuffer_ && (width>unsigned(renderbufferLimit) || height>unsigned(renderbufferLimit))))throw std::runtime_error("This device cannot render the selected core resolution. Lower it in core settings.");
    GLint previousRead=0,previousDraw=0,previousTexture=0,previousRenderbuffer=0;
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&previousRead);glGetIntegerv(GL_DRAW_FRAMEBUFFER_BINDING,&previousDraw);
    glGetIntegerv(GL_TEXTURE_BINDING_2D,&previousTexture);glGetIntegerv(GL_RENDERBUFFER_BINDING,&previousRenderbuffer);
    glBindTexture(GL_TEXTURE_2D,texture_);
    glTexImage2D(GL_TEXTURE_2D,0,GL_RGBA8,width,height,0,GL_RGBA,GL_UNSIGNED_BYTE,nullptr);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MIN_FILTER,GL_LINEAR);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_MAG_FILTER,GL_LINEAR);
    glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_S,GL_CLAMP_TO_EDGE);glTexParameteri(GL_TEXTURE_2D,GL_TEXTURE_WRAP_T,GL_CLAMP_TO_EDGE);
    glBindFramebuffer(GL_FRAMEBUFFER,framebuffer_);
    glFramebufferTexture2D(GL_FRAMEBUFFER,GL_COLOR_ATTACHMENT0,GL_TEXTURE_2D,texture_,0);
    if(depthBuffer_) {
        glBindRenderbuffer(GL_RENDERBUFFER,depthBuffer_);
        glRenderbufferStorage(GL_RENDERBUFFER,stencil_?GL_DEPTH24_STENCIL8:GL_DEPTH_COMPONENT24,width,height);
        glFramebufferRenderbuffer(GL_FRAMEBUFFER,stencil_?GL_DEPTH_STENCIL_ATTACHMENT:GL_DEPTH_ATTACHMENT,GL_RENDERBUFFER,depthBuffer_);
    }
    const auto status=glCheckFramebufferStatus(GL_FRAMEBUFFER);
    glBindFramebuffer(GL_READ_FRAMEBUFFER,previousRead);glBindFramebuffer(GL_DRAW_FRAMEBUFFER,previousDraw);
    glBindTexture(GL_TEXTURE_2D,previousTexture);glBindRenderbuffer(GL_RENDERBUFFER,previousRenderbuffer);
    if(status!=GL_FRAMEBUFFER_COMPLETE)throw std::runtime_error("The device rejected the game framebuffer");
    width_=width;height_=height;invalidatePreview();
}
retro_proc_address_t EglRenderer::procedure(const char* name) const {
    auto proc=eglGetProcAddress(name);
    return proc?reinterpret_cast<retro_proc_address_t>(proc):reinterpret_cast<retro_proc_address_t>(dlsym(RTLD_DEFAULT,name));
}
void EglRenderer::discardWindow() {
    if(windowSurface_!=EGL_NO_SURFACE){eglDestroySurface(display_,windowSurface_);windowSurface_=EGL_NO_SURFACE;}
}
void EglRenderer::surface(ANativeWindow* window) {
    if(window_==window){if(window)ANativeWindow_release(window);return;}
    if(configured())current();
    discardWindow();
    if(window_)ANativeWindow_release(window_);
    window_=window;
    if(configured() && window_ && frameWidth_ && frameHeight_)present(frameWidth_,frameHeight_);
}
void EglRenderer::createWindow() {
    if(!window_ || windowSurface_!=EGL_NO_SURFACE)return;
    EGLint visual=0;eglGetConfigAttrib(display_,config_,EGL_NATIVE_VISUAL_ID,&visual);
    ANativeWindow_setBuffersGeometry(window_,0,0,visual);
    windowSurface_=eglCreateWindowSurface(display_,config_,window_,nullptr);
}
void EglRenderer::createProgram() {
    if(program_)return;
    const char* vertex="#version 300 es\nprecision highp float;out vec2 uv;void main(){vec2 p=vec2(float((gl_VertexID<<1)&2),float(gl_VertexID&2));uv=p;gl_Position=vec4(p*2.0-1.0,0.0,1.0);}";
    const char* fragment="#version 300 es\nprecision highp float;in vec2 uv;uniform sampler2D image;uniform vec2 crop;uniform bool flip;out vec4 color;void main(){vec2 p=vec2(uv.x,flip?1.0-uv.y:uv.y);color=vec4(texture(image,p*crop).rgb,1.0);}";
    GLuint vs=compile(GL_VERTEX_SHADER,vertex),fs=compile(GL_FRAGMENT_SHADER,fragment);
    program_=glCreateProgram();glAttachShader(program_,vs);glAttachShader(program_,fs);glLinkProgram(program_);glDeleteShader(vs);glDeleteShader(fs);
    GLint linked=0;glGetProgramiv(program_,GL_LINK_STATUS,&linked);
    if(!linked)throw std::runtime_error("The device could not link the game display shader");
    cropUniform_=glGetUniformLocation(program_,"crop");flipUniform_=glGetUniformLocation(program_,"flip");glGenVertexArrays(1,&vao_);
}
void EglRenderer::present(unsigned width,unsigned height) {
    if(!configured() || !width || !height || width>width_ || height>height_)throw std::runtime_error("The core submitted an invalid hardware frame");
    frameWidth_=width;frameHeight_=height;
    createWindow();if(windowSurface_==EGL_NO_SURFACE)return;
    GLsync ready=glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);glFlush();
    if(!ready)throw std::runtime_error("The graphics driver could not synchronize the game frame");
    if(!eglMakeCurrent(display_,windowSurface_,windowSurface_,presentation_)) {current();glDeleteSync(ready);discardWindow();return;}
    try {
        glWaitSync(ready,0,GL_TIMEOUT_IGNORED);glDeleteSync(ready);
        createProgram();eglSwapInterval(display_,0);
        EGLint w=0,h=0;eglQuerySurface(display_,windowSurface_,EGL_WIDTH,&w);eglQuerySurface(display_,windowSurface_,EGL_HEIGHT,&h);
        glBindFramebuffer(GL_FRAMEBUFFER,0);glViewport(0,0,w,h);glDisable(GL_SCISSOR_TEST);glDisable(GL_DEPTH_TEST);glDisable(GL_BLEND);glDisable(GL_CULL_FACE);
        glUseProgram(program_);glBindVertexArray(vao_);glActiveTexture(GL_TEXTURE0);glBindTexture(GL_TEXTURE_2D,texture_);
        glUniform2f(cropUniform_,float(width)/width_,float(height)/height_);glUniform1i(flipUniform_,bottomLeft_?0:1);
        glDrawArrays(GL_TRIANGLES,0,3);
        GLsync consumed=glFenceSync(GL_SYNC_GPU_COMMANDS_COMPLETE,0);glFlush();
        if(!consumed)throw std::runtime_error("The graphics driver could not synchronize the display");
        const bool presented=eglSwapBuffers(display_,windowSurface_)==EGL_TRUE;
        current();glWaitSync(consumed,0,GL_TIMEOUT_IGNORED);glDeleteSync(consumed);
        if(!presented)discardWindow();
    }catch(...) {current();throw;}
}
std::vector<int32_t> EglRenderer::preview() {
    if(!frameWidth_ || !frameHeight_)return {};
    current();
    GLint oldRead=0,oldPack=0,oldAlignment=0,oldRowLength=0,oldSkipRows=0,oldSkipPixels=0;
    glGetIntegerv(GL_READ_FRAMEBUFFER_BINDING,&oldRead);glGetIntegerv(GL_PIXEL_PACK_BUFFER_BINDING,&oldPack);
    glGetIntegerv(GL_PACK_ALIGNMENT,&oldAlignment);glGetIntegerv(GL_PACK_ROW_LENGTH,&oldRowLength);
    glGetIntegerv(GL_PACK_SKIP_ROWS,&oldSkipRows);glGetIntegerv(GL_PACK_SKIP_PIXELS,&oldSkipPixels);
    glBindFramebuffer(GL_READ_FRAMEBUFFER,framebuffer_);
    std::vector<uint32_t> pixels(size_t(frameWidth_)*frameHeight_);
    glBindBuffer(GL_PIXEL_PACK_BUFFER,0);glPixelStorei(GL_PACK_ALIGNMENT,4);glPixelStorei(GL_PACK_ROW_LENGTH,0);
    glPixelStorei(GL_PACK_SKIP_ROWS,0);glPixelStorei(GL_PACK_SKIP_PIXELS,0);
    glReadPixels(0,0,frameWidth_,frameHeight_,GL_RGBA,GL_UNSIGNED_BYTE,pixels.data());
    glBindFramebuffer(GL_READ_FRAMEBUFFER,oldRead);
    glBindBuffer(GL_PIXEL_PACK_BUFFER,oldPack);glPixelStorei(GL_PACK_ALIGNMENT,oldAlignment);glPixelStorei(GL_PACK_ROW_LENGTH,oldRowLength);
    glPixelStorei(GL_PACK_SKIP_ROWS,oldSkipRows);glPixelStorei(GL_PACK_SKIP_PIXELS,oldSkipPixels);
    const unsigned w=std::min(320u,frameWidth_),h=std::max(1u,frameHeight_*w/frameWidth_);
    std::vector<int32_t> result(2+size_t(w)*h);result[0]=w;result[1]=h;
    for(unsigned y=0;y<h;++y)for(unsigned x=0;x<w;++x) {
        const unsigned row=bottomLeft_?frameHeight_-1-y*frameHeight_/h:y*frameHeight_/h;
        const auto p=pixels[size_t(row)*frameWidth_+x*frameWidth_/w];
        result[2+size_t(y)*w+x]=static_cast<int32_t>(0xff000000u|((p&255)<<16)|(p&0xff00)|((p>>16)&255));
    }
    return result;
}
EglRenderer::~EglRenderer() {
    if(display_!=EGL_NO_DISPLAY) {
        if(presentation_!=EGL_NO_CONTEXT && offscreen_!=EGL_NO_SURFACE && eglMakeCurrent(display_,offscreen_,offscreen_,presentation_)) {if(program_)glDeleteProgram(program_);if(vao_)glDeleteVertexArrays(1,&vao_);}
        if(context_!=EGL_NO_CONTEXT && offscreen_!=EGL_NO_SURFACE && eglMakeCurrent(display_,offscreen_,offscreen_,context_)) {if(framebuffer_)glDeleteFramebuffers(1,&framebuffer_);if(texture_)glDeleteTextures(1,&texture_);if(depthBuffer_)glDeleteRenderbuffers(1,&depthBuffer_);}
        eglMakeCurrent(display_,EGL_NO_SURFACE,EGL_NO_SURFACE,EGL_NO_CONTEXT);discardWindow();
        if(offscreen_!=EGL_NO_SURFACE)eglDestroySurface(display_,offscreen_);
        if(presentation_!=EGL_NO_CONTEXT)eglDestroyContext(display_,presentation_);
        if(context_!=EGL_NO_CONTEXT)eglDestroyContext(display_,context_);
        eglTerminate(display_);
    }
    if(window_)ANativeWindow_release(window_);
}
