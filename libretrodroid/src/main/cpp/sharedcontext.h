#ifndef LIBRETRODROID_SHAREDCONTEXT_H
#define LIBRETRODROID_SHAREDCONTEXT_H

#include <EGL/egl.h>

namespace libretrodroid {

// Both contexts are used on the renderer thread and share its current surface.
class SharedContext {
public:
    SharedContext();
    ~SharedContext();
    enum class Target { Core, Frontend };

    class Scope {
    public:
        Scope(SharedContext* sharedContext, Target target);
        ~Scope();
        Scope(const Scope&) = delete;
        Scope& operator=(const Scope&) = delete;

    private:
        EGLDisplay display = EGL_NO_DISPLAY;
        EGLContext previousContext = EGL_NO_CONTEXT;
        EGLSurface drawSurface = EGL_NO_SURFACE;
        EGLSurface readSurface = EGL_NO_SURFACE;
    };

private:
    EGLDisplay display = EGL_NO_DISPLAY;
    EGLContext frontend = EGL_NO_CONTEXT;
    EGLContext core = EGL_NO_CONTEXT;
};

}
#endif
