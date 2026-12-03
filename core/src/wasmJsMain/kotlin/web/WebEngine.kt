package com.andy.jellywave.core

import com.andy.jellywave.AutomixCore
import com.andy.jellywave.EqMath
import com.andy.jellywave.SoundSettings
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.pow

/**
 * The web version's player, on the browser's Web Audio (resources/sonicwave-audio.js): two players taking turns,
 * the next song loaded ahead so changes are gapless, Automix and crossfade blends with the same curves as the PC app
 * (scheduled on the audio clock), the EQ with the PC's bands, shelves and clipping guard, balance and stereo width,
 * volume leveling, speed, the duck under the DJ's voice and the DJ's voice itself. The media session shows what's
 * playing on the lock screen and media keys.
 */
/** How long before the next song is needed that it goes into its player (see WebEngine.nextLoaded). */
private const val LOAD_AHEAD_MS = 45_000L

class WebEngine : AudioEngine {
    override val supportsEq = true
    override val supportsCrossfade = true
    override val supportsTempo: Boolean get() = true

    private var listener: AudioEngine.Listener? = null
    /** Which player (0 or 1) is the song being heard; the other holds the next one. */
    private var cur = 0
    private var curItem: EngineItem? = null
    private var nextItem: EngineItem? = null
    private var nextPlan: AutomixCore.Plan? = null
    private var nextFailed = false
    /**
     * Whether the next song is in its player yet. It's loaded only in the last [LOAD_AHEAD_MS] before it's needed: a
     * player downloads its song straight away, and the next one downloading from the start of every song took the
     * connection from the song playing (seeking in it, on a phone, took seconds).
     */
    private var nextLoaded = false
    private var volume = 1f
    private var even = false
    private var speed = 1f

    // A blend in progress: from player [blendFrom] into [cur], ending at [blendEndsAt] (ms on the page's clock).
    private var blendFrom = -1
    private var blendStartsAt = 0.0
    private var blendEndsAt = 0.0
    private var blendPlan: AutomixCore.Plan? = null
    private var blendFromKey = ""
    private var blendMs = 0L

    init {
        jsInit({ i -> ended(i) }, { i, m -> failed(i, m) }, { c -> listener?.onRemoteCommand(c) })
        MainScope().launch {
            var n = 0
            while (true) {
                delay(40)
                tick()
                if (++n % 25 == 0) position()
            }
        }
    }

    private fun other() = 1 - cur

    // ------------------------------------------------------------------ blends

    /** Puts the next song in the free player once the one playing is near where it hands over (see [nextLoaded]). */
    private fun maybeLoadNext() {
        val next = nextItem ?: return
        if (nextLoaded || blendFrom >= 0 || curItem == null) return
        val until = (nextPlan?.switchAt ?: durationMs()) - positionMs()
        if (durationMs() <= 0 && nextPlan == null) return
        if (until > LOAD_AHEAD_MS) return
        jsLoad(other(), next.url, (nextPlan?.nextStart ?: 0L) / 1000.0)
        nextLoaded = true
    }

    private fun tick() {
        val now = jsNowMs()
        if (blendFrom >= 0 && now >= blendEndsAt) finishBlend()
        maybeLoadNext()
        val plan = nextPlan ?: return
        val next = nextItem ?: return
        if (blendFrom >= 0 || curItem == null || jsPaused(cur)) return
        val pos = positionMs()
        val lead = (plan.switchAt - pos) / speed.toDouble()
        // Scheduled a little ahead, so it starts exactly on time on the audio clock.
        if (pos > 0 && lead <= 350) startBlend(next, plan, lead.coerceAtLeast(0.0))
    }

