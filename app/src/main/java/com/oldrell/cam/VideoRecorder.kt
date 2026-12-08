package com.oldrell.cam

import android.annotation.SuppressLint
import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.media.MediaRecorder
import android.net.Uri
import android.opengl.EGL14
import android.opengl.EGLConfig
import android.opengl.EGLExt
import android.opengl.EGLSurface
import android.os.ParcelFileDescriptor
import android.provider.MediaStore
import android.util.Log
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.concurrent.thread

/**
 * Filtered video (roadmap G): the preview's GL thread draws each camera frame a second
 * time into the H.264 encoder's input surface; a mic thread feeds AAC. Both go into one
 * MP4 in Movies/OldRell. [vcrStamp] burns a camcorder-style date/time overlay into the frame.
 */
class VideoRecorder(
    private val ctx: Context,
    val width: Int,
    val height: Int,
    private val withAudio: Boolean,
    private val vcrStamp: Boolean,
) {
    private val video: MediaCodec
    private val inputSurface: android.view.Surface
    private val pfd: ParcelFileDescriptor
    private val muxer: MediaMuxer
    val uri: Uri
    private val lock = Object()
    private var videoTrack = -1
    private var audioTrack = -1
    private var muxerStarted = false
    @Volatile private var running = true
    @Volatile private var firstVideoNs = -1L
    @Volatile private var firstFrameClockNs = 0L
    private var eglSurface: EGLSurface? = null
    private var audio: MediaCodec? = null
    private var audioThread: Thread? = null
    private val startWall = System.currentTimeMillis()
    private var overlay: VersionedBitmap? = null
    private var overlaySecond = -1L

    init {
        val name = "OLDRELL_" + SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date()) + ".mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, name)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.RELATIVE_PATH, "Movies/OldRell")
            put(MediaStore.Video.Media.IS_PENDING, 1)
        }
        uri = ctx.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
            ?: error("can't create video file")
        pfd = ctx.contentResolver.openFileDescriptor(uri, "rw") ?: error("can't open video file")
        muxer = MediaMuxer(pfd.fileDescriptor, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

        val fmt = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, 12_000_000)
            setInteger(MediaFormat.KEY_FRAME_RATE, 30)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }
        video = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        video.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        inputSurface = video.createInputSurface()
        video.start()
        thread(name = "video-drain") { drain(video, isVideo = true) }
        if (withAudio) startAudio()
    }

    /** Called on the GL thread with the preview's context current. */
    fun drawFrame(timestampNs: Long, draw: (Int, Int) -> Unit) {
        if (!running) return
        val display = EGL14.eglGetCurrentDisplay()
        val prevDraw = EGL14.eglGetCurrentSurface(EGL14.EGL_DRAW)
        val prevRead = EGL14.eglGetCurrentSurface(EGL14.EGL_READ)
        val context = EGL14.eglGetCurrentContext()
        val surf = eglSurface ?: createEglSurface(display, context).also { eglSurface = it }
        EGL14.eglMakeCurrent(display, surf, surf, context)
        draw(width, height)
        if (firstVideoNs < 0) { firstVideoNs = timestampNs; firstFrameClockNs = System.nanoTime() }
        EGLExt.eglPresentationTimeANDROID(display, surf, timestampNs)
        EGL14.eglSwapBuffers(display, surf)
        EGL14.eglMakeCurrent(display, prevDraw, prevRead, context)
    }

    private fun createEglSurface(display: android.opengl.EGLDisplay, context: android.opengl.EGLContext): EGLSurface {
        val id = IntArray(1)
        EGL14.eglQueryContext(display, context, EGL14.EGL_CONFIG_ID, id, 0)
        val configs = arrayOfNulls<EGLConfig>(1)
        val n = IntArray(1)
        EGL14.eglChooseConfig(display, intArrayOf(EGL14.EGL_CONFIG_ID, id[0], EGL14.EGL_NONE), 0, configs, 0, 1, n, 0)
        return EGL14.eglCreateWindowSurface(display, configs[0], inputSurface, intArrayOf(EGL14.EGL_NONE), 0)
    }

    /** GL thread: drop the encoder surface. */
    fun releaseGl() {
        eglSurface?.let { EGL14.eglDestroySurface(EGL14.eglGetCurrentDisplay(), it) }
        eglSurface = null
    }

    /** Camcorder-style overlay: "▶ REC" style date + running time, redrawn once a second. */
    fun overlay(): VersionedBitmap? {
        if (!vcrStamp) return null
        val sec = (System.currentTimeMillis() - startWall) / 1000
        if (sec != overlaySecond) {
            overlaySecond = sec
            val bw = 960
            val bh = (bw * height.toFloat() / width).toInt()
            val b = overlay?.bitmap?.takeIf { it.width == bw && it.height == bh }
                ?: Bitmap.createBitmap(bw, bh, Bitmap.Config.ARGB_8888)
            b.eraseColor(Color.TRANSPARENT)
            val c = Canvas(b)
            val p = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = Color.WHITE
                textSize = bw * 0.045f
                typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
                setShadowLayer(4f, 2f, 2f, Color.BLACK)
            }
            val now = Date(startWall + sec * 1000)
            c.drawText("PLAY ▶", bw * 0.06f, bh * 0.09f, p)
            c.drawText(String.format(Locale.US, "%d:%02d:%02d", sec / 3600, sec / 60 % 60, sec % 60), bw * 0.7f, bh * 0.09f, p)
            c.drawText(SimpleDateFormat("hh:mm a", Locale.US).format(now), bw * 0.06f, bh * 0.88f, p)
            c.drawText(SimpleDateFormat("MMM. dd yyyy", Locale.US).format(now).uppercase(), bw * 0.06f, bh * 0.95f, p)
            overlay = VersionedBitmap(b, sec.toInt())
        }
        return overlay
    }

    @SuppressLint("MissingPermission") // only constructed with audio after RECORD_AUDIO is granted
    private fun startAudio() {
        val rate = 44100
        val fmt = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, 1).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 128_000)
        }
        val enc = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        enc.configure(fmt, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
        enc.start()
        audio = enc
        val minBuf = AudioRecord.getMinBufferSize(rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
        val rec = AudioRecord(MediaRecorder.AudioSource.CAMCORDER, rate, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, minBuf * 4)
        audioThread = thread(name = "audio-in") {
            rec.startRecording()
            val startNs = System.nanoTime()
            var samples = 0L
            val buf = ByteArray(minBuf)
            while (running) {
                // Take the encoder buffer first and read only what fits: its capacity can be
                // smaller than the mic buffer, and reading first would drop audio when none is free.
                val i = enc.dequeueInputBuffer(10_000)
                if (i < 0) continue
                val dst = enc.getInputBuffer(i)!!
                dst.clear()
                val n = rec.read(buf, 0, minOf(buf.size, dst.capacity()) and 1.inv())
                if (n <= 0) { enc.queueInputBuffer(i, 0, 0, (startNs + samples * 1_000_000_000L / rate) / 1000, 0); continue }
                dst.put(buf, 0, n)
                // Audio time comes from the sample count, anchored to the shared nanoTime clock.
                val ptsNs = startNs + samples * 1_000_000_000L / rate
                samples += n / 2
                enc.queueInputBuffer(i, 0, n, ptsNs / 1000, 0)
            }
            rec.stop(); rec.release()
            val i = enc.dequeueInputBuffer(10_000)
            if (i >= 0) enc.queueInputBuffer(i, 0, 0, (startNs + samples * 1_000_000_000L / rate) / 1000, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
        }
        thread(name = "audio-drain") { drain(enc, isVideo = false) }
    }

    private fun drain(codec: MediaCodec, isVideo: Boolean) {
        val info = MediaCodec.BufferInfo()
        while (true) {
            val i = codec.dequeueOutputBuffer(info, 10_000)
            when {
                i == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> synchronized(lock) {
                    if (isVideo) videoTrack = muxer.addTrack(codec.outputFormat) else audioTrack = muxer.addTrack(codec.outputFormat)
                    if (videoTrack >= 0 && (audioTrack >= 0 || !withAudio)) { muxer.start(); muxerStarted = true; lock.notifyAll() }
                }
                i >= 0 -> {
                    val eos = info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0
                    if (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG != 0) info.size = 0
                    if (info.size > 0) synchronized(lock) {
                        while (!muxerStarted && running) lock.wait(50)
                        // Camera timestamps may use a different clock than System.nanoTime, so each
                        // stream is rebased to the moment the first video frame was drawn.
                        val base = if (isVideo) firstVideoNs / 1000 else firstFrameClockNs / 1000
                        if (muxerStarted && firstVideoNs > 0 && info.presentationTimeUs >= base) {
                            info.presentationTimeUs -= base
                            muxer.writeSampleData(if (isVideo) videoTrack else audioTrack, codec.getOutputBuffer(i)!!, info)
                        }
                    }
                    codec.releaseOutputBuffer(i, false)
                    if (eos) break
                }
            }
        }
        codec.stop(); codec.release()
        if (isVideo) inputSurface.release()
        synchronized(lock) { finishedTracks++; lock.notifyAll() }
    }

    private var finishedTracks = 0

    /** Stop and publish the file. Call after [releaseGl]. Blocks; run off the main thread. */
    fun finish(): Uri? {
        running = false
        video.signalEndOfInputStream()
        audioThread?.join()
        val expected = if (withAudio) 2 else 1
        synchronized(lock) {
            val deadline = System.currentTimeMillis() + 5000
            while (finishedTracks < expected && System.currentTimeMillis() < deadline) lock.wait(100)
        }
        return try {
            if (muxerStarted) muxer.stop()
            muxer.release()
            pfd.close()
            if (!muxerStarted) throw IllegalStateException("no frames recorded")
            ctx.contentResolver.update(uri, ContentValues().apply { put(MediaStore.Video.Media.IS_PENDING, 0) }, null, null)
            uri
        } catch (e: Exception) {
            Log.e("VideoRecorder", "finish failed", e)
            ctx.contentResolver.delete(uri, null, null)
            null
        }
    }
}
