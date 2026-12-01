package com.andy.jellywave.dj

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.andy.jellywave.AnalysisCore
import com.andy.jellywave.TimeStretch
import com.andy.jellywave.Track
import org.json.JSONArray
import org.json.JSONObject
import java.nio.ShortBuffer
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.math.abs
import kotlin.math.floor
import kotlin.math.pow
import kotlin.math.roundToLong

/** Where a deck's sound goes: stereo float blocks, written as fast as the device plays them (the write waits). */
interface DjOutput {
    val rate: Int
    /** What it is, for the screen ("Built-in speakers, 44.1 kHz"). */
    val label: String
    fun write(buf: FloatArray, frames: Int)
    fun close()
}

/**
 * One deck: a song in memory, where it's playing, its tempo, cue points, loops and sync, and its channel on the
 * mixer (trim, three-band EQ, filter, fader, headphone cue). Everything here is changed under [DjEngine]'s lock.
 */
class DjDeck(val index: Int) {
    val name = if (index == 0) "A" else "B"
    var track: DjTrack? = null
        internal set
    /** Where it's playing, in the song's own frames. */
    @Volatile var pos = 0.0
        internal set
    var playing = false
        internal set
    /** Tempo fader, -1..1 across [range]. */
    var tempo = 0f
        internal set
    var range = 0.08f
        internal set
    /** Key lock: tempo changes don't change the pitch. */
    var keylock = true
        internal set
    var cue = 0.0
        internal set
    val hot = DoubleArray(8) { -1.0 }
    var loopIn = -1.0
        internal set
    var loopOut = -1.0
        internal set
    var looping = false
        internal set
    var loopBeats = 4.0
    var sync = false
        internal set

    // The channel on the mixer.
    var trim = 0f
        internal set
    var eqHi = 0f
        internal set
    var eqMid = 0f
        internal set
    var eqLo = 0f
        internal set
    var filter = 0f
        internal set
    var fader = 1f
        internal set
    var pfl = false
        internal set

    /** Level for the meters (0..1+), updated as it plays. */
    @Volatile var vu = 0f
        internal set

    // Moment to moment: nudging, scratching, holding cue.
    internal var nudge = 0          // -1, 0, 1 while a nudge button is held
    internal var nudgeNow = 0.0
    internal var jogBend = 0.0
    internal var touching = false
    internal var scratchTarget = 0.0
    internal var scratchVel = 0.0
    internal var cueHeld = false
    internal var hotHeld = -1
    internal var releasing = 0      // blocks left of easing back to speed after a scratch
    internal var phaseFix = 0.0

    // Key lock processing.
    internal var ts: TimeStretch? = null
    internal var tsRate = 0
    internal var fedPos = 0.0
    internal var kBuf = FloatArray(8192)
    internal var kFrames = 0
    internal var kFrac = 0.0
    internal var keylockOn = false
    internal var kPos = 0.0
    internal val feed = FloatArray(1024 * 2)

    internal val lo = DjBiquad()
    internal val mid = DjBiquad()
    internal val hi = DjBiquad()
    internal val flt = DjBiquad()

    /** Tempo as a multiplier (1 = the song's own). */
    val ratio: Double get() = 1.0 + tempo * range
    /** Its BPM as it plays now (0 when not known). */
    val bpmNow: Double get() = (track?.bpm ?: 0.0) * ratio
    val hasGrid: Boolean get() = (track?.period ?: 0.0) > 0
    /** Seconds played and left. */
    val seconds: Double get() = track?.sec(pos) ?: 0.0
    val remaining: Double get() = track?.let { it.sec((it.total - pos).coerceAtLeast(0.0)) } ?: 0.0

    /** Where it is in the beat (0..1), or -1 without a grid. */
    fun beatFrac(at: Double = pos): Double {
        val t = track ?: return -1.0
        if (t.period <= 0) return -1.0
        val b = (at - t.phase) / t.period
        return b - floor(b)
    }

    /** The beat nearest [at] (or the one at or before it when [floor] is true). */
    fun snap(at: Double, floor: Boolean = false): Double {
        val t = track ?: return at
        if (t.period <= 0) return at
        val b = (at - t.phase) / t.period
        val k = if (floor) kotlin.math.floor(b + 1e-6) else kotlin.math.round(b)
        return t.phase + k * t.period
    }
}

/**
 * The DJ Deck's engine: two decks and a mixer, mixed in one place and sent to the sound output (and, when one is
 * chosen, the headphones output for cueing). Works the same on the phone and the computer.
 */
object DjEngine {
    val decks = arrayOf(DjDeck(0), DjDeck(1))
    private val lock = Object()

    /** Goes up when something shown on screen changes (a song loaded, play, cue, loop, sync...). */
    var version by mutableIntStateOf(0)
        private set
    var outputLabel by mutableStateOf("")
        private set
    var message by mutableStateOf<String?>(null)

