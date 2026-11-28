package com.andy.jellywave

import kotlin.math.ceil
import kotlin.math.pow
import kotlin.math.sqrt

// Plain Kotlin with no Android code, so the phone and the PC analyzer (analyzer/) draw the same shape.

/** The shape of a song's loudness over time, drawn as the seek bar: [BARS] values from 0.04 to 1. */
object Waveform {
    const val BARS = 140

    /** Decodes the whole song and returns its loudness per bar, or null if it couldn't be decoded. */
    fun compute(durationMs: Long, decode: PcmDecoder): FloatArray? {
        if (durationMs <= 0) return null
        val sums = DoubleArray(BARS)
        val counts = LongArray(BARS)
        val barUs = durationMs * 1000.0 / BARS
        val ok = decode(0L, 0L) { buf, ch, sr, pts ->
            val c = ch.coerceAtLeast(1)
            val base = buf.position()
            val frames = buf.remaining() / c
            var f = 0
            while (f < frames && sr > 0) {
                val tUs = pts + f * 1_000_000.0 / sr
                val bar = (tUs / barUs).toInt().coerceIn(0, BARS - 1)
                // Every frame up to the next bar boundary goes in this bar.
                val end = if (bar == BARS - 1) frames
                else minOf(frames, f + ceil(((bar + 1) * barUs - tUs) * sr / 1_000_000.0).toInt().coerceAtLeast(1))
                var s = 0.0
                for (k in f until end) {
                    var m = 0f
                    val i = base + k * c
                    for (j in 0 until c) m += buf.get(i + j)
                    val x = m / (c * 32768f)
                    s += (x * x).toDouble()
                }
                sums[bar] += s
                counts[bar] += (end - f).toLong()
                f = end
            }
            true
        }
        if (!ok || counts.count { it > 0 } < BARS / 3) return null
        val out = FloatArray(BARS)
        var max = 0f
        for (i in 0 until BARS) {
            out[i] = if (counts[i] > 0) sqrt(sums[i] / counts[i]).toFloat() else if (i > 0) out[i - 1] else 0f
            if (out[i] > max) max = out[i]
        }
        if (max <= 0f) return null
        for (i in 0 until BARS) out[i] = (out[i] / max).toDouble().pow(0.8).toFloat().coerceIn(0.04f, 1f)
        return out
    }

    /** One byte per bar, as stored on the phone and in the server's waves file. */
    fun toBytes(w: FloatArray): ByteArray = ByteArray(w.size) { (w[it] * 255f).toInt().coerceIn(0, 255).toByte() }

    fun fromBytes(b: ByteArray): FloatArray = FloatArray(b.size) { ((b[it].toInt() and 0xff) / 255f).coerceAtLeast(0.04f) }
}
