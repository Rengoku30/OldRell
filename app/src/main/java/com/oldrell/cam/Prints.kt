package com.oldrell.cam

import android.graphics.*
import android.graphics.Shader as GShader
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * The physical print (roadmap A). [aspect] = photo window width / height in the portrait UI.
 * [pads] = border sizes left, top, right, bottom as fractions of the window width.
 * [negative] tells the shader to render the film as a negative.
 */
enum class Frame(val label: String, val aspect: Float, val pads: FloatArray, val negative: Int = 0, val instant: Boolean = false) {
    NONE("NO FRAME", 0f, f(0f, 0f, 0f, 0f)),
    SQUARE_INSTANT("SQUARE INSTANT", 1f, f(0.057f, 0.076f, 0.057f, 0.278f), instant = true),
    MINI_INSTANT("MINI INSTANT", 46f / 62f, f(0.087f, 0.141f, 0.087f, 0.38f), instant = true),
    WIDE_INSTANT("WIDE INSTANT", 99f / 62f, f(0.045f, 0.066f, 0.045f, 0.177f), instant = true),
    STRIP_35("35MM STRIP", 2f / 3f, f(0.24f, 0.26f, 0.24f, 0.26f)),
    NEGATIVE_35("35MM NEGATIVE", 2f / 3f, f(0.24f, 0.26f, 0.24f, 0.26f), negative = 1),
    BW_NEGATIVE("B&W NEGATIVE", 2f / 3f, f(0.24f, 0.26f, 0.24f, 0.26f), negative = 2),
    TAPED_STRIP("TAPED STRIP", 2f / 3f, f(0.36f, 0.42f, 0.36f, 0.34f)),
    MEDIUM_120("120 SQUARE", 1f, f(0.1f, 0.13f, 0.1f, 0.1f)),
    DECKLE("DECKLE 1950", 0.75f, f(0.08f, 0.08f, 0.08f, 0.08f)),
    LAB_PRINT("LAB PRINT", 2f / 3f, f(0.045f, 0.045f, 0.045f, 0.045f)),
    SLIDE("SLIDE MOUNT", 2f / 3f, f(0.54f, 0.32f, 0.54f, 0.43f)),
    DIGICAM_LCD("DIGICAM SCREEN", 4f / 3f, f(0.07f, 0.1f, 0.3f, 0.2f)),
    CABINET("CABINET CARD", 0.72f, f(0.13f, 0.12f, 0.13f, 0.34f)),
    TINTYPE("TINTYPE", 0.78f, f(0.16f, 0.16f, 0.16f, 0.16f)),
    MOUNTED("MOUNTED PRINT", 0.75f, f(0.32f, 0.3f, 0.32f, 0.36f)),
    GOLD_FRAME("GALLERY GOLD", 0.78f, f(0.24f, 0.24f, 0.24f, 0.24f)),
    SCRAPBOOK("SCRAPBOOK", 0.8f, f(0.22f, 0.3f, 0.22f, 0.5f)),
}

private fun f(vararg v: Float) = v

data class Stamp(val style: Int, val color: Int, val corner: Int, val date: Date)

data class PrintOptions(
    val caption: String = "",
    val age: Float = 0f,
    val seed: Long = 1L,
    val stamp: Stamp? = null,
    val defects: Boolean = false,
    val rollStart: Boolean = false,
    val frameNo: Int = 1,
    val stockName: String = "OLDRELL 200",
)

const val BACKDROP = 0xFF15120F.toInt()

object Prints {

    /** Window aspect for a frame; NONE uses the chosen aspect ratio. */
    fun aspectOf(frame: Frame, noneAspect: Float) = if (frame == Frame.NONE) noneAspect else frame.aspect

    /** Size of the whole print for a window [winW] wide. */
    fun printSize(frame: Frame, aspect: Float, winW: Int): Point {
        val p = frame.pads
        val winH = winW / aspect
        return Point((winW * (1 + p[0] + p[2])).roundToInt(), (winH + winW * (p[1] + p[3])).roundToInt())
    }

    /** Largest window width whose print fits in [w] x [h]. */
    fun fitWindow(frame: Frame, aspect: Float, w: Int, h: Int): Int {
        val p = frame.pads
        return min(w / (1 + p[0] + p[2]), h / (1 / aspect + p[1] + p[3])).toInt()
    }

