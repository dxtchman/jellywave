package com.andy.jellywave.core

import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.tanh

/** The 10-band equalizer settings, shared by every app (same bands and presets as the Android app). */
data class EqSettings(
    val enabled: Boolean = false,
    val bands: List<Float> = List(10) { 0f },
    val preamp: Float = 0f,
) {
    companion object {
        val freqs = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
        val labels = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")
        val presets: Map<String, List<Float>> = linkedMapOf(
            "Flat" to listOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
            "Bass boost" to listOf(6f, 5f, 4f, 2f, 0.5f, 0f, 0f, 0f, 0f, 0f),
            "Bass + treble" to listOf(5f, 4f, 2f, 0f, -1f, -1f, 0f, 2f, 4f, 5f),
            "EDM" to listOf(6f, 5f, 2f, 0f, -2f, 0f, 1f, 2f, 4f, 5f),
            "Hip-hop" to listOf(5f, 4f, 1f, 3f, -1f, -1f, 1f, -1f, 2f, 3f),
            "Rock" to listOf(5f, 3f, -1f, -2f, -1f, 1f, 3f, 4f, 4f, 4f),
            "Pop" to listOf(-1f, 1f, 3f, 4f, 3f, 0f, -1f, -1f, 1f, 2f),
            "Vocal" to listOf(-2f, -3f, -2f, 1f, 4f, 4f, 3f, 1f, 0f, -2f),
            "Acoustic" to listOf(4f, 4f, 3f, 1f, 2f, 2f, 3f, 3f, 3f, 2f),
            "Treble boost" to listOf(0f, 0f, 0f, 0f, 0f, 1f, 3f, 5f, 6f, 7f),
            "Late night" to listOf(-3f, -2f, -1f, 0f, 1f, 2f, 2f, 1f, -1f, -2f),
        )
    }
}

/** The shared sound chain's settings for this simple 10-band EQ. */
fun EqSettings.toSound() = com.andy.jellywave.SoundSettings(eqOn = enabled, bands = bands.toFloatArray(), preamp = preamp)

/**
 * The equalizer itself, for players that hand over raw audio (desktop): RBJ peaking filters per band, a gain
 * (preamp + volume leveling + volume) and a soft limiter so boosts don't clip. Works on interleaved float samples.
 */
class EqDsp(private val channels: Int, sampleRate: Int) {
    private val sr = sampleRate.toDouble()
    private val coef = Array(10) { DoubleArray(5) }
    private val active = BooleanArray(10)
    private val state = Array(channels) { DoubleArray(20) }
    private var gain = 1.0
    private var filtering = false

    fun configure(eq: EqSettings, extraDb: Float, volume: Float) {
        for (i in 0 until 10) {
            val g = if (eq.enabled) eq.bands.getOrElse(i) { 0f }.toDouble() else 0.0
            active[i] = abs(g) > 0.05 && EqSettings.freqs[i] < sr * 0.45
            if (active[i]) peaking(coef[i], EqSettings.freqs[i].toDouble(), 1.1, g, sr)
        }
        filtering = active.any { it }
        val db = extraDb + (if (eq.enabled) eq.preamp else 0f)
        gain = 10.0.pow(db / 20.0) * volume.coerceIn(0f, 1f).toDouble().pow(2.0)
    }

    /** Processes [n] interleaved samples of [buf] in place. */
    fun process(buf: FloatArray, n: Int) {
        val limit = filtering || gain > 1.0
        var i = 0
        while (i < n) {
            val c = (i % channels)
            var v = buf[i].toDouble()
            if (filtering) {
                val s = state[c]
                for (b in 0 until 10) {
                    if (!active[b]) continue
                    val k = coef[b]
                    val j = b * 2
                    val y = k[0] * v + s[j]
                    s[j] = k[1] * v - k[3] * y + s[j + 1]
                    s[j + 1] = k[2] * v - k[4] * y
                    v = y
                }
            }
            v *= gain
            if (limit) {
                val a = abs(v)
                if (a > 0.89) v = sign(v) * (0.89 + 0.11 * tanh((a - 0.89) / 0.11))
            }
            buf[i] = v.toFloat()
            i++
        }
    }

    fun reset() = state.forEach { it.fill(0.0) }

    private fun peaking(k: DoubleArray, f: Double, q: Double, db: Double, sr: Double) {
        val a = 10.0.pow(db / 40.0)
        val w = 2 * PI * f / sr
        val alpha = sin(w) / (2 * q)
        val cw = cos(w)
        val a0 = 1 + alpha / a
        k[0] = (1 + alpha * a) / a0
        k[1] = (-2 * cw) / a0
        k[2] = (1 - alpha * a) / a0
        k[3] = (-2 * cw) / a0
        k[4] = (1 - alpha / a) / a0
    }

}