    // The mixer.
    var crossfader = 0f
        private set
    var sharpCurve = false
        private set
    var master = 0.85f
        private set
    var cueMix = 0.5f
        private set
    var phones = 0.85f
        private set
    var quantize = true
        private set
    @Volatile var masterVuL = 0f
        private set
    @Volatile var masterVuR = 0f
        private set

    private const val BLOCK = 256
    @Volatile private var running = false
    private var thread: Thread? = null
    private var out: DjOutput? = null
    private var cueOut: DjOutput? = null
    private var cueQueue: ArrayBlockingQueue<FloatArray>? = null
    private var outRate = 44_100

    private val bufA = FloatArray(BLOCK * 2)
    private val bufB = FloatArray(BLOCK * 2)
    private val mix = FloatArray(BLOCK * 2)
    private val cueBuf = FloatArray(BLOCK * 2)
    private val tmp = FloatArray(4)

    private fun changed() = DjPlatform.post { version++ }

    private inline fun <T> locked(block: () -> T): T = synchronized(lock) { block() }

    // ------------------------------------------------------------------ starting and stopping

    /** Opens the sound output and starts mixing (when the DJ Deck is opened). */
    fun start() {
        if (running) return
        // The web version: the browser asks for the mix block by block (it can't wait on a device as loop() does).
        DjPlatform.startPull { dst, frames -> pullInto(dst, frames) }?.let { rate ->
            outRate = rate
            outputLabel = "This browser • " + (if (rate == 44_100) "44.1" else (rate / 1000).toString()) + " kHz"
            running = true
            return
        }
        val o = DjPlatform.openOutput(DjPlatform.outputDevice) ?: run { message = "No sound output could be opened"; return }
        out = o
        outRate = o.rate
        outputLabel = o.label
        DjPlatform.cueDevice?.let { dev ->
            DjPlatform.openOutput(dev)?.let { c ->
                if (c.rate == o.rate) {
                    cueOut = c
                    val q = ArrayBlockingQueue<FloatArray>(12)
                    cueQueue = q
                    Thread({ cueLoop(c, q) }, "jw-dj-cue").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
                } else c.close()
            }
        }
        running = true
        thread = Thread({ loop() }, "jw-dj").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
    }

    /** Stops the sound output (leaving the DJ Deck with nothing playing). */
    fun stop() {
        running = false
        DjPlatform.stopPull()
        thread?.join(500)
        thread = null
        runCatching { out?.close() }
        out = null
        runCatching { cueOut?.close() }
        cueOut = null
        cueQueue = null
    }

    /** Leaving the DJ Deck: both decks stop (their songs stay loaded for next time) and the sound output closes. */
    fun leave() {
        locked {
            for (d in decks) {
                d.playing = false
                d.cueHeld = false
                d.hotHeld = -1
                d.touching = false
                d.releasing = 0
                d.nudge = 0
            }
        }
        changed()
        stop()
    }

    /** Reopens the outputs (a different device was picked). */
    fun restart() { stop(); start() }

    val active: Boolean get() = running
    val anyPlaying: Boolean get() = decks.any { it.playing }

    /** The next [frames] of the mix into [dst] (the web version's output pulls it). */
    private fun pullInto(dst: FloatArray, frames: Int) {
        var done = 0
        while (done < frames) {
            val n = minOf(BLOCK, frames - done)
            locked { render(n) }
            mix.copyInto(dst, done * 2, 0, n * 2)
            done += n
        }
    }

    private fun loop() {
        val o = out ?: return
        while (running) {
            locked { render(BLOCK) }
            o.write(mix, BLOCK)
        }
    }

    private fun cueLoop(o: DjOutput, q: ArrayBlockingQueue<FloatArray>) {
        val silence = FloatArray(BLOCK * 2)
        while (running) {
            val b = q.poll(50, TimeUnit.MILLISECONDS) ?: silence
            o.write(b, BLOCK)
        }
    }

    // ------------------------------------------------------------------ mixing

