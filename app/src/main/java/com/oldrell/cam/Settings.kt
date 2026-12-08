package com.oldrell.cam

import android.content.Context

/** Everything the user picks, remembered between launches (roadmap C8). */
class Settings(ctx: Context) {
    private val p = ctx.getSharedPreferences("oldrell", Context.MODE_PRIVATE)

    var look by StrPref("look", "GOLDEN 200")
    var frame by StrPref("frame", "NONE")
    var front by BoolPref("front", false)
    var flash by IntPref("flash", 0)            // 0 off, 1 on, 2 auto
    var timer by IntPref("timer", 0)            // seconds: 0, 3, 10
    var grid by BoolPref("grid", false)
    var level by BoolPref("level", false)
    var aspect by StrPref("aspect", "3:4")      // used when frame = NONE
    var intensity by FloatPref("intensity", 1f)
    var age by FloatPref("age", 0f)
    var caption by StrPref("caption", "")
    var stampMode by IntPref("stampMode", 0)    // 0 per look, 1 always, 2 never
    var stampStyle by IntPref("stampStyle", 0)  // 0 LED 7-segment, 1 digital
    var stampColor by IntPref("stampColor", 0)  // index into STAMP_COLORS
    var stampCorner by IntPref("stampCorner", 0) // 0 BR, 1 BL, 2 TR, 3 TL
    var customDate by LongPref("customDate", 0L) // 0 = today
    var roll by IntPref("roll", 0)              // 0 off, 24, 36
    var rollCount by IntPref("rollCount", 0)
    var develop by IntPref("develop", 0)        // 0 instant, 1 when roll ends, 2 after 1 hour
    var saveOriginal by BoolPref("saveOriginal", false)
    var skin by IntPref("skin", 0)
    var defects by BoolPref("defects", true)    // random leak per shot, roll-start burn, instant chemistry
    var boothTheme by IntPref("boothTheme", 0)
    var mode by StrPref("mode", "PHOTO")
    var lookOrder by StrPref("lookOrder", "")   // look names, one per line; empty = default order
    var hiddenLooks by StrPref("hiddenLooks", "") // look names hidden from the looks bar, one per line

    private inner class StrPref(val k: String, val d: String) {
        operator fun getValue(t: Any, prop: Any): String = p.getString(k, d) ?: d
        operator fun setValue(t: Any, prop: Any, v: String) = p.edit().putString(k, v).apply()
    }
    private inner class BoolPref(val k: String, val d: Boolean) {
        operator fun getValue(t: Any, prop: Any) = p.getBoolean(k, d)
        operator fun setValue(t: Any, prop: Any, v: Boolean) = p.edit().putBoolean(k, v).apply()
    }
    private inner class IntPref(val k: String, val d: Int) {
        operator fun getValue(t: Any, prop: Any) = p.getInt(k, d)
        operator fun setValue(t: Any, prop: Any, v: Int) = p.edit().putInt(k, v).apply()
    }
    private inner class LongPref(val k: String, val d: Long) {
        operator fun getValue(t: Any, prop: Any) = p.getLong(k, d)
        operator fun setValue(t: Any, prop: Any, v: Long) = p.edit().putLong(k, v).apply()
    }
    private inner class FloatPref(val k: String, val d: Float) {
        operator fun getValue(t: Any, prop: Any) = p.getFloat(k, d)
        operator fun setValue(t: Any, prop: Any, v: Float) = p.edit().putFloat(k, v).apply()
    }
}

val STAMP_COLORS = intArrayOf(0xFFFF8A1F.toInt(), 0xFFFF3B2E.toInt(), 0xFFFFD23A.toInt(), 0xFF7CFF6B.toInt())