    /**
     * Draws the print. With [photo] = null the window is left transparent: that's the live
     * viewfinder overlay, so the preview shows exactly what the saved print will.
     * [photo] must already be cropped to [aspect]. Returns the bitmap and the window rect.
     */
    fun render(frame: Frame, aspect: Float, photo: Bitmap?, winW: Int, o: PrintOptions): Pair<Bitmap, Rect> {
        val p = frame.pads
        val size = printSize(frame, aspect, winW)
        val winH = (winW / aspect).roundToInt()
        val left = (winW * p[0]).roundToInt()
        val top = (winW * p[1]).roundToInt()
        val win = Rect(left, top, left + winW, top + winH)
        val out = Bitmap.createBitmap(size.x, size.y, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        val d = Draw(c, size.x.toFloat(), size.y.toFloat(), RectF(win), winW.toFloat(), Random(o.seed), o)

        val shape = d.card(frame) // background + print shape (for clipping wear)
        if (photo != null) c.drawBitmap(photo, null, win, Paint(Paint.FILTER_BITMAP_FLAG))
        else c.drawRect(win, Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.CLEAR) })
        d.inWindow(frame)
        d.overWindow(frame)
        c.save(); c.clipPath(shape)
        d.age(frame)
        c.restore()
        d.decorate(frame)
        return out to win
    }

    /** Rotates a finished print by 0/90/180/270 degrees (camera held sideways). */
    fun rotate(b: Bitmap, deg: Int): Bitmap {
        if (deg % 360 == 0) return b
        val m = Matrix().apply { postRotate(deg.toFloat()) }
        return Bitmap.createBitmap(b, 0, 0, b.width, b.height, m, true).also { if (it !== b) b.recycle() }
    }

    /** Centre-crops [b] to [aspect] (w/h). Returns [b] itself when it already fits. */
    fun crop(b: Bitmap, aspect: Float): Bitmap {
        val a = b.width.toFloat() / b.height
        if (abs(a - aspect) < 0.005f) return b
        return if (a > aspect) {
            val w = (b.height * aspect).roundToInt()
            Bitmap.createBitmap(b, (b.width - w) / 2, 0, w, b.height)
        } else {
            val h = (b.width / aspect).roundToInt()
            Bitmap.createBitmap(b, 0, (b.height - h) / 2, b.width, h)
        }
    }

    private fun abs(v: Float) = if (v < 0) -v else v

    // ---------------------------------------------------------------- multi-photo layouts

    /** Photobooth strip (A12): 4 shots stacked, header, date. Themes: 0 white, 1 cream, 2 black, 3 ticket. */
    fun boothStrip(shots: List<Bitmap>, theme: Int, date: Date): Bitmap {
        val w = 900; val pw = 780; val ph = pw * 3 / 4; val gap = 34; val head = 170; val foot = 190
        val h = head + shots.size * ph + (shots.size - 1) * gap + foot
        val bg = intArrayOf(0xFFF7F5F0.toInt(), 0xFFEFE4CC.toInt(), 0xFF141414.toInt(), 0xFF8E1F22.toInt())[theme % 4]
        val ink = if (theme % 4 >= 2) 0xFFF2E8D5.toInt() else 0xFF1C1A18.toInt()
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(BACKDROP)
        val paper = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bg }
        if (theme % 4 == 3) { // ticket stub: notched corners and a perforated line
            val path = Path().apply {
                addRect(0f, 0f, w.toFloat(), h.toFloat(), Path.Direction.CW)
                for (y in listOf(0f, h.toFloat())) for (x in listOf(0f, w.toFloat())) addCircle(x, y, 40f, Path.Direction.CCW)
            }
            path.fillType = Path.FillType.EVEN_ODD
            c.drawPath(path, paper)
        } else c.drawRect(0f, 0f, w.toFloat(), h.toFloat(), paper)
        val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = ink; textAlign = Paint.Align.CENTER; typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD)
            textSize = 58f; letterSpacing = 0.12f
        }
        c.drawText("★ PHOTO BOOTH ★", w / 2f, 110f, text)
        val x = (w - pw) / 2f
        shots.forEachIndexed { i, s ->
            val y = head + i * (ph + gap).toFloat()
            val crop = crop(s, 4f / 3f)
            c.drawBitmap(crop, null, RectF(x, y, x + pw, y + ph), Paint(Paint.FILTER_BITMAP_FLAG))
            if (crop !== s) crop.recycle()
            text.textSize = 26f; text.typeface = Typeface.MONOSPACE; text.textAlign = Paint.Align.LEFT
            c.drawText("#0${i + 1}", x + 10, y + ph + 26, text)
        }
        text.textAlign = Paint.Align.CENTER; text.textSize = 40f; text.typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL)
        c.drawText(SimpleDateFormat("MMM dd, yyyy", Locale.US).format(date).uppercase(), w / 2f, h - 110f, text)
        // printed barcode
        val bar = Paint().apply { color = ink }
        val r = Random(date.time)
        var bx = w / 2f - 150
        while (bx < w / 2f + 150) { val bw = r.nextInt(2, 7).toFloat(); c.drawRect(bx, h - 80f, bx + bw, h - 40f, bar); bx += bw + r.nextInt(2, 6) }
        return out
    }

    /** Half-frame diptych (A13): two portrait halves on one landscape frame. */
    fun halfFrame(a: Bitmap, b: Bitmap): Bitmap {
        val h = min(a.height, b.height)
        val hw = (h * 0.75f).roundToInt()
        val gap = (h * 0.03f).roundToInt()
        val pad = (h * 0.04f).roundToInt()
        val out = Bitmap.createBitmap(hw * 2 + gap + pad * 2, h + pad * 2, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(0xFF0B0B0B.toInt())
        val p = Paint(Paint.FILTER_BITMAP_FLAG)
        for ((i, s) in listOf(a, b).withIndex()) {
            val cr = crop(s, 0.75f)
            c.drawBitmap(cr, null, Rect(pad + i * (hw + gap), pad, pad + i * (hw + gap) + hw, pad + h), p)
            if (cr !== s) cr.recycle()
        }
        return out
    }

    /** Contact sheet (A7): shots as 35mm strips on photo paper, first one circled in grease pencil. */
    fun contactSheet(shots: List<Bitmap>, stock: String): Bitmap {
        val cols = 3
        val fw = 420; val fh = 280; val rail = 62; val gapY = 46; val margin = 70
        val rows = (shots.size + cols - 1) / cols
        val w = margin * 2 + cols * fw
        val h = margin * 2 + rows * (fh + rail * 2) + (rows - 1) * gapY + 90
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(0xFFF4F1EA.toInt())
        val film = Paint().apply { color = 0xFF101010.toInt() }
        val hole = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFF4F1EA.toInt() }
        val edge = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFE8B04A.toInt(); textSize = 22f; typeface = Typeface.MONOSPACE }
        val pf = Paint(Paint.FILTER_BITMAP_FLAG)
        for (r in 0 until rows) {
            val y0 = margin + r * (fh + rail * 2 + gapY).toFloat()
            c.drawRect(margin - 10f, y0, w - margin + 10f, y0 + fh + rail * 2, film)
            var hx = margin.toFloat()
            while (hx < w - margin - 20) {
                c.drawRoundRect(hx, y0 + 14, hx + 22, y0 + 44, 5f, 5f, hole)
                c.drawRoundRect(hx, y0 + fh + rail * 2 - 44, hx + 22, y0 + fh + rail * 2 - 14, 5f, 5f, hole)
                hx += 52
            }
            for (k in 0 until cols) {
                val i = r * cols + k
                if (i >= shots.size) break
                val cr = crop(shots[i], 1.5f)
                val dst = RectF(margin + k * fw + 8f, y0 + rail, margin + (k + 1) * fw - 8f, y0 + rail + fh)
                c.drawBitmap(cr, null, dst, pf)
                if (cr !== shots[i]) cr.recycle()
                c.drawText("${i + 1}", dst.left + 6, y0 + fh + rail * 2 - 50, edge)
                c.drawText("${i + 1}A", dst.centerX(), y0 + fh + rail * 2 - 50, edge)
                if (k == 0) c.drawText(stock, dst.left + 60, y0 + 60, edge)
            }
        }
        val label = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF555048.toInt(); textSize = 30f; typeface = Typeface.MONOSPACE }
        c.drawText("CONTACT SHEET  ·  $stock", margin.toFloat(), h - 50f, label)
        return out
    }

    /** "On the table" mockup (A17): the print lying on wood with a soft shadow and a slight curl. */
    fun tableMockup(print: Bitmap, seed: Long): Bitmap {
        val r = Random(seed)
        val w = (max(print.width, print.height) * 1.45f).roundToInt()
        val out = Bitmap.createBitmap(w, w, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        // wood: warm base with long noisy grain lines
        c.drawColor(0xFF6B4A2F.toInt())
        val grain = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE }
        for (i in 0 until 160) {
            grain.color = Color.argb(r.nextInt(10, 40), if (r.nextBoolean()) 40 else 150, if (r.nextBoolean()) 25 else 100, 15)
            grain.strokeWidth = r.nextFloat() * w * 0.006f + 1
            val y = r.nextFloat() * w
            val path = Path().apply { moveTo(0f, y); var x = 0f; while (x < w) { x += w / 8f; lineTo(x, y + (r.nextFloat() - 0.5f) * w * 0.02f) } }
            c.drawPath(path, grain)
        }
        val angle = (r.nextFloat() - 0.5f) * 10f
        c.save()
        c.rotate(angle, w / 2f, w / 2f)
        val left = (w - print.width) / 2f; val top = (w - print.height) / 2f
        val shadow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x80000000.toInt(); maskFilter = BlurMaskFilter(w * 0.02f, BlurMaskFilter.Blur.NORMAL) }
        c.drawRect(left + w * 0.012f, top + w * 0.02f, left + print.width + w * 0.012f, top + print.height + w * 0.02f, shadow)
        // gentle curl: bend the print with a sine mesh
        val mw = 12; val mh = 12
        val verts = FloatArray((mw + 1) * (mh + 1) * 2)
        var k = 0
        for (y in 0..mh) for (x in 0..mw) {
            val fx = x / mw.toFloat(); val fy = y / mh.toFloat()
            verts[k++] = left + fx * print.width + sin(fy * PI.toFloat()) * print.width * 0.006f
            verts[k++] = top + fy * print.height - sin(fx * PI.toFloat()) * print.height * 0.008f
        }
        c.drawBitmapMesh(print, mw, mh, verts, 0, null, 0, Paint(Paint.FILTER_BITMAP_FLAG))
        c.restore()
        return out
    }

    /** Back of a print (A10 "flip"): paper fibres, invented paper brand, lab date stamp. */
    fun printBack(w: Int, h: Int, date: Date, seed: Long): Bitmap {
        val out = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(out)
        c.drawColor(0xFFF1ECE0.toInt())
        val r = Random(seed)
        val fibre = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeWidth = 1.5f }
        repeat(400) {
            fibre.color = Color.argb(r.nextInt(8, 25), 120, 100, 70)
            val x = r.nextFloat() * w; val y = r.nextFloat() * h
            c.drawLine(x, y, x + (r.nextFloat() - 0.5f) * 30, y + (r.nextFloat() - 0.5f) * 30, fibre)
        }
        val logo = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x40706858; textSize = w * 0.035f; typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC) }
        var y = h * 0.12f
        while (y < h) {
            var x = -w * 0.1f + (y / h) * w * 0.2f
            while (x < w) { c.drawText("OldRell Photo Paper", x, y, logo); x += w * 0.5f }
            y += h * 0.16f
        }
        val ink = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCC5A3F8A.toInt(); textSize = w * 0.045f; typeface = Typeface.MONOSPACE }
        c.save(); c.rotate(-4f, w * 0.5f, h * 0.8f)
        c.drawText(SimpleDateFormat("MMM dd yyyy", Locale.US).format(date).uppercase() + "  ·  " + "%04d".format(r.nextInt(1, 9999)), w * 0.12f, h * 0.82f, ink)
        c.restore()
        return out
    }
}