    private fun render(n: Int) {
        val a = decks[0]
        val b = decks[1]
        followSync(a, b)
        followSync(b, a)
        renderDeck(a, bufA, n)
        renderDeck(b, bufB, n)
        val (xa, xb) = DjCurves.xfade(crossfader, sharpCurve)
        val ga = DjCurves.fader(a.fader) * xa
        val gb = DjCurves.fader(b.fader) * xb
        val m = master
        var pkL = 0f
        var pkR = 0f
        val anyCue = a.pfl || b.pfl
        for (i in 0 until n * 2) {
            var v = (bufA[i] * ga + bufB[i] * gb) * m
            // A gentle limiter: nothing past full scale, even with both decks loud.
            if (v > 0.9f) v = 0.9f + 0.1f * kotlin.math.tanh((v - 0.9f) / 0.1f)
            else if (v < -0.9f) v = -0.9f - 0.1f * kotlin.math.tanh((-v - 0.9f) / 0.1f)
            mix[i] = v
            if (i % 2 == 0) pkL = maxOf(pkL, abs(v)) else pkR = maxOf(pkR, abs(v))
        }
        masterVuL = maxOf(pkL, masterVuL * 0.94f)
        masterVuR = maxOf(pkR, masterVuR * 0.94f)
        val q = cueQueue
        if (q != null) {
            val blk = FloatArray(n * 2)
            val p = phones
            for (i in 0 until n * 2) {
                val cueSig = if (anyCue) (if (a.pfl) bufA[i] else 0f) + (if (b.pfl) bufB[i] else 0f) else mix[i]
                blk[i] = ((cueSig * (1f - cueMix) + mix[i] * cueMix) * p).coerceIn(-1f, 1f)
            }
            q.offer(blk)
        }
    }

    /** A synced deck follows the other's tempo and keeps its beats on the other's beats. */
    private fun followSync(d: DjDeck, other: DjDeck) {
        if (!d.sync) { d.phaseFix = 0.0; return }
        val t = d.track ?: return
        val ot = other.track ?: return
        if (t.period <= 0 || ot.period <= 0) return
        val want = ratioFor(d, other) ?: return
        d.tempo = ((want - 1.0) / d.range).toFloat()
        // Phase: how far its beat is from the other's (in beats), pulled in gently.
        d.phaseFix = 0.0
        if (d.playing && other.playing && !d.touching && d.nudge == 0 && !other.touching) {
            // Pulled in within a second or two (up to 4% faster or slower for a moment), left alone when it's on.
            val diff = phaseDiff(d, other)
            d.phaseFix = if (abs(diff) < 0.004) 0.0 else (diff * 0.35).coerceIn(-0.04, 0.04)
        }
    }

    /** The tempo multiplier that puts [d] at [other]'s BPM (the nearest of half, same or double time). */
    private fun ratioFor(d: DjDeck, other: DjDeck): Double? {
        val mine = d.track?.bpm ?: return null
        val theirs = other.bpmNow
        if (mine <= 0 || theirs <= 0) return null
        var r = theirs / mine
        while (r > 1.5) r /= 2
        while (r < 0.67) r *= 2
        return r
    }

    /** How far [d]'s beat lags [other]'s, in beats (-0.5..0.5; positive = [d] should move ahead). */
    private fun phaseDiff(d: DjDeck, other: DjDeck): Double {
        val a = d.beatFrac()
        val b = other.beatFrac()
        if (a < 0 || b < 0) return 0.0
        var x = b - a
        if (x > 0.5) x -= 1.0
        if (x < -0.5) x += 1.0
        return x
    }

    private fun renderDeck(d: DjDeck, buf: FloatArray, n: Int) {
        val t = d.track
        val sounding = t != null && t.loaded > 0 && (d.playing || d.cueHeld || d.hotHeld >= 0 || d.touching || d.releasing > 0)
        if (!sounding) {
            buf.fill(0f, 0, n * 2)
            d.vu *= 0.9f
            return
        }
        t!!
        // Speed: tempo, a held nudge (eased in and out), a nudge from the jog wheel, and the sync's phase pull.
        val target = d.nudge * 0.04
        d.nudgeNow += (target - d.nudgeNow) * 0.25
        d.jogBend *= 0.85
        val speed = d.ratio * (1.0 + d.nudgeNow + d.jogBend + d.phaseFix)
        val step = speed * t.rate / outRate
        when {
            d.touching || d.releasing > 0 -> { d.keylockOn = false; scratch(d, t, buf, n, step) }
            d.keylock && abs(speed - 1.0) > 0.002 -> keylocked(d, t, buf, n, speed)
            else -> { d.keylockOn = false; varispeed(d, t, buf, n, step) }
        }
        // The channel: gain, three-band EQ and the filter.
        val gain = 10f.pow((t.autoGainDb + d.trim) / 20f)
        val sr = outRate.toDouble()
        d.lo.shelf(220.0, DjCurves.eqDb(d.eqLo), sr, high = false)
        d.mid.peak(1_000.0, 0.7, DjCurves.eqDb(d.eqMid), sr)
        d.hi.shelf(3_200.0, DjCurves.eqDb(d.eqHi), sr, high = true)
        val f = d.filter
        d.flt.pass(DjCurves.filterHz(f), 1.1, sr, high = f > 0, on = abs(f) > 0.03f)
        var pk = 0f
        for (i in 0 until n * 2) buf[i] *= gain
        d.lo.process(buf, n)
        d.mid.process(buf, n)
        d.hi.process(buf, n)
        d.flt.process(buf, n)
        for (i in 0 until n * 2) pk = maxOf(pk, abs(buf[i]))
        d.vu = maxOf(pk, d.vu * 0.93f)
    }

