package com.oldrell.cam

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.StateListDrawable
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.os.SystemClock
import android.view.View
import kotlin.math.abs
import kotlin.math.atan2

/** Grid (3x3), level line and tap-to-focus ring drawn over the viewfinder (roadmap C1, C6). */
class GuideView(ctx: Context, attrs: android.util.AttributeSet? = null) : View(ctx, attrs), SensorEventListener {
    var grid = false; set(v) { field = v; invalidate() }
    var level = false
        set(v) {
            field = v
            val sm = context.getSystemService(SensorManager::class.java)
            if (v) sm.registerListener(this, sm.getDefaultSensor(Sensor.TYPE_ACCELEROMETER), SensorManager.SENSOR_DELAY_UI)
            else sm.unregisterListener(this)
            invalidate()
        }
    private var roll = 0f
    private var focusX = -1f
    private var focusY = -1f
    private var focusAt = 0L
    private val line = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x88FFFFFF.toInt(); strokeWidth = 2f }
    private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 4f; color = 0xFFFF9A2E.toInt() }

    fun showFocus(x: Float, y: Float) { focusX = x; focusY = y; focusAt = SystemClock.uptimeMillis(); invalidate() }

    override fun onDraw(c: Canvas) {
        val w = width.toFloat(); val h = height.toFloat()
        if (grid) {
            for (i in 1..2) { c.drawLine(w * i / 3, 0f, w * i / 3, h, line); c.drawLine(0f, h * i / 3, w, h * i / 3, line) }
        }
        if (level) {
            val ok = abs(roll) < 1f
            line.color = if (ok) 0xFF7CFF6B.toInt() else 0xCCFFFFFF.toInt(); line.strokeWidth = 4f
            c.save(); c.rotate(-roll, w / 2, h / 2)
            c.drawLine(w * 0.3f, h / 2, w * 0.7f, h / 2, line)
            c.restore()
            line.color = 0x88FFFFFF.toInt(); line.strokeWidth = 2f
            c.drawLine(w * 0.25f, h / 2, w * 0.29f, h / 2, line); c.drawLine(w * 0.71f, h / 2, w * 0.75f, h / 2, line)
        }
        val age = SystemClock.uptimeMillis() - focusAt
        if (focusX >= 0 && age < 900) {
            ring.alpha = (255 * (1 - age / 900f)).toInt()
            c.drawCircle(focusX, focusY, 60f - age / 45f, ring)
            postInvalidateOnAnimation()
        }
    }

    override fun onSensorChanged(e: SensorEvent) {
        // Phone held upright: tilt left/right shows up in x vs y gravity.
        val r = Math.toDegrees(atan2(e.values[0].toDouble(), e.values[1].toDouble())).toFloat()
        val snapped = r - Math.round(r / 90f) * 90f
        if (abs(snapped - roll) > 0.2f) { roll = snapped; invalidate() }
    }

    override fun onAccuracyChanged(s: Sensor?, a: Int) {}

    override fun onDetachedFromWindow() { level = false; super.onDetachedFromWindow() }
}

/** Camera-body skins (roadmap D2): colours, shutter style and shutter sound. */
data class Skin(
    val name: String,
    val bgTop: Int, val bgBottom: Int,
    val text: Int, val dim: Int, val accent: Int,
    val ring: Int, val button: Int, val chip: Int,
    val sound: Int, // 0 mechanical click, 1 digital beep
)

val SKINS = listOf(
    Skin("CLASSIC", 0xFF1A1613.toInt(), 0xFF0F0D0B.toInt(), 0xFFF2E8D5.toInt(), 0xFF8A8072.toInt(), 0xFFFF9A2E.toInt(), 0xFFF2E8D5.toInt(), 0xFFF2E8D5.toInt(), 0xFF2A2520.toInt(), 0),
    Skin("SILVER", 0xFF9EA3AA.toInt(), 0xFF5E6268.toInt(), 0xFF121316.toInt(), 0xFF34373C.toInt(), 0xFFD0261F.toInt(), 0xFF202226.toInt(), 0xFFD0261F.toInt(), 0xFFB9BDC3.toInt(), 0),
    Skin("TOY", 0xFFF2C230.toInt(), 0xFFE0A419.toInt(), 0xFF1F1A12.toInt(), 0xFF6B5418.toInt(), 0xFFD8262B.toInt(), 0xFF1F1A12.toInt(), 0xFFD8262B.toInt(), 0xFFF7D869.toInt(), 0),
    Skin("NEON", 0xFF0E2F35.toInt(), 0xFF071518.toInt(), 0xFFB8FFF6.toInt(), 0xFF3F8E88.toInt(), 0xFFFF3DAE.toInt(), 0xFF34F5E1.toInt(), 0xFFFF3DAE.toInt(), 0xFF123E44.toInt(), 1),
)

fun Skin.background(): Drawable = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(bgTop, bgBottom))

fun Skin.shutter(): Drawable {
    fun disc(ringColor: Int, fill: Int, inset: Int) = LayerDrawable(arrayOf(
        GradientDrawable().apply { shape = GradientDrawable.OVAL; setStroke(10, ringColor) },
        GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(fill) },
    )).apply { setLayerInset(1, inset, inset, inset, inset) }
    return StateListDrawable().apply {
        addState(intArrayOf(-android.R.attr.state_enabled), disc(dim, dim, 26))
        addState(intArrayOf(android.R.attr.state_activated), disc(ring, Color.rgb(230, 40, 40), 40)) // recording
        addState(intArrayOf(android.R.attr.state_pressed), disc(ring, accent, 36))
        addState(intArrayOf(), disc(ring, button, 26))
    }
}

fun Skin.round(): Drawable = GradientDrawable().apply { shape = GradientDrawable.OVAL; setColor(chip) }

/** Shutter-flash overlay: one solid colour, so fading it needs no full-screen offscreen layer (~10 MB). */
class FlashView(ctx: Context, attrs: android.util.AttributeSet? = null) : View(ctx, attrs) {
    override fun hasOverlappingRendering() = false
}
