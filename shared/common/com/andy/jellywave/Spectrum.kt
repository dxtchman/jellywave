package com.andy.jellywave

import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * The live spectrum the player's visualizer and beat pulse read, fed straight from the music being played (no
 * microphone). The audio side [push]es mono samples; the screen asks for [levels] about 60 times a second.
 */
class Spectrum(var sampleRate: Int = 22_050) {
    private val n = 1024
    private val ring = FloatArray(n)
    private var pos = 0
    /** When samples last came in (any clock, ms); silence after a quarter second. */
    var lastPush = 0L

    private val re = FloatArray(n)
    private val im = FloatArray(n)
    private val cosT = FloatArray(n / 2) { cos(2.0 * PI * it / n).toFloat() }
    private val sinT = FloatArray(n / 2) { sin(2.0 * PI * it / n).toFloat() }
    private val hann = FloatArray(n) { (0.5 - 0.5 * cos(2.0 * PI * it / (n - 1))).toFloat() }

    fun push(x: Float) {
        val p = pos
        ring[p] = x
        pos = (p + 1) and (n - 1)
    }

    /** Fills [out] with one level (0..1) per band, low to high. Returns false (all zero) when nothing is playing. */
    fun levels(out: FloatArray, nowMs: Long): Boolean {
        if (nowMs - lastPush > 250) {
            out.fill(0f)
            return false
        }
        val p = pos
        for (i in 0 until n) {
            re[i] = ring[(p + i) and (n - 1)] * hann[i]
            im[i] = 0f
        }
        var j = 0
        for (i in 1 until n) {
            var bit = n shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val t = re[i]; re[i] = re[j]; re[j] = t
            }
        }
        var len = 2
        while (len <= n) {
            val half = len / 2
            val step = n / len
            var i = 0
            while (i < n) {
                var k = 0
                for (m in 0 until half) {
                    val wr = cosT[k]
                    val wi = -sinT[k]
                    val a = i + m
                    val b = a + half
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                    k += step
                }
                i += len
            }
            len = len shl 1
        }
        val bands = out.size
        val binHz = sampleRate.toFloat() / n
        val fMin = 45.0
        val fMax = minOf(10000.0, sampleRate / 2.0 * 0.95)
        var lo = (fMin / binHz).toInt().coerceAtLeast(1)
        for (b in 0 until bands) {
            val fHi = fMin * (fMax / fMin).pow((b + 1).toDouble() / bands)
            val hi = (fHi / binHz).toInt().coerceIn(lo + 1, n / 2)
            var peak = 0f
            for (i in lo until hi) {
                val m = re[i] * re[i] + im[i] * im[i]
                if (m > peak) peak = m
            }
            val mag = sqrt(peak) / (n / 4f)
            val db = 20f * log10(mag + 1e-6f)
            out[b] = ((db + 52f) / 46f).coerceIn(0f, 1f)
            lo = hi.coerceAtMost(n / 2 - 1)
        }
        return true
    }
}