    /** Plain playback at any speed (the pitch follows the tempo, like a turntable). */
    private fun varispeed(d: DjDeck, t: DjTrack, buf: FloatArray, n: Int, step: Double) {
        var p = d.pos
        val exact = step == 1.0 && p == floor(p)
        for (k in 0 until n) {
            if (!advanceOk(d, t, p)) { buf.fill(0f, k * 2, n * 2); p = d.pos; break }
            if (exact) { buf[k * 2] = t.sample(p.toInt(), 0); buf[k * 2 + 1] = t.sample(p.toInt(), 1) }
            else t.interp(p, buf, k * 2)
            p += step
            if (d.looping && d.loopOut > d.loopIn && p >= d.loopOut) p -= (d.loopOut - d.loopIn)
        }
        if (d.playing || d.cueHeld || d.hotHeld >= 0) d.pos = p
    }

    /** False (and stops) at the end of the song; false (silence) while that part is still loading. */
    private fun advanceOk(d: DjDeck, t: DjTrack, p: Double): Boolean {
        if (p < t.loaded - 2) return true
        if (t.done) {
            d.playing = false
            d.cueHeld = false
            d.pos = t.loaded.toDouble()
            changed()
        }
        return false
    }

    /** Key lock: the tempo changes but the pitch doesn't (time-stretched, then brought to the output's rate). */
    private fun keylocked(d: DjDeck, t: DjTrack, buf: FloatArray, n: Int, speed: Double) {
        var ts = d.ts
        if (ts == null || d.tsRate != t.rate) { ts = TimeStretch(2, t.rate); d.ts = ts; d.tsRate = t.rate; d.keylockOn = false }
        if (!d.keylockOn) {
            ts.reset()
            d.fedPos = d.pos
            d.kPos = d.pos
            d.kFrames = 0
            d.kFrac = 0.0
            d.keylockOn = true
        }
        ts.tempo = speed
        val r = t.rate.toDouble() / outRate
        val feed = d.feed
        for (k in 0 until n) {
            // Enough stretched audio for the next output frame (plus the interpolation's neighbours).
            while (d.kFrames < floor(d.kFrac).toInt() + 4) {
                if (d.fedPos >= t.loaded - 2) {
                    if (t.done && d.kFrames < 4) { advanceOk(d, t, t.loaded.toDouble()); buf.fill(0f, k * 2, n * 2); return }
                    if (!t.done) { buf.fill(0f, k * 2, n * 2); return }
                    break
                }
                var m = 0
                while (m < 1024 && d.fedPos < t.loaded) {
                    val i = d.fedPos.toInt()
                    feed[m * 2] = t.sample(i, 0)
                    feed[m * 2 + 1] = t.sample(i, 1)
                    m++
                    d.fedPos += 1.0
                    if (d.looping && d.loopOut > d.loopIn && d.fedPos >= d.loopOut) d.fedPos -= (d.loopOut - d.loopIn)
                }
                ts.push(feed, m)
                val avail = ts.available()
                if (avail > 0) {
                    if (d.kBuf.size < (d.kFrames + avail) * 2) d.kBuf = d.kBuf.copyOf((d.kFrames + avail) * 2 + 4096)
                    d.kFrames += ts.pull(d.kBuf, avail, d.kFrames)
                }
            }
            val i = floor(d.kFrac).toInt()
            if (r == 1.0) {
                buf[k * 2] = d.kBuf[i * 2]; buf[k * 2 + 1] = d.kBuf[i * 2 + 1]
            } else {
                val f = (d.kFrac - i).toFloat()
                for (c in 0..1) {
                    val y0 = d.kBuf[maxOf(i - 1, 0) * 2 + c]
                    val y1 = d.kBuf[i * 2 + c]
                    val y2 = d.kBuf[(i + 1) * 2 + c]
                    val y3 = d.kBuf[(i + 2) * 2 + c]
                    val c1 = 0.5f * (y2 - y0)
                    val c2 = y0 - 2.5f * y1 + 2f * y2 - 0.5f * y3
                    val c3 = 0.5f * (y3 - y0) + 1.5f * (y1 - y2)
                    buf[k * 2 + c] = ((c3 * f + c2) * f + c1) * f + y1
                }
            }
            d.kFrac += r
            // Drop what's been played from the front (keeping one frame for the interpolation).
            val used = floor(d.kFrac).toInt() - 1
            if (used > 2048) {
                d.kBuf.copyInto(d.kBuf, 0, used * 2, d.kFrames * 2)
                d.kFrames -= used
                d.kFrac -= used
            }
        }
        // Where the song is: counted from the output (each output frame is [speed] of the song's frames). Time
        // stretching keeps time on average, so this stays on the beat, which sync depends on.
        var p = d.kPos + n * speed * t.rate / outRate
        if (d.looping && d.loopOut > d.loopIn && p >= d.loopOut) p -= (d.loopOut - d.loopIn)
        d.kPos = p
        d.pos = p.coerceAtLeast(0.0)
    }

