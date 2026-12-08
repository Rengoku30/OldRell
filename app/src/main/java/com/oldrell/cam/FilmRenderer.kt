package com.oldrell.cam

import android.graphics.Bitmap
import android.graphics.SurfaceTexture
import android.opengl.GLES11Ext.GL_TEXTURE_EXTERNAL_OES
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.opengl.Matrix
import android.os.Handler
import android.os.Looper
import android.view.Surface
import androidx.camera.core.SurfaceRequest
import java.util.concurrent.Executor
import javax.microedition.khronos.egl.EGL10
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.abs

/**
 * Draws the camera feed through the film shader on the GLSurfaceView thread, and
 * hands the same frames to a [VideoRecorder] when recording.
 * Renders only when the camera delivers a frame (RENDERMODE_WHEN_DIRTY).
 */
class FilmRenderer(
    private val view: GLSurfaceView,
    private val onGlReady: () -> Unit,
) : GLSurfaceView.Renderer {

    @Volatile var look: Look = LOOKS[0]
    @Volatile var mirror = false
    @Volatile var fx = Fx()
    @Volatile var recorder: VideoRecorder? = null
    @Volatile private var extraRotation = 0

    private class Stream(val st: SurfaceTexture, val tex: Int, val w: Int, val h: Int, val gen: Int)

    private var gen = 0 // bumps on every new GL context
    private var stream: Stream? = null
    private var shader: Shader? = null
    private var viewW = 1
    private var viewH = 1
    private val stMatrix = FloatArray(16)
    private val texMatrix = FloatArray(16)
    private val startNs = System.nanoTime()
    private val main = Handler(Looper.getMainLooper())
    private val direct = Executor { it.run() }
    private var overlayTex = 0
    private var overlayVersion = -1

    init {
        view.setEGLContextClientVersion(2)
        // Recordable config, so the video encoder's surface can share this context.
        view.setEGLConfigChooser { egl, display ->
            val configs = arrayOfNulls<javax.microedition.khronos.egl.EGLConfig>(1)
            val n = IntArray(1)
            egl.eglChooseConfig(
                display, intArrayOf(
                    EGL10.EGL_RED_SIZE, 8, EGL10.EGL_GREEN_SIZE, 8, EGL10.EGL_BLUE_SIZE, 8,
                    EGL10.EGL_RENDERABLE_TYPE, 4 /* ES2 */, 0x3142 /* EGL_RECORDABLE_ANDROID */, 1, EGL10.EGL_NONE,
                ), configs, 1, n,
            )
            configs[0]!!
        }
        view.setRenderer(this)
        view.renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
    }

    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        gen++
        stream = null // old textures died with the old context
        overlayTex = 0
        overlayVersion = -1
        shader = Shader()
        glClearColor(0f, 0f, 0f, 1f)
        main.post(onGlReady)
    }

    override fun onSurfaceChanged(gl: GL10?, width: Int, height: Int) {
        viewW = width; viewH = height
    }

    override fun onDrawFrame(gl: GL10?) {
        glViewport(0, 0, viewW, viewH)
        glClear(GL_COLOR_BUFFER_BIT)
        val s = stream ?: return
        try {
            s.st.updateTexImage()
        } catch (e: RuntimeException) {
            return // surface being torn down while switching camera
        }
        s.st.getTransformMatrix(stMatrix)
        val t = ((System.nanoTime() - startNs) / 1e9f) % 100f
        val rec = recorder
        val ov = rec?.let { updateOverlay(it) } ?: 0
        val f = fx.copy(time = t, aspect = viewW.toFloat() / viewH, overlay = ov)
        buildTexMatrix(s, viewW, viewH)
        shader!!.draw(true, s.tex, texMatrix, look, f)
        if (rec != null) {
            rec.drawFrame(s.st.timestamp) { w, h ->
                glViewport(0, 0, w, h)
                buildTexMatrix(s, w, h)
                shader!!.draw(true, s.tex, texMatrix, look, f.copy(aspect = w.toFloat() / h))
            }
        }
    }

    /** Stop recording: the encoder surface belongs to this GL thread, so release it here. */
    fun stopRecording(after: () -> Unit) = view.queueEvent {
        recorder?.releaseGl()
        recorder = null
        after()
    }

    /** Uploads the recorder's date overlay (VCR text) when it changes. */
    private fun updateOverlay(rec: VideoRecorder): Int {
        val (bmp, version) = rec.overlay() ?: return 0
        if (version != overlayVersion) {
            if (overlayTex == 0) overlayTex = genTexture(GL_TEXTURE_2D)
            glBindTexture(GL_TEXTURE_2D, overlayTex)
            GLUtils.texImage2D(GL_TEXTURE_2D, 0, bmp, 0)
            overlayVersion = version
        }
        return overlayTex
    }

    /** CameraX asks for a surface: give it one backed by a fresh SurfaceTexture. */
    fun attach(req: SurfaceRequest) = view.queueEvent {
        val myGen = gen
        val tex = genTexture(GL_TEXTURE_EXTERNAL_OES)
        val st = SurfaceTexture(tex)
        st.setDefaultBufferSize(req.resolution.width, req.resolution.height)
        st.setOnFrameAvailableListener { view.requestRender() }
        val surface = Surface(st)
        val s = Stream(st, tex, req.resolution.width, req.resolution.height, myGen)
        stream = s
        // With a camera transform, the SurfaceTexture matrix already turns the sensor image
        // upright for the phone's natural (portrait) orientation; the activity is portrait-locked,
        // so nothing more is needed. Without one, apply CameraX's rotation ourselves.
        req.setTransformationInfoListener(direct) {
            extraRotation = if (it.hasCameraTransform()) 0 else it.rotationDegrees
        }
        req.provideSurface(surface, direct) {
            surface.release()
            view.queueEvent {
                if (stream === s) stream = null
                if (s.gen == gen) glDeleteTextures(1, intArrayOf(s.tex), 0)
                s.st.release()
            }
        }
    }

    /** view uv -> (centre crop, mirror) -> extra rotation -> SurfaceTexture matrix. */
    private fun buildTexMatrix(s: Stream, w: Int, h: Int) {
        // A 90-degree turn in the SurfaceTexture matrix shows up as m00 ~ 0.
        var swapped = abs(stMatrix[0]) < abs(stMatrix[1])
        if (extraRotation % 180 != 0) swapped = !swapped
        val (sx, sy) = cropScale(s.w, s.h, swapped, w, h)
        // A plain SurfaceTexture matrix carries GL's Y flip (determinant -1). A positive
        // determinant means the camera already mirrors the feed (some front cameras do),
        // so only flip again if that doesn't match what we want.
        val alreadyMirrored = stMatrix[0] * stMatrix[5] - stMatrix[4] * stMatrix[1] > 0
        val flipX = mirror != alreadyMirrored
        val m = FloatArray(16)
        Matrix.setIdentityM(m, 0)
        Matrix.translateM(m, 0, 0.5f, 0.5f, 0f)
        Matrix.rotateM(m, 0, extraRotation.toFloat(), 0f, 0f, 1f)
        Matrix.scaleM(m, 0, if (flipX) -sx else sx, sy, 1f)
        Matrix.translateM(m, 0, -0.5f, -0.5f, 0f)
        Matrix.multiplyMM(texMatrix, 0, stMatrix, 0, m, 0)
    }
}

/** Keeps a Bitmap alive with a version so GL threads know when to re-upload it. */
data class VersionedBitmap(val bitmap: Bitmap, val version: Int)
