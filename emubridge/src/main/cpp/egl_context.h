// One OpenGL ES 3 context for the whole emulation session. It lives on a 1x1 pbuffer
// whenever there is no window (app in background, rotation in progress), so the core's
// GL objects survive surface changes and context_reset is called exactly once.
#pragma once

#include <EGL/egl.h>

#include "libretro/libretro.h"

struct ANativeWindow;

namespace n64 {

class EglContext {
public:
    bool init();
    void destroy();
    bool attachWindow(ANativeWindow* window);  // takes its own reference
    void detachWindow();
    bool hasWindow() const { return window_ != EGL_NO_SURFACE; }
    bool swap();
    void surfaceSize(int& w, int& h) const;
    void setSwapInterval(int interval);

    // Used as retro_hw_render_callback::get_proc_address.
    static retro_proc_address_t procAddress(const char* name);

private:
    EGLDisplay display_ = EGL_NO_DISPLAY;
    EGLConfig config_ = nullptr;
    EGLContext context_ = EGL_NO_CONTEXT;
    EGLSurface pbuffer_ = EGL_NO_SURFACE;
    EGLSurface window_ = EGL_NO_SURFACE;
    ANativeWindow* nativeWindow_ = nullptr;
};

}  // namespace n64
