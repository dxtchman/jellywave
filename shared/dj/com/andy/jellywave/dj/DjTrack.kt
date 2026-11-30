package com.andy.jellywave.dj

import com.andy.jellywave.Track
import java.nio.ShortBuffer
import kotlin.math.abs
import kotlin.math.log10
import kotlin.math.sqrt

// The DJ Deck is the same code in the phone app and the desktop app (shared/dj, compiled into both), so both sound
// and work the same. Only opening the sound output and the controllers is done by each app (DjPlatform).

/**
 * A song loaded on a deck: decoded into memory as 16-bit stereo, so cueing, looping, jumping and scratching are
 * instant and exact. Filled in by the loader while it decodes (the deck can play the start before the end is in).
 * Also keeps a three-band waveform (bass, mids, highs) for the scrolling display, and the beat grid.
 */
class DjTrack(val track: Track) {
    @Volatile var rate = 44_100
        private set
    /** Frames decoded so far. */
    @Volatile var loaded = 0
        private set
    /** The song's length in frames: an estimate from its duration until it's all decoded. */
    @Volatile var total = 0
        private set
    @Volatile var done = false
        private set
    @Volatile var error: String? = null

    @Volatile private var table = arrayOfNulls<ShortArray>(16)

    /** Waveform: per [waveStep] frames, the loudest bass, mid and high (0..255), three bytes a step. */
    @Volatile var wave = ByteArray(0)
        private set
    @Volatile var waveSteps = 0
        private set
    var waveStep = 294
        private set

    /** Beat grid: frames per beat (0 = not known yet) and the frame of one beat. */
    @Volatile var period = 0.0
        private set
    @Volatile var phase = 0.0
        private set

    /** Sets the beat grid from a beat length and one beat's time (ms), counted the way DJs do (78–175 BPM). */
    fun setGrid(periodMs: Double, phaseMs: Double) {
        if (periodMs <= 0) return
        var p = periodMs * rate / 1000.0
        // Half-time and double-time readings folded into the usual range (63 → 126, 260 → 130).
        while (60.0 * rate / p < 78.0) p /= 2
        while (60.0 * rate / p > 175.0) p *= 2
        period = p
        phase = phaseMs * rate / 1000.0
    }
    val bpm: Double get() = if (period > 0) 60.0 * rate / period else 0.0

    /** Gain (dB) that brings the song to a common loudness, like the auto gain on DJ software. */
    @Volatile var autoGainDb = 0f
        private set

    // Waveform analysis state.
    private var lowL = 0f
    private var bandL = 0f
    private var stepAt = 0
    private var pkLow = 0f
    private var pkMid = 0f
    private var pkHigh = 0f
    private var aLow = 0f
    private var aHigh = 0f
    private var sumSq = 0.0
    private var sumN = 0L

    /** Called once, when the decoder knows the format. [expectedMs]: the song's length, for sizing. */
    fun begin(sampleRate: Int, expectedMs: Long) {
        rate = sampleRate
        waveStep = (sampleRate / 150).coerceAtLeast(64)
        total = ((expectedMs.coerceAtLeast(1000) * sampleRate) / 1000).toInt()
        val chunks = total / CHUNK + 2
        table = arrayOfNulls(chunks)
        wave = ByteArray((total / waveStep + 16) * 3)
        // One-pole filters splitting bass (below ~250 Hz) and highs (above ~3 kHz) for the colors.
        aLow = (1.0 - kotlin.math.exp(-2.0 * Math.PI * 250.0 / sampleRate)).toFloat()
        aHigh = (1.0 - kotlin.math.exp(-2.0 * Math.PI * 3000.0 / sampleRate)).toFloat()
    }

    /** Adds decoded audio (any channel count: mono is doubled, more than two are folded to the first two). */
    fun append(buf: ShortBuffer, channels: Int) {
        val ch = channels.coerceAtLeast(1)
        val frames = buf.remaining() / ch
        if (frames <= 0) return
        if (loaded.toLong() + frames > MAX_FRAMES) { done = true; return }
        var i = 0
        var at = loaded
        val base = buf.position()
        while (i < frames) {
            val c = at / CHUNK
            var t = table
            if (c >= t.size) { t = t.copyOf(t.size * 2); table = t }
            val chunk = t[c] ?: ShortArray(CHUNK * 2).also { t[c] = it }
            val off = at % CHUNK
            val n = minOf(frames - i, CHUNK - off)
            for (k in 0 until n) {
                val s = base + (i + k) * ch
                val l = buf.get(s)
                val r = if (ch > 1) buf.get(s + 1) else l
                chunk[(off + k) * 2] = l
                chunk[(off + k) * 2 + 1] = r
                analyze((l + r) * (0.5f / 32768f))
            }
            i += n
            at += n
            loaded = at // published after the samples are in
        }
        if (loaded > total) total = loaded
    }

    private fun analyze(x: Float) {
        lowL += aLow * (x - lowL)
        bandL += aHigh * (x - bandL)
        val low = lowL
        val high = x - bandL
        val mid = bandL - lowL
        pkLow = maxOf(pkLow, abs(low))
        pkMid = maxOf(pkMid, abs(mid))
        pkHigh = maxOf(pkHigh, abs(high))
        sumSq += x * x
        sumN++
        if (++stepAt >= waveStep) {
            val s = waveSteps
            var w = wave
            if ((s + 1) * 3 > w.size) { w = w.copyOf(w.size * 2 + 48); wave = w }
            w[s * 3] = level(pkLow * 1.4f)
            w[s * 3 + 1] = level(pkMid * 1.8f)
            w[s * 3 + 2] = level(pkHigh * 2.6f)
            waveSteps = s + 1
            stepAt = 0
            pkLow = 0f; pkMid = 0f; pkHigh = 0f
        }
    }

    private fun level(v: Float): Byte = (sqrt(v.coerceIn(0f, 1f)) * 255f).toInt().coerceIn(0, 255).toByte()

    fun finish() {
        total = loaded
        if (sumN > 0) {
            val rmsDb = 10.0 * log10(sumSq / sumN + 1e-12)
            // About -14 dB RMS for everything (loud modern masters come down, quiet old ones come up).
            autoGainDb = (-14.0 - rmsDb).toFloat().coerceIn(-9f, 9f)
        }
        done = true
    }

    /** One sample (-1..1) of frame [i] (clamped to what's loaded), channel [c]. */
    fun sample(i: Int, c: Int): Float {
        val n = loaded
        if (i < 0 || i >= n) return 0f
        val chunk = table[i / CHUNK] ?: return 0f
        return chunk[(i % CHUNK) * 2 + c] * (1f / 32768f)
    }

    /**
     * Frame [pos] (fractional) of both channels into [out] at [o], smoothly between samples (4-point Hermite), for
     * playing at any speed, backwards too.
     */
    fun interp(pos: Double, out: FloatArray, o: Int) {
        val i = kotlin.math.floor(pos).toInt()
        val f = (pos - i).toFloat()
        for (c in 0..1) {
            val y0 = sample(i - 1, c)
            val y1 = sample(i, c)
            val y2 = sample(i + 1, c)
            val y3 = sample(i + 2, c)
            val c1 = 0.5f * (y2 - y0)
            val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
            val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
            out[o + c] = ((c3 * f + c2) * f + c1) * f + y1
        }
    }

    /** Seconds from frames. */
    fun sec(frames: Double): Double = frames / rate

    companion object {
        private const val CHUNK = 1 shl 16
        /** Twenty minutes at 48 kHz: longer recordings (whole DJ sets) only load their first twenty minutes. */
        const val MAX_FRAMES = 20L * 60 * 48_000
    }
}