/** Drawing helpers for one print. All sizes scale with the window width [u]. */
private class Draw(val c: Canvas, val w: Float, val h: Float, val win: RectF, val u: Float, val r: Random, val o: PrintOptions) {
    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeCap = Paint.Cap.ROUND; strokeJoin = Paint.Join.ROUND }
    private val text = Paint(Paint.ANTI_ALIAS_FLAG)
    private val hand: Typeface = Typeface.create("casual", Typeface.NORMAL)
    private val cursive: Typeface = Typeface.create("cursive", Typeface.NORMAL)

    private fun color(cl: Int) = fill.apply { color = cl; shader = null; maskFilter = null; xfermode = null }

    /** Background and card. Returns the print's outline (wear is clipped to it). */
    fun card(frame: Frame): Path {
        val full = Path().apply { addRect(0f, 0f, w, h, Path.Direction.CW) }
        when (frame) {
            Frame.NONE -> return Path().apply { addRect(win, Path.Direction.CW) }
            Frame.SQUARE_INSTANT, Frame.WIDE_INSTANT -> paperCard(0xFFF4F1EA.toInt(), 0f)
            Frame.MINI_INSTANT -> { c.drawColor(BACKDROP); return paperCard(0xFFF6F4EF.toInt(), u * 0.05f) }
            Frame.STRIP_35, Frame.NEGATIVE_35, Frame.BW_NEGATIVE -> film(frame, RectF(0f, 0f, w, h), BACKDROP)
            Frame.TAPED_STRIP -> {
                c.drawColor(0xFFEDE7DA.toInt())
                paperNoise(RectF(0f, 0f, w, h), 0x30)
                val strip = RectF(win.left - u * 0.24f, win.top - u * 0.3f, win.right + u * 0.24f, h - u * 0.05f)
                val torn = tornBottom(strip)
                c.save(); c.clipPath(torn); film(Frame.STRIP_35, strip, 0xFFEDE7DA.toInt()); c.restore()
                return torn
            }
            Frame.MEDIUM_120 -> {
                c.drawColor(0xFF0A0A0A.toInt())
                val cut = Path().apply { moveTo(0f, h * 0.45f); lineTo(u * 0.04f, h * 0.48f); lineTo(0f, h * 0.51f); close() }
                c.drawPath(cut, color(BACKDROP)) // filed notch
            }
            Frame.DECKLE -> {
                c.drawColor(BACKDROP)
                val path = scallop(RectF(0f, 0f, w, h), u * 0.028f)
                c.drawPath(path, color(0xFFF1ECDF.toInt()))
                paperNoise(RectF(0f, 0f, w, h), 0x25)
                return path
            }
            Frame.LAB_PRINT -> { c.drawColor(0xFFFBFAF7.toInt()) }
            Frame.SLIDE -> {
                c.drawColor(BACKDROP)
                val mount = Path().apply { addRoundRect(RectF(0f, 0f, w, h), u * 0.08f, u * 0.08f, Path.Direction.CW) }
                c.drawPath(mount, color(0xFFE9E3D4.toInt()))
                paperNoise(RectF(0f, 0f, w, h), 0x30)
                return mount
            }
            Frame.DIGICAM_LCD -> {
                c.drawColor(BACKDROP)
                val body = Path().apply { addRoundRect(RectF(0f, 0f, w, h), u * 0.06f, u * 0.06f, Path.Direction.CW) }
                fill.shader = LinearGradient(0f, 0f, 0f, h, 0xFF4A4E55.toInt(), 0xFF25272B.toInt(), GShader.TileMode.CLAMP)
                c.drawPath(body, fill); fill.shader = null
                c.drawRoundRect(RectF(win.left - u * 0.025f, win.top - u * 0.025f, win.right + u * 0.025f, win.bottom + u * 0.025f), u * 0.02f, u * 0.02f, color(0xFF050505.toInt()))
                return body
            }
            Frame.CABINET -> {
                c.drawColor(BACKDROP)
                fill.shader = LinearGradient(0f, 0f, w, h, 0xFFE8DCC0.toInt(), 0xFFCDBB94.toInt(), GShader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, fill); fill.shader = null
                stroke.color = 0xFF8C7650.toInt(); stroke.strokeWidth = u * 0.012f
                c.drawRect(u * 0.006f, u * 0.006f, w - u * 0.006f, h - u * 0.006f, stroke)
            }
            Frame.TINTYPE -> {
                c.drawColor(0xFF2A1E16.toInt()) // leather case
                c.drawRoundRect(RectF(u * 0.04f, u * 0.04f, w - u * 0.04f, h - u * 0.04f), u * 0.03f, u * 0.03f, color(0xFF3B2A1E.toInt()))
            }
            Frame.MOUNTED -> { c.drawColor(0xFF1F1A1C.toInt()); paperNoise(RectF(0f, 0f, w, h), 0x18, light = true) }
            Frame.GOLD_FRAME -> goldMoulding()
            Frame.SCRAPBOOK -> {
                c.drawColor(0xFFC6A37A.toInt())
                paperNoise(RectF(0f, 0f, w, h), 0x40)
                val torn = jaggedRect(RectF(win.left - u * 0.06f, win.top - u * 0.06f, win.right + u * 0.06f, win.bottom + u * 0.14f), u * 0.012f)
                c.drawPath(torn, color(0xFFF7F3EA.toInt()))
            }
        }
        return full
    }

    private fun paperCard(cl: Int, radius: Float): Path {
        val path = Path().apply { addRoundRect(RectF(0f, 0f, w, h), radius, radius, Path.Direction.CW) }
        c.drawPath(path, color(cl))
        paperNoise(RectF(0f, 0f, w, h), 0x18)
        // faint shading toward the thick bottom, where the developer pod sat
        fill.shader = LinearGradient(0f, win.bottom, 0f, h, 0x00000000, 0x14000000, GShader.TileMode.CLAMP)
        c.drawPath(path, fill); fill.shader = null
        return path
    }

    private fun paperNoise(area: RectF, alpha: Int, light: Boolean = false) {
        val n = (area.width() * area.height() / (u * u) * 900).toInt().coerceAtMost(6000)
        repeat(n) {
            fill.color = if (light) Color.argb(r.nextInt(alpha), 255, 255, 255) else Color.argb(r.nextInt(alpha), 90, 70, 40)
            c.drawCircle(area.left + r.nextFloat() * area.width(), area.top + r.nextFloat() * area.height(), u * 0.0018f, fill)
        }
    }

    /** 35mm film: base colour, partial neighbouring frames, sprocket holes. */
    private fun film(frame: Frame, area: RectF, holeColor: Int) {
        val base = when (frame) {
            Frame.NEGATIVE_35 -> 0xFFC06B33.toInt()
            Frame.BW_NEGATIVE -> 0xFFCFCCC4.toInt()
            else -> 0xFF0C0C0C.toInt()
        }
        c.drawRect(area, color(base))
        val frameGap = u * 0.06f
        val neighbour = if (frame == Frame.STRIP_35) 0xFF1E1E1E.toInt() else Color.argb(60, 0, 0, 0)
        c.drawRect(win.left, area.top, win.right, win.top - frameGap, color(neighbour))
        c.drawRect(win.left, win.bottom + frameGap, win.right, area.bottom, color(neighbour))
        // 8 perforations per 36 mm frame (frame height), on both rails
        val pitch = win.height() / 8f
        val hw = u * 0.085f; val hh = pitch * 0.55f
        var y = area.top + pitch * 0.25f
        while (y < area.bottom) {
            for (x in listOf(area.left + u * 0.06f, area.right - u * 0.06f - hw)) c.drawRoundRect(RectF(x, y, x + hw, y + hh), hh * 0.18f, hh * 0.18f, color(holeColor))
            y += pitch
        }
    }

    private fun tornBottom(rc: RectF): Path = Path().apply {
        moveTo(rc.left, rc.top); lineTo(rc.right, rc.top); lineTo(rc.right, rc.bottom - u * 0.04f)
        var x = rc.right
        while (x > rc.left) { x -= u * 0.03f; lineTo(x.coerceAtLeast(rc.left), rc.bottom - u * 0.04f + (r.nextFloat() - 0.5f) * u * 0.06f) }
        close()
    }

    private fun jaggedRect(rc: RectF, amp: Float): Path = Path().apply {
        val step = amp * 2.5f
        moveTo(rc.left, rc.top)
        var x = rc.left; while (x < rc.right) { x += step; lineTo(min(x, rc.right), rc.top + (r.nextFloat() - 0.5f) * amp * 2) }
        var y = rc.top; while (y < rc.bottom) { y += step; lineTo(rc.right + (r.nextFloat() - 0.5f) * amp * 2, min(y, rc.bottom)) }
        x = rc.right; while (x > rc.left) { x -= step; lineTo(max(x, rc.left), rc.bottom + (r.nextFloat() - 0.5f) * amp * 2) }
        y = rc.bottom; while (y > rc.top) { y -= step; lineTo(rc.left + (r.nextFloat() - 0.5f) * amp * 2, max(y, rc.top)) }
        close()
    }

    /** Scalloped (deckle) outline: a row of shallow arcs along every edge. */
    private fun scallop(rc: RectF, bump: Float): Path {
        val p = Path()
        val inset = RectF(rc.left + bump, rc.top + bump, rc.right - bump, rc.bottom - bump)
        p.addRect(inset, Path.Direction.CW)
        val nx = (inset.width() / (bump * 2.2f)).toInt(); val ny = (inset.height() / (bump * 2.2f)).toInt()
        val sx = inset.width() / nx; val sy = inset.height() / ny
        for (i in 0 until nx) {
            p.addOval(RectF(inset.left + i * sx, inset.top - bump, inset.left + (i + 1) * sx, inset.top + bump), Path.Direction.CW)
            p.addOval(RectF(inset.left + i * sx, inset.bottom - bump, inset.left + (i + 1) * sx, inset.bottom + bump), Path.Direction.CW)
        }
        for (i in 0 until ny) {
            p.addOval(RectF(inset.left - bump, inset.top + i * sy, inset.left + bump, inset.top + (i + 1) * sy), Path.Direction.CW)
            p.addOval(RectF(inset.right - bump, inset.top + i * sy, inset.right + bump, inset.top + (i + 1) * sy), Path.Direction.CW)
        }
        p.fillType = Path.FillType.WINDING
        return p
    }

    private fun goldMoulding() {
        c.drawColor(0xFF2C2117.toInt())
        val bands = intArrayOf(0xFF7A5A22.toInt(), 0xFFD9B45A.toInt(), 0xFF9C7424.toInt(), 0xFFF0D589.toInt(), 0xFF6E4E1C.toInt(), 0xFFC89E45.toInt(), 0xFF3A2A12.toInt())
        val n = bands.size
        for (i in 0 until n) {
            val inset = (win.left) * i / n
            val rc = RectF(inset, inset, w - inset, h - inset)
            fill.shader = LinearGradient(rc.left, rc.top, rc.right, rc.bottom, bands[i], bands[(i + 2) % n], GShader.TileMode.CLAMP)
            c.drawRect(rc, fill)
        }
        fill.shader = null
        // corner and mid-edge ornaments: beaded rosettes
        val beads = listOf(PointF(win.left * 0.5f, win.top * 0.5f), PointF(w - win.left * 0.5f, win.top * 0.5f),
            PointF(win.left * 0.5f, h - win.top * 0.5f), PointF(w - win.left * 0.5f, h - win.top * 0.5f),
            PointF(w / 2, win.top * 0.45f), PointF(w / 2, h - win.top * 0.45f))
        for (b in beads) {
            fill.shader = RadialGradient(b.x - u * 0.01f, b.y - u * 0.01f, u * 0.06f, 0xFFFFF0B0.toInt(), 0xFF8A6420.toInt(), GShader.TileMode.CLAMP)
            c.drawCircle(b.x, b.y, u * 0.05f, fill)
            for (k in 0 until 8) {
                val a = k * PI / 4
                c.drawCircle(b.x + cos(a).toFloat() * u * 0.075f, b.y + sin(a).toFloat() * u * 0.075f, u * 0.014f, fill)
            }
        }
        fill.shader = null
        // dark lip around the picture
        c.drawRect(win.left - u * 0.03f, win.top - u * 0.03f, win.right + u * 0.03f, win.bottom + u * 0.03f, color(0xFF1A1208.toInt()))
    }

    /** Things exposed on the film itself: date stamp, roll-start burn, instant chemistry. */
    fun inWindow(frame: Frame) {
        if (o.defects && o.rollStart && frame != Frame.NONE) {
            fill.shader = LinearGradient(win.left, 0f, win.left + win.width() * 0.45f, 0f,
                intArrayOf(0xF0FF5A10.toInt(), 0x90FF9A30.toInt(), 0x00FFB050), floatArrayOf(0f, 0.4f, 1f), GShader.TileMode.CLAMP)
            c.drawRect(win, fill); fill.shader = null
        }
        if (o.defects && frame.instant) { // reagent didn't spread evenly: dark bleed at the edges
            c.save(); c.clipRect(win)
            repeat(r.nextInt(2, 5)) {
                val x = win.left + r.nextFloat() * win.width()
                val y = if (r.nextFloat() < 0.6f) win.bottom else win.top
                val rad = win.width() * (0.08f + r.nextFloat() * 0.1f)
                fill.shader = RadialGradient(x, y, rad, intArrayOf(0x8C3A2412.toInt(), 0x403A2412, 0x003A2412), floatArrayOf(0f, 0.45f, 1f), GShader.TileMode.CLAMP)
                c.save(); c.scale(1.8f, 0.55f, x, y); c.drawCircle(x, y, rad, fill); c.restore()
            }
            fill.shader = null
            c.restore()
        }
        o.stamp?.let { stamp(it) }
        if (frame == Frame.TINTYPE) { // collodion: dark, uneven edges
            fill.shader = RadialGradient(win.centerX(), win.centerY(), win.width() * 0.7f, intArrayOf(0x00000000, 0x00000000, 0xB0000000.toInt()), floatArrayOf(0f, 0.6f, 1f), GShader.TileMode.CLAMP)
            c.drawRect(win, fill); fill.shader = null
        }
        if (frame == Frame.GOLD_FRAME) { // inner shadow cast by the moulding
            for ((x0, y0, x1, y1) in listOf(floatArrayOf(win.left, win.top, win.right, win.top + u * 0.04f))) {
                fill.shader = LinearGradient(0f, y0, 0f, y1, 0x90000000.toInt(), 0, GShader.TileMode.CLAMP)
                c.drawRect(x0, y0, x1, y1, fill)
            }
            fill.shader = LinearGradient(win.left, 0f, win.left + u * 0.03f, 0f, 0x70000000, 0, GShader.TileMode.CLAMP)
            c.drawRect(win.left, win.top, win.left + u * 0.03f, win.bottom, fill)
            fill.shader = null
        }
    }

    /** Things lying on top of the photo: mats, filed borders, LCD UI. */
    fun overWindow(frame: Frame) {
        when (frame) {
            Frame.MEDIUM_120 -> { // filed negative carrier: ragged black inner edge
                val p = Path().apply { addRect(0f, 0f, w, h, Path.Direction.CW) }
                p.addPath(jaggedRect(RectF(win.left + u * 0.015f, win.top + u * 0.015f, win.right - u * 0.015f, win.bottom - u * 0.015f), u * 0.008f))
                p.fillType = Path.FillType.EVEN_ODD
                c.drawPath(p, color(0xFF0A0A0A.toInt()))
                c.drawPath(Path().apply { moveTo(0f, h * 0.45f); lineTo(u * 0.04f, h * 0.48f); lineTo(0f, h * 0.51f); close() }, color(BACKDROP))
            }
            Frame.SLIDE -> {
                val p = Path().apply { addRect(win.left - u * 0.02f, win.top - u * 0.02f, win.right + u * 0.02f, win.bottom + u * 0.02f, Path.Direction.CW) }
                p.addRoundRect(win, u * 0.035f, u * 0.035f, Path.Direction.CCW)
                p.fillType = Path.FillType.EVEN_ODD
                c.drawPath(p, color(0xFFE9E3D4.toInt()))
            }
            Frame.TINTYPE -> { // brass oval mat with beading
                val oval = RectF(win.left + u * 0.03f, win.top + u * 0.03f, win.right - u * 0.03f, win.bottom - u * 0.03f)
                val mat = Path().apply { addRect(win.left - u * 0.06f, win.top - u * 0.06f, win.right + u * 0.06f, win.bottom + u * 0.06f, Path.Direction.CW); addOval(oval, Path.Direction.CCW) }
                mat.fillType = Path.FillType.EVEN_ODD
                fill.shader = LinearGradient(0f, win.top, w, win.bottom, intArrayOf(0xFFB08A3C.toInt(), 0xFFE9CF86.toInt(), 0xFF8A6524.toInt(), 0xFFD7B566.toInt()), null, GShader.TileMode.CLAMP)
                c.drawPath(mat, fill); fill.shader = null
                stroke.color = 0xFF6A4A18.toInt(); stroke.strokeWidth = u * 0.008f
                c.drawOval(oval, stroke)
                val ring = RectF(oval.left - u * 0.025f, oval.top - u * 0.025f, oval.right + u * 0.025f, oval.bottom + u * 0.025f)
                for (k in 0 until 48) {
                    val a = k * 2 * PI / 48
                    c.drawCircle(ring.centerX() + cos(a).toFloat() * ring.width() / 2, ring.centerY() + sin(a).toFloat() * ring.height() / 2, u * 0.007f, color(0xFFF3DE9A.toInt()))
                }
            }
            Frame.DIGICAM_LCD -> lcdUi()
            else -> {}
        }
    }

    private fun lcdUi() {
        text.color = Color.WHITE; text.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD)
        text.textSize = win.height() * 0.06f; text.setShadowLayer(3f, 1f, 1f, Color.BLACK); text.textAlign = Paint.Align.LEFT
        val pad = win.width() * 0.03f
        // battery
        stroke.color = Color.WHITE; stroke.strokeWidth = win.height() * 0.008f
        val bx = win.left + pad; val by = win.top + pad
        c.drawRect(bx, by, bx + win.width() * 0.06f, by + win.height() * 0.045f, stroke)
        for (i in 0..2) c.drawRect(bx + win.width() * (0.008f + i * 0.017f), by + win.height() * 0.01f, bx + win.width() * (0.02f + i * 0.017f), by + win.height() * 0.035f, color(Color.WHITE))
        c.drawText("▶  4M  FINE", bx + win.width() * 0.09f, by + win.height() * 0.045f, text)
        text.textAlign = Paint.Align.RIGHT
        c.drawText("1%02d/1%02d".format(o.frameNo % 100, max(o.frameNo % 100, 36)), win.right - pad, by + win.height() * 0.045f, text)
        val date = o.stamp?.date ?: Date()
        c.drawText(SimpleDateFormat("hh:mm a", Locale.US).format(date), win.right - pad, win.bottom - pad, text)
        text.textAlign = Paint.Align.LEFT
        c.drawText("F2.8  1/60", win.left + pad, win.bottom - pad, text)
        text.clearShadowLayer()
        // physical buttons and labels on the body
        text.color = 0xFFB8BCC2.toInt(); text.textSize = u * 0.04f; text.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        c.drawText("◀ BACK / NEXT ▶", win.left, win.bottom + u * 0.1f, text)
        text.textAlign = Paint.Align.RIGHT
        c.drawText("▲ DISPLAY", win.right, win.bottom + u * 0.1f, text)
        text.textAlign = Paint.Align.LEFT
        val cx = win.right + u * 0.16f
        fill.shader = RadialGradient(cx - u * 0.02f, win.centerY() - u * 0.02f, u * 0.12f, 0xFF6A6E75.toInt(), 0xFF1E2023.toInt(), GShader.TileMode.CLAMP)
        c.drawCircle(cx, win.centerY(), u * 0.1f, fill); fill.shader = null
        c.drawCircle(cx, win.centerY(), u * 0.04f, color(0xFF2B2D31.toInt()))
        for ((i, lbl) in listOf("MENU", "DISP", "DEL").withIndex()) {
            val y = win.top + u * (0.06f + i * 0.12f)
            c.drawRoundRect(RectF(cx - u * 0.07f, y, cx + u * 0.07f, y + u * 0.06f), u * 0.03f, u * 0.03f, color(0xFF1E2023.toInt()))
            text.textSize = u * 0.026f; text.textAlign = Paint.Align.CENTER
            c.drawText(lbl, cx, y + u * 0.042f, text)
        }
        text.textAlign = Paint.Align.LEFT
        text.color = 0xFFC9CDD3.toInt(); text.textSize = u * 0.05f; text.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD_ITALIC)
        c.drawText("RELL·SHOT", win.left, win.top - u * 0.04f, text)
    }

    /** Wear and ageing (A15, A20). One slider, seeded per shot. */
    fun age(frame: Frame) {
        val a = o.age
        if (a <= 0.01f) return
        c.drawColor(Color.argb((a * 70).toInt(), 205, 165, 70)) // yellowing
        fill.shader = RadialGradient(w / 2, h / 2, max(w, h) * 0.72f, intArrayOf(0, 0, Color.argb((a * 170).toInt(), 238, 222, 186)), floatArrayOf(0f, 0.55f, 1f), GShader.TileMode.CLAMP)
        c.drawRect(0f, 0f, w, h, fill); fill.shader = null // faded edges
        if (a > 0.4f) { // silvering
            fill.shader = RadialGradient(w / 2, h / 2, max(w, h) * 0.75f, intArrayOf(0, 0, Color.argb(((a - 0.4f) * 110).toInt(), 170, 185, 205)), floatArrayOf(0f, 0.8f, 1f), GShader.TileMode.CLAMP)
            c.drawRect(0f, 0f, w, h, fill); fill.shader = null
        }
        // creases: a light ridge with a dark shadow beside it
        repeat((a * 4.5f).toInt()) {
            val horizontal = r.nextBoolean()
            val p = Path()
            val start = r.nextFloat()
            if (horizontal) { p.moveTo(0f, h * start); var x = 0f; while (x < w) { x += w / 10; p.lineTo(x, h * start + (r.nextFloat() - 0.5f) * u * 0.03f) } }
            else { p.moveTo(w * start, 0f); var y = 0f; while (y < h) { y += h / 10; p.lineTo(w * start + (r.nextFloat() - 0.5f) * u * 0.03f, y) } }
            stroke.color = Color.argb((a * 150).toInt(), 255, 252, 240); stroke.strokeWidth = u * 0.005f
            c.drawPath(p, stroke)
            c.save(); c.translate(u * 0.004f, u * 0.004f)
            stroke.color = Color.argb((a * 90).toInt(), 40, 30, 20); stroke.strokeWidth = u * 0.003f
            c.drawPath(p, stroke); c.restore()
        }
        if (a > 0.5f) { // cracked emulsion: short branching walks
            stroke.strokeWidth = u * 0.0022f
            repeat(((a - 0.5f) * 8).toInt() + 1) {
                var x = win.left + r.nextFloat() * win.width(); var y = win.top + r.nextFloat() * win.height()
                var ang = r.nextFloat() * 6.28f
                repeat(40) {
                    ang += (r.nextFloat() - 0.5f) * 1.2f
                    val nx = x + cos(ang) * u * 0.02f; val ny = y + sin(ang) * u * 0.02f
                    stroke.color = Color.argb((a * 120).toInt(), 50, 40, 30); c.drawLine(x, y, nx, ny, stroke)
                    stroke.color = Color.argb((a * 90).toInt(), 255, 250, 235); c.drawLine(x + 1.5f, y + 1.5f, nx + 1.5f, ny + 1.5f, stroke)
                    if (r.nextFloat() < 0.15f) ang += if (r.nextBoolean()) 1.3f else -1.3f
                    x = nx; y = ny
                }
            }
        }
        repeat((a * 3).toInt()) { // stains
            val cx = r.nextFloat() * w; val cy = r.nextFloat() * h; val rad = u * (0.04f + r.nextFloat() * 0.1f)
            val blob = Path()
            repeat(6) { blob.addCircle(cx + (r.nextFloat() - 0.5f) * rad, cy + (r.nextFloat() - 0.5f) * rad, rad * (0.4f + r.nextFloat() * 0.5f), Path.Direction.CW) }
            c.drawPath(blob, color(Color.argb((a * 45).toInt(), 140, 95, 40)))
            stroke.color = Color.argb((a * 60).toInt(), 110, 70, 30); stroke.strokeWidth = u * 0.003f
            c.drawPath(blob, stroke)
        }
        if (a > 0.45f) { // fingerprint
            val cx = r.nextFloat() * w; val cy = r.nextFloat() * h
            stroke.color = Color.argb((a * 30).toInt(), 80, 60, 40); stroke.strokeWidth = u * 0.002f
            for (k in 1..14) c.drawArc(RectF(cx - k * u * 0.006f, cy - k * u * 0.008f, cx + k * u * 0.006f, cy + k * u * 0.008f), r.nextFloat() * 40f, 260f + r.nextFloat() * 60f, false, stroke)
        }
        // dust and scratches
        repeat((a * 140).toInt()) {
            c.drawCircle(r.nextFloat() * w, r.nextFloat() * h, u * (0.0015f + r.nextFloat() * 0.003f),
                color(if (r.nextBoolean()) Color.argb(160, 255, 255, 255) else Color.argb(140, 20, 15, 10)))
        }
        stroke.strokeWidth = u * 0.0018f
        repeat((a * 14).toInt()) {
            stroke.color = Color.argb(110, 255, 255, 250)
            val x = r.nextFloat() * w; val y = r.nextFloat() * h; val len = u * (0.1f + r.nextFloat() * 0.5f); val ang = r.nextFloat() * 6.28f
            c.drawLine(x, y, x + cos(ang) * len, y + sin(ang) * len, stroke)
        }
        if (a > 0.3f) corners(a)
        if (a > 0.6f) tape(a)
        if (a > 0.7f) pinHoles()
    }

    private fun corners(a: Float) {
        for ((cx, cy) in listOf(0f to 0f, w to 0f, 0f to h, w to h)) {
            val p = Path(); p.moveTo(cx, cy)
            repeat(7) { p.lineTo(cx + (if (cx == 0f) 1 else -1) * r.nextFloat() * u * 0.06f * a, cy + (if (cy == 0f) 1 else -1) * r.nextFloat() * u * 0.06f * a) }
            p.close()
            c.drawPath(p, color(Color.argb(200, 245, 240, 228)))
        }
    }

    private fun tape(a: Float) {
        val n = if (r.nextBoolean()) 1 else 2
        repeat(n) { i ->
            c.save()
            val x = if (i == 0) w * 0.08f else w * 0.92f
            c.rotate(if (i == 0) -35f else 35f, x, 0f)
            val tw = u * 0.32f; val th = u * 0.09f
            val p = Path().apply {
                moveTo(x - tw / 2, -th / 2)
                var xx = x - tw / 2; while (xx < x + tw / 2) { xx += th / 4; lineTo(xx, -th / 2 + (r.nextFloat() - 0.5f) * th * 0.15f) }
                lineTo(x + tw / 2, th / 2)
                xx = x + tw / 2; while (xx > x - tw / 2) { xx -= th / 4; lineTo(xx, th / 2 + (r.nextFloat() - 0.5f) * th * 0.15f) }
                close()
            }
            c.drawPath(p, color(Color.argb((90 + a * 80).toInt(), 225, 200, 140)))
            c.restore()
        }
    }

    private fun pinHoles() {
        repeat(r.nextInt(1, 3)) {
            val x = w * (0.3f + r.nextFloat() * 0.4f); val y = u * 0.03f + r.nextFloat() * u * 0.04f
            c.drawCircle(x, y, u * 0.008f, color(0xFF15120F.toInt()))
            stroke.color = 0x80FFFFFF.toInt(); stroke.strokeWidth = u * 0.003f
            c.drawCircle(x, y, u * 0.011f, stroke)
        }
    }

    /** Printed and handwritten things on the frame itself. */
    fun decorate(frame: Frame) {
        when (frame) {
            Frame.SQUARE_INSTANT, Frame.MINI_INSTANT, Frame.WIDE_INSTANT -> caption(RectF(win.left, win.bottom, win.right, h), 0xFF2B2A33.toInt())
            Frame.STRIP_35, Frame.NEGATIVE_35, Frame.BW_NEGATIVE, Frame.TAPED_STRIP -> edgePrint(frame)
            Frame.MEDIUM_120 -> {
                text.color = 0xFFD8D2C0.toInt(); text.textSize = u * 0.035f; text.typeface = Typeface.MONOSPACE; text.textAlign = Paint.Align.LEFT
                c.drawText("${o.stockName}  120  SAFETY FILM   ▸${o.frameNo}", win.left, win.top - u * 0.04f, text)
            }
            Frame.SLIDE -> {
                text.color = 0xFF6A6250.toInt(); text.textSize = u * 0.05f; text.typeface = Typeface.MONOSPACE; text.textAlign = Paint.Align.CENTER
                c.drawText("◀ ${o.frameNo} ▶", w / 2, win.top - u * 0.11f, text)
                caption(RectF(win.left - u * 0.3f, win.bottom + u * 0.05f, win.right + u * 0.3f, h - u * 0.04f), 0xFF2C3E7A.toInt())
            }
            Frame.CABINET -> {
                stroke.color = 0xFFB8963F.toInt(); stroke.strokeWidth = u * 0.006f
                c.drawRect(win.left - u * 0.02f, win.top - u * 0.02f, win.right + u * 0.02f, win.bottom + u * 0.02f, stroke)
                stroke.strokeWidth = u * 0.003f
                c.drawRect(win.left - u * 0.035f, win.top - u * 0.035f, win.right + u * 0.035f, win.bottom + u * 0.035f, stroke)
                text.color = 0xFF7D6532.toInt(); text.textAlign = Paint.Align.CENTER
                text.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC); text.textSize = u * 0.085f
                c.drawText("Rell & Sons", w / 2, win.bottom + u * 0.16f, text)
                text.typeface = Typeface.create(Typeface.SERIF, Typeface.NORMAL); text.textSize = u * 0.04f; text.letterSpacing = 0.2f
                c.drawText("FINE PORTRAITS · EST. 1889", w / 2, win.bottom + u * 0.23f, text)
                text.letterSpacing = 0f
                if (o.caption.isNotBlank()) caption(RectF(win.left, win.bottom + u * 0.24f, win.right, h), 0xFF3A3A6A.toInt())
            }
            Frame.MOUNTED -> {
                fill.color = 0xFFF5F1E8.toInt()
                stroke.color = 0x60000000; stroke.strokeWidth = u * 0.004f
                c.drawRect(win.left - u * 0.025f, win.top - u * 0.025f, win.right + u * 0.025f, win.top, fill)
                c.drawRect(win.left - u * 0.025f, win.bottom, win.right + u * 0.025f, win.bottom + u * 0.025f, fill)
                c.drawRect(win.left - u * 0.025f, win.top, win.left, win.bottom, fill)
                c.drawRect(win.right, win.top, win.right + u * 0.025f, win.bottom, fill)
                if (o.caption.isNotBlank()) {
                    text.color = 0xFFCFC6B4.toInt(); text.typeface = Typeface.create(Typeface.SERIF, Typeface.ITALIC); text.textSize = u * 0.05f; text.textAlign = Paint.Align.CENTER
                    c.drawText(o.caption, w / 2, win.bottom + u * 0.17f, text)
                }
            }
            Frame.SCRAPBOOK -> scrapbook()
            Frame.LAB_PRINT -> { // glossy sheen
                fill.shader = LinearGradient(0f, 0f, w, h, intArrayOf(0, 0x22FFFFFF, 0), floatArrayOf(0.3f, 0.45f, 0.6f), GShader.TileMode.CLAMP)
                c.drawRect(0f, 0f, w, h, fill); fill.shader = null
            }
            else -> {}
        }
    }

    private fun caption(area: RectF, ink: Int) {
        if (o.caption.isBlank()) return
        text.color = ink; text.typeface = hand; text.textAlign = Paint.Align.CENTER
        text.textSize = min(area.height() * 0.42f, u * 0.1f)
        while (text.measureText(o.caption) > area.width() * 0.92f && text.textSize > u * 0.02f) text.textSize *= 0.92f
        c.save(); c.rotate(-2.5f, area.centerX(), area.centerY())
        c.drawText(o.caption, area.centerX(), area.centerY() + text.textSize * 0.35f, text)
        c.restore()
    }

    private fun edgePrint(frame: Frame) {
        val ink = when (frame) {
            Frame.NEGATIVE_35 -> 0xFF5A2A0C.toInt()
            Frame.BW_NEGATIVE -> 0xFF3A3A36.toInt()
            else -> 0xFFE8A93A.toInt()
        }
        text.color = ink; text.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); text.textSize = u * 0.05f
        val railR = win.right + u * 0.045f
        c.save(); c.rotate(90f, railR, win.top)
        c.drawText("${o.stockName}   ▶ ${o.frameNo}   ${o.frameNo}A", railR + u * 0.05f, win.top - u * 0.002f, text)
        c.restore()
        val railL = win.left - u * 0.09f
        c.save(); c.rotate(90f, railL, win.top)
        c.drawText("${o.frameNo}     ${o.frameNo}A", railL + win.height() * 0.6f, win.top, text)
        c.restore()
        // DX-style barcode on the left rail
        var y = win.top + win.height() * 0.1f
        while (y < win.top + win.height() * 0.45f) {
            val bh = u * (0.006f + r.nextFloat() * 0.012f)
            c.drawRect(railL - u * 0.03f, y, railL + u * 0.01f, y + bh, color(ink))
            y += bh + u * (0.006f + r.nextFloat() * 0.01f)
        }
        if (frame == Frame.TAPED_STRIP) { // masking tape holding the top of the strip
            c.save(); c.rotate(-4f, w / 2, win.top - u * 0.32f)
            val tape = RectF(w * 0.18f, win.top - u * 0.42f, w * 0.82f, win.top - u * 0.24f)
            c.drawRect(tape, color(0xD8E9DDB8.toInt()))
            paperNoise(tape, 0x30)
            c.restore()
        }
    }

    private fun scrapbook() {
        // washi tape on two corners
        for ((x, y, ang) in listOf(Triple(win.left, win.top, -30f), Triple(win.right, win.bottom + u * 0.08f, -30f))) {
            c.save(); c.rotate(ang, x, y)
            val rc = RectF(x - u * 0.16f, y - u * 0.045f, x + u * 0.16f, y + u * 0.045f)
            c.drawRect(rc, color(0xB0E8A0A8.toInt()))
            stroke.color = 0x60FFFFFF; stroke.strokeWidth = u * 0.012f
            var sx = rc.left; while (sx < rc.right) { c.drawLine(sx, rc.top, sx + u * 0.04f, rc.bottom, stroke); sx += u * 0.05f }
            c.restore()
        }
        // postage stamp with perforated edge
        val st = RectF(w - u * 0.24f, u * 0.05f, w - u * 0.05f, u * 0.27f)
        c.drawRect(st, color(0xFFF7F1E3.toInt()))
        var px = st.left; while (px <= st.right) { c.drawCircle(px, st.top, u * 0.008f, color(0xFFC6A37A.toInt())); c.drawCircle(px, st.bottom, u * 0.008f, color(0xFFC6A37A.toInt())); px += u * 0.022f }
        var py = st.top; while (py <= st.bottom) { c.drawCircle(st.left, py, u * 0.008f, color(0xFFC6A37A.toInt())); c.drawCircle(st.right, py, u * 0.008f, color(0xFFC6A37A.toInt())); py += u * 0.022f }
        c.drawRect(st.left + u * 0.02f, st.top + u * 0.02f, st.right - u * 0.02f, st.bottom - u * 0.05f, color(0xFF6F8F7A.toInt()))
        text.color = 0xFF7A3B2E.toInt(); text.textSize = u * 0.03f; text.typeface = Typeface.create(Typeface.SERIF, Typeface.BOLD); text.textAlign = Paint.Align.CENTER
        c.drawText("25c", st.centerX(), st.bottom - u * 0.015f, text)
        // ticket stub
        c.save(); c.rotate(-8f, u * 0.2f, h - u * 0.2f)
        val tk = RectF(u * 0.04f, h - u * 0.34f, u * 0.46f, h - u * 0.16f)
        val tp = Path().apply { addRect(tk, Path.Direction.CW); addCircle(tk.left, tk.centerY(), u * 0.03f, Path.Direction.CCW); addCircle(tk.right, tk.centerY(), u * 0.03f, Path.Direction.CCW); fillType = Path.FillType.EVEN_ODD }
        c.drawPath(tp, color(0xFFE6C36A.toInt()))
        text.color = 0xFF7A2E1E.toInt(); text.textSize = u * 0.05f; text.typeface = Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)
        c.drawText("ADMIT ONE", tk.centerX(), tk.centerY() + u * 0.01f, text)
        text.textSize = u * 0.025f; text.typeface = Typeface.MONOSPACE
        c.drawText("Nº %06d".format(r.nextInt(999999)), tk.centerX(), tk.bottom - u * 0.02f, text)
        c.restore()
        // a piece of film strip
        c.save(); c.rotate(12f, w - u * 0.25f, h - u * 0.25f)
        val fs = RectF(w - u * 0.4f, h - u * 0.36f, w - u * 0.06f, h - u * 0.2f)
        c.drawRect(fs, color(0xFF111111.toInt()))
        var hx = fs.left + u * 0.01f; while (hx < fs.right - u * 0.02f) { c.drawRect(hx, fs.top + u * 0.012f, hx + u * 0.018f, fs.top + u * 0.032f, color(0xFFC6A37A.toInt())); c.drawRect(hx, fs.bottom - u * 0.032f, hx + u * 0.018f, fs.bottom - u * 0.012f, color(0xFFC6A37A.toInt())); hx += u * 0.035f }
        c.drawRect(fs.left + u * 0.03f, fs.top + u * 0.045f, fs.centerX() - u * 0.01f, fs.bottom - u * 0.045f, color(0xFF3A3530.toInt()))
        c.drawRect(fs.centerX() + u * 0.01f, fs.top + u * 0.045f, fs.right - u * 0.03f, fs.bottom - u * 0.045f, color(0xFF4A4038.toInt()))
        c.restore()
        // handwritten note and doodle stars
        val note = o.caption.ifBlank { "good days ♥" }
        text.color = 0xFF3B2F2A.toInt(); text.typeface = cursive; text.textSize = u * 0.075f; text.textAlign = Paint.Align.CENTER
        c.save(); c.rotate(-3f, w / 2, win.bottom + u * 0.12f)
        c.drawText(note, w / 2, win.bottom + u * 0.12f, text)
        c.restore()
        stroke.color = 0xFF3B2F2A.toInt(); stroke.strokeWidth = u * 0.004f
        for (k in 0 until 3) star(u * (0.08f + k * 0.05f), u * (0.1f + k * 0.07f), u * 0.025f)
    }

    private fun star(x: Float, y: Float, s: Float) {
        val p = Path()
        for (i in 0..10) {
            val rr = if (i % 2 == 0) s else s * 0.45f
            val a = -PI / 2 + i * PI / 5
            val px = x + cos(a).toFloat() * rr; val py = y + sin(a).toFloat() * rr
            if (i == 0) p.moveTo(px, py) else p.lineTo(px, py)
        }
        c.drawPath(p, stroke)
    }

    // ---------------------------------------------------------------- date stamp (B8)

    private fun stamp(s: Stamp) {
        val txt = SimpleDateFormat("MM dd ''yy", Locale.US).format(s.date)
        val dh = win.height() * 0.045f
        val margin = win.width() * 0.05f
        val glow = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color; maskFilter = BlurMaskFilter(dh * 0.35f, BlurMaskFilter.Blur.NORMAL); alpha = 170 }
        val core = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = s.color }
        val width = if (s.style == 0) segWidth(txt, dh) else {
            text.typeface = Typeface.create(Typeface.MONOSPACE, Typeface.BOLD); text.textSize = dh * 1.25f; text.measureText(txt)
        }
        val right = s.corner == 0 || s.corner == 2
        val bottom = s.corner <= 1
        val x = if (right) win.right - margin - width else win.left + margin
        val y = if (bottom) win.bottom - margin - dh else win.top + margin
        for (p in listOf(glow, core)) {
            if (s.style == 0) segText(txt, x, y, dh, p)
            else { text.color = p.color; text.maskFilter = p.maskFilter; text.alpha = p.alpha; text.textAlign = Paint.Align.LEFT; c.drawText(txt, x, y + dh, text); text.maskFilter = null; text.alpha = 255 }
        }
    }

    private fun segWidth(t: String, h: Float) = t.sumOf { (if (it == ' ' || it == '\'') h * 0.35f else h * 0.62f).toDouble() }.toFloat()

    /** Seven-segment LED digits drawn as polygons: no font file needed. */
    private fun segText(t: String, x0: Float, y: Float, h: Float, p: Paint) {
        var x = x0
        val sw = h * 0.11f
        val dw = h * 0.48f
        for (ch in t) {
            when (ch) {
                ' ' -> x += h * 0.35f
                '\'' -> { c.drawRect(x + h * 0.1f, y, x + h * 0.1f + sw, y + h * 0.3f, p); x += h * 0.35f }
                in '0'..'9' -> {
                    val on = SEGS[ch - '0']
                    val half = h / 2
                    fun hseg(yy: Float) = c.drawRect(x + sw, yy - sw / 2, x + dw - sw, yy + sw / 2, p)
                    fun vseg(xx: Float, y1: Float, y2: Float) = c.drawRect(xx - sw / 2, y1 + sw / 2, xx + sw / 2, y2 - sw / 2, p)
                    if (on and 1 != 0) hseg(y)                       // a
                    if (on and 2 != 0) vseg(x + dw - sw / 2, y, y + half) // b
                    if (on and 4 != 0) vseg(x + dw - sw / 2, y + half, y + h) // c
                    if (on and 8 != 0) hseg(y + h)                   // d
                    if (on and 16 != 0) vseg(x + sw / 2, y + half, y + h) // e
                    if (on and 32 != 0) vseg(x + sw / 2, y, y + half) // f
                    if (on and 64 != 0) hseg(y + half)               // g
                    x += h * 0.62f
                }
                else -> x += h * 0.62f
            }
        }
    }

    companion object {
        //                         0     1    2     3     4     5     6     7    8     9
        private val SEGS = intArrayOf(63, 6, 91, 79, 102, 109, 125, 7, 127, 111)
    }
}