    /** Scratching: the record follows the hand on the jog wheel (or platter), backwards too, with a little inertia. */
    private fun scratch(d: DjDeck, t: DjTrack, buf: FloatArray, n: Int, step: Double) {
        var p = d.pos
        if (d.touching) {
            // Move toward where the hand put it within about 15 ms: smooth, but tight to the hand.
            val want = (d.scratchTarget - p) / (outRate * 0.015)
            d.scratchVel += (want.coerceIn(-12.0, 12.0) - d.scratchVel) * 0.6
        } else {
            // Let go: back up to speed (or down to a stop) over a few blocks.
            val goal = if (d.playing) step else 0.0
            d.scratchVel += (goal - d.scratchVel) * 0.35
            if (--d.releasing <= 0) { d.releasing = 0; d.scratchVel = goal }
        }
        val v = d.scratchVel
        for (k in 0 until n) {
            if (p < 0) { p = 0.0 }
            if (p >= t.loaded - 2) { buf.fill(0f, k * 2, n * 2); break }
            t.interp(p, buf, k * 2)
            p += v
        }
        if (abs(v) < 0.02) buf.fill(0f, 0, n * 2)
        d.pos = p.coerceIn(0.0, t.loaded.toDouble())
    }

    // ------------------------------------------------------------------ loading

    /** Loads [track] onto deck [i]. A playing deck isn't replaced (stop it first), as on real decks. */
    fun load(i: Int, track: Track) {
        val d = decks[i]
        if (d.playing && d.fader > 0.05f && (if (i == 0) crossfader < 0.95f else crossfader > -0.95f)) {
            message = "Deck ${d.name} is playing: stop it (or pull its fader down) to load another song"
            return
        }
        val dt = DjTrack(track)
        locked {
            d.track = dt
            d.playing = false
            d.cueHeld = false
            d.hotHeld = -1
            d.touching = false
            d.releasing = 0
            d.pos = 0.0
            d.cue = 0.0
            d.hot.fill(-1.0)
            d.looping = false
            d.loopIn = -1.0
            d.loopOut = -1.0
            d.sync = false
            d.tempo = 0f
            d.keylockOn = false
            d.lo.reset(); d.mid.reset(); d.hi.reset(); d.flt.reset()
        }
        changed()
        Thread({ decode(d, dt) }, "jw-dj-load").apply { isDaemon = true; start() }
    }

    private fun decode(d: DjDeck, dt: DjTrack) {
        val src = DjPlatform.source(dt.track)
        if (src == null) { dt.error = "This song isn't available to load"; changed(); return }
        var began = false
        var lastNotice = 0L
        fun chunk(buf: ShortBuffer, ch: Int, rate: Int): Boolean {
            if (!began) {
                dt.begin(rate, dt.track.durationMs)
                began = true
                // Grid from the song's measurement, if it has one.
                com.andy.jellywave.Analysis.get(dt.track.key)?.takeIf { it.period > 0 }?.let { dt.setGrid(it.period.toDouble(), it.phase.toDouble()) }
                restoreCues(d, dt)
            }
            dt.append(buf, ch)
            val now = System.currentTimeMillis()
            if (now - lastNotice > 400) { lastNotice = now; changed() }
            return d.track === dt && !dt.done
        }
        fun finish(ok: Boolean) {
            dt.finish()
            if (!ok && dt.loaded == 0) dt.error = "The song couldn't be loaded"
            if (dt.period <= 0 && dt.loaded > dt.rate * 20) measure(dt)
            changed()
        }
        // The web version decodes in the browser and hands the song over as it goes.
        if (DjPlatform.decodeAsync(src, { buf, ch, rate -> chunk(buf, ch, rate) }, { ok -> finish(ok) })) return
        val ok = runCatching {
            com.andy.jellywave.AudioDecode.decode(src, 0, 0) { buf, ch, rate, _ -> chunk(buf, ch, rate) }
        }.getOrDefault(false)
        finish(ok)
    }

    /** Finds the tempo and beat grid from the song in memory (the same measuring the mixes use). */
    private fun measure(dt: DjTrack) {
        val durMs = (dt.loaded.toLong() * 1000) / dt.rate
        val f = runCatching {
            AnalysisCore.analyze(durMs) { startUs, maxUs, onChunk ->
                var i = ((startUs * dt.rate) / 1_000_000).toInt().coerceIn(0, dt.loaded)
                val end = if (maxUs > 0) minOf(dt.loaded, i + ((maxUs * dt.rate) / 1_000_000).toInt()) else dt.loaded
                val sb = ShortBuffer.allocate(4096 * 2)
                while (i < end) {
                    val m = minOf(4096, end - i)
                    sb.clear()
                    for (k in 0 until m) {
                        sb.put((dt.sample(i + k, 0) * 32767f).toInt().toShort())
                        sb.put((dt.sample(i + k, 1) * 32767f).toInt().toShort())
                    }
                    sb.flip()
                    if (!onChunk(sb, 2, dt.rate, (i.toLong() * 1_000_000) / dt.rate)) return@analyze true
                    i += m
                }
                true
            }
        }.getOrNull()
        if (f != null && f.period > 0) dt.setGrid(f.period.toDouble(), f.phase.toDouble())
    }