    private fun startBlend(next: EngineItem, plan: AutomixCore.Plan, leadMs: Double) {
        val item = curItem ?: return
        val dur = durationMs().takeIf { it > 0 } ?: item.durationMs
        // Started late (little of the song left): blend over what's left, at least 0.8 s.
        val left = if (dur > 0) (dur - positionMs()).coerceAtLeast(800) else plan.fadeMs
        val fadeMs = minOf(plan.fadeMs, left).coerceAtLeast(300)
        val n = 128
        val m = AutomixCore.Mix()
        val curves = Array(7) { DoubleArray(n) }
        for (k in 0 until n) {
            AutomixCore.mixAt(plan.style, k / (n - 1f), m)
            curves[0][k] = m.inVol.toDouble(); curves[1][k] = m.outVol.toDouble()
            curves[2][k] = m.inLowCut.toDouble(); curves[3][k] = m.outLowCut.toDouble()
            curves[4][k] = m.outHighpassHz.toDouble(); curves[5][k] = m.outEchoSend.toDouble(); curves[6][k] = m.outDry.toDouble()
        }
        val names = listOf("inVol", "outVol", "inLowCut", "outLowCut", "outHpHz", "outEchoSend", "outDry")
        val json = names.indices.joinToString(",", "{", "}") { i -> "\"${names[i]}\":" + curves[i].joinToString(",", "[", "]") { v -> fmt(v) } }
        val echoSec = if (plan.beatPeriod > 0f) plan.beatPeriod / 2000.0 else 0.25
        val from = cur
        val to = other()
        if (nextFailed || !nextLoaded) { jsLoad(to, next.url, plan.nextStart / 1000.0); nextFailed = false }
        nextLoaded = false
        jsLevel(to, levelOf(next))
        jsBlend(from, to, leadMs / 1000.0, fadeMs / 1000.0 / speed, json, plan.nextStart / 1000.0, (plan.ratio * speed).toDouble(), echoSec)
        blendFrom = from
        blendFromKey = item.key
        blendPlan = plan
        blendMs = fadeMs
        blendStartsAt = jsNowMs() + leadMs
        blendEndsAt = blendStartsAt + fadeMs / speed + 150
        // The player moves on to the new song as the blend begins.
        cur = to
        curItem = next
        nextItem = null
        nextPlan = null
        MainScope().launch {
            delay(leadMs.toLong())
            listener?.onAdvanced(next.key)
            meta()
        }
    }

    private fun finishBlend() {
        val from = blendFrom
        blendFrom = -1
        blendPlan = null
        jsEndBlend(from, cur)
        jsStop(from)
        // A next song set during the blend goes into the player that's free now, when it's near (see [nextLoaded]).
        nextLoaded = false
        maybeLoadNext()
    }

    override fun blend(): BlendState? {
        val p = blendPlan ?: return null
        val item = curItem ?: return null
        val now = jsNowMs()
        val progress = ((now - blendStartsAt) / (blendEndsAt - 150 - blendStartsAt)).toFloat().coerceIn(0f, 1f)
        return BlendState(blendFromKey, item.key, progress, p.style, p.beatMatched, blendMs)
    }

    override fun endBlend() {
        if (blendFrom >= 0) finishBlend()
    }

    // ------------------------------------------------------------------ playing

    private fun ended(i: Int) {
        if (i != cur) return
        val n = nextItem
        if (n == null) {
            listener?.onEnded()
            return
        }
        // The song ended before its blend began (a short song, a late seek): straight on.
        cur = other()
        curItem = n
        nextItem = null
        nextPlan = null
        if (nextFailed || !nextLoaded || !jsHasSource(cur)) jsLoad(cur, n.url, 0.0)
        nextLoaded = false
        nextFailed = false
        applyVolume()
        jsRate(cur, speed.toDouble())
        jsPlay(cur)
        meta()
        listener?.onAdvanced(n.key)
    }

    private fun failed(i: Int, message: String) {
        if (i == cur) curItem?.let { listener?.onError(it.key, message) }
        else if (nextItem != null) nextFailed = true
    }

    override fun setListener(listener: AudioEngine.Listener) { this.listener = listener }

