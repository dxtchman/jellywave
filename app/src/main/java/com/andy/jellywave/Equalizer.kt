package com.andy.jellywave

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.log10
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.math.sqrt

/**
 * Jellywave's own equalizer settings. The audio itself is shaped by [EqProcessor],
 * which runs inside the player, so it works the same on every phone and every output.
 */
object Eq {
    val defaultFreqs = floatArrayOf(31f, 62f, 125f, 250f, 500f, 1000f, 2000f, 4000f, 8000f, 16000f)
    const val DEFAULT_Q = 1.1f
    /** The most bands there can be. */
    const val MAX_BANDS = 32
    /** The layouts: 10 bands an octave apart, 15 two-thirds of an octave apart, 31 a third (the ISO standard). */
    val bandCounts = listOf(10, 15, 31)
    // ISO 266 centre frequencies, the ones professional graphic EQs use.
    private val iso31 = floatArrayOf(20f, 25f, 31.5f, 40f, 50f, 63f, 80f, 100f, 125f, 160f, 200f, 250f, 315f, 400f, 500f, 630f, 800f,
        1000f, 1250f, 1600f, 2000f, 2500f, 3150f, 4000f, 5000f, 6300f, 8000f, 10000f, 12500f, 16000f, 20000f)
    private val iso15 = floatArrayOf(25f, 40f, 63f, 100f, 160f, 250f, 400f, 630f, 1000f, 1600f, 2500f, 4000f, 6300f, 10000f, 16000f)
    // The old 32-band layout, only to carry saved settings over to 31.
    private val old32 = FloatArray(32) { nice(20.0 * Math.pow(1000.0, it / 31.0)) }
    /** The standard frequencies for a 10-, 15- or 31-band EQ. */
    fun defaultFreqsFor(n: Int): FloatArray = when (n) { 31 -> iso31.copyOf(); 15 -> iso15.copyOf(); 32 -> old32.copyOf(); else -> defaultFreqs.copyOf() }
    /** Each band's standard width: Q 1.1 an octave apart, 2.15 two-thirds apart, 4.32 a third apart. */
    fun defaultQ(n: Int): Float = when (n) { 31, 32 -> 4.32f; 15 -> 2.15f; else -> DEFAULT_Q }
    private fun nice(f: Double): Float = when {
        f < 100 -> Math.round(f).toFloat()
        f < 1000 -> (Math.round(f / 5) * 5).toFloat()
        f < 10_000 -> (Math.round(f / 50) * 50).toFloat()
        else -> (Math.round(f / 500) * 500).toFloat()
    }
    /** Each band's centre frequency and width (Q); movable, like a parametric EQ. */
    @Volatile var freqs = defaultFreqs.copyOf()
    @Volatile var qs = FloatArray(10) { DEFAULT_Q }
    val labels: List<String> get() = freqs.indices.map { freqLabel(freqs[it]) }
    fun freqLabel(f: Float): String = when {
        f >= 10_000f -> "${(f / 1000f).roundToInt()}k"
        f >= 1000f -> if ((f / 100f).roundToInt() % 10 == 0) "${(f / 1000f).roundToInt()}k" else "%.1fk".format(java.util.Locale.US, f / 1000f).replace(".0k", "k")
        f < 100f && abs(f - f.roundToInt()) > 0.05f -> "%.1f".format(java.util.Locale.US, f)
        else -> f.roundToInt().toString()
    }
    fun isStandard(i: Int) = abs(freqs[i] - defaultFreqsFor(freqs.size)[i]) < 0.5f && abs(qs[i] - defaultQ(freqs.size)) < 0.01f

    /** A curve made for one set of frequencies, read off at another (straight lines between bands, on a log scale). */
    fun resample(values: FloatArray, from: FloatArray, to: FloatArray): FloatArray = FloatArray(to.size) { i ->
        val f = to[i]
        when {
            values.isEmpty() -> 0f
            f <= from.first() -> values.first()
            f >= from.last() -> values.last()
            else -> {
                val j = from.indexOfFirst { it >= f }.coerceAtLeast(1)
                val t = (kotlin.math.ln(f / from[j - 1]) / kotlin.math.ln(from[j] / from[j - 1])).coerceIn(0f, 1f)
                values[j - 1] + (values[j] - values[j - 1]) * t
            }
        }
    }

