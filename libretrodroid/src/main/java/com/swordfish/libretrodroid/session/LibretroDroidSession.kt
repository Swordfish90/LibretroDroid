package com.swordfish.libretrodroid.session

import android.graphics.Bitmap
import android.graphics.RectF
import android.view.SurfaceView
import androidx.annotation.MainThread
import androidx.graphics.opengl.GLRenderer
import androidx.graphics.opengl.egl.EGLManager
import com.swordfish.libretrodroid.Controller
import com.swordfish.libretrodroid.DetachedVirtualFile
import com.swordfish.libretrodroid.KtUtils.awaitUninterruptibly
import com.swordfish.libretrodroid.KtUtils.runOnUIThread
import com.swordfish.libretrodroid.LibretroDroid
import com.swordfish.libretrodroid.RumbleEvent
import com.swordfish.libretrodroid.ShaderConfig
import com.swordfish.libretrodroid.Variable
import com.swordfish.libretrodroid.ViewportAlignment
import com.swordfish.libretrodroid.toNativeShader
import kotlinx.coroutines.channels.BufferOverflow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CountDownLatch
import kotlin.properties.Delegates

object LibretroDroidSession {
    private lateinit var config: SessionConfig
    private var teardown = CountDownLatch(1)
    private val mutableState = MutableStateFlow<SessionState>(SessionState.Closed)
    private val rumble = MutableSharedFlow<RumbleEvent>(
        extraBufferCapacity = 16,
        onBufferOverflow = BufferOverflow.DROP_OLDEST
    )
    val rumbleEvents = rumble.asSharedFlow()
    val state = mutableState.asStateFlow()

    private val callbacks = LibretroDroid.NativeCallbacks { port, weak, strong ->
        rumble.tryEmit(RumbleEvent(port, weak, strong))
    }
    @Volatile private var activeRenderer: LibretroDroidRenderer? = null

    private lateinit var eglManager: EGLManager

    var audioEnabled: Boolean by Delegates.observable(true) { _, _, value ->
        send { LibretroDroid.setAudioEnabled(value) }
    }

    var frameSpeed: Int by Delegates.observable(1) { _, _, value ->
        send { LibretroDroid.setFrameSpeed(value) }
    }

    var shader: ShaderConfig by Delegates.observable(ShaderConfig.Default) { _, _, value ->
        send { LibretroDroid.setShaderConfig(value.toNativeShader()) }
    }

    var viewport: RectF by Delegates.observable(RectF(0f, 0f, 1f, 1f)) { _, _, value ->
        val rect = RectF(value)
        send { LibretroDroid.setViewport(rect.left, rect.top, rect.width(), rect.height()) }
    }

    var viewportAlignment: ViewportAlignment by Delegates.observable(ViewportAlignment.CENTER) { _, _, value ->
        send { LibretroDroid.setViewportAlignment(value.value) }
    }

    @MainThread
    fun create(
        config: SessionConfig,
        initialSram: ByteArray? = null,
        initialState: InitialState? = null
    ) {
        check(activeRenderer == null) { "A session is already active" }
        this.config = config

        teardown = CountDownLatch(1)
        audioEnabled = true
        frameSpeed = 1
        shader = config.shader
        viewport = RectF(0f, 0f, 1f, 1f)
        viewportAlignment = config.viewportAlignment

        mutableState.value = SessionState.Initializing

        val renderer = LibretroDroidRenderer(config.glesVersion, callbacks, ::fail)
        renderer.registerEGLContextCallback(object : GLRenderer.EGLContextCallback {
            override fun onEGLContextCreated(eglManager: EGLManager) {
                LibretroDroidSession.eglManager = eglManager
                try {
                    eglManager.makeCurrent(eglManager.defaultSurface)
                    initialize(eglManager, initialSram, initialState)
                    mutableState.value = SessionState.Ready
                } catch (error: Throwable) {
                    fail(error)
                }
            }

            override fun onEGLContextDestroyed(eglManager: EGLManager) {
                try {
                    eglManager.makeCurrent(eglManager.defaultSurface)
                    LibretroDroid.destroy()
                } catch (error: Throwable) {
                    fail(error)
                } finally {
                    teardown.countDown()
                }
            }
        })
        activeRenderer = renderer
        activeRenderer?.start()
    }

    @MainThread
    fun destroy() {
        val currentRenderer = activeRenderer ?: return
        currentRenderer.stop()
        teardown.awaitUninterruptibly()
        activeRenderer = null
        mutableState.value = SessionState.Closed
    }

    @MainThread
    fun attach(view: SurfaceView) {
        activeRenderer?.attach(view)
    }

    @MainThread
    fun detach() {
        activeRenderer?.detach()
    }

    fun start() {
        send { activeRenderer?.resume() }
    }

    fun stop() {
        send { activeRenderer?.pause() }
    }

    suspend fun takeScreenshot(maxWidth: Int, maxHeight: Int): Bitmap {
        return execute { ScreenshotTaker.takeScreenshot(eglManager, maxWidth, maxHeight) }
    }

    suspend fun serializeState(): ByteArray {
        return execute { LibretroDroid.serializeState() }
    }

    suspend fun unserializeState(data: ByteArray): Boolean {
        return execute { LibretroDroid.unserializeState(data) }
    }

    suspend fun serializeSRAM(): ByteArray {
        return execute { LibretroDroid.serializeSRAM() }
    }