    override fun play(item: EngineItem, startMs: Long, autoPlay: Boolean) {
        if (blendFrom >= 0) finishBlend()
        jsStop(other())
        nextItem = null
        nextPlan = null
        nextFailed = false
        nextLoaded = false
        curItem = item
        val start = if (startMs > 0 && item.offsetMs == 0L) startMs / 1000.0 else 0.0
        jsLoad(cur, item.url, start)
        applyVolume()
        jsRate(cur, speed.toDouble())
        if (autoPlay) jsPlay(cur) else jsPause(cur)
        meta()
    }

    override fun setNext(item: EngineItem?, plan: AutomixCore.Plan?) {
        // Downloaded whole once the song playing is (sonicwave-audio.js, wholeSongs): seeking in it is then instant.
        jsPrefetch(item?.url)
        if (blendFrom >= 0) {
            // Mid-blend the other player is still fading out: the next song is loaded once it's done.
            nextItem = item
            nextPlan = plan
            return
        }
        nextItem = item
        nextPlan = plan
        nextFailed = false
        nextLoaded = false
        jsStop(other())
        maybeLoadNext()
    }

    override fun pause() {
        jsPause(cur)
        if (blendFrom >= 0) jsPause(blendFrom)
        position()
    }

    override fun resume() {
        jsPlay(cur)
        if (blendFrom >= 0) jsPlay(blendFrom)
        position()
    }

    override fun seek(ms: Long) {
        if (blendFrom >= 0) finishBlend()
        val offset = curItem?.offsetMs ?: 0
        jsSeek(cur, (ms - offset).coerceAtLeast(0) / 1000.0)
        position()
    }

    override fun stop() {
        if (blendFrom >= 0) finishBlend()
        jsStop(0)
        jsStop(1)
        jsPrefetch(null)
        curItem = null
        nextItem = null
        nextPlan = null
        jsMediaClear()
    }

    override fun isPlaying(): Boolean = curItem != null && !jsPaused(cur)

    override fun positionMs(): Long {
        if (curItem == null) return 0
        val s = jsTime(cur)
        return (if (s.isNaN() || s < 0) 0L else (s * 1000).toLong()) + (curItem?.offsetMs ?: 0)
    }

    override fun durationMs(): Long {
        val item = curItem ?: return 0
        if (item.offsetMs > 0) return 0
        val s = jsDuration(cur)
        return if (s.isNaN() || s.isInfinite() || s <= 0) 0 else (s * 1000).toLong()
    }

    override fun setVolume(volume: Float) {
        this.volume = volume.coerceIn(0f, 1f)
        jsVolume(this.volume.toDouble())
    }

    override fun setEvenLoudness(on: Boolean) { even = on; applyVolume() }

    /** A song's leveling: its gain when "even loudness" is on (boosts up to +6 dB; the limiter catches the peaks). */
    private fun levelOf(item: EngineItem?): Double {
        val g = if (even) item?.gainDb else null
        return if (g == null) 1.0 else 10.0.pow(g.coerceIn(-24f, 6f) / 20.0)
    }

    private fun applyVolume() {
        jsVolume(volume.toDouble())
        jsLevel(cur, levelOf(curItem))
    }

    override fun setSpeed(speed: Float, pitch: Float) {
        this.speed = speed.coerceIn(0.5f, 2f)
        jsRate(cur, this.speed.toDouble())
        position()
    }

    override fun setDuck(level: Float) = jsDuck(level.coerceIn(0f, 1f).toDouble())

    // ------------------------------------------------------------------ the sound settings

