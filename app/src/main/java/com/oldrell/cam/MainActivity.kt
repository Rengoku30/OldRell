package com.oldrell.cam

import android.Manifest
import android.app.AlertDialog
import android.app.DatePickerDialog
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ImageDecoder
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.Rect
import android.graphics.Typeface
import android.hardware.camera2.CameraCharacteristics
import android.media.AudioManager
import android.media.MediaActionSound
import android.media.ToneGenerator
import android.net.Uri
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.text.Editable
import android.text.TextWatcher
import android.util.Log
import android.util.Size
import android.util.TypedValue
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.OrientationEventListener
import android.view.ScaleGestureDetector
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.AdapterView
import android.widget.ArrayAdapter
import android.widget.Button
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.HorizontalScrollView
import android.widget.ImageButton
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Spinner
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.camera2.interop.Camera2CameraInfo
import androidx.camera.camera2.interop.ExperimentalCamera2Interop
import androidx.camera.core.Camera
import androidx.camera.core.CameraInfo
import androidx.camera.core.CameraSelector
import androidx.camera.core.DisplayOrientedMeteringPointFactory
import androidx.camera.core.FocusMeteringAction
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.core.resolutionselector.AspectRatioStrategy
import androidx.camera.core.resolutionselector.ResolutionSelector
import androidx.camera.core.resolutionselector.ResolutionStrategy
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.lifecycle.Lifecycle
import java.io.File
import java.util.Calendar
import java.util.Date
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.random.Random

class MainActivity : ComponentActivity() {

    // ---------------------------------------------------------------- state
    private lateinit var s: Settings
    private lateinit var darkroom: Darkroom
    private lateinit var renderer: FilmRenderer
    private val processor = GlProcessor()
    private val worker = Executors.newSingleThreadExecutor()       // capture pipeline, saving
    private val overlayExec = Executors.newSingleThreadExecutor()  // viewfinder print overlay
    private val main = Handler(Looper.getMainLooper())
    private val sound = MediaActionSound()
    private val beep by lazy { ToneGenerator(AudioManager.STREAM_MUSIC, 70) }

    private var looks = LOOKS
    private var lookIndex = 1
    private var frame = Frame.NONE
    private var seed = Random.nextLong()
    private var shotCounter = 0
    private var provider: ProcessCameraProvider? = null
    private var camera: Camera? = null
    private var capture: ImageCapture? = null
    private var backLens: CameraInfo? = null // null = default back camera
    private var glReady = false
    private var deviceRot = 0
    private var inFlight = 0
    private var tab = 0 // 0 looks, 1 frames, 2 adjust
    private var overlayGen = 0
    private var shownOverlay: Bitmap? = null
    private var lastUri: Uri? = null
    private var recording: VideoRecorder? = null
    private var recordStart = 0L
    private var countingDown = false

    // Multi-shot modes; touched only on the worker thread.
    private var firstExposure: Bitmap? = null
    private val partShots = ArrayList<Bitmap>()

    // ---------------------------------------------------------------- views
    private lateinit var column: LinearLayout
    private lateinit var topBar: LinearLayout
    private lateinit var previewArea: FrameLayout
    private lateinit var stage: FrameLayout
    private lateinit var glView: GLSurfaceView
    private lateinit var ghost: ImageView
    private lateinit var printOverlay: ImageView
    private lateinit var guide: GuideView
    private lateinit var countdown: TextView
    private lateinit var message: TextView
    private lateinit var lookName: TextView
    private lateinit var zoomRow: LinearLayout
    private lateinit var modeRow: LinearLayout
    private lateinit var tabRow: LinearLayout
    private lateinit var pickerScroll: HorizontalScrollView
    private lateinit var picker: LinearLayout
    private lateinit var adjustPanel: LinearLayout
    private lateinit var thumb: ImageView
    private lateinit var thumbText: TextView
    private lateinit var shutter: ImageButton
    private lateinit var flip: ImageButton
    private lateinit var flash: View
    private val bar = HashMap<String, TextView>()

    private val skin get() = SKINS[s.skin % SKINS.size]
    private val look get() = looks[lookIndex.coerceIn(0, looks.size - 1)]
    private val mode get() = s.mode

