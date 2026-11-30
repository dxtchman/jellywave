package com.andy.jellywave

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.hypot
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The song's colors for the player's waveform, the ring round the cover and the play button: three colors from the
 * cover that sweep smoothly from one to the next (blue → green → yellow…), bright enough to glow on the dark player.
 *
 * The cover's colors are sorted round the color wheel, weighted by how strong and how common each is, so a small
 * bright detail counts as well as a big dull area. The sweep starts at the cover's most vivid color and runs to another
 * of its colors (through one between them, or the shade halfway); a cover with one color runs on to that color's
 * neighbours (orange → yellow → green). A grey cover gets a metallic sheen from whatever warmth or coolness it has, and
 * a truly black-and-white one a silvery cool-to-warm one. Shared by the phone and the PC.
 */
object SongGradient {
    private const val BINS = 36

    /** Below this much color per pixel (on average), a cover counts as grey. */
    private const val COLORFUL = 0.012

    /** A second or third color counts when it's at least this strong next to the cover's main one. */
    private const val MINOR = 0.12

    /** How far apart round the color wheel (degrees) the colors a song sweeps between must be, at least and at most. */
    private const val APART = 35.0
    private const val REACH = 130.0

    private class Hsv(val h: Double, val s: Double, val v: Double)

    /** The song's three colors (0xFFRRGGBB) from [pixels] (0xAARRGGBB; a small copy of the cover is plenty). */
    fun of(pixels: IntArray): IntArray {
        val w = DoubleArray(BINS); val cx = DoubleArray(BINS); val cy = DoubleArray(BINS)
        val ss = DoubleArray(BINS); val sv = DoubleArray(BINS)
        var seen = 0; var lit = 0; var fx = 0.0; var fy = 0.0
        for (px in pixels) {
            if ((px ushr 24) < 128) continue
            seen++
            val r = (px shr 16 and 255) / 255.0; val g = (px shr 8 and 255) / 255.0; val b = (px and 255) / 255.0
            val max = maxOf(r, g, b); val d = max - minOf(r, g, b)
            if (max < 0.12) continue
            if (max >= 0.2) lit++
            if (d <= 0.0) continue
            val s = d / max
            val h = hueOf(r, g, b, max, d)
            val rad = h * PI / 180
            // A grey cover's faint tint: averaged as directions round the wheel, so random speckle cancels out.
            if (max >= 0.2) { fx += cos(rad) * s; fy += sin(rad) * s }
            if (s >= 0.2 && max >= 0.22 && d >= 0.1) {
                val i = (h / (360.0 / BINS)).toInt().coerceIn(0, BINS - 1)
                w[i] += d; cx[i] += cos(rad) * d; cy[i] += sin(rad) * d; ss[i] += s * d; sv[i] += max * d
            }
        }
        if (seen == 0) return chrome()
        if (w.sum() / seen < COLORFUL) {
            val tint = if (lit == 0) 0.0 else hypot(fx, fy) / lit
            return if (tint >= 0.025) tinted(deg(atan2(fy, fx))) else chrome()
        }

        val sm = DoubleArray(BINS) { w[(it + BINS - 1) % BINS] * 0.5 + w[it] + w[(it + 1) % BINS] * 0.5 }
        val peaks = (0 until BINS).filter { sm[it] > 0 && sm[it] >= sm[(it + BINS - 1) % BINS] && sm[it] > sm[(it + 1) % BINS] }
            .sortedByDescending { sm[it] }
        if (peaks.isEmpty()) return chrome()
        val top = sm[peaks[0]]
        // Each strong enough color: its average shade, and how much of the cover it is (next to the biggest).
        val found = peaks.filter { sm[it] >= top * MINOR }.map { i ->
            var tw = 0.0; var tx = 0.0; var ty = 0.0; var ts = 0.0; var tv = 0.0
            for (k in -1..1) {
                val j = (i + k + BINS) % BINS
                tw += w[j]; tx += cx[j]; ty += cy[j]; ts += ss[j]; tv += sv[j]
            }
            Hsv(deg(atan2(ty, tx)), ts / tw, tv / tw) to sm[i] / top
        }
        // The main color is the most vivid one with real presence (like the cover's "vibrant" color), not just the biggest.
        val (main, _) = found.maxBy { (c, share) -> sqrt(share) * c.s * c.s }
        // It sweeps to the strongest other color within a third of the way round the wheel, preferring one further
        // along (more of a sweep); with none, along to its own neighbours (orange → yellow → green).
        val far = found.filter { (c, _) -> gap(c.h, main.h) in APART..REACH }.maxByOrNull { (c, share) -> share * gap(c.h, main.h) }?.first
        val stops = if (far == null) listOf(main, Hsv(main.h + 25, main.s, main.v), Hsv(main.h + 50, main.s, main.v))
        else {
            // A real color of the cover partway between them makes the middle; otherwise the shade halfway.
            val mid = found.map { it.first }.firstOrNull { it !== main && it !== far && within(it.h, main.h, far.h) }
            listOf(main, mid ?: between(main, far), far)
        }
        return IntArray(3) { show(stops[it]) }
    }