    override fun setSound(sound: SoundSettings) {
        val bp = sound.bitPerfect
        val on = sound.eqOn && !bp
        val ap = if (bp) null else sound.correction
        val sr = jsSampleRate()
        val filters = ArrayList<String>()
        // Headphone correction first, then the bands, then the bass and treble shelves (as the PC app does).
        ap?.filters?.forEach { f ->
            val t = when (f.type) { "LSC" -> 1; "HSC" -> 2; else -> 0 }
            filters += "[$t,${fmt(f.fc.toDouble())},${fmt(f.q.toDouble())},${fmt(f.gain.toDouble())}]"
        }
        val n = minOf(sound.bands.size, sound.freqs.size, sound.qs.size)
        for (i in 0 until n) filters += "[0,${fmt(sound.freqs[i].toDouble())},${fmt(sound.qs[i].toDouble())},${fmt(if (on) sound.bands[i].toDouble() else 0.0)}]"
        filters += "[1,105,0.7071,${fmt(if (on) sound.bass.toDouble() else 0.0)}]"
        filters += "[2,7500,0.7071,${fmt(if (on) sound.treble.toDouble() else 0.0)}]"
        // The clipping guard: turned down by exactly the curve's highest boost (the shared EQ math says how much).
        val pre = if (on) sound.preamp.toDouble() else 0.0
        val preDb = if (bp) 0.0 else if (sound.autoHeadroom) {
            val coef = Array(EqMath.FILTERS) { DoubleArray(5) }
            val active = BooleanArray(EqMath.FILTERS)
            EqMath.design(sr, coef, active, on, ap, sound.bands, sound.freqs, sound.qs, sound.bass, sound.treble)
            val peak = if (active.any { it }) EqMath.peakDb(coef, active, sr) else 0.0
            pre - maxOf(0.0, peak + pre)
        } else pre + (ap?.preamp ?: 0f)
        // Balance, stereo width and mono as one 2x2 matrix.
        val bal = if (bp) 0.0 else sound.balance.coerceIn(-1f, 1f).toDouble()
        val balL = if (bal > 0) 1.0 - bal else 1.0
        val balR = if (bal < 0) 1.0 + bal else 1.0
        val w = if (bp) 1.0 else if (sound.mono) 0.0 else sound.width.toDouble().coerceIn(0.0, 2.0)
        val same = (1 + w) / 2
        val cross = (1 - w) / 2
        jsSound(filters.joinToString(",", "[", "]"), preDb, balL * same, balL * cross, balR * cross, balR * same)
    }

    // ------------------------------------------------------------------ the DJ's voice

    override fun playVoice(stereo: FloatArray, rate: Int, onStart: () -> Unit, onDone: () -> Unit) {
        val chars = CharArray(stereo.size) { (stereo[it].coerceIn(-1f, 1f) * 32767f).toInt().toChar() }
        jsVoice(chars.concatToString(), rate, onStart, onDone)
    }

    override fun stopVoice() = jsStopVoice()
    override fun pauseVoice() = jsPauseVoice()
    override fun resumeVoice() = jsResumeVoice()

    // ------------------------------------------------------------------ the rest

    override fun spectrum(out: FloatArray): Boolean {
        if (!isPlaying()) return false
        val s = jsSpectrum(out.size)
        for (i in out.indices) out[i] = if (i < s.length) s[i].code / 255f else 0f
        return true
    }

    override fun outputInfo(): String = "Web Audio, ${(jsSampleRate() / 1000).let { if (it % 1.0 == 0.0) it.toInt().toString() else fmt(it) }} kHz"

    private fun meta() {
        val e = curItem ?: return
        jsMediaMeta(e.title, e.artist, e.album, e.artUrl ?: "")
        position()
    }

    /** How far in, for the lock screen's progress bar. */
    private fun position() {
        val e = curItem ?: return
        val dur = (durationMs().takeIf { it > 0 } ?: e.durationMs) / 1000.0
        jsMediaState(isPlaying(), dur, positionMs() / 1000.0, speed.toDouble())
    }

    private fun fmt(v: Double): String {
        if (v.isNaN() || v.isInfinite()) return "0"
        val r = kotlin.math.round(v * 10000) / 10000
        return r.toString()
    }
}

private fun jsInit(onEnded: (Int) -> Unit, onError: (Int, String) -> Unit, onCommand: (String) -> Unit): Unit =
    js("globalThis.SwAudio.init(onEnded, onError, onCommand)")
