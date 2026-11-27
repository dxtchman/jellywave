package com.andy.jellywave

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sign
import kotlin.math.sin
import kotlin.math.sqrt
import kotlin.math.tanh

/**
 * Jellywave's own equalizer settings. The audio itself is shaped by [EqProcessor],
 * which runs inside the player, so it works the same on every phone and every output.
 */
object Eq {
    val freqs = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    val labels = listOf("31", "62", "125", "250", "500", "1k", "2k", "4k", "8k", "16k")

    @Volatile var version = 0
    @Volatile var enabled = false
    @Volatile var bands = FloatArray(10)
    @Volatile var bass = 0f
    @Volatile var treble = 0f
    @Volatile var preamp = 0f
    /** Set per song from ReplayGain / Jellyfin normalization. */
    @Volatile var replayGainDb = 0f

    @UnstableApi
    val processor = EqProcessor()

    val presets: LinkedHashMap<String, FloatArray> = linkedMapOf(
        "Flat" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        "Bass boost" to floatArrayOf(6f, 5f, 4f, 2f, 0.5f, 0f, 0f, 0f, 0f, 0f),
        "Bass + treble" to floatArrayOf(5f, 4f, 2f, 0f, -1f, -1f, 0f, 2f, 4f, 5f),
        "EDM" to floatArrayOf(6f, 5f, 2f, 0f, -2f, 0f, 1f, 2f, 4f, 5f),
        "Dubstep" to floatArrayOf(7f, 6f, 3f, 0f, -2f, -1f, 1f, 2f, 3f, 3f),
        "Hip-hop" to floatArrayOf(5f, 4f, 1f, 3f, -1f, -1f, 1f, -1f, 2f, 3f),
        "Rock" to floatArrayOf(5f, 3f, -1f, -2f, -1f, 1f, 3f, 4f, 4f, 4f),
        "Pop" to floatArrayOf(-1f, 1f, 3f, 4f, 3f, 0f, -1f, -1f, 1f, 2f),
        "Vocal" to floatArrayOf(-2f, -3f, -2f, 1f, 4f, 4f, 3f, 1f, 0f, -2f),
        "Acoustic" to floatArrayOf(4f, 4f, 3f, 1f, 2f, 2f, 3f, 3f, 3f, 2f),
        "Treble boost" to floatArrayOf(0f, 0f, 0f, 0f, 0f, 1f, 3f, 5f, 6f, 7f),
        "Loudness" to floatArrayOf(6f, 4f, 0f, 0f, -2f, 0f, -1f, -3f, 5f, 1f),
        "Late night" to floatArrayOf(-3f, -2f, -1f, 0f, 1f, 2f, 2f, 1f, -1f, -2f),
    )

    fun load() {
        enabled = Settings.eqEnabled
        bands = parseBands(Settings.eqBands)
        bass = Settings.eqBass
        treble = Settings.eqTreble
        preamp = Settings.eqPreamp
        version++
    }

    fun parseBands(s: String): FloatArray {
        val parts = s.split(',').mapNotNull { it.trim().toFloatOrNull() }
        return FloatArray(10) { parts.getOrElse(it) { 0f } }
    }

    fun save() {
        Settings.eqEnabled = enabled
        Settings.eqBands = bands.joinToString(",") { "%.1f".format(java.util.Locale.US, it) }
        Settings.eqBass = bass
        Settings.eqTreble = treble
        Settings.eqPreamp = preamp
        version++
    }

    fun setReplayGain(db: Float) {
        if (db != replayGainDb) {
            replayGainDb = db
            version++
        }
    }
}

