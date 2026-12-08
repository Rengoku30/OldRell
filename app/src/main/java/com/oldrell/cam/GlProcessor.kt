package com.oldrell.cam

import android.graphics.Bitmap
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLContext
import android.opengl.EGLDisplay
import android.opengl.EGLSurface
import android.opengl.GLES20.*
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.HandlerThread
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max

/**
 * Runs the film shader over full-size bitmaps on its own thread and GL context
 * (roadmap F1), so the live preview never pauses while a photo develops.
 * Jobs run one at a time in submission order.
 */
class GlProcessor {
    private companion object { const val STRIP = 256 }
    private val thread = HandlerThread("film-processor").apply { start() }
    private val handler = Handler(thread.looper)
    private lateinit var display: EGLDisplay
    private lateinit var context: EGLContext
    private lateinit var surface: EGLSurface
    private lateinit var shader: Shader
    private var maxTex = 4096
    private val identity = FloatArray(16).also { Matrix.setIdentityM(it, 0) }

    private var ready = false
    private var readBuf: ByteBuffer? = null
    // Free the GL context and the readback buffer once shooting pauses: the driver keeps a
    // full-size texture pooled per context (~30 MB) and the direct buffer is another ~32 MB.
    private val idle = Runnable { teardown() }

    private fun setup() {
        display = EGL14.eglGetDisplay(EGL14.EGL_DEFAULT_DISPLAY)
        val v = IntArray(2)
        EGL14.eglInitialize(display, v, 0, v, 1)
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        EGL14.eglChooseConfig(
            display, intArrayOf(
                EGL14.EGL_RED_SIZE, 8, EGL14.EGL_GREEN_SIZE, 8, EGL14.EGL_BLUE_SIZE, 8, EGL14.EGL_ALPHA_SIZE, 8,
                EGL14.EGL_RENDERABLE_TYPE, EGL14.EGL_OPENGL_ES2_BIT, EGL14.EGL_SURFACE_TYPE, EGL14.EGL_PBUFFER_BIT,
                EGL14.EGL_NONE,
            ), 0, configs, 0, 1, n, 0,
        )
        context = EGL14.eglCreateContext(
            display, configs[0], EGL14.EGL_NO_CONTEXT,
            intArrayOf(EGL14.EGL_CONTEXT_CLIENT_VERSION, 2, EGL14.EGL_NONE), 0,
        )
        surface = EGL14.eglCreatePbufferSurface(display, configs[0], intArrayOf(EGL14.EGL_WIDTH, 1, EGL14.EGL_HEIGHT, 1, EGL14.EGL_NONE), 0)
        EGL14.eglMakeCurrent(display, surface, surface, context)
        shader = Shader()
        maxTex = IntArray(1).also { glGetIntegerv(GL_MAX_TEXTURE_SIZE, it, 0) }[0]
        ready = true
    }

    private fun teardown() {
        if (!ready) return
        EGL14.eglMakeCurrent(display, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_SURFACE, EGL14.EGL_NO_CONTEXT)
        EGL14.eglDestroySurface(display, surface)
        EGL14.eglDestroyContext(display, context)
        ready = false
        readBuf = null
        android.util.Log.i("GlProcessor", "idle: released GL context")
        // ponytail: a GC hint is the only way to return a direct buffer promptly; fine at idle.
        Runtime.getRuntime().gc()
    }

    /** Applies [look] to an upright photo; [done] gets a new bitmap or null, on the processor thread. */
    fun process(src: Bitmap, look: Look, fx: Fx, done: (Bitmap?) -> Unit) {
        handler.post {
            handler.removeCallbacks(idle)
            val out = try {
                if (!ready) setup()
                render(src, look, fx)
            } catch (e: Throwable) {
                android.util.Log.e("GlProcessor", "process failed", e); null
            }
            handler.postDelayed(idle, 10_000)
            done(out)
        }
    }

    fun release() {
        handler.post { handler.removeCallbacks(idle); teardown() }
        thread.quitSafely()
    }

    private fun render(input: Bitmap, look: Look, fx: Fx): Bitmap {
        val src = if (max(input.width, input.height) > maxTex) {
            val k = maxTex.toFloat() / max(input.width, input.height)
            Bitmap.createScaledBitmap(input, (input.width * k).toInt(), (input.height * k).toInt(), true)
        } else input
        val w = src.width
        val h = src.height
        val inTex = genTexture(GL_TEXTURE_2D)
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, src, 0)
        if (src !== input) src.recycle()
        // Render the output in horizontal strips through a small FBO: a full-size output
        // texture would be another ~32 MB that the Mali driver keeps pooled after we free it.
        // The shader works only in vUv (image) space, so strips join without seams.
        val strip = minOf(STRIP, h)
        val outTex = genTexture(GL_TEXTURE_2D)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, w, strip, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        val fbo = IntArray(1).also { glGenFramebuffers(1, it, 0) }[0]
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, outTex, 0)
        try {
            check(glCheckFramebufferStatus(GL_FRAMEBUFFER) == GL_FRAMEBUFFER_COMPLETE) { "FBO incomplete" }
            val buf = readBuf?.takeIf { it.capacity() >= w * h * 4 }
                ?: ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder()).also { readBuf = it }
            val f = fx.copy(flipFx = true, aspect = w.toFloat() / h)
            var y0 = 0
            while (y0 < h) {
                val rows = minOf(strip, h - y0)
                // Viewport shifted down by y0: FBO row j shows image row y0 + j.
                // Bitmap row 0 is uploaded at t=0 and lands on image row 0, which glReadPixels
                // returns first, so the assembled readback is already upright.
                glViewport(0, -y0, w, h)
                shader.draw(false, inTex, identity, look, f)
                buf.position(y0 * w * 4)
                glReadPixels(0, 0, w, rows, GL_RGBA, GL_UNSIGNED_BYTE, buf.slice())
                y0 += rows
            }
            val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            buf.position(0); buf.limit(w * h * 4)
            out.copyPixelsFromBuffer(buf)
            buf.clear()
            return out
        } finally {
            glBindFramebuffer(GL_FRAMEBUFFER, 0)
            glDeleteFramebuffers(1, intArrayOf(fbo), 0)
            glDeleteTextures(2, intArrayOf(inTex, outTex), 0)
        }
    }
}
