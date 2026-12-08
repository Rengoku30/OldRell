package com.oldrell.cam

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class CropScaleTest {
    @Test fun sensorTurnedUprightFillsPortraitViewExactly() {
        assertEquals(Pair(1f, 1f), cropScale(1440, 1080, swapped = true, viewW = 1080, viewH = 1440))
    }

    @Test fun widerImageCropsSides() {
        val (sx, sy) = cropScale(1920, 1080, swapped = false, viewW = 1080, viewH = 1080)
        assertEquals(1080f / 1920f, sx, 1e-4f)
        assertEquals(1f, sy, 0f)
    }

    @Test fun tallerImageCropsTopAndBottom() {
        val (sx, sy) = cropScale(1920, 1080, swapped = true, viewW = 1080, viewH = 1080)
        assertEquals(1f, sx, 0f)
        assertEquals(1080f / 1920f, sy, 1e-4f)
    }

    @Test fun everyLookHasWellFormedArrays() {
        for (l in allLooks(listOf("my.cube"))) {
            for (a in listOf(l.gamma, l.lift, l.gain, l.tint, l.leakColor, l.shadowTint, l.highTint)) assertEquals(l.name, 3, a.size)
            assertEquals(l.name, 9, l.mix.size)
        }
        assertEquals(LOOKS.map { it.name }.toSet().size, LOOKS.size) // names are unique (settings key)
    }

    @Test fun cubeLutParsesIntoStripLayout() {
        // 2x2x2 identity-ish LUT: red fastest, then green, then blue.
        val cube = buildString {
            append("TITLE \"t\"\nLUT_3D_SIZE 2\n")
            for (b in 0..1) for (g in 0..1) for (r in 0..1) append("$r $g $b\n")
        }
        val d = Luts.parse(cube)
        assertEquals(2, d.n)
        // texel for r=1,g=0,b=1 lives at x = r + b*n = 3, y = g = 0
        val at = (0 * 4 + 3) * 4
        assertEquals(255, d.pixels.get(at).toInt() and 0xFF)
        assertEquals(0, d.pixels.get(at + 1).toInt() and 0xFF)
        assertEquals(255, d.pixels.get(at + 2).toInt() and 0xFF)
    }

    @Test fun badLutIsRejected() {
        var threw = false
        try { Luts.parse("LUT_3D_SIZE 4\n0 0 0\n") } catch (e: IllegalArgumentException) { threw = true }
        assertTrue(threw)
    }

    @Test fun framePadsAreSane() {
        for (f in Frame.values()) {
            assertEquals(f.name, 4, f.pads.size)
            assertTrue(f.name, f.pads.all { it >= 0f })
            if (f != Frame.NONE) assertTrue(f.name, f.aspect > 0f)
        }
    }
}
