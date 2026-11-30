package com.andy.jellywave.dj

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** One stereo biquad filter (transposed direct form II), with its coefficients redesigned only when they change. */
class DjBiquad {
    private var b0 = 1.0
    private var b1 = 0.0
    private var b2 = 0.0
    private var a1 = 0.0
    private var a2 = 0.0
    private var l1 = 0.0
    private var l2 = 0.0
    private var r1 = 0.0
    private var r2 = 0.0
    /** Passes everything through untouched (no work done). */
    var bypass = true
    private var key = Double.NaN

    fun reset() { l1 = 0.0; l2 = 0.0; r1 = 0.0; r2 = 0.0 }

    private fun set(n0: Double, n1: Double, n2: Double, d0: Double, d1: Double, d2: Double) {
        b0 = n0 / d0; b1 = n1 / d0; b2 = n2 / d0; a1 = d1 / d0; a2 = d2 / d0
    }

    /** Low or high shelf at [f] Hz, [db] gain. */
    fun shelf(f: Double, db: Double, sr: Double, high: Boolean) {
        val k = f * 7.0 + db + (if (high) 0.5 else 0.0) + sr * 1e-9
        if (k == key) return
        key = k
        bypass = kotlin.math.abs(db) < 0.05
        if (bypass) return
        val a = 10.0.pow(db / 40.0)
        val w = 2 * PI * f / sr
        val cw = cos(w)
        val alpha = sin(w) / (2 * (1 / sqrt(2.0)))
        val sa = 2 * sqrt(a) * alpha
        if (!high) set(
            a * ((a + 1) - (a - 1) * cw + sa), 2 * a * ((a - 1) - (a + 1) * cw), a * ((a + 1) - (a - 1) * cw - sa),
            (a + 1) + (a - 1) * cw + sa, -2 * ((a - 1) + (a + 1) * cw), (a + 1) + (a - 1) * cw - sa,
        ) else set(
            a * ((a + 1) + (a - 1) * cw + sa), -2 * a * ((a - 1) + (a + 1) * cw), a * ((a + 1) + (a - 1) * cw - sa),
            (a + 1) - (a - 1) * cw + sa, 2 * ((a - 1) - (a + 1) * cw), (a + 1) - (a - 1) * cw - sa,
        )
    }

    /** A bell at [f] Hz. */
    fun peak(f: Double, q: Double, db: Double, sr: Double) {
        val k = f * 3.0 + q * 11 + db + sr * 1e-9
        if (k == key) return
        key = k
        bypass = kotlin.math.abs(db) < 0.05
        if (bypass) return
        val a = 10.0.pow(db / 40.0)
        val w = 2 * PI * f / sr
        val alpha = sin(w) / (2 * q)
        val cw = cos(w)
        set(1 + alpha * a, -2 * cw, 1 - alpha * a, 1 + alpha / a, -2 * cw, 1 - alpha / a)
    }

    /** Resonant low-pass ([high] false) or high-pass at [f] Hz; [on] false passes everything. */
    fun pass(f: Double, q: Double, sr: Double, high: Boolean, on: Boolean) {
        val k = if (!on) -1.0 else f * 5.0 + q * 13 + (if (high) 0.25 else 0.0) + sr * 1e-9
        if (k == key) return
        if (!on) { key = k; bypass = true; return }
        if (bypass) reset()
        key = k
        bypass = false
        val w = 2 * PI * f.coerceIn(10.0, sr * 0.45) / sr
        val alpha = sin(w) / (2 * q)
        val cw = cos(w)
        if (!high) set((1 - cw) / 2, 1 - cw, (1 - cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
        else set((1 + cw) / 2, -(1 + cw), (1 + cw) / 2, 1 + alpha, -2 * cw, 1 - alpha)
    }

    fun process(buf: FloatArray, frames: Int) {
        if (bypass) return
        var x1 = l1; var x2 = l2; var y1 = r1; var y2 = r2
        for (i in 0 until frames) {
            val l = buf[i * 2].toDouble()
            val ol = b0 * l + x1
            x1 = b1 * l - a1 * ol + x2
            x2 = b2 * l - a2 * ol
            buf[i * 2] = ol.toFloat()
            val r = buf[i * 2 + 1].toDouble()
            val or = b0 * r + y1
            y1 = b1 * r - a1 * or + y2
            y2 = b2 * r - a2 * or
            buf[i * 2 + 1] = or.toFloat()
        }
        // Keep tiny values from slowing the processor down (denormals).
        l1 = if (kotlin.math.abs(x1) < 1e-25) 0.0 else x1
        l2 = if (kotlin.math.abs(x2) < 1e-25) 0.0 else x2
        r1 = if (kotlin.math.abs(y1) < 1e-25) 0.0 else y1
        r2 = if (kotlin.math.abs(y2) < 1e-25) 0.0 else y2
    }
}

object DjCurves {
    /** EQ knob (-1..1) to dB: down to a kill (-40 dB) on the left, +6 dB on the right, like a club mixer. */
    fun eqDb(knob: Float): Double = if (knob >= 0) 6.0 * knob else if (knob <= -0.98f) -40.0 else -26.0 * (-knob).toDouble().pow(1.4)

    /** Filter knob (-1..1) to a cutoff: left sweeps a low-pass down to 120 Hz, right a high-pass up to 7 kHz. */
    fun filterHz(knob: Float): Double {
        val x = kotlin.math.abs(knob).toDouble()
        return if (knob < 0) exp(ln(20_000.0) + (ln(120.0) - ln(20_000.0)) * x) else exp(ln(20.0) + (ln(7_000.0) - ln(20.0)) * x)
    }

    /** Channel fader (0..1) to gain: a smooth, natural-sounding curve. */
    fun fader(v: Float): Float = v * v * (1.4f - 0.4f * v)

    /** Crossfader (-1 = all A, 1 = all B): [sharp] cuts in at the very edges (for scratching); else constant power. */
    fun xfade(x: Float, sharp: Boolean): Pair<Float, Float> {
        if (sharp) {
            val a = ((1f - x) / 0.08f).coerceIn(0f, 1f)
            val b = ((1f + x) / 0.08f).coerceIn(0f, 1f)
            return a to b
        }
        val t = ((x + 1f) / 2f).coerceIn(0f, 1f) * (PI.toFloat() / 2f)
        // Both at full in the middle (+3 dB curve flattened), fading out toward the far side.
        return (cos(t) * 1.4142f).coerceAtMost(1f) to (sin(t) * 1.4142f).coerceAtMost(1f)
    }
}