    // ------------------------------------------------------------------ transport

    fun play(i: Int) = locked {
        val d = decks[i]
        val t = d.track ?: return@locked
        if (t.loaded == 0) return@locked
        if (d.playing) {
            d.playing = false
        } else {
            if (d.pos >= t.loaded - 2 && t.done) d.pos = d.cue
            // Starting a synced deck: on the other's beat.
            val other = decks[1 - i]
            if (d.sync && other.playing) d.pos = (d.pos + phaseDiff(d, other) * t.period).coerceAtLeast(0.0)
            d.playing = true
            d.cueHeld = false
            d.hotHeld = -1
            DjPlatform.onDeckPlay()
        }
        d.keylockOn = false
        changed()
    }

    /** CUE pressed: playing, it goes back to the cue point and stops; stopped, it sets the cue here and plays while held. */
    fun cueDown(i: Int) = locked {
        val d = decks[i]
        val t = d.track ?: return@locked
        if (d.playing) {
            d.playing = false
            d.pos = d.cue
        } else {
            if (abs(d.pos - d.cue) > t.rate * 0.01) {
                d.cue = if (quantize) d.snap(d.pos).coerceAtLeast(0.0) else d.pos
                d.pos = d.cue
                saveCues(d)
            }
            d.cueHeld = true
            DjPlatform.onDeckPlay()
        }
        d.keylockOn = false
        changed()
    }

    fun cueUp(i: Int) = locked {
        val d = decks[i]
        if (d.cueHeld) {
            d.cueHeld = false
            if (!d.playing) d.pos = d.cue
            d.keylockOn = false
            changed()
        }
    }

    /** A hot cue pad: sets it if empty, otherwise jumps there (keeping the beat when playing; previews while held when stopped). */
    fun hotDown(i: Int, n: Int) = locked {
        val d = decks[i]
        val t = d.track ?: return@locked
        if (d.hot[n] < 0) {
            d.hot[n] = if (quantize && d.playing) d.snap(d.pos) else d.pos
            saveCues(d)
        } else if (d.playing) {
            // Keep the beat: land at the same point in the beat the deck was at.
            val off = if (quantize && d.hasGrid) d.pos - d.snap(d.pos) else 0.0
            d.pos = (d.hot[n] + off).coerceIn(0.0, t.loaded.toDouble())
            if (d.looping && (d.pos < d.loopIn || d.pos >= d.loopOut)) d.looping = false
        } else {
            d.pos = d.hot[n]
            d.hotHeld = n
            DjPlatform.onDeckPlay()
        }
        d.keylockOn = false
        changed()
    }

    fun hotUp(i: Int, n: Int) = locked {
        val d = decks[i]
        if (d.hotHeld == n) {
            d.hotHeld = -1
            if (!d.playing) d.pos = d.hot[n]
            d.keylockOn = false
            changed()
        }
    }

    fun hotClear(i: Int, n: Int) = locked {
        decks[i].hot[n] = -1.0
        saveCues(decks[i])
        changed()
    }

    /** Jumps to a point in the song (0..1), e.g. a click on the overview. */
    fun seekTo(i: Int, fraction: Double) = locked {
        val d = decks[i]
        val t = d.track ?: return@locked
        d.pos = (fraction * t.total).coerceIn(0.0, maxOf(0.0, t.loaded - 1.0))
        d.keylockOn = false
        changed()
    }

    /** Jumps [beats] beats (or that many half seconds without a grid), keeping a loop with it. */
    fun beatJump(i: Int, beats: Double) = locked {
        val d = decks[i]
        val t = d.track ?: return@locked
        val by = if (t.period > 0) beats * t.period else beats * t.rate * 0.5
        d.pos = (d.pos + by).coerceIn(0.0, maxOf(0.0, t.loaded - 1.0))
        if (d.looping) { d.loopIn += by; d.loopOut += by }
        d.keylockOn = false
        changed()
    }

    // ------------------------------------------------------------------ loops

