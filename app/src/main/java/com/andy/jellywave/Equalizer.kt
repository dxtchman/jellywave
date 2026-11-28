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

    @Volatile var mono = false
    /** -1 = all left, 0 = centered, 1 = all right. */
    @Volatile var balance = 0f

    @UnstableApi
    val processor = EqProcessor(true)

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
        mono = Settings.mono
        balance = Settings.balance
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
        Settings.mono = mono
        Settings.balance = balance
        version++
        if (Settings.eqPerDevice) saveRoute(OutputRoute.key)
    }

    // ---------- a separate EQ for each output (speaker, headphones, each Bluetooth device) ----------

    fun saveRoute(key: String) {
        val v = listOf(enabled, bands.joinToString(",") { "%.1f".format(java.util.Locale.US, it) }, bass, treble, preamp, Settings.eqPreset).joinToString("|")
        Settings.prefs.edit().putString("eq_route_$key", v).apply()
    }

    /** Switches to the EQ saved for this output. Returns false if none was saved yet. */
    fun loadRoute(key: String): Boolean {
        val p = (Settings.prefs.getString("eq_route_$key", null) ?: return false).split('|')
        if (p.size < 6) return false
        enabled = p[0] == "true"
        bands = parseBands(p[1])
        bass = p[2].toFloatOrNull() ?: 0f
        treble = p[3].toFloatOrNull() ?: 0f
        preamp = p[4].toFloatOrNull() ?: 0f
        Settings.eqPreset = p[5]
        Settings.eqEnabled = enabled
        Settings.eqBands = p[1]
        Settings.eqBass = bass
        Settings.eqTreble = treble
        Settings.eqPreamp = preamp
        version++
        return true
    }

    fun setReplayGain(db: Float) {
        if (db != replayGainDb) {
            replayGainDb = db
            version++
        }
    }
}

/**
 * AutoEQ headphone correction (up to 16 filters), then a 10-band peaking EQ plus bass/treble shelves, preamp,
 * ReplayGain, karaoke vocal reduction, mono, balance and a soft limiter.
 */
@UnstableApi
class EqProcessor(private val feedsVisualizer: Boolean = false) : BaseAudioProcessor() {
    private val auto = AutoEqFormat.MAX_FILTERS
    private val count = auto + 12 // headphone correction, then 10 bands + bass shelf + treble shelf
    private val coef = Array(count) { DoubleArray(5) }
    private val active = BooleanArray(count)
    private var state = Array(2) { DoubleArray(count * 2) }
    private var seen = -1
    private var filtering = false
    private var gain = 1.0
    private var monoOn = false
    private var balL = 1.0
    private var balR = 1.0
    private val fr = DoubleArray(8)
    private var vizSkip = false