/** A 10-band peaking EQ plus bass/treble shelves, preamp, ReplayGain and a soft limiter. */
@UnstableApi
class EqProcessor : BaseAudioProcessor() {
    private val count = 12 // 10 bands + bass shelf + treble shelf
    private val coef = Array(count) { DoubleArray(5) }
    private val active = BooleanArray(count)
    private var state = Array(2) { DoubleArray(count * 2) }
    private var seen = -1
    private var filtering = false
    private var gain = 1.0

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT) return AudioProcessor.AudioFormat.NOT_SET
        return inputAudioFormat
    }

    override fun onFlush() {
        state = Array(inputAudioFormat.channelCount.coerceAtLeast(1)) { DoubleArray(count * 2) }
        seen = -1
    }

    override fun onReset() {
        state = Array(2) { DoubleArray(count * 2) }
        seen = -1
    }

    private fun recompute() {
        seen = Eq.version
        val sr = inputAudioFormat.sampleRate.toDouble().takeIf { it > 0 } ?: 44100.0
        val on = Eq.enabled
        val b = Eq.bands
        for (i in 0 until 10) {
            val g = if (on) b.getOrElse(i) { 0f }.toDouble() else 0.0
            active[i] = abs(g) > 0.05 && Eq.freqs[i] < sr * 0.45
            if (active[i]) peaking(coef[i], Eq.freqs[i].toDouble(), 1.1, g, sr)
        }
        val bass = if (on) Eq.bass.toDouble() else 0.0
        active[10] = abs(bass) > 0.05
        if (active[10]) shelf(coef[10], 105.0, bass, sr, high = false)
        val treble = if (on) Eq.treble.toDouble() else 0.0
        active[11] = abs(treble) > 0.05 && 7500.0 < sr * 0.45
        if (active[11]) shelf(coef[11], 7500.0, treble, sr, high = true)
        filtering = active.any { it }
        val db = Eq.replayGainDb + (if (on) Eq.preamp else 0f)
        gain = 10.0.pow(db / 20.0)
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (seen != Eq.version) recompute()
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val out = replaceOutputBuffer(bytes)
        if (!filtering && abs(gain - 1.0) < 1e-4) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        val ch = inputAudioFormat.channelCount.coerceAtLeast(1)
        if (state.size != ch) state = Array(ch) { DoubleArray(count * 2) }
        val frame = ch * 2
        val g = gain
        val limit = filtering || g > 1.0
        while (inputBuffer.remaining() >= frame) {
            for (c in 0 until ch) {
                var x = inputBuffer.short / 32768.0
                if (filtering) {
                    val s = state[c]
                    for (i in 0 until count) {
                        if (!active[i]) continue
                        val k = coef[i]
                        val j = i * 2
                        val y = k[0] * x + s[j]
                        s[j] = k[1] * x - k[3] * y + s[j + 1]
                        s[j + 1] = k[2] * x - k[4] * y
                        x = y
                    }
                }
                x *= g
                if (limit) {
                    val a = abs(x)
                    if (a > 0.89) x = sign(x) * (0.89 + 0.11 * tanh((a - 0.89) / 0.11))
                }
                out.putShort((x * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort())
            }
        }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    // RBJ audio EQ cookbook filters. Stored as b0, b1, b2, a1, a2 (normalized by a0).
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

    private fun shelf(k: DoubleArray, f: Double, db: Double, sr: Double, high: Boolean) {
        val a = 10.0.pow(db / 40.0)
        val w = 2 * PI * f / sr
        val cw = cos(w)
        val alpha = sin(w) / 2 * sqrt(2.0)
        val sa = 2 * sqrt(a) * alpha
        if (!high) {
            val a0 = (a + 1) + (a - 1) * cw + sa
            k[0] = a * ((a + 1) - (a - 1) * cw + sa) / a0
            k[1] = 2 * a * ((a - 1) - (a + 1) * cw) / a0
            k[2] = a * ((a + 1) - (a - 1) * cw - sa) / a0
            k[3] = -2 * ((a - 1) + (a + 1) * cw) / a0
            k[4] = ((a + 1) + (a - 1) * cw - sa) / a0
        } else {
            val a0 = (a + 1) - (a - 1) * cw + sa
            k[0] = a * ((a + 1) + (a - 1) * cw + sa) / a0
            k[1] = -2 * a * ((a - 1) + (a + 1) * cw) / a0
            k[2] = a * ((a + 1) + (a - 1) * cw - sa) / a0
            k[3] = 2 * ((a - 1) - (a + 1) * cw) / a0
            k[4] = ((a + 1) - (a - 1) * cw - sa) / a0
        }
    }
}