    /** Loops [beats] beats from here (from the beat when quantize is on); pressed again, the loop ends. */
    fun autoLoop(i: Int, beats: Double = decks[i].loopBeats) = locked {
        val d = decks[i]
        val t = d.track ?: return@locked
        if (d.looping) { d.looping = false; changed(); return@locked }
        d.loopBeats = beats
        val len = if (t.period > 0) beats * t.period else beats * t.rate * 0.5
        // Quantized: starts on the beat (or, for loops shorter than a beat, on that fraction of the beat) just before.
        val start = if (quantize && d.hasGrid) {
            val unit = minOf(t.period, len)
            t.phase + floor((d.pos - t.phase) / unit) * unit
        } else d.pos
        d.loopIn = start.coerceAtLeast(0.0)
        d.loopOut = d.loopIn + len
        d.looping = true
        changed()
    }

    fun loopHalve(i: Int) = resizeLoop(i, 0.5)
    fun loopDouble(i: Int) = resizeLoop(i, 2.0)

    private fun resizeLoop(i: Int, by: Double) = locked {
        val d = decks[i]
        val t = d.track ?: return@locked
        d.loopBeats = (d.loopBeats * by).coerceIn(1.0 / 32, 64.0)
        if (d.looping || d.loopIn >= 0) {
            val len = if (t.period > 0) d.loopBeats * t.period else d.loopBeats * t.rate * 0.5
            d.loopOut = d.loopIn + len
            if (d.looping && d.pos >= d.loopOut) d.pos = d.loopIn + (d.pos - d.loopIn) % len
            d.keylockOn = false
        }
        changed()
    }

    fun loopIn(i: Int) = locked {
        val d = decks[i]
        d.track ?: return@locked
        d.loopIn = if (quantize && d.hasGrid) d.snap(d.pos) else d.pos
        if (d.loopOut <= d.loopIn) { d.loopOut = -1.0; d.looping = false }
        changed()
    }

    fun loopOut(i: Int) = locked {
        val d = decks[i]
        d.track ?: return@locked
        if (d.loopIn < 0) return@locked
        val at = if (quantize && d.hasGrid) d.snap(d.pos) else d.pos
        if (at <= d.loopIn) return@locked
        d.loopOut = at
        d.looping = true
        if (d.hasGrid) d.loopBeats = (d.loopOut - d.loopIn) / d.track!!.period
        changed()
    }

    /** Reloop / exit: turns the last loop back on (jumping into it) or off. */
    fun reloop(i: Int) = locked {
        val d = decks[i]
        if (d.loopIn < 0 || d.loopOut <= d.loopIn) return@locked
        if (d.looping) d.looping = false
        else {
            d.looping = true
            if (d.pos >= d.loopOut || d.pos < d.loopIn) { d.pos = d.loopIn; d.keylockOn = false }
        }
        changed()
    }

    // ------------------------------------------------------------------ tempo, sync, nudge, jog

    /** Tempo fader position (-1..1). A synced deck's tempo is the other deck's, so its fader does nothing until sync is off. */
    fun setTempo(i: Int, v: Float) = locked {
        val d = decks[i]
        if (d.sync) return@locked
        d.tempo = v.coerceIn(-1f, 1f)
        changed()
    }

    fun tempoBy(i: Int, steps: Int) {
        val d = decks[i]
        // One step = 0.1% of tempo (0.02% with a fine step).
        setTempo(i, d.tempo + steps * (0.001f / d.range))
    }

    fun resetTempo(i: Int) = setTempo(i, 0f)

    fun cycleRange(i: Int) = locked {
        val d = decks[i]
        val ratio = d.ratio
        d.range = when (d.range) { 0.08f -> 0.16f; 0.16f -> 0.5f; else -> 0.08f }
        d.tempo = ((ratio - 1.0) / d.range).toFloat().coerceIn(-1f, 1f)
        changed()
    }

    fun toggleKeylock(i: Int) = locked { decks[i].keylock = !decks[i].keylock; decks[i].keylockOn = false; changed() }

    /** Sync: this deck takes the other's tempo and beat (the other becomes the one it follows). */
    fun toggleSync(i: Int) = locked {
        val d = decks[i]
        val other = decks[1 - i]
        if (d.sync) { d.sync = false; changed(); return@locked }
        if (!d.hasGrid || !other.hasGrid) { message = "Sync needs both songs' beats measured (still measuring?)"; return@locked }
        other.sync = false
        val r = ratioFor(d, other) ?: return@locked
        // A wider tempo range when the other song is far away in tempo.
        if (abs(r - 1.0) > d.range) d.range = if (abs(r - 1.0) <= 0.16) 0.16f else 0.5f
        d.tempo = ((r - 1.0) / d.range).toFloat()
        d.sync = true
        if (d.playing && other.playing) d.pos = (d.pos + phaseDiff(d, other) * d.track!!.period).coerceAtLeast(0.0)
        d.keylockOn = false
        changed()
    }

    /** Nudge buttons (held): -1 slows the deck a little, 1 speeds it up, 0 lets go. */
    fun nudge(i: Int, dir: Int) = locked { decks[i].nudge = dir }