    /** A preset (always written for the 10 standard bands) for however many bands are in use. */
    fun presetFor(values: FloatArray, n: Int): FloatArray =
        if (values.size == n) values.copyOf() else resample(values, defaultFreqsFor(values.size), defaultFreqsFor(n))

    /** Turn everything down by just enough that boosts never clip (instead of squashing the peaks). */
    @Volatile var autoHeadroom = true
    /** 0 = mono, 1 = as recorded, 2 = extra wide. */
    @Volatile var width = 1f
    /** Headphones: a little of each side blended into the other at low frequencies, like speakers in a room. */
    @Volatile var crossfeed = false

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

    /** A built-in preset, written for the 10 standard bands (31 Hz … 16 kHz) and stretched to 32 when needed. */
    class Preset(val name: String, val group: String, val values: FloatArray)

    private fun p(name: String, group: String, vararg v: Float) = Preset(name, group, v)

    /**
     * The curves follow the well-known phone presets where there is one (Pop, Rock, Hip-hop, R&B, Jazz, Classical,
     * Acoustic, Dance, Electronic, Latin, Piano, Lounge, Bass/Treble boost and reducer, Small speakers, Spoken word,
     * Loudness), and each genre's sound otherwise: sub-bass and hats for trap, kick and snare for drum & bass,
     * low-mid cut and presence for metal, rolled-off highs for lo-fi.
     */
    val builtIn: List<Preset> = listOf(
        p("Flat", "Fix", 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        p("Pop", "Genre", -1.5f, -1f, 0f, 2f, 4f, 4f, 2f, 0f, -1f, -1.5f),
        p("Rock", "Genre", 5f, 4f, 3f, 1.5f, -0.5f, -1f, 0.5f, 2.5f, 3.5f, 4.5f),
        p("Metal", "Genre", 4f, 4f, 2f, -1f, -2.5f, -1f, 2f, 3.5f, 3.5f, 2.5f),
        p("Hip-hop", "Genre", 5f, 4.5f, 1.5f, 3f, -1f, -1f, 1.5f, -0.5f, 2f, 3f),
        p("Trap", "Genre", 7f, 6f, 2.5f, 0f, -1.5f, -0.5f, 0.5f, 1f, 3f, 3.5f),
        p("R&B", "Genre", 2.5f, 6.5f, 5.5f, 1.5f, -2f, -1.5f, 2.5f, 2.5f, 3f, 3.5f),
        p("EDM", "Genre", 6f, 5f, 2f, 0f, -2f, 0f, 1f, 2f, 4f, 5f),
        p("House", "Genre", 4f, 5.5f, 3.5f, 0f, -1f, 0f, 1f, 1.5f, 2.5f, 2.5f),
        p("Trance", "Genre", 4f, 4f, 1.5f, 0f, -1f, 0f, 1f, 2.5f, 3.5f, 4.5f),
        p("Drum & bass", "Genre", 6f, 5.5f, 2f, -1f, -1.5f, 0f, 2f, 2.5f, 3f, 3f),
        p("Dubstep", "Genre", 7f, 6f, 3f, 0f, -2f, -1f, 1f, 2f, 3f, 3f),
        p("Electronic", "Genre", 4.5f, 4f, 1f, 0f, -2f, 2f, 1f, 1.5f, 4f, 5f),
        p("Dance", "Genre", 3.5f, 6.5f, 5f, 0f, 2f, 3.5f, 5f, 4.5f, 3.5f, 0f),
        p("Latin", "Genre", 4.5f, 3f, 0f, 0f, -1.5f, -1.5f, -1.5f, 0f, 3f, 4.5f),
        p("Reggae", "Genre", 5f, 4f, 2f, 0f, -2f, -1f, 0f, 1f, 2f, 2f),
        p("K-pop", "Genre", 2f, 2f, 1f, 0f, 0f, 1f, 2f, 3f, 3f, 3f),
        p("Country", "Genre", 2f, 2f, 1f, 0f, -1f, 1f, 3f, 3.5f, 2.5f, 2f),
        p("Jazz", "Genre", 4f, 3f, 1.5f, 2.5f, -1.5f, -1.5f, 0f, 1.5f, 3f, 4f),
        p("Classical", "Genre", 4.5f, 3.5f, 3f, 2.5f, -1.5f, -1.5f, 0f, 2f, 3f, 3.5f),
        p("Acoustic", "Genre", 5f, 5f, 4f, 1f, 2f, 2f, 3.5f, 4f, 3.5f, 2f),
        p("Piano", "Genre", 3f, 2f, 0f, 2.5f, 3f, 1.5f, 3.5f, 4.5f, 3f, 3.5f),
        p("Lounge", "Genre", -3f, -1.5f, -0.5f, 1.5f, 4f, 2.5f, 0f, -1.5f, 2f, 1f),
        p("Lo-fi", "Genre", 3f, 3f, 2f, 1f, 0f, 0f, -1f, -2f, -3f, -4f),
        p("Bass boost", "Sound", 5.5f, 4.5f, 3.5f, 2.5f, 1.25f, 0f, 0f, 0f, 0f, 0f),
        p("Deep bass", "Sound", 8f, 6f, 2f, 0f, 0f, 0f, 0f, 0f, 0f, 0f),
        p("Bass + treble", "Sound", 5f, 4f, 2f, 0f, -1f, -1f, 0f, 2f, 4f, 5f),
        p("Treble boost", "Sound", 0f, 0f, 0f, 0f, 0f, 1.25f, 2.5f, 3.5f, 4.25f, 5.5f),
        p("Vocal", "Sound", -1.5f, -3f, -3f, 1.5f, 3.75f, 3.75f, 3f, 1.5f, 0f, -1.5f),
        p("Warm", "Sound", 3f, 3f, 2f, 1f, 0f, 0f, -1f, -1.5f, -2f, -2.5f),
        p("Bright", "Sound", -1f, -1f, 0f, 0f, 0f, 1f, 2f, 3f, 4f, 4f),
        p("Loudness", "Sound", 5.5f, 4.25f, 0f, 0f, -2f, 0f, -1f, -5f, 5f, 1f),
        p("Bass reducer", "Fix", -5.5f, -4.25f, -3.5f, -2.5f, -1.25f, 0f, 0f, 0f, 0f, 0f),
        p("Treble reducer", "Fix", 0f, 0f, 0f, 0f, 0f, -1.25f, -2.5f, -3.5f, -4.25f, -5.5f),
        p("Small speakers", "Fix", 5.5f, 4.25f, 3.5f, 2.5f, 1.25f, 0f, -1.25f, -2.5f, -3.5f, -4.25f),
        p("Car", "Fix", 4f, 3f, 1f, -1f, -1f, 0f, 1f, 2f, 2f, 1f),
        p("Late night", "Fix", -3f, -2f, -1f, 0f, 1f, 2f, 2f, 1f, -1f, -2f),
        p("Spoken word", "Fix", -3.5f, -0.5f, 0f, 0.7f, 3.5f, 4.6f, 4.8f, 4.3f, 2.5f, 0f),
    )

    /** Name → 10 values, as before (custom presets sit next to these on the EQ screen). */
    val presets: LinkedHashMap<String, FloatArray> = LinkedHashMap<String, FloatArray>().apply { builtIn.forEach { put(it.name, it.values) } }

    fun load() {
        enabled = Settings.eqEnabled
        bands = parseBands(Settings.eqBands)
        bass = Settings.eqBass
        treble = Settings.eqTreble
        preamp = Settings.eqPreamp
        val n = bands.size
        freqs = parseList(Settings.eqFreqs, defaultFreqsFor(n), 20f, 20_000f)
        qs = parseList(Settings.eqQs, FloatArray(n) { defaultQ(n) }, 0.2f, 10f)
        autoHeadroom = Settings.eqHeadroom
        width = Settings.eqWidth.coerceIn(0f, 2f)
        crossfeed = Settings.eqCrossfeed
        mono = Settings.mono
        balance = Settings.balance
        version++
    }

    private fun parseList(s: String, default: FloatArray, lo: Float, hi: Float): FloatArray {
        val parts = s.split(',').mapNotNull { it.trim().toFloatOrNull() }
        return if (parts.size != default.size) default.copyOf() else FloatArray(default.size) { parts[it].coerceIn(lo, hi) }
    }

    private fun join(a: FloatArray) = a.joinToString(",") { "%.2f".format(java.util.Locale.US, it) }

    /** "1.0,2.5,…": 10, 15 or 31 values (anything else reads as 10; the old 32-band layout becomes 31). */
    fun parseBands(s: String): FloatArray {
        val parts = s.split(',').mapNotNull { it.trim().toFloatOrNull() }
        return when (parts.size) {
            15, 31 -> parts.toFloatArray()
            32 -> resample(parts.toFloatArray(), old32, iso31)
            else -> FloatArray(10) { parts.getOrElse(it) { 0f } }
        }
    }

    fun save() {
        Settings.eqEnabled = enabled
        Settings.eqBands = bands.joinToString(",") { "%.1f".format(java.util.Locale.US, it) }
        Settings.eqBass = bass
        Settings.eqTreble = treble
        Settings.eqPreamp = preamp
        Settings.eqFreqs = join(freqs)
        Settings.eqQs = join(qs)
        Settings.eqHeadroom = autoHeadroom
        Settings.eqWidth = width
        Settings.eqCrossfeed = crossfeed
        Settings.mono = mono
        Settings.balance = balance
        version++
        if (Settings.eqPerDevice) saveRoute(OutputRoute.key)
    }

    // ---------- a separate EQ for each output (speaker, headphones, each Bluetooth device) ----------

    fun saveRoute(key: String) {
        val v = listOf(enabled, bands.joinToString(",") { "%.1f".format(java.util.Locale.US, it) }, bass, treble, preamp, Settings.eqPreset, join(freqs), join(qs)).joinToString("|")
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
        freqs = parseList(p.getOrElse(6) { "" }, defaultFreqsFor(bands.size), 20f, 20_000f)
        qs = parseList(p.getOrElse(7) { "" }, FloatArray(bands.size) { defaultQ(bands.size) }, 0.2f, 10f)
        Settings.eqFreqs = join(freqs)
        Settings.eqQs = join(qs)
        Settings.eqEnabled = enabled
        Settings.eqBands = p[1]
        Settings.eqBass = bass
        Settings.eqTreble = treble
        Settings.eqPreamp = preamp
        version++
        return true
    }

    // ---------- the filters, shared by the player and the EQ screen's curve ----------

    /** Every filter in order (headphone correction, the 10 bands, bass shelf, treble shelf) into [coef]/[active]. */
    fun design(sr: Double, coef: Array<DoubleArray>, active: BooleanArray, on: Boolean, ap: AutoEqFormat.Profile?) {
        val auto = AutoEqFormat.MAX_FILTERS
        for (i in 0 until auto) {
            val f = ap?.filters?.getOrNull(i)
            active[i] = f != null && abs(f.gain) > 0.05 && f.fc < sr * 0.45
            if (f != null && active[i]) when (f.type) {
                "LSC" -> Biquad.shelf(coef[i], f.fc.toDouble(), f.gain.toDouble(), sr, high = false, q = f.q.toDouble())
                "HSC" -> Biquad.shelf(coef[i], f.fc.toDouble(), f.gain.toDouble(), sr, high = true, q = f.q.toDouble())
                else -> Biquad.peaking(coef[i], f.fc.toDouble(), f.q.toDouble(), f.gain.toDouble(), sr)
            }
        }
        val b = bands
        val fq = freqs
        val q = qs
        val n = minOf(b.size, fq.size, q.size, MAX_BANDS)
        for (i in 0 until MAX_BANDS) {
            val g = if (on && i < n) b[i].toDouble() else 0.0
            active[auto + i] = abs(g) > 0.05 && i < n && fq[i] < sr * 0.45
            if (active[auto + i]) Biquad.peaking(coef[auto + i], fq[i].toDouble(), q[i].toDouble(), g, sr)
        }
        val shelves = auto + MAX_BANDS
        val bs = if (on) bass.toDouble() else 0.0
        active[shelves] = abs(bs) > 0.05
        if (active[shelves]) Biquad.shelf(coef[shelves], 105.0, bs, sr, high = false)
        val tr = if (on) treble.toDouble() else 0.0
        active[shelves + 1] = abs(tr) > 0.05 && 7500.0 < sr * 0.45
        if (active[shelves + 1]) Biquad.shelf(coef[shelves + 1], 7500.0, tr, sr, high = true)
    }

    /** The loudest point of the whole curve, in dB (positive = some frequency is boosted). */
    fun peakDb(coef: Array<DoubleArray>, active: BooleanArray, sr: Double): Double {
        var peak = Double.NEGATIVE_INFINITY
        val top = minOf(20_000.0, sr * 0.45)
        val n = 160
        for (p in 0 until n) {
            val f = 20.0 * (top / 20.0).pow(p / (n - 1.0))
            var db = 0.0
            for (i in active.indices) if (active[i]) db += Biquad.magDb(coef[i], f, sr)
            peak = max(peak, db)
        }
        return if (peak.isFinite()) peak else 0.0
    }

    /** What the EQ screen draws: the curve in dB at each of [hz] (EQ, bass, treble and headphone correction). */
    fun responseDb(hz: FloatArray, sr: Double = 48_000.0, eq: Boolean = true, correction: Boolean = true): FloatArray {
        val n = AutoEqFormat.MAX_FILTERS + MAX_BANDS + 2
        val coef = Array(n) { DoubleArray(5) }
        val act = BooleanArray(n)
        design(sr, coef, act, enabled && eq, AutoEq.profile?.takeIf { AutoEq.enabled && correction })
        return FloatArray(hz.size) { p -> var db = 0.0; for (i in 0 until n) if (act[i]) db += Biquad.magDb(coef[i], hz[p].toDouble(), sr); db.toFloat() }
    }

    /** How far "Prevent clipping" turns things down right now (0 or negative dB), for the EQ screen. */
    fun guardDb(sr: Double = 48_000.0): Float {
        if (!autoHeadroom) return 0f
        val n = AutoEqFormat.MAX_FILTERS + MAX_BANDS + 2
        val coef = Array(n) { DoubleArray(5) }
        val act = BooleanArray(n)
        design(sr, coef, act, enabled, AutoEq.profile?.takeIf { AutoEq.enabled })
        val pre = if (enabled) preamp.toDouble() else 0.0
        return (-max(0.0, peakDb(coef, act, sr) + pre)).toFloat()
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
    private val count = auto + Eq.MAX_BANDS + 2 // headphone correction, then up to 32 bands + bass shelf + treble shelf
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

    // Stereo width (mid/side) and crossfeed (each side's lows blended into the other through a 700 Hz low-pass).
    private var widthNow = 1.0
    private var crossfeedOn = false
    private var cfA = 0.9
    private var cfL = 0.0
    private var cfR = 0.0
    // A real limiter instead of squashing each sample: one gain for all channels that dips instantly for a peak and
    // comes back over ~60 ms, so nothing goes over -0.3 dBFS and the stereo picture doesn't shift.
    private var limEnv = 0.0
    private var limRelease = 0.9999

    // ---------- Automix transition effects (the player sets these during a blend) ----------
    /** 0 = full bass, 1 = bass gone (bass swap). */
    @Volatile var fxLowCut = 0f
    /** A high-pass sweeping up through the song (filter sweep); 0 = off. */
    @Volatile var fxHighpassHz = 0f
    /** How much of the song feeds the echo (echo out), and the echo's time. */
    @Volatile var fxEchoSend = 0f
    @Volatile var fxEchoMs = 250f
    /** The song itself (1) or only its echo (0). */
    @Volatile var fxDry = 1f
    fun resetFx() { fxLowCut = 0f; fxHighpassHz = 0f; fxEchoSend = 0f; fxDry = 1f }
    private val fxShelfK = DoubleArray(5)
    private val fxHpK = DoubleArray(5)
    private val fxS = Array(2) { DoubleArray(4) }
    private val echo = Array(2) { FloatArray(96_000) }
    private var echoPos = 0
    private var echoTail = 0
    // TPDF dither when going back to 16-bit after processing (rounding alone leaves distortion in quiet passages).
    private var rng = 0x9E3779B9.toInt()
    private fun rand(): Double {
        var x = rng
        x = x xor (x shl 13); x = x xor (x ushr 17); x = x xor (x shl 5)
        rng = x
        return (x.toLong() and 0xFFFFFFFFL) / 4294967296.0
    }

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
        cfL = 0.0; cfR = 0.0; limEnv = 0.0
        fxS.forEach { it.fill(0.0) }; echo.forEach { it.fill(0f) }; echoTail = 0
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
        Eq.design(sr, coef, active, on, ap)
        filtering = active.any { it }
        // Prevent clipping: turn down by exactly the curve's highest boost (the whole chain, so the headphone
        // correction's own preamp isn't counted twice). Off: the user's preamp and the correction's, as before.
        val pre = if (on) Eq.preamp.toDouble() else 0.0
        val db = if (Eq.autoHeadroom && !Engine.bitPerfect) {
            Eq.replayGainDb + pre - max(0.0, (if (filtering) Eq.peakDb(coef, active, sr) else 0.0) + pre)
        } else Eq.replayGainDb + pre + (ap?.preamp ?: 0f)
        gain = 10.0.pow(db / 20.0)
        if (Engine.bitPerfect) gain = 1.0
        monoOn = Eq.mono && !Engine.bitPerfect
        val bal = if (Engine.bitPerfect) 0.0 else Eq.balance.coerceIn(-1f, 1f).toDouble()
        balL = if (bal > 0) 1.0 - bal else 1.0
        balR = if (bal < 0) 1.0 + bal else 1.0
        widthNow = if (Engine.bitPerfect) 1.0 else Eq.width.toDouble().coerceIn(0.0, 2.0)
        crossfeedOn = Eq.crossfeed && !Engine.bitPerfect
        cfA = exp(-2 * PI * 700.0 / sr)
        limRelease = exp(-1.0 / (0.06 * sr))
        if (feedsVisualizer) Viz.sampleRate = (sr / 2).toInt()
        vocalTarget = if (Engine.bitPerfect) 1.0 else Karaoke.level.toDouble().coerceIn(0.0, 1.0)
        karaoke = vocalTarget < 0.999 || vocalNow < 0.999
        if (karaoke) {
            Biquad.lowpass(vLow, 120.0, sr)
            Biquad.highpass(vHigh, minOf(9000.0, sr * 0.4), sr)
            Biquad.lowpass(sLow, 250.0, sr)
            Biquad.highpass(sHigh, minOf(6000.0, sr * 0.4), sr)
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
        // Only the PC's AI separation removes the voice. The old trick (turning down the middle of the stereo mix)
        // thinned the music and let the voice through, so a song waits for its AI separation instead.
        val sing = false
        // Transition effects for this buffer.
        val sr = inputAudioFormat.sampleRate.toDouble().takeIf { it > 0 } ?: 44100.0
        val lowCut = fxLowCut.toDouble()
        val hp = fxHighpassHz.toDouble()
        val send = fxEchoSend.toDouble()
        val dry = fxDry.toDouble()
        if (send > 0.001) echoTail = (sr * 4).toInt()
        val fxOn = lowCut > 0.001 || hp > 1.0 || send > 0.001 || dry < 0.999 || echoTail > 0
        if (lowCut > 0.001) Biquad.shelf(fxShelfK, 180.0, -30.0 * lowCut, sr, high = false)
        if (hp > 1.0) Biquad.highpass(fxHpK, hp.coerceAtMost(sr * 0.4), sr)
        val delay = (fxEchoMs * sr / 1000).toInt().coerceIn(1, echo[0].size - 1)
        val widthOn = abs(widthNow - 1.0) > 0.01
        val stereoFx = ch >= 2 && (monoOn || balL != 1.0 || balR != 1.0 || sing || widthOn || crossfeedOn)
        if (!stems && !filtering && abs(gain - 1.0) < 1e-4 && !stereoFx && !viz && !fxOn) {
            out.put(inputBuffer)
            out.flip()
            return
        }
        if (state.size != ch) state = Array(ch) { DoubleArray(count * 2) }
        val frame = (if (stems) 4 else ch) * 2
        val g = gain
        val limit = filtering || g > 1.0 || stems || widthOn || crossfeedOn
        // Dither only when the sound was actually changed (not for the visualizer alone).
        val dither = filtering || abs(g - 1.0) > 1e-4 || stereoFx || stems || fxOn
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
            if (widthOn && ch >= 2) {
                val m = (x[0] + x[1]) * 0.5
                val sd = (x[0] - x[1]) * 0.5 * widthNow
                x[0] = m + sd
                x[1] = m - sd
            }
            if (crossfeedOn && ch >= 2) {
                // Lows of each side, a little into the other; mono content (same on both sides) is untouched.
                cfL = x[0] + cfA * (cfL - x[0])
                cfR = x[1] + cfA * (cfR - x[1])
                val d = 0.35 * (cfR - cfL)
                x[0] += d
                x[1] -= d
            }
            var peak = 0.0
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
                if (fxOn && c < 2) {
                    val fs = fxS[c]
                    if (lowCut > 0.001) { val k = fxShelfK; val y = k[0] * v + fs[0]; fs[0] = k[1] * v - k[3] * y + fs[1]; fs[1] = k[2] * v - k[4] * y; v = y }
                    if (hp > 1.0) { val k = fxHpK; val y = k[0] * v + fs[2]; fs[2] = k[1] * v - k[3] * y + fs[3]; fs[3] = k[2] * v - k[4] * y; v = y }
                    if (echoTail > 0) {
                        val buf = echo[c]
                        val d = buf[(echoPos - delay + buf.size) % buf.size].toDouble()
                        buf[echoPos] = (v * send + d * 0.55).toFloat()
                        v = v * dry + d
                    } else v *= dry
                }
                v *= g
                if (ch >= 2) {
                    if (c == 0) v *= balL else if (c == 1) v *= balR
                }
                x[c] = v
                val a = abs(v)
                if (a > peak) peak = a
            }
            if (echoTail > 0) {
                echoPos = (echoPos + 1) % echo[0].size
                if (send <= 0.001) echoTail--
            }
            var lg = 1.0
            if (limit || fxOn) {
                limEnv = if (peak > limEnv) peak else limEnv * limRelease
                if (limEnv > LIMIT) lg = LIMIT / limEnv
            }
            for (c in 0 until ch) {
                val v = x[c] * lg
                x[c] = v
                val scaled = v * 32767.0 + if (dither) rand() + rand() - 1.0 else 0.0
                out.putShort(scaled.roundToInt().coerceIn(-32768, 32767).toShort())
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

    private companion object {
        /** -0.3 dBFS: the limiter keeps everything under this. */
        const val LIMIT = 0.966
    }
}

/** RBJ audio EQ cookbook filters, stored as b0, b1, b2, a1, a2 (normalized by a0), and their response. */
object Biquad {
    fun lowpass(k: DoubleArray, f: Double, sr: Double) {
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

    fun highpass(k: DoubleArray, f: Double, sr: Double) {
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
    fun peaking(k: DoubleArray, f: Double, q: Double, db: Double, sr: Double) {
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
    fun shelf(k: DoubleArray, f: Double, db: Double, sr: Double, high: Boolean, q: Double = 1 / sqrt(2.0)) {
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

    /** How much one filter lifts or cuts frequency [f], in dB. */
    fun magDb(k: DoubleArray, f: Double, sr: Double): Double {
        val w = 2 * PI * f / sr
        val c1 = cos(w); val s1 = sin(w); val c2 = cos(2 * w); val s2 = sin(2 * w)
        val nr = k[0] + k[1] * c1 + k[2] * c2
        val ni = -(k[1] * s1 + k[2] * s2)
        val dr = 1 + k[3] * c1 + k[4] * c2
        val di = -(k[3] * s1 + k[4] * s2)
        return 10 * log10((nr * nr + ni * ni) / (dr * dr + di * di))
    }
}