    // Karaoke (see [Karaoke]): the middle of the mix, minus its bass and its highs, is the voice. The splits are
    // steep (two filters each, 24 dB per octave) so little of the voice sneaks through with the bass or cymbals.
    // Off-centre vocal layers (ad-libs, doubles, echoes) are turned down a little in the sides too.
    private var vocalTarget = 1.0
    private var vocalNow = 1.0
    private var karaoke = false
    private val vLow = DoubleArray(5)
    private val vHigh = DoubleArray(5)
    private val sLow = DoubleArray(5)
    private val sHigh = DoubleArray(5)
    private val kState = DoubleArray(16)

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT || inputAudioFormat.channelCount > 8) return AudioProcessor.AudioFormat.NOT_SET
        // 4 channels = AI karaoke stems from the PC (instrumental L/R, vocals L/R; see [AiKaraoke]): mixed down to
        // stereo here, with the vocals at the Sing slider's level. (For real 4-channel music this is the usual
        // front + back downmix.)
        if (inputAudioFormat.channelCount == 4) return AudioProcessor.AudioFormat(inputAudioFormat.sampleRate, 2, C.ENCODING_PCM_16BIT)
        return inputAudioFormat
    }

    override fun onFlush() {
        state = Array(inputAudioFormat.channelCount.coerceAtLeast(1)) { DoubleArray(count * 2) }
        kState.fill(0.0)
        seen = -1
    }

    override fun onReset() {
        state = Array(2) { DoubleArray(count * 2) }
        seen = -1
    }

    private fun recompute() {
        seen = Eq.version
        val sr = inputAudioFormat.sampleRate.toDouble().takeIf { it > 0 } ?: 44100.0
        val on = Eq.enabled && !Engine.bitPerfect
        // Headphone correction is its own switch: it stays on even with the EQ off.
        val ap = AutoEq.profile?.takeIf { AutoEq.enabled && !Engine.bitPerfect }
        for (i in 0 until auto) {
            val f = ap?.filters?.getOrNull(i)
            active[i] = f != null && abs(f.gain) > 0.05 && f.fc < sr * 0.45
            if (f != null && active[i]) when (f.type) {
                "LSC" -> shelf(coef[i], f.fc.toDouble(), f.gain.toDouble(), sr, high = false, q = f.q.toDouble())
                "HSC" -> shelf(coef[i], f.fc.toDouble(), f.gain.toDouble(), sr, high = true, q = f.q.toDouble())
                else -> peaking(coef[i], f.fc.toDouble(), f.q.toDouble(), f.gain.toDouble(), sr)
            }
        }
        val b = Eq.bands
        for (i in 0 until 10) {
            val g = if (on) b.getOrElse(i) { 0f }.toDouble() else 0.0
            active[auto + i] = abs(g) > 0.05 && Eq.freqs[i] < sr * 0.45
            if (active[auto + i]) peaking(coef[auto + i], Eq.freqs[i].toDouble(), 1.1, g, sr)
        }
        val bass = if (on) Eq.bass.toDouble() else 0.0
        active[auto + 10] = abs(bass) > 0.05
        if (active[auto + 10]) shelf(coef[auto + 10], 105.0, bass, sr, high = false)
        val treble = if (on) Eq.treble.toDouble() else 0.0
        active[auto + 11] = abs(treble) > 0.05 && 7500.0 < sr * 0.45
        if (active[auto + 11]) shelf(coef[auto + 11], 7500.0, treble, sr, high = true)
        filtering = active.any { it }
        val db = Eq.replayGainDb + (if (on) Eq.preamp else 0f) + (ap?.preamp ?: 0f)
        gain = 10.0.pow(db / 20.0)
        if (Engine.bitPerfect) gain = 1.0
        monoOn = Eq.mono && !Engine.bitPerfect
        val bal = if (Engine.bitPerfect) 0.0 else Eq.balance.coerceIn(-1f, 1f).toDouble()
        balL = if (bal > 0) 1.0 - bal else 1.0
        balR = if (bal < 0) 1.0 + bal else 1.0
        if (feedsVisualizer) Viz.sampleRate = (sr / 2).toInt()
        vocalTarget = if (Engine.bitPerfect) 1.0 else Karaoke.level.toDouble().coerceIn(0.0, 1.0)
        karaoke = vocalTarget < 0.999 || vocalNow < 0.999
        if (karaoke) {
            lowpass(vLow, 120.0, sr)
            highpass(vHigh, minOf(9000.0, sr * 0.4), sr)
            lowpass(sLow, 250.0, sr)
            highpass(sHigh, minOf(6000.0, sr * 0.4), sr)
        }
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        if (seen != Eq.version) recompute()
        val bytes = inputBuffer.remaining()
        if (bytes == 0) return
        val stems = inputAudioFormat.channelCount == 4
        val out = replaceOutputBuffer(if (stems) bytes / 2 else bytes)
        val viz = feedsVisualizer && Viz.enabled
        val ch = if (stems) 2 else inputAudioFormat.channelCount.coerceIn(1, 8)
        val sing = karaoke && ch >= 2 && !stems
        val stereoFx = ch >= 2 && (monoOn || balL != 1.0 || balR != 1.0 || sing)
        if (!stems && !filtering && abs(gain - 1.0) < 1e-4 && !stereoFx && !viz) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (state.size != ch) state = Array(ch) { DoubleArray(count * 2) }
        val frame = (if (stems) 4 else ch) * 2
        val g = gain
        val limit = filtering || g > 1.0 || stems
        val x = fr
        while (inputBuffer.remaining() >= frame) {
            if (stems) {
                val il = inputBuffer.short / 32768.0
                val ir = inputBuffer.short / 32768.0
                val vl = inputBuffer.short / 32768.0
                val vr = inputBuffer.short / 32768.0
                vocalNow += (vocalTarget - vocalNow) * 0.0005
                x[0] = il + vocalNow * vl
                x[1] = ir + vocalNow * vr
            } else {
                for (c in 0 until ch) x[c] = inputBuffer.short / 32768.0
            }
            if (sing) {
                val mid = (x[0] + x[1]) * 0.5
                val side = (x[0] - x[1]) * 0.5
                val lo = biquad(vLow, kState, 2, biquad(vLow, kState, 0, mid))
                val hi = biquad(vHigh, kState, 6, biquad(vHigh, kState, 4, mid))
                val sLo = biquad(sLow, kState, 10, biquad(sLow, kState, 8, side))
                val sHi = biquad(sHigh, kState, 14, biquad(sHigh, kState, 12, side))
                // Glide to the new level over ~50 ms, so moving the slider doesn't click.
                vocalNow += (vocalTarget - vocalNow) * 0.0005
                val m = lo + hi + vocalNow * (mid - lo - hi)
                val sd = side - (1.0 - vocalNow) * 0.45 * (side - sLo - sHi)
                x[0] = m + sd
                x[1] = m - sd
            }
            if (monoOn && ch >= 2) {
                val m = (x[0] + x[1]) * 0.5
                x[0] = m
                x[1] = m
            }
            for (c in 0 until ch) {
                var v = x[c]
                if (filtering) {
                    val s = state[c]
                    for (i in 0 until count) {
                        if (!active[i]) continue
                        val k = coef[i]
                        val j = i * 2
                        val y = k[0] * v + s[j]
                        s[j] = k[1] * v - k[3] * y + s[j + 1]
                        s[j + 1] = k[2] * v - k[4] * y
                        v = y
                    }
                }
                v *= g
                if (ch >= 2) {
                    if (c == 0) v *= balL else if (c == 1) v *= balR
                }
                if (limit) {
                    val a = abs(v)
                    if (a > 0.89) v = sign(v) * (0.89 + 0.11 * tanh((a - 0.89) / 0.11))
                }
                x[c] = v
                out.putShort((v * 32767.0).roundToInt().coerceIn(-32768, 32767).toShort())
            }
            if (viz) {
                vizSkip = !vizSkip
                if (vizSkip) Viz.push((if (ch >= 2) (x[0] + x[1]) * 0.5 else x[0]).toFloat())
            }
        }
        if (viz) Viz.mark()
        if (sing && vocalTarget >= 0.999 && vocalNow >= 0.9995) { vocalNow = 1.0; karaoke = false }
        inputBuffer.position(inputBuffer.limit())
        out.flip()
    }

    /** One filter step; its two state values live at s[at] and s[at + 1]. */
    private fun biquad(k: DoubleArray, s: DoubleArray, at: Int, v: Double): Double {
        val y = k[0] * v + s[at]
        s[at] = k[1] * v - k[3] * y + s[at + 1]
        s[at + 1] = k[2] * v - k[4] * y
        return y
    }

    private fun lowpass(k: DoubleArray, f: Double, sr: Double) {
        val w = 2 * PI * f / sr
        val alpha = sin(w) / (2 / sqrt(2.0))
        val cw = cos(w)
        val a0 = 1 + alpha
        k[0] = (1 - cw) / 2 / a0
        k[1] = (1 - cw) / a0
        k[2] = (1 - cw) / 2 / a0
        k[3] = -2 * cw / a0
        k[4] = (1 - alpha) / a0
    }

    private fun highpass(k: DoubleArray, f: Double, sr: Double) {
        val w = 2 * PI * f / sr
        val alpha = sin(w) / (2 / sqrt(2.0))
        val cw = cos(w)
        val a0 = 1 + alpha
        k[0] = (1 + cw) / 2 / a0
        k[1] = -(1 + cw) / a0
        k[2] = (1 + cw) / 2 / a0
        k[3] = -2 * cw / a0
        k[4] = (1 - alpha) / a0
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

    /** q = 0.707 is the classic gentle shelf; AutoEQ gives its own Q per shelf. */
    private fun shelf(k: DoubleArray, f: Double, db: Double, sr: Double, high: Boolean, q: Double = 1 / sqrt(2.0)) {
        val a = 10.0.pow(db / 40.0)
        val w = 2 * PI * f / sr
        val cw = cos(w)
        val alpha = sin(w) / (2 * q)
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