private fun jsLoad(i: Int, url: String, startSec: Double): Unit = js("globalThis.SwAudio.load(i, url, startSec)")
private fun jsPlay(i: Int): Unit = js("globalThis.SwAudio.play(i)")
private fun jsPause(i: Int): Unit = js("globalThis.SwAudio.pause(i)")
private fun jsStop(i: Int): Unit = js("globalThis.SwAudio.stop(i)")
private fun jsPrefetch(url: String?): Unit = js("globalThis.SwAudio.prefetch(url)")
private fun jsSeek(i: Int, sec: Double): Unit = js("globalThis.SwAudio.seek(i, sec)")
private fun jsTime(i: Int): Double = js("globalThis.SwAudio.time(i)")
private fun jsDuration(i: Int): Double = js("globalThis.SwAudio.duration(i)")
private fun jsPaused(i: Int): Boolean = js("globalThis.SwAudio.paused(i)")
private fun jsHasSource(i: Int): Boolean = js("globalThis.SwAudio.hasSource(i)")
private fun jsRate(i: Int, r: Double): Unit = js("globalThis.SwAudio.setRate(i, r)")
private fun jsLevel(i: Int, v: Double): Unit = js("globalThis.SwAudio.setLevel(i, v)")
private fun jsVolume(v: Double): Unit = js("globalThis.SwAudio.setVolume(v)")
private fun jsDuck(v: Double): Unit = js("globalThis.SwAudio.setDuck(v)")
private fun jsSound(filters: String, preDb: Double, ll: Double, rl: Double, lr: Double, rr: Double): Unit =
    js("globalThis.SwAudio.setSound(JSON.parse(filters), preDb, ll, rl, lr, rr)")
private fun jsBlend(from: Int, to: Int, startIn: Double, dur: Double, curves: String, toStart: Double, rate: Double, echo: Double): Unit =
    js("globalThis.SwAudio.blend(from, to, startIn, dur, JSON.parse(curves), toStart, rate, echo)")
private fun jsEndBlend(from: Int, to: Int): Unit = js("globalThis.SwAudio.endBlend(from, to)")
private fun jsVoice(pcm: String, rate: Int, onStart: () -> Unit, onDone: () -> Unit): Unit = js("globalThis.SwAudio.voice(pcm, rate, onStart, onDone)")
private fun jsStopVoice(): Unit = js("globalThis.SwAudio.stopVoice()")
private fun jsPauseVoice(): Unit = js("globalThis.SwAudio.pauseVoice()")
private fun jsResumeVoice(): Unit = js("globalThis.SwAudio.resumeVoice()")
private fun jsSpectrum(n: Int): String = js("globalThis.SwAudio.spectrum(n)")
private fun jsSampleRate(): Double = js("globalThis.SwAudio.sampleRate()")
private fun jsNowMs(): Double = js("performance.now()")

private fun jsMediaMeta(title: String, artist: String, album: String, art: String): Unit = js(
    """{
    if (!('mediaSession' in navigator) || typeof MediaMetadata === 'undefined') return;
    navigator.mediaSession.metadata = new MediaMetadata({ title: title, artist: artist, album: album, artwork: art ? [{ src: art, sizes: '512x512' }] : [] });
}"""
)

private fun jsMediaState(playing: Boolean, duration: Double, position: Double, rate: Double): Unit = js(
    """{
    if (!('mediaSession' in navigator)) return;
    navigator.mediaSession.playbackState = playing ? 'playing' : 'paused';
    try {
        if (duration > 0 && isFinite(duration)) navigator.mediaSession.setPositionState({ duration: duration, position: Math.min(Math.max(position, 0), duration), playbackRate: rate });
    } catch (e) {}
}"""
)

private fun jsMediaClear(): Unit = js("{ if ('mediaSession' in navigator) { navigator.mediaSession.metadata = null; navigator.mediaSession.playbackState = 'none'; } }")