    suspend fun unserializeSRAM(data: ByteArray): Boolean {
        return execute { LibretroDroid.unserializeSRAM(data) }
    }

    suspend fun setCheat(index: Int, enabled: Boolean, code: String) {
        execute { LibretroDroid.setCheat(index, enabled, code) }
    }

    suspend fun reset() {
        execute { LibretroDroid.reset() }
    }

    suspend fun getControllers(): Array<Array<Controller>> {
        return execute { LibretroDroid.getControllers() }
    }

    suspend fun setControllerType(port: Int, type: Int) {
        execute { LibretroDroid.setControllerType(port, type) }
    }

    suspend fun getVariables(): Array<Variable> {
        return execute { LibretroDroid.getVariables() }
    }

    suspend fun updateVariables(vararg variables: Variable) {
        execute { variables.forEach { LibretroDroid.updateVariable(it) } }
    }

    suspend fun getAvailableDisks(): Int {
        return execute { LibretroDroid.availableDisks() }
    }

    suspend fun getCurrentDisk(): Int {
        return execute { LibretroDroid.currentDisk() }
    }

    suspend fun changeDisk(index: Int) {
        execute { LibretroDroid.changeDisk(index) }
    }

    fun sendKeyEvent(action: Int, keyCode: Int, port: Int = 0) {
        send { LibretroDroid.onKeyEvent(port, action, keyCode) }
    }

    fun sendMotionEvent(source: Int, xAxis: Float, yAxis: Float, port: Int = 0) {
        send { LibretroDroid.onMotionEvent(port, source, xAxis, yAxis) }
    }

    fun sendTouchEvent(x: Float, y: Float) {
        send { LibretroDroid.onTouchEvent(x, y) }
    }

    private fun send(action: () -> Unit) {
        activeRenderer?.send(action = action)
    }

    private suspend fun <T> execute(action: () -> T): T {
        return activeRenderer!!.execute(action = action)
    }

    private fun fail(error: Throwable) {
        val current = mutableState.value
        if (current is SessionState.Failed) return

        mutableState.value = SessionState.Failed(error)

        val failedRenderer = activeRenderer
        runOnUIThread {
            if (activeRenderer === failedRenderer) failedRenderer?.stop()
        }
    }

    private fun initialize(manager: EGLManager, initialSram: ByteArray? = null, initialState: InitialState? = null) {
        LibretroDroid.create(
            config.glesVersion.value,
            config.coreFilePath,
            config.systemDirectory,
            config.savesDirectory,
            config.variables,
            config.shader.toNativeShader(),
            config.refreshRate,
            config.preferLowLatencyAudio,
            config.game is SessionConfig.GameSource.VirtualFiles,
            config.enableMicrophone,
            false,
            config.immersiveMode,
            config.language,
        )

        LibretroDroid.setAudioEnabled(audioEnabled)
        LibretroDroid.setFrameSpeed(frameSpeed)
        LibretroDroid.setViewport(viewport.left, viewport.top, viewport.width(), viewport.height())
        LibretroDroid.setRumbleEnabled(config.rumbleEventsEnabled)
        LibretroDroid.setViewportAlignment(viewportAlignment.value)

        when (val game = config.game) {
            is SessionConfig.GameSource.Path -> LibretroDroid.loadGameFromPath(game.path)
            is SessionConfig.GameSource.Bytes -> LibretroDroid.loadGameFromBytes(game.bytes)
            is SessionConfig.GameSource.VirtualFiles -> LibretroDroid.loadGameFromVirtualFiles(
                game.files.map { DetachedVirtualFile(it.virtualPath, it.fileDescriptor.detachFd()) }
            )
        }

        initialSram?.let { LibretroDroid.unserializeSRAM(it) }

        LibretroDroid.onContextCreated()

        initialState?.let { state ->
            activeRenderer?.renderInitialFrame(manager)
            if (LibretroDroid.availableDisks() > 1 && LibretroDroid.currentDisk() != state.diskIndex) {
                LibretroDroid.changeDisk(state.diskIndex)
            }

            for (attempt in 0 until 4) {
                Thread.sleep(state.restoreDelayMillis)
                if (LibretroDroid.unserializeState(state.data)) {
                    break
                }
            }
        }
    }

    const val MOTION_SOURCE_DPAD = LibretroDroid.MOTION_SOURCE_DPAD
    const val MOTION_SOURCE_ANALOG_LEFT = LibretroDroid.MOTION_SOURCE_ANALOG_LEFT
    const val MOTION_SOURCE_ANALOG_RIGHT = LibretroDroid.MOTION_SOURCE_ANALOG_RIGHT
    const val MOTION_SOURCE_POINTER = LibretroDroid.MOTION_SOURCE_POINTER
    const val ERROR_LOAD_LIBRARY = LibretroDroid.ERROR_LOAD_LIBRARY
    const val ERROR_LOAD_GAME = LibretroDroid.ERROR_LOAD_GAME
    const val ERROR_GL_NOT_COMPATIBLE = LibretroDroid.ERROR_GL_NOT_COMPATIBLE
    const val ERROR_SERIALIZATION = LibretroDroid.ERROR_SERIALIZATION
    const val ERROR_CHEAT = LibretroDroid.ERROR_CHEAT
    const val ERROR_GENERIC = LibretroDroid.ERROR_GENERIC
}
