package com.swordfish.libretrodroid.session

import android.graphics.Bitmap
import android.opengl.GLES20
import androidx.graphics.opengl.egl.EGLManager
import com.swordfish.libretrodroid.LibretroDroid
import java.nio.ByteBuffer
import kotlin.math.roundToInt

internal object ScreenshotTaker {
    fun takeScreenshot(eglManager: EGLManager, maxWidth: Int, maxHeight: Int): Bitmap {
        require(maxWidth > 0 && maxHeight > 0)
        check(eglManager.makeCurrent(eglManager.defaultSurface))
        val aspectRatio = LibretroDroid.getAspectRatio()
        val width = minOf(maxWidth.toFloat(), maxHeight * aspectRatio).roundToInt().coerceIn(1, maxWidth)
        val height = minOf(maxHeight.toFloat(), maxWidth / aspectRatio).roundToInt().coerceIn(1, maxHeight)
        val texture = IntArray(1)
        val framebuffer = IntArray(1)
        GLES20.glGenTextures(1, texture, 0)
        GLES20.glBindTexture(GLES20.GL_TEXTURE_2D, texture[0])
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MIN_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexParameteri(GLES20.GL_TEXTURE_2D, GLES20.GL_TEXTURE_MAG_FILTER, GLES20.GL_LINEAR)
        GLES20.glTexImage2D(
            GLES20.GL_TEXTURE_2D, 0, GLES20.GL_RGBA, width, height, 0,
            GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, null,
        )
        GLES20.glGenFramebuffers(1, framebuffer, 0)
        GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, framebuffer[0])
        GLES20.glFramebufferTexture2D(
            GLES20.GL_FRAMEBUFFER, GLES20.GL_COLOR_ATTACHMENT0, GLES20.GL_TEXTURE_2D, texture[0], 0,
        )
        return try {
            check(GLES20.glCheckFramebufferStatus(GLES20.GL_FRAMEBUFFER) == GLES20.GL_FRAMEBUFFER_COMPLETE)
            LibretroDroid.renderScreenshot(framebuffer[0], width, height)
            val pixels = ByteBuffer.allocateDirect(width * height * 4)
            GLES20.glReadPixels(0, 0, width, height, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, pixels)
            val rows = IntArray(width * height)
            for (y in 0 until height) {
                for (x in 0 until width) {
                    val offset = (y * width + x) * 4
                    val red = pixels.get(offset).toInt() and 0xff
                    val green = pixels.get(offset + 1).toInt() and 0xff
                    val blue = pixels.get(offset + 2).toInt() and 0xff
                    rows[(height - y - 1) * width + x] = (0xff shl 24) or (red shl 16) or (green shl 8) or blue
                }
            }
            Bitmap.createBitmap(rows, width, height, Bitmap.Config.ARGB_8888)
        } finally {
            GLES20.glBindFramebuffer(GLES20.GL_FRAMEBUFFER, 0)
            GLES20.glDeleteFramebuffers(1, framebuffer, 0)
            GLES20.glDeleteTextures(1, texture, 0)
        }
    }

}