    /** Jog wheel touched (scratching) or let go. */
    fun jogTouch(i: Int, down: Boolean) = locked {
        val d = decks[i]
        if (d.track == null) return@locked
        if (down) {
            d.touching = true
            d.scratchTarget = d.pos
            d.scratchVel = if (d.playing) d.ratio * (d.track!!.rate.toDouble() / outRate) else 0.0
            d.releasing = 0
            d.keylockOn = false
        } else if (d.touching) {
            d.touching = false
            d.releasing = 12
        }
        changed()
    }

    /**
     * The jog wheel turned by [revolutions] (positive = forward). Touched: scratches (one turn = 1.8 s, like a
     * record at 33⅓). Not touched: bends the tempo while playing, or moves through the song while stopped.
     */
    fun jog(i: Int, revolutions: Double) = locked {
        val d = decks[i]
        val t = d.track ?: return@locked
        if (d.touching) {
            d.scratchTarget += revolutions * 1.8 * t.rate
        } else if (d.playing) {
            d.jogBend = (d.jogBend + revolutions * 1.2).coerceIn(-0.3, 0.3)
        } else {
            d.pos = (d.pos + revolutions * 1.8 * t.rate * 2).coerceIn(0.0, maxOf(0.0, t.loaded - 1.0))
            d.keylockOn = false
        }
    }

    // ------------------------------------------------------------------ the mixer

    fun setTrim(i: Int, db: Float) = locked { decks[i].trim = db.coerceIn(-12f, 12f); changed() }
    fun setEq(i: Int, band: Int, v: Float) = locked {
        val d = decks[i]
        val x = v.coerceIn(-1f, 1f)
        when (band) { 0 -> d.eqLo = x; 1 -> d.eqMid = x; else -> d.eqHi = x }
        changed()
    }
    /** EQ kill: a band all the way off, or back to the middle. */
    fun killEq(i: Int, band: Int) {
        val d = decks[i]
        val now = when (band) { 0 -> d.eqLo; 1 -> d.eqMid; else -> d.eqHi }
        setEq(i, band, if (now <= -0.98f) 0f else -1f)
    }
    fun setFilter(i: Int, v: Float) = locked { decks[i].filter = v.coerceIn(-1f, 1f); changed() }
    fun setFader(i: Int, v: Float) = locked { decks[i].fader = v.coerceIn(0f, 1f); changed() }
    fun togglePfl(i: Int) = locked {
        decks[i].pfl = !decks[i].pfl
        if (decks[i].pfl && cueQueue == null) {
            message = if (DjPlatform.isComputer) "To hear CUE in headphones, pick a headphones output in the DJ Deck's settings (⚙)"
            else "CUE needs a second output for headphones (a DJ controller or USB sound card on a computer)"
        }
        changed()
    }
    fun setCrossfader(v: Float) = locked { crossfader = v.coerceIn(-1f, 1f); changed() }
    fun toggleCurve() = locked { sharpCurve = !sharpCurve; changed() }
    fun setMaster(v: Float) = locked { master = v.coerceIn(0f, 1f); changed() }
    fun setCueMix(v: Float) = locked { cueMix = v.coerceIn(0f, 1f); changed() }
    fun setPhones(v: Float) = locked { phones = v.coerceIn(0f, 1f); changed() }
    fun toggleQuantize() = locked { quantize = !quantize; changed() }

    // ------------------------------------------------------------------ cue points kept per song

    private fun cueKey(t: DjTrack) = com.andy.jellywave.Servers.pk("dj_cues_" + t.track.key)

    private fun saveCues(d: DjDeck) {
        val t = d.track ?: return
        val o = JSONObject().put("rate", t.rate).put("cue", d.cue).put("hot", JSONArray(d.hot.toList()))
        com.andy.jellywave.Settings.prefs.edit().putString(cueKey(t), o.toString()).apply()
    }

    private fun restoreCues(d: DjDeck, t: DjTrack) {
        val s = com.andy.jellywave.Settings.prefs.getString(cueKey(t), null) ?: return
        val o = runCatching { JSONObject(s) }.getOrNull() ?: return
        // Saved in frames at the song's rate; only used once the rate is known to match.
        if (o.optInt("rate") != t.rate || t.loaded == 0 && t.rate == 44_100 && o.optInt("rate") != 44_100) return
        locked {
            if (d.track !== t) return@locked
            d.cue = o.optDouble("cue", 0.0)
            if (d.pos == 0.0) d.pos = d.cue
            val h = o.optJSONArray("hot")
            if (h != null) for (k in 0 until minOf(8, h.length())) d.hot[k] = h.optDouble(k, -1.0)
        }
    }

    /** Time as m:ss. */
    fun clock(sec: Double): String {
        val s = sec.roundToLong().coerceAtLeast(0)
        return "%d:%02d".format(s / 60, s % 60)
    }
}
