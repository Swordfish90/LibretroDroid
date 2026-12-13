#include "sharedcontext.h"
#include "log.h"

#include <stdexcept>

namespace libretrodroid {

SharedContext::SharedContext() {
    display = eglGetCurrentDisplay();
    frontend = eglGetCurrentContext();
    EGLint configId, version, count;
    EGLConfig config;
    if (display == EGL_NO_DISPLAY || frontend == EGL_NO_CONTEXT ||
        !eglQueryContext(display, frontend, EGL_CONFIG_ID, &configId) ||
        !eglQueryContext(display, frontend, EGL_CONTEXT_CLIENT_VERSION, &version)) {
        throw std::runtime_error("Cannot query the frontend EGL context");
    }
    const EGLint configAttributes[] = {EGL_CONFIG_ID, configId, EGL_NONE};
    auto result = eglChooseConfig(display, configAttributes, &config, 1, &count);
    if (!result || count != 1) {
        throw std::runtime_error("Cannot find the frontend EGL configuration");
    }
    const EGLint contextAttributes[] = {EGL_CONTEXT_CLIENT_VERSION, version, EGL_NONE};
    core = eglCreateContext(display, config, frontend, contextAttributes);
    if (core == EGL_NO_CONTEXT) {
        throw std::runtime_error("Cannot create the shared EGL context");
    }
}

SharedContext::~SharedContext() {
    if (core != EGL_NO_CONTEXT) {
        eglDestroyContext(display, core);
    }
}

SharedContext::Scope::Scope(SharedContext* sharedContext, Target target) {
    if (!sharedContext) return;
    display = eglGetCurrentDisplay();
    previousContext = eglGetCurrentContext();
    drawSurface = eglGetCurrentSurface(EGL_DRAW);
    readSurface = eglGetCurrentSurface(EGL_READ);
    EGLContext nextContext = target == Target::Core ? sharedContext->core : sharedContext->frontend;
    if (previousContext != nextContext &&
        !eglMakeCurrent(sharedContext->display, drawSurface, readSurface, nextContext)) {
        LOGE("Cannot switch to %s EGL context: 0x%x",target == Target::Core ? "core" : "frontend", eglGetError());
    }
}

SharedContext::Scope::~Scope() {
    if (display != EGL_NO_DISPLAY &&
        (eglGetCurrentContext() != previousContext ||
         eglGetCurrentSurface(EGL_DRAW) != drawSurface ||
         eglGetCurrentSurface(EGL_READ) != readSurface) &&
        !eglMakeCurrent(display, drawSurface, readSurface, previousContext)) {
        LOGE("Cannot restore EGL context");
    }
}

} // namespace libretrodroid