    /** Whether hue [h] lies on the short way round from [a] to [b], clear of both ends. */
    private fun within(h: Double, a: Double, b: Double): Boolean =
        gap(a, h) >= 20 && gap(h, b) >= 20 && abs(gap(a, h) + gap(h, b) - gap(a, b)) < 1

    /** The shade halfway between two colors, the short way round the wheel. */
    private fun between(a: Hsv, b: Hsv): Hsv {
        var d = (b.h - a.h) % 360.0
        if (d > 180) d -= 360.0
        if (d < -180) d += 360.0
        return Hsv(a.h + d / 2, (a.s + b.s) / 2, (a.v + b.v) / 2)
    }

    /** A cover color made to glow on the dark player: rich, bright, and light enough to stand out. */
    private fun show(c: Hsv): Int {
        var s = (c.s * 1.25).coerceIn(0.6, 0.8)
        val v = c.v.coerceIn(0.9, 1.0)
        var rgb = rgbOf(c.h, s, v)
        while (luminance(rgb) < 0.2 && s > 0.4) { s -= 0.03; rgb = rgbOf(c.h, s, v) }
        return rgb
    }

    /** A grey cover with a warm or cool cast: like light on metal, from that cast to a pearly white to its opposite. */
    private fun tinted(h: Double): IntArray = intArrayOf(rgbOf(h, 0.42, 0.95), rgbOf(h + 15, 0.13, 1.0), rgbOf(h + 180, 0.24, 0.95))

    /** A black-and-white cover: cool steel to a pearly white to warm champagne, like light on chrome. */
    private fun chrome(): IntArray = intArrayOf(rgbOf(212.0, 0.34, 0.95), rgbOf(250.0, 0.08, 1.0), rgbOf(36.0, 0.32, 0.97))

    private fun hueOf(r: Double, g: Double, b: Double, max: Double, d: Double): Double {
        val h = when (max) {
            r -> 60 * (((g - b) / d) % 6)
            g -> 60 * ((b - r) / d + 2)
            else -> 60 * ((r - g) / d + 4)
        }
        return (h + 360) % 360
    }

    private fun deg(rad: Double) = (rad * 180 / PI + 360) % 360

    private fun gap(a: Double, b: Double): Double {
        val d = abs(a - b) % 360
        return if (d > 180) 360 - d else d
    }

    /** 0xFFRRGGBB from hue (any degrees), saturation and value (clamped to 0–1). */
    internal fun rgbOf(h: Double, s0: Double, v0: Double): Int {
        val s = s0.coerceIn(0.0, 1.0); val v = v0.coerceIn(0.0, 1.0)
        val hh = ((h % 360) + 360) % 360 / 60
        val f = hh - floor(hh)
        val p = v * (1 - s); val q = v * (1 - s * f); val t = v * (1 - s * (1 - f))
        val (r, g, b) = when (hh.toInt() % 6) {
            0 -> Triple(v, t, p); 1 -> Triple(q, v, p); 2 -> Triple(p, v, t)
            3 -> Triple(p, q, v); 4 -> Triple(t, p, v); else -> Triple(v, p, q)
        }
        return (0xFF shl 24) or ((r * 255 + 0.5).toInt() shl 16) or ((g * 255 + 0.5).toInt() shl 8) or (b * 255 + 0.5).toInt()
    }

    /** How light a color looks (0 = black, 1 = white). */
    internal fun luminance(argb: Int): Double {
        fun lin(c: Int): Double { val x = c / 255.0; return if (x <= 0.03928) x / 12.92 else ((x + 0.055) / 1.055).pow(2.4) }
        return 0.2126 * lin(argb shr 16 and 255) + 0.7152 * lin(argb shr 8 and 255) + 0.0722 * lin(argb and 255)
    }
}
