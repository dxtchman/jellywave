package com.andy.jellywave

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
    // The layouts, presets and curve maths are shared with the other apps (shared/common/.../Dsp.kt).
    val defaultFreqs = EqMath.defaultFreqs
    const val DEFAULT_Q = EqMath.DEFAULT_Q
    /** The most bands there can be. */
    const val MAX_BANDS = EqMath.MAX_BANDS
    val bandCounts = EqMath.bandCounts
    fun defaultFreqsFor(n: Int): FloatArray = EqMath.defaultFreqsFor(n)
    fun defaultQ(n: Int): Float = EqMath.defaultQ(n)
    /** Each band's centre frequency and width (Q); movable, like a parametric EQ. */
    @Volatile var freqs = defaultFreqs.copyOf()
    @Volatile var qs = FloatArray(10) { DEFAULT_Q }
    val labels: List<String> get() = freqs.indices.map { freqLabel(freqs[it]) }
    fun freqLabel(f: Float): String = EqMath.freqLabel(f)
    fun isStandard(i: Int) = abs(freqs[i] - defaultFreqsFor(freqs.size)[i]) < 0.5f && abs(qs[i] - defaultQ(freqs.size)) < 0.01f

    fun resample(values: FloatArray, from: FloatArray, to: FloatArray): FloatArray = EqMath.resample(values, from, to)

    /** A preset (always written for the 10 standard bands) for however many bands are in use. */
    fun presetFor(values: FloatArray, n: Int): FloatArray = EqMath.presetFor(values, n)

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


    val builtIn: List<EqMath.Preset> = EqMath.builtIn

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
    fun parseBands(s: String): FloatArray = EqMath.parseBands(s)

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

    /** Every filter in order (headphone correction, the bands, bass shelf, treble shelf) into [coef]/[active]. */
    fun design(sr: Double, coef: Array<DoubleArray>, active: BooleanArray, on: Boolean, ap: AutoEqFormat.Profile?) =
        EqMath.design(sr, coef, active, on, ap, bands, freqs, qs, bass, treble)

    /** The loudest point of the whole curve, in dB (positive = some frequency is boosted). */
    fun peakDb(coef: Array<DoubleArray>, active: BooleanArray, sr: Double): Double = EqMath.peakDb(coef, active, sr)

    /** Everything the sound chain needs, from these settings (shared with the other apps). */
    fun soundSettings(bitPerfect: Boolean = Engine.bitPerfect): SoundSettings = SoundSettings(
        eqOn = enabled, bands = bands, freqs = freqs, qs = qs, bass = bass, treble = treble, preamp = preamp,
        correction = AutoEq.profile?.takeIf { AutoEq.enabled }, autoHeadroom = autoHeadroom, replayGainDb = replayGainDb,
        mono = mono, balance = balance, width = width, crossfeed = crossfeed, vocals = Karaoke.level, bitPerfect = bitPerfect,
    )

    /** What the EQ screen draws: the curve in dB at each of [hz] (EQ, bass, treble and headphone correction). */
    fun responseDb(hz: FloatArray, sr: Double = 48_000.0, eq: Boolean = true, correction: Boolean = true): FloatArray =
        EqMath.responseDb(soundSettings(false), hz, sr, eq, correction)

    /** How far "Prevent clipping" turns things down right now (0 or negative dB), for the EQ screen. */
    fun guardDb(sr: Double = 48_000.0): Float = EqMath.guardDb(soundSettings(false), sr)

    fun setReplayGain(db: Float) {
        if (db != replayGainDb) {
            replayGainDb = db
            version++
        }
    }
}

// The desktop plays through the shared SoundChain in its own audio engine (see DesktopPlayback.applySound).
