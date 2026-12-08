package com.swordfish.libretrodroid.session

import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.view.Surface
import android.view.SurfaceView
import androidx.annotation.MainThread
import androidx.graphics.opengl.GLRenderer
import androidx.graphics.opengl.egl.EGLConfigAttributes
import androidx.graphics.opengl.egl.EGLManager
import androidx.graphics.opengl.egl.EGLSpec
import com.swordfish.libretrodroid.LibretroDroid
import com.swordfish.libretrodroid.RetroException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeout
import kotlin.time.Duration

internal class LibretroDroidRenderer(
    glesVersion: SessionConfig.GlesVersion,
    private val callbacks: LibretroDroid.NativeCallbacks,
    private val onError: (Throwable) -> Unit,
) {
    private val egl = EglSession(glesVersion)
    private val renderer = GLRenderer(
        eglSpecFactory = { egl },
        eglConfigFactory = { egl.chooseConfig(this) },
    )
    private var renderTarget: GLRenderer.RenderTarget? = null

    private var running = false
    private var framePending = false

    fun registerEGLContextCallback(callback: GLRenderer.EGLContextCallback) {
        renderer.registerEGLContextCallback(callback)
    }

    fun start() {
        renderer.start()
    }

    suspend fun <T> execute(timeout: Duration = Duration.INFINITE, action: () -> T): T {
        val result = CompletableDeferred<T>()
        renderer.execute {
            try {
                result.complete(action())
            } catch (error: Throwable) {
                if (error is RetroException) onError(error)
                result.completeExceptionally(error)
            }
        }
        return withTimeout(timeout) { result.await() }
    }

    fun send(action: () -> Unit) {
        renderer.execute {
            try {
                action()
            } catch (error: Throwable) {
                onError(error)
            }
        }
    }

    fun renderInitialFrame(manager: EGLManager) {
        val config = manager.eglConfig ?: return
        val surface = manager.eglSpec.eglCreatePBufferSurface(
            config,
            EGLConfigAttributes {
                EGL14.EGL_WIDTH to 1
                EGL14.EGL_HEIGHT to 1
            })

        try {
            manager.makeCurrent(surface)
            LibretroDroid.onSurfaceChanged(1, 1)
            LibretroDroid.step(callbacks)
        } finally {
            manager.makeCurrent(manager.defaultSurface)
            manager.eglSpec.eglDestroySurface(surface)
        }
    }

    @MainThread
    fun attach(view: SurfaceView) {
        check(renderTarget == null) { "Detach the previous view first" }
        renderTarget = renderer.attach(view, object : GLRenderer.RenderCallback {
            override fun onSurfaceCreated(spec: EGLSpec, config: EGLConfig, surface: Surface, width: Int, height: Int): EGLSurface? {
                return try {
                    LibretroDroid.onSurfaceChanged(width, height)
                    super.onSurfaceCreated(spec, config, surface, width, height)
                } catch (error: Throwable) {
                    onError(error)
                    null
                }
            }

            override fun onDrawFrame(eglManager: EGLManager) {
                if (renderTarget == null || !running) return
                try {
                    egl.swapRequested = LibretroDroid.step(callbacks)
                    requestFrame()
                } catch (error: Throwable) {
                    onError(error)
                }
            }
        })
        renderTarget?.requestRender()
    }

    @MainThread
    fun detach() {
        val oldTarget = renderTarget ?: return
        renderTarget = null
        oldTarget.detach(false)
    }

    fun resume() {
        LibretroDroid.resume()
        running = true
        requestFrame()
    }

    fun pause() {
        running = false
        LibretroDroid.pause()
    }

    @MainThread
    fun stop() {
        renderTarget = null
        renderer.stop(false)
    }

    private fun requestFrame() {
        if (!running || framePending) return
        framePending = true
        renderer.execute {
            framePending = false
            if (running) renderTarget?.requestRender()
        }
    }

    internal class EglSession(private val glesVersion: SessionConfig.GlesVersion) : EGLSpec by EGLSpec.V14 {

        var swapRequested = false

        override fun eglSwapBuffers(surface: EGLSurface): Boolean {
            if (!swapRequested) {
                return false
            }
            swapRequested = false
            return EGLSpec.V14.eglSwapBuffers(surface)
        }

        override fun eglCreateContext(config: EGLConfig): EGLContext {
            return EGL14.eglCreateContext(
                EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY),
                config,
                EGL14.EGL_NO_CONTEXT,
                intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, glesVersion.value, EGL14.EGL_NONE),
                0
            )
        }

        fun chooseConfig(eglManager: EGLManager): EGLConfig {
            val type = if (glesVersion == SessionConfig.GlesVersion.GLES_3) {
                EGLExt.EGL_OPENGL_ES3_BIT_KHR
            } else {
                EGL14.EGL_OPENGL_ES2_BIT
            }
            return eglManager.loadConfig(
                EGLConfigAttributes {
                    EGL14.EGL_RENDERABLE_TYPE to type
                    EGL14.EGL_SURFACE_TYPE to (EGL14.EGL_WINDOW_BIT or EGL14.EGL_PBUFFER_BIT)
                    EGL14.EGL_RED_SIZE to 8
                    EGL14.EGL_GREEN_SIZE to 8
                    EGL14.EGL_BLUE_SIZE to 8
                    EGL14.EGL_ALPHA_SIZE to 8
                }
            ) ?: error("No compatible EGL config")
        }
    }
}
