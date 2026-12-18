#include "egl_context.h"

#include <android/native_window.h>
#include <dlfcn.h>

#include "log.h"

#ifndef EGL_OPENGL_ES3_BIT_KHR
#define EGL_OPENGL_ES3_BIT_KHR 0x00000040
#endif

namespace n64 {

bool EglContext::init() {
    display_ = eglGetDisplay(EGL_DEFAULT_DISPLAY);
    if (display_ == EGL_NO_DISPLAY || !eglInitialize(display_, nullptr, nullptr)) {
        LOGE("eglInitialize failed");
        return false;
    }
    const EGLint attrs[] = {EGL_RENDERABLE_TYPE, EGL_OPENGL_ES3_BIT_KHR,
                            EGL_SURFACE_TYPE, EGL_WINDOW_BIT | EGL_PBUFFER_BIT,
                            EGL_RED_SIZE, 8, EGL_GREEN_SIZE, 8, EGL_BLUE_SIZE, 8, EGL_ALPHA_SIZE, 8,
                            EGL_DEPTH_SIZE, 0, EGL_STENCIL_SIZE, 0, EGL_NONE};
    EGLint n = 0;
    if (!eglChooseConfig(display_, attrs, &config_, 1, &n) || n < 1) {
        LOGE("no RGBA8888 OpenGL ES 3 EGL config");
        return false;
    }
    const EGLint ctxAttrs[] = {EGL_CONTEXT_CLIENT_VERSION, 3, EGL_NONE};
    context_ = eglCreateContext(display_, config_, EGL_NO_CONTEXT, ctxAttrs);
    if (context_ == EGL_NO_CONTEXT) {
        LOGE("eglCreateContext(ES3) failed: 0x%x", eglGetError());
        return false;
    }
    const EGLint pbAttrs[] = {EGL_WIDTH, 1, EGL_HEIGHT, 1, EGL_NONE};
    pbuffer_ = eglCreatePbufferSurface(display_, config_, pbAttrs);
    if (pbuffer_ == EGL_NO_SURFACE || !eglMakeCurrent(display_, pbuffer_, pbuffer_, context_)) {
        LOGE("pbuffer make-current failed: 0x%x", eglGetError());
        return false;
    }
    return true;
}

void EglContext::destroy() {
    if (display_ == EGL_NO_DISPLAY) return;
    detachWindow();
    eglMakeCurrent(display_, EGL_NO_SURFACE, EGL_NO_SURFACE, EGL_NO_CONTEXT);
    if (pbuffer_ != EGL_NO_SURFACE) eglDestroySurface(display_, pbuffer_);
    if (context_ != EGL_NO_CONTEXT) eglDestroyContext(display_, context_);
    eglTerminate(display_);
    display_ = EGL_NO_DISPLAY;
    context_ = EGL_NO_CONTEXT;
    pbuffer_ = EGL_NO_SURFACE;
}

bool EglContext::attachWindow(ANativeWindow* window) {
    if (window && window == nativeWindow_ && window_ != EGL_NO_SURFACE) return true;  // already attached
    detachWindow();
    if (!window) return false;
    ANativeWindow_acquire(window);
    nativeWindow_ = window;
    window_ = eglCreateWindowSurface(display_, config_, window, nullptr);
    if (window_ == EGL_NO_SURFACE || !eglMakeCurrent(display_, window_, window_, context_)) {
        LOGE("window surface failed: 0x%x", eglGetError());
        detachWindow();
        return false;
    }
    return true;
}

void EglContext::detachWindow() {
    if (display_ != EGL_NO_DISPLAY) eglMakeCurrent(display_, pbuffer_, pbuffer_, context_);
    if (window_ != EGL_NO_SURFACE) eglDestroySurface(display_, window_);
    window_ = EGL_NO_SURFACE;
    if (nativeWindow_) ANativeWindow_release(nativeWindow_);
    nativeWindow_ = nullptr;
}

bool EglContext::swap() {
    if (window_ == EGL_NO_SURFACE) return false;
    if (!eglSwapBuffers(display_, window_)) {
        EGLint err = eglGetError();
        LOGW("eglSwapBuffers failed: 0x%x", err);
        if (err == EGL_BAD_SURFACE || err == EGL_BAD_NATIVE_WINDOW) detachWindow();
        return false;
    }
    return true;
}

void EglContext::surfaceSize(int& w, int& h) const {
    w = h = 0;
    if (window_ == EGL_NO_SURFACE) return;
    eglQuerySurface(display_, window_, EGL_WIDTH, &w);
    eglQuerySurface(display_, window_, EGL_HEIGHT, &h);
}

void EglContext::setSwapInterval(int interval) {
    if (display_ != EGL_NO_DISPLAY) eglSwapInterval(display_, interval);
}

retro_proc_address_t EglContext::procAddress(const char* name) {
    // Core GLES entry points are not guaranteed through eglGetProcAddress on older
    // Android versions, so fall back to the GLES library itself.
    static void* gles = dlopen("libGLESv3.so", RTLD_NOW | RTLD_LOCAL);
    if (gles) {
        if (void* p = dlsym(gles, name)) return reinterpret_cast<retro_proc_address_t>(p);
    }
    return reinterpret_cast<retro_proc_address_t>(eglGetProcAddress(name));
}

}  // namespace n64