    private val askCamera = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) startCamera() else showMessage("OldRell needs the camera.\nAllow it in Settings → Apps → OldRell → Permissions.")
    }
    private val askAudio = registerForActivityResult(ActivityResultContracts.RequestPermission()) { ok -> startRecording(ok) }
    private val pickPhoto = registerForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri -> uri?.let { importPhoto(it) } }
    private val pickLut = registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri -> uri?.let { importLut(it) } }

    // ---------------------------------------------------------------- lifecycle
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_main)
        s = Settings(this)
        darkroom = Darkroom(this)
        Luts.dir = File(filesDir, "luts").apply { mkdirs() }
        looks = arrangedLooks()
        lookIndex = looks.indexOfFirst { it.name == s.look }.coerceAtLeast(0)
        frame = runCatching { Frame.valueOf(s.frame) }.getOrDefault(Frame.NONE)

        column = findViewById(R.id.column); topBar = findViewById(R.id.topBar)
        previewArea = findViewById(R.id.previewArea); stage = findViewById(R.id.stage)
        glView = findViewById(R.id.glView); ghost = findViewById(R.id.ghost)
        printOverlay = findViewById(R.id.printOverlay); guide = findViewById(R.id.guide)
        countdown = findViewById(R.id.countdown); message = findViewById(R.id.message)
        lookName = findViewById(R.id.lookName); zoomRow = findViewById(R.id.zoomRow)
        modeRow = findViewById(R.id.modeRow); tabRow = findViewById(R.id.tabRow)
        pickerScroll = findViewById(R.id.pickerScroll); picker = findViewById(R.id.picker)
        adjustPanel = findViewById(R.id.adjustPanel); thumb = findViewById(R.id.thumb)
        thumbText = findViewById(R.id.thumbText); shutter = findViewById(R.id.shutter)
        flip = findViewById(R.id.flip); flash = findViewById(R.id.flash)

        column.setOnApplyWindowInsetsListener { v, insets ->
            val b = insets.getInsets(WindowInsets.Type.systemBars())
            v.setPadding(b.left, b.top, b.right, b.bottom); insets
        }
        renderer = FilmRenderer(glView) { glReady = true; bindCamera() }
        previewArea.addOnLayoutChangeListener { _, l, t, r, b, ol, ot, or, ob -> if (r - l != or - ol || b - t != ob - ot) layoutStage() }

        buildTopBar(); buildModes(); buildTabs(); buildAdjust(); showTab(0)
        setupGestures()
        shutter.setOnClickListener { onShutter() }
        shutter.setOnLongClickListener { discardPartial(); true }
        flip.setOnClickListener { s.front = !s.front; backLens = null; refresh(); bindCamera() }
        thumb.setOnClickListener { startActivity(Intent(this, GalleryActivity::class.java)) }
        thumbText.setOnClickListener { thumb.performClick() }
        object : OrientationEventListener(this) {
            override fun onOrientationChanged(deg: Int) {
                if (deg == ORIENTATION_UNKNOWN) return
                // Extra turn the finished print needs to come out the way the phone was held.
                deviceRot = when (deg) { in 45..134 -> 90; in 135..224 -> 180; in 225..314 -> 270; else -> 0 }
            }
        }.also { orientation = it }
        sound.load(MediaActionSound.SHUTTER_CLICK)
        applySkin()
        refresh()

        if (checkSelfPermission(Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) startCamera()
        else askCamera.launch(Manifest.permission.CAMERA)
    }

    private var orientation: OrientationEventListener? = null

    override fun onResume() {
        super.onResume()
        glView.onResume()
        orientation?.enable()
        guide.level = s.level
        if (s.develop == 2) worker.execute { if (darkroom.develop(false) > 0) runOnUiThread { toast("Photos developed") }; runOnUiThread { updateThumbText() } }
        updateThumbText()
        refreshThumb()
        refresh()
    }

    /** Shows the newest photo or video that still exists, so a deleted one doesn't linger. */
    private fun refreshThumb() = worker.execute {
        var best: Pair<Uri, Long>? = null
        for ((base, path) in listOf(
            android.provider.MediaStore.Images.Media.EXTERNAL_CONTENT_URI to "Pictures/OldRell/",
            android.provider.MediaStore.Video.Media.EXTERNAL_CONTENT_URI to "Movies/OldRell/",
        )) {
            contentResolver.query(base, arrayOf(android.provider.MediaStore.MediaColumns._ID, android.provider.MediaStore.MediaColumns.DATE_ADDED),
                "${android.provider.MediaStore.MediaColumns.RELATIVE_PATH}=?", arrayOf(path),
                "${android.provider.MediaStore.MediaColumns.DATE_ADDED} DESC")?.use { c ->
                if (c.moveToFirst() && (best == null || c.getLong(1) > best!!.second))
                    best = android.content.ContentUris.withAppendedId(base, c.getLong(0)) to c.getLong(1)
            }
        }
        val uri = best?.first
        val small = uri?.let { runCatching { contentResolver.loadThumbnail(it, Size(192, 192), null) }.getOrNull() }
        runOnUiThread { lastUri = uri; thumb.setImageBitmap(small) }
    }

    override fun onPause() {
        if (recording != null) stopRecording()
        provider?.unbindAll()
        glReady = false
        glView.onPause()
        orientation?.disable()
        guide.level = false
        super.onPause()
    }

    override fun onDestroy() {
        worker.shutdown(); overlayExec.shutdown(); processor.release(); sound.release()
        super.onDestroy()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) { // C4: volume shutter
            if (event.repeatCount == 0 && shutter.isEnabled) onShutter()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    // ---------------------------------------------------------------- camera
    private fun startCamera() {
        val future = ProcessCameraProvider.getInstance(this)
        future.addListener({ provider = future.get(); bindCamera() }, mainExecutor)
    }

    private fun bindCamera() {
        val p = provider ?: return
        if (!glReady || !lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) return
        p.unbindAll()
        val preview = Preview.Builder().setResolutionSelector(selector(Size(1440, 1080))).build()
        preview.setSurfaceProvider(mainExecutor) { renderer.attach(it) }
        // ponytail: 8 MP photos keep memory and save time low; raise the target for more detail.
        val cap = ImageCapture.Builder()
            .setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY)
            .setResolutionSelector(selector(Size(3264, 2448)))
            .build()
        val sel = if (s.front) CameraSelector.DEFAULT_FRONT_CAMERA else backLens?.cameraSelector ?: CameraSelector.DEFAULT_BACK_CAMERA
        try {
            camera = p.bindToLifecycle(this, sel, preview, cap)
            capture = cap
            applyFlashMode()
            message.visibility = View.GONE
            buildZoomRow()
        } catch (e: Exception) {
            Log.e(TAG, "bind failed", e)
            showMessage("Couldn't open the camera. Close other camera apps and try again.")
        }
    }

    private fun selector(target: Size) = ResolutionSelector.Builder()
        .setAspectRatioStrategy(AspectRatioStrategy.RATIO_4_3_FALLBACK_AUTO_STRATEGY)
        .setResolutionStrategy(ResolutionStrategy(target, ResolutionStrategy.FALLBACK_RULE_CLOSEST_LOWER_THEN_HIGHER))
        .build()

    private fun applyFlashMode() {
        capture?.flashMode = if (s.front) ImageCapture.FLASH_MODE_OFF else when (s.flash) {
            1 -> ImageCapture.FLASH_MODE_ON; 2 -> ImageCapture.FLASH_MODE_AUTO; else -> ImageCapture.FLASH_MODE_OFF
        }
    }

    /** Lens chips (C3): zoom-ratio steps, plus any extra back cameras the phone exposes. */
    @androidx.annotation.OptIn(ExperimentalCamera2Interop::class)
    private fun buildZoomRow() {
        zoomRow.removeAllViews()
        val cam = camera ?: return
        val z = cam.cameraInfo.zoomState.value
        val minZ = z?.minZoomRatio ?: 1f
        val maxZ = z?.maxZoomRatio ?: 1f
        val steps = ArrayList<Pair<String, () -> Unit>>()
        if (!s.front) {
            val backs = provider?.availableCameraInfos.orEmpty().filter { it.lensFacing == CameraSelector.LENS_FACING_BACK }
            fun fov(i: CameraInfo): Float = runCatching {
                val c2 = Camera2CameraInfo.from(i)
                val f = c2.getCameraCharacteristic(CameraCharacteristics.LENS_INFO_AVAILABLE_FOCAL_LENGTHS)!![0]
                val w = c2.getCameraCharacteristic(CameraCharacteristics.SENSOR_INFO_PHYSICAL_SIZE)!!.width
                w / f
            }.getOrDefault(0f)
            val mainFov = backs.firstOrNull()?.let { fov(it) } ?: 0f
            val wide = backs.filter { fov(it) > mainFov * 1.3f }.maxByOrNull { fov(it) }
            if (minZ < 0.95f) steps += "%.1fx".format(minZ) to { cam.cameraControl.setZoomRatio(minZ); Unit }
            else if (wide != null && backLens == null) steps += "UW" to { backLens = wide; bindCamera() }
            if (backLens != null) steps += "1x" to { backLens = null; bindCamera() }
        }
        if (backLens == null || s.front) {
            steps += "1x" to { cam.cameraControl.setZoomRatio(1f); Unit }
            if (maxZ >= 2f) steps += "2x" to { cam.cameraControl.setZoomRatio(2f); Unit }
        }
        for ((label, act) in steps.distinctBy { it.first }) zoomRow.addView(chip(label, small = true) { act() })
    }

    private fun setupGestures() {
        val tap = GestureDetector(this, object : GestureDetector.SimpleOnGestureListener() {
            override fun onDown(e: MotionEvent) = true
            override fun onSingleTapUp(e: MotionEvent): Boolean { focusAt(e.x, e.y); return true }
            override fun onFling(e1: MotionEvent?, e2: MotionEvent, vx: Float, vy: Float): Boolean {
                if (abs(vx) < abs(vy) * 1.5f) return false
                val step = if (vx < 0) 1 else looks.size - 1 // swipe left = next look
                selectLook((lookIndex + step) % looks.size)
                return true
            }
        })
        val pinch = ScaleGestureDetector(this, object : ScaleGestureDetector.SimpleOnScaleGestureListener() {
            // zoomState lags behind setZoomRatio, so multiply our own running value instead;
            // otherwise fast pinch events keep scaling a stale ratio and the zoom barely moves.
            var ratio = 1f
            override fun onScaleBegin(d: ScaleGestureDetector): Boolean {
                ratio = camera?.cameraInfo?.zoomState?.value?.zoomRatio ?: return false
                return true
            }
            override fun onScale(d: ScaleGestureDetector): Boolean {
                val cam = camera ?: return false
                val z = cam.cameraInfo.zoomState.value ?: return false
                ratio = (ratio * d.scaleFactor).coerceIn(z.minZoomRatio, z.maxZoomRatio)
                cam.cameraControl.setZoomRatio(ratio)
                return true
            }
        })
        var pinched = false // a pinch must not also count as a tap or a look-changing swipe
        glView.setOnTouchListener { _, e ->
            if (e.actionMasked == MotionEvent.ACTION_DOWN) pinched = false
            pinch.onTouchEvent(e)
            if (!pinched && (pinch.isInProgress || e.pointerCount > 1)) {
                pinched = true
                tap.onTouchEvent(MotionEvent.obtain(e).apply { action = MotionEvent.ACTION_CANCEL })
            }
            if (!pinched) tap.onTouchEvent(e)
            true
        }
    }

    private fun focusAt(x: Float, y: Float) {
        val cam = camera ?: return
        // ponytail: the factory assumes the preview fills the view; with our centre crop the
        // point can be a little off at the edges. Map through the crop if that matters.
        val factory = DisplayOrientedMeteringPointFactory(glView.display, cam.cameraInfo, glView.width.toFloat(), glView.height.toFloat())
        cam.cameraControl.startFocusAndMetering(FocusMeteringAction.Builder(factory.createPoint(x, y)).build())
        guide.showFocus(x, y)
    }

    // ---------------------------------------------------------------- viewfinder layout
    private fun effFrame() = if (mode == "PHOTO" || mode == "DOUBLE") frame else Frame.NONE
    private fun noneAspect() = s.aspect.split(":").let { it[0].toFloat() / it[1].toFloat() }
    private fun effAspect() = when (mode) {
        "HALF" -> 0.75f
        "BOOTH" -> 4f / 3f
        else -> Prints.aspectOf(effFrame(), noneAspect())
    }

    private fun stampFor(l: Look): Stamp? {
        val on = when (s.stampMode) { 0 -> l.dateStamp; 1 -> true; else -> false }
        if (!on || mode == "VIDEO") return null
        return Stamp(s.stampStyle, STAMP_COLORS[s.stampColor % STAMP_COLORS.size], s.stampCorner, if (s.customDate > 0) Date(s.customDate) else Date())
    }

    private fun printOptions() = PrintOptions(
        caption = s.caption, age = s.age, seed = seed, stamp = stampFor(look), defects = s.defects,
        rollStart = s.roll > 0 && s.rollCount == 0,
        frameNo = if (s.roll > 0) s.rollCount + 1 else shotCounter % 36 + 1,
        stockName = look.name,
    )

    private fun currentFx(): Fx {
        val f = effFrame()
        val r = Random(seed)
        return Fx(
            seed = if (s.defects) (abs(seed % 997) + 1).toFloat() else 0f,
            exposure = if (s.defects && f.instant) (r.nextFloat() - 0.5f) * 0.7f else 0f,
            negative = f.negative,
            intensity = s.intensity,
        )
    }

    /** Re-applies everything the preview shows. */
    private fun refresh() {
        renderer.look = look
        renderer.mirror = s.front
        renderer.fx = currentFx()
        glView.requestRender()
        guide.grid = s.grid
        lookName.text = if (effFrame() == Frame.NONE) look.name else "${look.name}  ·  ${effFrame().label}"
        bar["flash"]?.text = "FLASH " + arrayOf("OFF", "ON", "AUTO")[s.flash]
        bar["timer"]?.text = "TIMER " + if (s.timer == 0) "OFF" else "${s.timer}s"
        bar["grid"]?.alpha = if (s.grid) 1f else 0.5f
        bar["roll"]?.apply { visibility = if (s.roll > 0) View.VISIBLE else View.GONE; text = "%02d/%02d".format(s.rollCount, s.roll) }
        applyFlashMode()
        styleChips()
        layoutStage()
    }

    private fun layoutStage() {
        val aw = previewArea.width; val ah = previewArea.height
        if (aw == 0 || ah == 0) return
        val f = effFrame(); val a = effAspect()
        val winW = Prints.fitWindow(f, a, aw, ah)
        val size = Prints.printSize(f, a, winW)
        val win = Rect((winW * f.pads[0]).roundToInt(), (winW * f.pads[1]).roundToInt(), 0, 0)
        win.right = win.left + winW; win.bottom = win.top + (winW / a).roundToInt()
        stage.layoutParams = (stage.layoutParams as FrameLayout.LayoutParams).apply { width = size.x; height = size.y }
        for (v in listOf(glView, ghost, guide)) {
            v.layoutParams = (v.layoutParams as FrameLayout.LayoutParams).apply {
                width = win.width(); height = win.height(); leftMargin = win.left; topMargin = win.top
            }
        }
        stage.requestLayout()
        val gen = ++overlayGen
        val opts = printOptions()
        overlayExec.execute {
            val bmp = try { Prints.render(f, a, null, winW, opts).first } catch (e: Throwable) { Log.e(TAG, "overlay", e); null }
            runOnUiThread {
                if (gen != overlayGen || bmp == null) { bmp?.recycle(); return@runOnUiThread }
                printOverlay.setImageBitmap(bmp)
                // Each overlay is ~6 MB of heap plus the same again as a GPU texture. Free the
                // previous one two frames after the swap, once no display list can still draw it.
                val old = shownOverlay
                shownOverlay = bmp
                if (old != null) printOverlay.postOnAnimation { printOverlay.postOnAnimation { if (old !== shownOverlay) old.recycle() } }
            }
        }
    }

    // ---------------------------------------------------------------- shooting
    private data class Shot(val mode: String, val look: Look, val fx: Fx, val frame: Frame, val aspect: Float, val rot: Int, val opts: PrintOptions, val mirror: Boolean)

    private fun snapshot() = Shot(mode, look, currentFx(), effFrame(), effAspect(), deviceRot, printOptions(), s.front)

    private fun onShutter() {
        if (countingDown) return
        when (mode) {
            "VIDEO" -> if (recording == null) {
                if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) startRecording(true)
                else askAudio.launch(Manifest.permission.RECORD_AUDIO)
            } else stopRecording()
            "BOOTH" -> boothRound(0)
            else -> withTimer(s.timer) { takeShot() }
        }
    }

    private fun withTimer(sec: Int, then: () -> Unit) {
        if (sec <= 0) return then()
        countingDown = true
        countdown.visibility = View.VISIBLE
        fun tick(n: Int) {
            if (n == 0) { countdown.visibility = View.GONE; countingDown = false; then(); return }
            countdown.text = n.toString()
            if (n <= 3) beep.startTone(ToneGenerator.TONE_PROP_BEEP, 80)
            main.postDelayed({ tick(n - 1) }, 1000)
        }
        tick(sec)
    }

    /** Photobooth (A12): four shots, three-second countdown before each. */
    private fun boothRound(i: Int) {
        if (i >= 4) return
        withTimer(3) { takeShot(); main.postDelayed({ boothRound(i + 1) }, 900) }
    }

    private fun takeShot() {
        val cap = capture ?: return
        if (inFlight >= 2 && mode == "PHOTO") return toast("Still developing…")
        inFlight++; updateShutter()
        val shot = snapshot()
        shotCounter++
        feedback()
        val fire = {
            cap.takePicture(worker, object : ImageCapture.OnImageCapturedCallback() {
                override fun onCaptureSuccess(image: ImageProxy) {
                    runOnUiThread { endScreenFlash() }
                    val upright = try { uprightBitmap(image, shot.mirror) } catch (e: Throwable) { Log.e(TAG, "decode", e); null } finally { image.close() }
                    if (upright == null) return failed()
                    develop(upright, shot, counted = true)
                }
                override fun onError(e: ImageCaptureException) { Log.e(TAG, "capture", e); runOnUiThread { endScreenFlash() }; failed() }
            })
        }
        if (s.front && s.flash != 0) screenFlash(fire) else fire()
        seed = Random.nextLong() // the next frame gets its own leak, wear and development
        if (mode == "PHOTO" || mode == "DOUBLE") refresh()
    }

    /** Worker thread: crop -> film shader -> mode-specific finishing. */
    private fun develop(upright: Bitmap, shot: Shot, counted: Boolean, extraRot: Int = shot.rot) {
        val cropped = Prints.crop(upright, shot.aspect).also { if (it !== upright) upright.recycle() }
        if (s.saveOriginal) {
            val orig = Prints.rotate(cropped.copy(Bitmap.Config.ARGB_8888, false), extraRot)
            darkroom.publish(orig, darkroom.newName("_ORIG"), "Pictures/OldRell/Originals"); orig.recycle()
        }
        processor.process(cropped, shot.look, shot.fx) { out ->
            cropped.recycle()
            if (out == null) return@process failed()
            worker.execute { finish(shot, out, counted, extraRot) }
        }
    }

    private fun finish(shot: Shot, photo: Bitmap, counted: Boolean, extraRot: Int) {
        when (shot.mode) {
            "DOUBLE" -> {
                val first = firstExposure
                if (first == null) {
                    firstExposure = photo
                    val ghostBmp = Bitmap.createScaledBitmap(photo, 360, (360 / shot.aspect).roundToInt(), true)
                    runOnUiThread { ghost.setImageBitmap(ghostBmp); ghost.visibility = View.VISIBLE; done(counted, null, null); toast("Now the second exposure · long-press shutter to retake") }
                    return
                }
                firstExposure = null
                val blended = screenBlend(first, photo); first.recycle(); photo.recycle()
                runOnUiThread { ghost.visibility = View.GONE }
                return finishPrint(shot, blended, counted, extraRot)
            }
            "HALF", "BOOTH" -> {
                partShots += photo
                val need = if (shot.mode == "HALF") 2 else 4
                if (partShots.size < need) { runOnUiThread { done(counted, null, null); toast("${partShots.size}/$need") }; return }
                val parts = ArrayList(partShots); partShots.clear()
                val out = if (shot.mode == "HALF") Prints.rotate(Prints.halfFrame(parts[0], parts[1]), extraRot)
                else Prints.boothStrip(parts, s.boothTheme, Date())
                parts.forEach { it.recycle() }
                return store(out, counted)
            }
            else -> finishPrint(shot, photo, counted, extraRot)
        }
    }

    private fun finishPrint(shot: Shot, photo: Bitmap, counted: Boolean, extraRot: Int) {
        val print = Prints.render(shot.frame, shot.aspect, photo, photo.width, shot.opts).first
        photo.recycle()
        store(Prints.rotate(print, extraRot), counted)
    }

    private fun store(bmp: Bitmap, counted: Boolean) {
        val uri = darkroom.store(bmp, s.develop)
        val small = Bitmap.createScaledBitmap(bmp, 192, max(1, 192 * bmp.height / bmp.width), true)
        bmp.recycle()
        runOnUiThread { done(counted, uri, small); afterPrint() }
    }

    private fun done(counted: Boolean, uri: Uri?, small: Bitmap?) {
        if (counted) inFlight = max(0, inFlight - 1)
        updateShutter()
        if (uri != null) { lastUri = uri; thumb.setImageBitmap(small) }
    }

    /** Roll bookkeeping and the film-advance feel after each finished print (D1, D3). */
    private fun afterPrint() {
        filmAdvance()
        if (s.roll > 0) {
            s.rollCount = s.rollCount + 1
            if (s.rollCount >= s.roll) {
                s.rollCount = 0
                toast("Roll finished!")
                if (s.develop == 1) worker.execute { val n = darkroom.develop(true); runOnUiThread { toast("$n photos developed"); updateThumbText() } }
            }
        }
        if (s.develop == 2) worker.execute { darkroom.develop(false); runOnUiThread { updateThumbText() } }
        updateThumbText()
        refresh()
    }

    private fun failed() = runOnUiThread { inFlight = max(0, inFlight - 1); updateShutter(); toast("Photo failed, try again") }

    private fun discardPartial() = worker.execute {
        val had = firstExposure != null || partShots.isNotEmpty()
        firstExposure?.recycle(); firstExposure = null
        partShots.forEach { it.recycle() }; partShots.clear()
        runOnUiThread { ghost.visibility = View.GONE; if (had) toast("Discarded, start again") }
    }

    private fun screenBlend(a: Bitmap, b: Bitmap): Bitmap {
        val out = a.copy(Bitmap.Config.ARGB_8888, true)
        Canvas(out).drawBitmap(b, null, Rect(0, 0, out.width, out.height), Paint(Paint.FILTER_BITMAP_FLAG).apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.SCREEN) })
        return out
    }

    private fun uprightBitmap(image: ImageProxy, mirror: Boolean): Bitmap {
        val raw = image.toBitmap()
        val rot = image.imageInfo.rotationDegrees
        if (rot == 0 && !mirror) return raw
        val m = android.graphics.Matrix().apply { postRotate(rot.toFloat()); if (mirror) postScale(-1f, 1f) }
        return Bitmap.createBitmap(raw, 0, 0, raw.width, raw.height, m, true).also { raw.recycle() }
    }

    private fun feedback() {
        shutter.performHapticFeedback(HapticFeedbackConstants.VIRTUAL_KEY)
        if (skin.sound == 1) beep.startTone(ToneGenerator.TONE_PROP_ACK, 120) else sound.play(MediaActionSound.SHUTTER_CLICK)
        if (!(s.front && s.flash != 0)) { flash.alpha = 0.7f; flash.animate().alpha(0f).setDuration(220).start() }
    }

    /** C2: front "flash" = warm full-screen light at full brightness for the exposure. */
    private fun screenFlash(fire: () -> Unit) {
        window.attributes = window.attributes.apply { screenBrightness = 1f }
        flash.animate().cancel(); flash.alpha = 1f
        main.postDelayed({ fire() }, 350)
    }

    private fun endScreenFlash() {
        if (flash.alpha < 1f) return
        window.attributes = window.attributes.apply { screenBrightness = -1f }
        flash.animate().alpha(0f).setDuration(200).start()
    }

    private fun filmAdvance() {
        val v = getSystemService(Vibrator::class.java) ?: return
        val strong = if (skin.name == "TOY") 255 else 160
        v.vibrate(VibrationEffect.createWaveform(longArrayOf(0, 14, 50, 14, 50, 14), intArrayOf(0, strong, 0, strong, 0, strong), -1))
    }

    private fun updateShutter() {
        shutter.isEnabled = !(mode == "PHOTO" && inFlight >= 2)
    }

    // ---------------------------------------------------------------- video (G)
    private fun startRecording(withAudio: Boolean) {
        val a = effAspect()
        val (w, h) = if (a <= 1f) 1080 to (((1080 / a) / 16).roundToInt() * 16).coerceAtMost(1920)
        else (((1080 * a) / 16).roundToInt() * 16).coerceAtMost(1920) to 1080
        val vcr = when (s.stampMode) { 0 -> look.dateStamp; 1 -> true; else -> false }
        shutter.isEnabled = false
        worker.execute {
            val rec = try { VideoRecorder(this, w, h, withAudio, vcr) } catch (e: Exception) { Log.e(TAG, "rec", e); null }
            runOnUiThread {
                shutter.isEnabled = true
                if (rec == null) return@runOnUiThread toast("Couldn't start recording")
                recording = rec; renderer.recorder = rec
                shutter.isActivated = true
                recordStart = System.currentTimeMillis()
                tickRecording()
            }
        }
    }

    private fun tickRecording() {
        if (recording == null) return
        val sec = (System.currentTimeMillis() - recordStart) / 1000
        lookName.text = "● REC  %02d:%02d".format(sec / 60, sec % 60)
        main.postDelayed({ tickRecording() }, 500)
    }

    private fun stopRecording() {
        val rec = recording ?: return
        recording = null
        shutter.isActivated = false
        renderer.stopRecording {
            worker.execute {
                val uri = rec.finish()
                val small = uri?.let { runCatching { contentResolver.loadThumbnail(it, Size(192, 192), null) }.getOrNull() }
                runOnUiThread {
                    refresh()
                    if (uri == null) toast("Video failed") else { lastUri = uri; small?.let { thumb.setImageBitmap(it) }; toast("Video saved") }
                }
            }
        }
    }

    // ---------------------------------------------------------------- import (E2) and LUTs (B4)
    private fun importPhoto(uri: Uri) {
        val f = frame
        val a = Prints.aspectOf(f, noneAspect())
        val shot = Shot("PHOTO", look, currentFx().copy(negative = f.negative), f, a, 0, printOptions(), false)
        toast("Developing import…")
        worker.execute {
            try {
                var img = ImageDecoder.decodeBitmap(ImageDecoder.createSource(contentResolver, uri)) { d, info, _ ->
                    d.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
                    val k = min(1f, 3264f / max(info.size.width, info.size.height))
                    d.setTargetSize((info.size.width * k).toInt(), (info.size.height * k).toInt())
                }
                var extra = 0
                if (a != 1f && (img.width > img.height) != (a > 1f)) { img = Prints.rotate(img, 270); extra = 90 }
                if (img.config != Bitmap.Config.ARGB_8888) img = img.copy(Bitmap.Config.ARGB_8888, false)
                develop(img, shot, counted = false, extraRot = extra)
            } catch (e: Exception) {
                Log.e(TAG, "import", e); runOnUiThread { toast("Couldn't open that photo") }
            }
        }
    }

    private fun importLut(uri: Uri) = worker.execute {
        try {
            val text = contentResolver.openInputStream(uri)!!.bufferedReader().use { it.readText() }
            Luts.parse(text) // validate before keeping it
            val display = contentResolver.query(uri, arrayOf(android.provider.OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { c -> if (c.moveToFirst()) c.getString(0) else null }
            val name = (display ?: uri.lastPathSegment ?: "lut").substringAfterLast('/').substringBeforeLast('.')
                .replace(Regex("[^A-Za-z0-9_-]"), "_").take(24) + ".cube"
            File(Luts.dir, name).writeText(text)
            runOnUiThread {
                looks = arrangedLooks()
                selectLook(looks.indexOfFirst { it.lut == name }.coerceAtLeast(0))
                if (tab == 0) showTab(0)
                toast("LUT added")
            }
        } catch (e: Exception) {
            Log.e(TAG, "lut", e); runOnUiThread { toast("Not a 3D .cube LUT") }
        }
    }

    // ---------------------------------------------------------------- UI building
    private fun chip(text: String, small: Boolean = false, onClick: () -> Unit) = TextView(this).apply {
        this.text = text
        typeface = Typeface.MONOSPACE
        setTextSize(TypedValue.COMPLEX_UNIT_SP, if (small) 11f else 12.5f)
        setPadding(dp(if (small) 10 else 12), dp(7), dp(if (small) 10 else 12), dp(7))
        gravity = Gravity.CENTER
        setOnClickListener { onClick() }
    }

    private fun buildTopBar() {
        fun add(key: String, label: String, weight: Float = 0f, act: () -> Unit) {
            val c = chip(label, small = true, onClick = act)
            if (weight > 0) c.layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, weight)
            bar[key] = c; topBar.addView(c)
        }
        add("flash", "FLASH") { s.flash = (s.flash + 1) % 3; refresh() }
        add("timer", "TIMER") { s.timer = when (s.timer) { 0 -> 3; 3 -> 10; else -> 0 }; refresh() }
        add("grid", "GRID") { s.grid = !s.grid; refresh() }
        add("roll", "00/24", 1f) {}
        add("import", "IMPORT") { pickPhoto.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) }
        add("settings", "⚙ MORE") { openSettings() }
    }

    private fun buildModes() {
        for (m in listOf("PHOTO", "DOUBLE", "HALF", "BOOTH", "VIDEO")) {
            modeRow.addView(chip(m, small = true) {
                if (recording != null) return@chip
                discardPartial()
                s.mode = m
                refresh()
                if (m == "HALF") toast("Two shots side by side")
                if (m == "BOOTH") toast("Four shots with a countdown")
            }.apply { tag = "mode:$m" })
        }
    }

    private fun buildTabs() {
        for ((i, t) in listOf("LOOKS", "FRAMES", "ADJUST").withIndex()) tabRow.addView(chip(t, small = true) { showTab(i) }.apply { tag = "tab:$i" })
    }

    private fun showTab(i: Int) {
        tab = i
        picker.removeAllViews()
        pickerScroll.visibility = if (i == 2) View.GONE else View.VISIBLE
        adjustPanel.visibility = if (i == 2) View.VISIBLE else View.GONE
        when (i) {
            0 -> {
                looks.forEachIndexed { k, l -> picker.addView(chip(l.name) { selectLook(k) }.apply { tag = "look:$k" }) }
                picker.addView(chip("✎ ARRANGE") { arrangeLooks() }.apply { tag = "arrange" })
            }
            1 -> Frame.values().forEach { f -> picker.addView(chip(f.label) { selectFrame(f) }.apply { tag = "frame:${f.name}" }) }
        }
        styleChips()
        scrollToSelected()
    }

    private fun buildAdjust() {
        fun slider(label: String, max: Int, get: () -> Int, set: (Int) -> Unit) {
            val t = TextView(this).apply { text = label; typeface = Typeface.MONOSPACE; setTextSize(TypedValue.COMPLEX_UNIT_SP, 11f); tag = "adjlabel" }
            val sb = SeekBar(this).apply {
                this.max = max; progress = get()
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(b: SeekBar, p: Int, user: Boolean) { if (user) set(p) }
                    override fun onStartTrackingTouch(b: SeekBar) {}
                    override fun onStopTrackingTouch(b: SeekBar) {}
                })
            }
            adjustPanel.addView(t); adjustPanel.addView(sb)
        }
        slider("INTENSITY", 100, { (s.intensity * 100).toInt() }) { s.intensity = it / 100f; refresh() }
        slider("AGE / WEAR", 100, { (s.age * 100).toInt() }) { s.age = it / 100f; refresh() }
        slider("EXPOSURE", 24, { 12 }) { p ->
            val cam = camera ?: return@slider
            val range = cam.cameraInfo.exposureState.exposureCompensationRange
            if (!cam.cameraInfo.exposureState.isExposureCompensationSupported) return@slider
            cam.cameraControl.setExposureCompensationIndex((range.lower + (range.upper - range.lower) * p / 24f).roundToInt())
        }
        val cap = EditText(this).apply {
            hint = "Caption (handwritten on the print)"
            setText(s.caption); setSingleLine(); setTextSize(TypedValue.COMPLEX_UNIT_SP, 14f)
            tag = "caption"
            addTextChangedListener(object : TextWatcher {
                override fun afterTextChanged(e: Editable?) { s.caption = e.toString().take(40); main.removeCallbacks(captionRefresh); main.postDelayed(captionRefresh, 300) }
                override fun beforeTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
                override fun onTextChanged(a: CharSequence?, b: Int, c: Int, d: Int) {}
            })
        }
        adjustPanel.addView(cap)
    }

    private val captionRefresh = Runnable { refresh() }

    /** All looks in the user's saved order, without the ones they hid (never empty). */
    private fun arrangedLooks(): List<Look> {
        val all = allLooks(Luts.names())
        val order = s.lookOrder.split("\n").filter { it.isNotEmpty() }
        val rank = order.withIndex().associate { (i, n) -> n to i }
        val hidden = s.hiddenLooks.split("\n").toSet()
        val sorted = all.sortedBy { rank[it.name] ?: (order.size + all.indexOf(it)) } // new looks go last
        return sorted.filter { it.name !in hidden }.ifEmpty { sorted }
    }

    private fun applyLookArrangement() {
        val current = look.name
        looks = arrangedLooks()
        lookIndex = looks.indexOfFirst { it.name == current }.coerceAtLeast(0)
        s.look = look.name
        showTab(tab)
        refresh()
    }

    /** Looks bar editor: tick which cameras show in the bar and move them up or down. */
    private fun arrangeLooks() {
        val all = allLooks(Luts.names())
        val order = s.lookOrder.split("\n").filter { it.isNotEmpty() }
        val rank = order.withIndex().associate { (i, n) -> n to i }
        val hidden = s.hiddenLooks.split("\n").toMutableSet()
        val rows = all.sortedBy { rank[it.name] ?: (order.size + all.indexOf(it)) }.map { it.name }.toMutableList()
        val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(16), dp(4), dp(8), dp(4)) }
        fun build() {
            list.removeAllViews()
            rows.forEachIndexed { i, name ->
                val row = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
                row.addView(android.widget.CheckBox(this).apply {
                    text = name; isChecked = name !in hidden
                    layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                    setOnCheckedChangeListener { _, on -> if (on) hidden -= name else hidden += name }
                })
                fun move(label: String, to: Int) = row.addView(Button(this, null, android.R.attr.borderlessButtonStyle).apply {
                    text = label; isEnabled = to in rows.indices; minWidth = dp(44); minimumWidth = dp(44)
                    contentDescription = if (to < i) "Move $name up" else "Move $name down"
                    setOnClickListener { rows.add(to, rows.removeAt(i)); build() }
                })
                move("▲", i - 1); move("▼", i + 1)
                list.addView(row)
            }
        }
        build()
        AlertDialog.Builder(this).setTitle("Arrange cameras")
            .setView(ScrollView(this).apply { addView(list) })
            .setPositiveButton("Save") { _, _ ->
                if (rows.all { it in hidden }) { toast("Keep at least one camera"); return@setPositiveButton }
                s.lookOrder = rows.joinToString("\n")
                s.hiddenLooks = hidden.filter { it in rows }.joinToString("\n")
                applyLookArrangement()
            }
            .setNeutralButton("Reset") { _, _ -> s.lookOrder = ""; s.hiddenLooks = ""; applyLookArrangement() }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun selectLook(i: Int) {
        lookIndex = i
        s.look = look.name
        refresh()
        scrollToSelected()
    }

    private fun selectFrame(f: Frame) {
        frame = f
        s.frame = f.name
        if (mode != "PHOTO" && mode != "DOUBLE") { s.mode = "PHOTO"; toast("Frames work in PHOTO and DOUBLE") }
        refresh()
    }

    private fun scrollToSelected() {
        val key = if (tab == 0) "look:$lookIndex" else "frame:${frame.name}"
        val v = picker.findViewWithTag<View>(key) ?: return
        pickerScroll.post { pickerScroll.smoothScrollTo(v.left - pickerScroll.width / 2 + v.width / 2, 0) }
    }

    private fun styleChips() {
        val sk = skin
        fun style(v: TextView, on: Boolean) {
            v.setTextColor(if (on) sk.accent else sk.dim)
            v.setTypeface(Typeface.MONOSPACE, if (on) Typeface.BOLD else Typeface.NORMAL)
        }
        for (i in 0 until picker.childCount) {
            val v = picker.getChildAt(i) as TextView
            style(v, v.tag == "look:$lookIndex" || v.tag == "frame:${frame.name}")
        }
        for (i in 0 until modeRow.childCount) (modeRow.getChildAt(i) as TextView).let { style(it, it.tag == "mode:$mode") }
        for (i in 0 until tabRow.childCount) (tabRow.getChildAt(i) as TextView).let { style(it, it.tag == "tab:$tab") }
        for (i in 0 until zoomRow.childCount) (zoomRow.getChildAt(i) as TextView).setTextColor(sk.text)
        for (v in bar.values) v.setTextColor(sk.text)
        lookName.setTextColor(sk.text)
        thumbText.setTextColor(sk.text)
        for (i in 0 until adjustPanel.childCount) (adjustPanel.getChildAt(i) as? TextView)?.setTextColor(sk.text)
    }

    private fun applySkin() {
        val sk = skin
        window.decorView.setBackgroundColor(sk.bgBottom)
        column.background = sk.background()
        shutter.background = sk.shutter()
        flip.background = sk.round()
        flip.setColorFilter(sk.text)
        val light = android.graphics.Color.luminance(sk.bgTop) > 0.4f
        window.insetsController?.setSystemBarsAppearance(
            if (light) WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS else 0,
            WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS,
        )
        styleChips()
    }

    private fun updateThumbText() {
        val n = darkroom.pendingCount()
        thumbText.visibility = if (n > 0) View.VISIBLE else View.GONE
        thumbText.text = "DEVELOP\n$n"
        thumbText.setBackgroundColor(if (n > 0) 0xCC000000.toInt() else 0)
    }

    // ---------------------------------------------------------------- settings
    private fun openSettings() {
        val box = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(dp(20), dp(8), dp(20), dp(8)) }
        fun label(t: String) = TextView(this).apply { text = t; setTextSize(TypedValue.COMPLEX_UNIT_SP, 13f); setPadding(0, dp(12), 0, dp(2)) }
        fun choice(t: String, options: List<String>, current: Int, pick: (Int) -> Unit) {
            box.addView(label(t))
            box.addView(Spinner(this).apply {
                adapter = ArrayAdapter(this@MainActivity, android.R.layout.simple_spinner_dropdown_item, options)
                setSelection(current.coerceIn(0, options.size - 1), false)
                onItemSelectedListener = object : AdapterView.OnItemSelectedListener {
                    override fun onItemSelected(p: AdapterView<*>?, v: View?, pos: Int, id: Long) { pick(pos); refresh() }
                    override fun onNothingSelected(p: AdapterView<*>?) {}
                }
            })
        }
        fun toggle(t: String, on: Boolean, set: (Boolean) -> Unit) {
            box.addView(Switch(this).apply { text = t; isChecked = on; setPadding(0, dp(10), 0, dp(4)); setOnCheckedChangeListener { _, v -> set(v); refresh() } })
        }
        fun button(t: String, act: () -> Unit) = box.addView(Button(this).apply { text = t; setOnClickListener { act() } })

        val aspects = listOf("3:4", "1:1", "4:5", "2:3", "9:16")
        choice("Aspect ratio (no frame)", aspects, aspects.indexOf(s.aspect)) { s.aspect = aspects[it] }
        choice("Date stamp", listOf("As the look decides", "Always", "Never"), s.stampMode) { s.stampMode = it }
        choice("Stamp style", listOf("LED 7-segment", "Digital"), s.stampStyle) { s.stampStyle = it }
        choice("Stamp colour", listOf("Amber", "Red", "Yellow", "Green"), s.stampColor) { s.stampColor = it }
        choice("Stamp corner", listOf("Bottom right", "Bottom left", "Top right", "Top left"), s.stampCorner) { s.stampCorner = it }
        button(if (s.customDate > 0) "Stamp date: custom (tap to change)" else "Stamp date: today (tap to set)") {
            val cal = Calendar.getInstance().apply { if (s.customDate > 0) timeInMillis = s.customDate }
            DatePickerDialog(this, { _, y, m, d -> s.customDate = Calendar.getInstance().apply { set(y, m, d) }.timeInMillis; refresh() },
                cal.get(Calendar.YEAR), cal.get(Calendar.MONTH), cal.get(Calendar.DAY_OF_MONTH)).show()
        }
        button("Stamp date: back to today") { s.customDate = 0; refresh() }
        toggle("Film defects (random leaks, roll-start burn, instant chemistry)", s.defects) { s.defects = it }
        choice("Roll", listOf("Off", "24 exposures", "36 exposures"), when (s.roll) { 24 -> 1; 36 -> 2; else -> 0 }) {
            val r = intArrayOf(0, 24, 36)[it]; if (r != s.roll) { s.roll = r; s.rollCount = 0 }
        }
        choice("Developing", listOf("Instant", "When the roll ends", "After 1 hour"), s.develop) { s.develop = it }
        button("Develop everything now") { worker.execute { val n = darkroom.develop(true); runOnUiThread { toast("$n photos developed"); updateThumbText() } } }
        toggle("Also save the clean original", s.saveOriginal) { s.saveOriginal = it }
        toggle("Level indicator", s.level) { s.level = it; guide.level = it }
        choice("Camera skin", SKINS.map { it.name }, s.skin) { s.skin = it; applySkin() }
        choice("Photobooth strip", listOf("White", "Cream", "Black", "Ticket"), s.boothTheme) { s.boothTheme = it }
        button("Import a .cube LUT as a look") { pickLut.launch(arrayOf("*/*")) }
        button("Remove imported LUTs") {
            Luts.dir.listFiles()?.forEach { it.delete() }
            applyLookArrangement()
        }
        AlertDialog.Builder(this).setTitle("OldRell settings").setView(ScrollView(this).apply { addView(box) })
            .setPositiveButton("Done", null).show()
    }

    // ---------------------------------------------------------------- helpers
    private fun showMessage(t: String) { message.text = t; message.visibility = View.VISIBLE }
    private fun toast(t: String) = Toast.makeText(this, t, Toast.LENGTH_SHORT).show()
    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    companion object { private const val TAG = "OldRell" }
}
