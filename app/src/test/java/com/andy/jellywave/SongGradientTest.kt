package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SongGradientTest {
    private fun cover(vararg parts: Pair<Int, Int>): IntArray = parts.flatMap { (rgb, n) -> List(n) { 0xFF000000.toInt() or rgb } }.toIntArray()

    private fun hue(argb: Int): Double {
        val r = (argb shr 16 and 255) / 255.0; val g = (argb shr 8 and 255) / 255.0; val b = (argb and 255) / 255.0
        val max = maxOf(r, g, b); val d = max - minOf(r, g, b)
        if (d == 0.0) return -1.0
        val h = when (max) { r -> 60 * (((g - b) / d) % 6); g -> 60 * ((b - r) / d + 2); else -> 60 * ((r - g) / d + 4) }
        return (h + 360) % 360
    }

    private fun sat(argb: Int): Double {
        val r = argb shr 16 and 255; val g = argb shr 8 and 255; val b = argb and 255
        val max = maxOf(r, g, b); return if (max == 0) 0.0 else (max - minOf(r, g, b)).toDouble() / max
    }

    @Test fun oneColorRunsOnToItsNeighbours() {
        val c = SongGradient.of(cover(0xE07020 to 2000, 0x101010 to 304))   // orange on black
        assertEquals(3, c.size)
        assertTrue(hue(c[0]) in 20.0..35.0)
        assertTrue(hue(c[1]) > hue(c[0]) + 15 && hue(c[2]) > hue(c[1]) + 15)
    }

    @Test fun twoColorsSweepFromTheVividOneToTheOther() {
        // Mostly a dull green, with a smaller but vivid orange: the sweep starts at the orange and ends at the green.
        val c = SongGradient.of(cover(0x5A9A5A to 1500, 0xF08A10 to 600, 0x000000 to 204))
        assertTrue(hue(c[0]) in 25.0..45.0)
        assertTrue(hue(c[1]) in 55.0..100.0)
        assertTrue(hue(c[2]) in 105.0..135.0)
    }

    @Test fun colorsTooFarApartDontSweepRoundTheWheel() {
        // Orange and blue are opposite: the sweep stays near the orange rather than going through every color.
        val c = SongGradient.of(cover(0x2050E0 to 1000, 0xF08A10 to 1000, 0x000000 to 304))
        val start = hue(c[0])
        for (x in c) { val d = kotlin.math.abs(hue(x) - start); assertTrue(minOf(d, 360 - d) <= 60) }
    }

    @Test fun blackAndWhiteGetsASheenNotGrey() {
        val pixels = IntArray(48 * 48) { i -> val v = (i * 37) % 256; 0xFF000000.toInt() or (v shl 16) or (v shl 8) or v }
        val c = SongGradient.of(pixels)
        assertTrue(c.toSet().size == 3)
        assertTrue(sat(c[0]) > 0.2 && sat(c[2]) > 0.2)
    }

    @Test fun aWarmGreyKeepsItsWarmth() {
        val c = SongGradient.of(cover(0xC8BCA8 to 1800, 0x8A8070 to 504))   // beige
        assertTrue(hue(c[0]) in 20.0..60.0)
    }

    @Test fun everyColorShowsOnTheDarkPlayer() {
        for (rgb in listOf(0x1020C0, 0x601080, 0x0A6020, 0xC01010, 0x303030, 0xFFFFFF)) {
            for (x in SongGradient.of(cover(rgb to 2304))) assertTrue("%06X from %06X".format(x and 0xFFFFFF, rgb), SongGradient.luminance(x) >= 0.2)
        }
    }
}
