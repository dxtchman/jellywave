package com.andy.jellywave.desktop

import com.andy.jellywave.AutomixCore
import com.andy.jellywave.Resampler
import com.andy.jellywave.SoundChain
import com.andy.jellywave.SoundSettings
import com.andy.jellywave.Spectrum
import com.andy.jellywave.TimeStretch
import com.andy.jellywave.core.AudioEngine
import com.andy.jellywave.core.BlendState
import com.andy.jellywave.core.EngineItem
import com.andy.jellywave.core.OutputDevice
import com.andy.jellywave.core.OutputMode
import com.andy.jellywave.desktop.audio.AudioOut
import com.andy.jellywave.desktop.audio.Decoder
import com.andy.jellywave.desktop.audio.Outputs
import com.andy.jellywave.desktop.audio.SourceFormat
import org.bytedeco.ffmpeg.global.avutil
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow

/** A first-in first-out buffer of interleaved stereo frames. */
private class Fifo(private val ch: Int = 2) {
    private var buf = FloatArray(ch * 8192)
    private var start = 0
    private var end = 0
    val available: Int get() = end - start
    fun push(src: FloatArray, n: Int, from: Int = 0) {
        if (start > 0 && end + n > buf.size / ch) {
            buf.copyInto(buf, 0, start * ch, end * ch)
            end -= start
            start = 0
        }
        if ((end + n) * ch > buf.size) buf = buf.copyOf(max((end + n) * ch, buf.size * 2))
        src.copyInto(buf, end * ch, from * ch, (from + n) * ch)
        end += n
    }
    fun pull(dst: FloatArray, max: Int, at: Int): Int {
        val n = min(max, available)
        buf.copyInto(dst, at * ch, start * ch, (start + n) * ch)
        start += n
        if (start == end) { start = 0; end = 0 }
        return n
    }
    fun clear() { start = 0; end = 0 }
}

/**
 * The desktop player (Windows, macOS, Linux). FFmpeg decodes each song at its own sample rate into floats; the
 * shared sound chain (the same EQ, guard, limiter, width and crossfeed as on the phone) shapes it; the tempo
 * stretcher and the high-quality resampler run only when they're needed; and the result goes to the sound card at
 * the song's own rate where the device allows (the Mac's rate is switched, WASAPI exclusive on Windows, the
 * hardware device on Linux). Untouched samples reach the card bit for bit.
 *
 * Two lanes: the song playing, and the next one during an Automix blend, both sample-locked, so beat-matched
 * blends stay on the beat. Songs that follow on are joined in the same lane, gapless.
 */
class DesktopEngine : AudioEngine {
    override val supportsEq = true
    override val supportsCrossfade = true
    override val supportsTempo = true
    override val supportsOutputs = true

    private val lock = Object()
    private var listener: AudioEngine.Listener? = null
    @Volatile private var running = true
    @Volatile private var paused = true
    @Volatile private var sound = SoundSettings()
    @Volatile private var soundVersion = 0
    @Volatile private var volume = 1f
    @Volatile private var speed = 1f
    @Volatile private var pitch = 1f
    @Volatile private var duckTarget = 1f
    @Volatile private var mode = OutputMode()
    @Volatile private var reopen = false

    // Guarded by lock.
    private var cur: Lane? = null
    private var incoming: Lane? = null
    private var blend: Blend? = null
    private var nextItem: EngineItem? = null
    private var nextPlan: AutomixCore.Plan? = null
    private var nextDec: Decoder? = null
    private var voice: Voice? = null
    private var out: AudioOut? = null
    /** Frames written to [out] since it opened. */
    private var written = 0L

    /** Where each written block is in which song, to know what the speakers are playing now. */
    private class Mark(val frame: Long, val key: String, val songMs: Double, val tempo: Double, val durationMs: Long)
    private val marks = ArrayDeque<Mark>()
    /** Things to tell the app once the speakers get to them (a new song starting, the end). */
    private val events = ArrayDeque<Pair<Long, () -> Unit>>()
    @Volatile private var audibleKey = ""
    @Volatile private var audiblePos = 0.0
    @Volatile private var audibleDur = 0L
    @Volatile private var blendView: BlendState? = null
    @Volatile private var info = ""
    private val spectrum = Spectrum()
    private var duckNow = 1f
    private var volNow = 1f

    private val block = 512
    private val mixA = FloatArray(block * 2)
    private val mixB = FloatArray(block * 2)
    private val mixV = FloatArray(block * 2)

    private class Blend(val plan: AutomixCore.Plan, val startFrame: Long, val frames: Long, val fromKey: String, val toKey: String) {
        val mix = AutomixCore.Mix()
    }

    init {
        Thread({ mixLoop() }, "jw-mixer").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
        // Loading FFmpeg's libraries takes a moment: do it now rather than on the first song.
        Thread({ runCatching { avutil.av_log_set_level(avutil.AV_LOG_ERROR) } }, "jw-ffmpeg-load").apply { isDaemon = true; start() }
    }

    // ------------------------------------------------------------------ one song's path to the mixer

    private inner class Lane(var dec: Decoder) {
        val chain = SoundChain()
        private var stretch: TimeStretch? = null
        private var resampler: Resampler? = null
        private val fifo = Fifo()
        private var rate = 0
        private var outRate = 0
        private var seen = -1
        private var drained = false
        var tempo = 1.0
        /** Automix: the tempo the song started at, easing back to normal over a few seconds. */
        private var easeFrom = 1.0
        private var easeLeft = 0
        private var easeTotal = 0
        private var inBuf = FloatArray(4096 * 4)
        private var proc = FloatArray(4096 * 2)
        private var tmp = FloatArray(4096 * 2)
        var gainDb = 0f
        /** True once anything changed the samples (EQ, leveling, stretch, resampling). */
        var altered = false
            private set

        val key: String get() = dec.item.key
        /** The output rate this song asked for when it started (blended-in songs keep the rate already open). */
        var wantRate = 0
        val ready: Boolean get() = dec.opened || dec.eof

        private fun configure() {
            seen = soundVersion
            val g = dec.item.gainDb ?: dec.item.tagGainOffsetDb?.let { off -> dec.tagGainDb?.let { it + off } ?: min(off, 0f) } ?: 0f
            gainDb = g
            chain.configure(sound.copy(replayGainDb = if (sound.bitPerfect) 0f else g), dec.rate.toDouble())
        }

        /** Sets the stages up for the song's rate and the output's. */
        private fun stages(outR: Int) {
            // Bit-perfect leaves the speed setting out; Automix still stretches the tempo during a blend.
            val bp = bitPerfectNow()
            val wantTempo = tempoNow()
            if (rate != dec.rate || outRate != outR) {
                rate = dec.rate
                outRate = outR
            }
            if (abs(wantTempo - 1.0) > 1e-6 && stretch == null) stretch = TimeStretch(2, rate)
            stretch?.tempo = wantTempo
            tempo = wantTempo
            val p = if (bp) 1.0 else pitch.toDouble()
            val inR = rate * p
            if (abs(inR - outR) > 1e-6) {
                val r = resampler ?: Resampler(2).also { resampler = it }
                r.setRates(inR, outR.toDouble())
            } else resampler?.let { r ->
                // No longer needed (back at the song's own rate): let what it holds out, then go straight through.
                r.drain()
                while (true) {
                    val k = r.pull(tmp, tmp.size / 2, 0)
                    if (k <= 0) break
                    fifo.push(tmp, k)
                }
                resampler = null
            }
        }

        private fun tempoNow(): Double {
            val user = if (bitPerfectNow()) 1.0 else (speed / pitch).toDouble()
            if (easeLeft > 0) {
                val t = 1.0 - easeLeft.toDouble() / easeTotal
                return (easeFrom + (1.0 - easeFrom) * t) * user
            }
            return automixTempo * user
        }

        /** Automix stretch for this song (1 = none). */
        var automixTempo = 1.0

        fun easeBack(frames: Int) {
            easeFrom = automixTempo
            automixTempo = 1.0
            easeTotal = frames
            easeLeft = frames
        }

        private fun pullOut(dst: FloatArray, at: Int, max: Int): Int {
            var n = fifo.pull(dst, max, at)
            if (n < max) {
                val r = resampler
                val s = stretch
                n += when {
                    r != null -> r.pull(dst, max - n, at + n)
                    s != null -> s.pull(dst, max - n, at + n)
                    else -> 0
                }
            }
            return n
        }

        private fun feed(src: FloatArray, n: Int) {
            val s = stretch
            val r = resampler
            if (s != null) {
                s.push(src, n)
                if (r != null) {
                    while (true) {
                        val k = s.pull(tmp, tmp.size / 2, 0)
                        if (k <= 0) break
                        r.push(tmp, k)
                    }
                }
            } else if (r != null) r.push(src, n) else fifo.push(src, n)
        }

        private fun drainStages() {
            val s = stretch
            val r = resampler
            s?.drain()
            if (s != null && r != null) {
                while (true) {
                    val k = s.pull(tmp, tmp.size / 2, 0)
                    if (k <= 0) break
                    r.push(tmp, k)
                }
            }
            r?.drain()
        }

        /** The stretch is no longer needed at a song boundary: let what it holds out and go straight through again. */
        private fun dropStretchIfIdle() {
            val s = stretch ?: return
            if (abs(tempoNow() - 1.0) > 1e-6 || easeLeft > 0) return
            s.drain()
            val r = resampler
            while (true) {
                val k = s.pull(tmp, tmp.size / 2, 0)
                if (k <= 0) break
                if (r != null) r.push(tmp, k) else fifo.push(tmp, k)
            }
            stretch = null
        }

        /** Swaps in the next song's decoder, keeping the filters' and stages' state: a seamless join. */
        fun follow(next: Decoder) {
            dec.close()
            dec = next
            seen = -1
            drained = false
            dropStretchIfIdle()
        }

        fun reset() {
            fifo.clear()
            stretch?.reset()
            resampler?.reset()
            chain.flush()
            drained = false
            easeLeft = 0
        }

        /**
         * Renders up to [frames] frames at [outR] into [dst]. Returns frames made (0 while loading), or -1 when the
         * song is over. [onEnd] is asked for the next song's decoder when the decoder runs out (null = none).
         */
        fun render(dst: FloatArray, frames: Int, outR: Int, onEnd: (rate: Int, channels: Int) -> Decoder?): Int {
            if (!dec.opened) return if (dec.eof) -1 else 0
            stages(outR)
            altered = stretch != null || resampler != null
            var made = 0
            while (made < frames) {
                val got = pullOut(dst, made, frames - made)
                if (got > 0) {
                    made += got
                    if (easeLeft > 0) { easeLeft = max(0, easeLeft - got); stretch?.tempo = tempoNow(); tempo = tempoNow() }
                    continue
                }
                if (drained) break
                if (seen != soundVersion) configure()
                val n = dec.read(inBuf, 4096)
                if (n == 0) break
                if (n < 0) {
                    val next = onEnd(dec.rate, dec.channels)
                    if (next != null) {
                        follow(next)
                        continue
                    }
                    drainStages()
                    drained = true
                    continue
                }
                chain.process(inBuf, dec.channels, n, proc)
                if (chain.altered) altered = true
                feed(proc, n)
            }
            if (made == 0 && drained) return -1
            return made
        }

        /** The song position of the last frame made, in ms. */
        fun songMs(): Double {
            val r = rate.takeIf { it > 0 } ?: return dec.positionMs
            var held = fifo.available.toDouble()
            stretch?.let { held += it.latencyFrames }
            return dec.positionMs - held * 1000.0 / r
        }

        fun close() = dec.close()
    }

    private val automixFallbackHz = 250f

    private fun bitPerfectNow(): Boolean = sound.bitPerfect && (out?.mode == "exclusive" || out?.mode == "direct")

    // ------------------------------------------------------------------ the app's calls

    override fun setListener(listener: AudioEngine.Listener) { this.listener = listener }

    override fun play(item: EngineItem, startMs: Long, autoPlay: Boolean) {
        synchronized(lock) {
            cur?.close(); incoming?.close(); nextDec?.close()
            incoming = null; blend = null; blendView = null; nextDec = null; nextItem = null; nextPlan = null
            cur = Lane(Decoder(item, startMs))
            audibleKey = item.key
            audiblePos = startMs.toDouble()
            audibleDur = item.durationMs
            marks.clear(); events.clear()
            out?.let { it.flush(); written = it.framesPlayed() }
            paused = !autoPlay
            if (autoPlay) out?.start() else out?.stop()
            lock.notifyAll()
        }
    }

    override fun setNext(item: EngineItem?, plan: AutomixCore.Plan?) {
        synchronized(lock) {
            val same = nextItem?.key == item?.key && nextItem?.url == item?.url
            if (same) {
                if (plan?.nextStart != nextPlan?.nextStart) { nextDec?.close(); nextDec = null }
                nextPlan = plan
                return
            }
            nextDec?.close()
            nextDec = null
            nextItem = item
            nextPlan = plan
        }
    }

    override fun pause() {
        paused = true
        synchronized(lock) { if (voice == null || voice?.paused == true) out?.stop() }
    }

    override fun resume() {
        synchronized(lock) {
            if (cur == null) return
            paused = false
            out?.start()
            lock.notifyAll()
        }
    }

    override fun seek(ms: Long) {
        synchronized(lock) {
            // Skipping or seeking in the middle of a blend ends it: the song you're on plays on its own, at its tempo.
            if (blend != null) endBlendLocked()
            val c = cur ?: return
            c.dec.seek(ms)
            c.reset()
            c.automixTempo = 1.0
            out?.let { it.flush(); written = it.framesPlayed() }
            marks.clear()
            events.clear()
            audiblePos = ms.toDouble()
        }
    }

    override fun stop() {
        synchronized(lock) {
            cur?.close(); incoming?.close(); nextDec?.close()
            cur = null; incoming = null; blend = null; blendView = null; nextDec = null; nextItem = null; nextPlan = null
            voice?.done?.invoke(); voice = null
            paused = true
            out?.let { it.stop(); it.flush(); written = it.framesPlayed() }
            marks.clear(); events.clear()
        }
    }

    override fun isPlaying() = !paused && cur != null

    override fun positionMs(): Long = audiblePos.toLong().coerceAtLeast(0)
    override fun durationMs(): Long = audibleDur
    override fun setVolume(volume: Float) { this.volume = volume.coerceIn(0f, 1f) }
    override fun setSound(sound: SoundSettings) { this.sound = sound; soundVersion++ }
    override fun setSpeed(speed: Float, pitch: Float) { this.speed = speed.coerceIn(0.5f, 2f); this.pitch = pitch.coerceIn(0.5f, 2f) }
    override fun setDuck(level: Float) { duckTarget = level.coerceIn(0f, 1f) }
    override fun blend(): BlendState? = blendView
    override fun endBlend() { synchronized(lock) { if (blend != null) endBlendLocked() } }
    override fun outputInfo(): String = info
    override fun outputs(): List<OutputDevice> = Outputs.devices()
    override fun setOutput(mode: OutputMode) { if (mode != this.mode) { this.mode = mode; reopen = true } }

    override fun spectrum(out: FloatArray): Boolean = synchronized(spectrum) { spectrum.levels(out, System.currentTimeMillis()) }

    /** The real format of the song playing, for the quality tag. */
    fun sourceFormat(): SourceFormat? = synchronized(lock) { (incoming ?: cur)?.dec?.format }

    // ------------------------------------------------------------------ the DJ's voice

    private inner class Voice(val pcm: FloatArray, val rate: Int, val start: () -> Unit, val done: () -> Unit) {
        val resampler = Resampler(2)
        var pos = 0
        var paused = false
        var started = false
        private val tmp = FloatArray(block * 2)

        /** Adds the voice to [dst]; returns false when it's over. */
        fun mixInto(dst: FloatArray, frames: Int, outR: Int): Boolean {
            if (paused) return true
            var made = 0
            if (rate == outR) {
                val n = min(frames, pcm.size / 2 - pos)
                for (i in 0 until n * 2) dst[i] += pcm[pos * 2 + i]
                pos += n
                return pos * 2 < pcm.size
            }
            resampler.setRates(rate.toDouble(), outR.toDouble())
            while (made < frames) {
                val k = resampler.pull(tmp, frames - made, 0)
                for (i in 0 until k * 2) dst[made * 2 + i] += tmp[i]
                made += k
                if (made >= frames) break
                if (pos * 2 >= pcm.size) {
                    if (k == 0) { resampler.drain(); if (resampler.available() == 0) return false }
                    continue
                }
                val n = min(1024, pcm.size / 2 - pos)
                resampler.push(pcm, n, pos)
                pos += n
            }
            return true
        }
    }

    override fun playVoice(stereo: FloatArray, rate: Int, onStart: () -> Unit, onDone: () -> Unit) {
        synchronized(lock) {
            voice?.done?.invoke()
            voice = Voice(stereo, rate, onStart, onDone)
            if (out != null) out?.start()
            lock.notifyAll()
        }
    }

    override fun stopVoice() { synchronized(lock) { voice?.let { voice = null; it.done() } } }
    override fun pauseVoice() { synchronized(lock) { voice?.paused = true } }
    override fun resumeVoice() { synchronized(lock) { voice?.paused = false; lock.notifyAll() } }

    // ------------------------------------------------------------------ the mixer

    private fun desiredRate(c: Lane): Int {
        if (c.wantRate == 0) c.wantRate = Outputs.rateFor(mode, c.dec.rate)
        return c.wantRate
    }

    /** Opens (or reopens) the output for the song in [c]. False if no output could be opened. */
    private fun ensureOutput(c: Lane): Boolean {
        val want = desiredRate(c)
        val o = out
        if (o != null && o.rate == want && !reopen) return true
        reopen = false
        o?.let { it.drain(); it.close() }
        // Everything written has been heard: tell the app about it now.
        while (events.isNotEmpty()) runCatching { events.removeFirst().second() }
        out = null
        val fresh = Outputs.open(mode, want) ?: return false
        out = fresh
        written = 0
        marks.clear()
        if (!paused) fresh.start()
        return true
    }

    private fun takeNext(startMs: Long): Decoder? {
        val item = nextItem ?: return null
        val d = nextDec?.takeIf { it.item.key == item.key } ?: Decoder(item, startMs)
        nextDec = null
        return d
    }

    private fun preload(c: Lane) {
        val item = nextItem ?: return
        if (nextDec != null) return
        val plan = nextPlan
        val lead = if (plan != null) (c.dec.durationMs - plan.switchAt).coerceAtLeast(0) + 25_000 else 30_000
        if (c.dec.remainingMs < lead) nextDec = Decoder(item, plan?.nextStart ?: 0)
    }

    private fun startBlend(c: Lane, plan: AutomixCore.Plan, rate: Int) {
        val item = nextItem ?: return
        val dec = takeNext(plan.nextStart) ?: return
        val lane = Lane(dec)
        lane.wantRate = rate
        lane.automixTempo = plan.ratio.toDouble()
        // Started late (a seek past the start of the blend): blend over what's left of the song.
        val left = (c.dec.durationMs - c.songMs()).toLong().takeIf { c.dec.durationMs > 0 } ?: plan.fadeMs
        val frames = max(1L, minOf(plan.fadeMs, left.coerceAtLeast(800)) * rate / 1000)
        val b = Blend(plan, written, frames, c.key, item.key)
        if (plan.style == "echo") c.chain.fxEchoMs = if (plan.beatPeriod > 0f) plan.beatPeriod / 2f else automixFallbackHz
        blend = b
        incoming = lane
        nextItem = null
        nextPlan = null
        val key = item.key
        events.addLast(written to { listener?.onAdvanced(key) })
    }

    private fun endBlendLocked() {
        val inc = incoming
        cur?.close()
        if (inc != null) {
            inc.chain.resetFx()
            cur = inc
            inc.automixTempo = 1.0
        }
        incoming = null
        blend = null
        blendView = null
    }

    private fun finishBlend(rate: Int) {
        val inc = incoming ?: return
        cur?.close()
        inc.chain.resetFx()
        // After a beat-matched blend the new song eases back to its own tempo over eight seconds.
        if (abs(inc.automixTempo - 1.0) > 1e-6) inc.easeBack(rate * 8)
        cur = inc
        incoming = null
        blend = null
        blendView = null
    }

    private fun mixLoop() {
        var failedAt = 0L
        while (running) {
            try {
                var frames = 0
                var exact = true
                var o: AudioOut? = null
                synchronized(lock) {
                    val c = cur
                    val v0 = voice
                    if ((c == null || paused) && v0 != null && !v0.paused) {
                        // Only the voice (nothing playing, or the music paused).
                        if (out == null) { if (Outputs.open(mode, 48_000)?.also { out = it; written = 0; marks.clear() } == null) { lock.wait(200); return@synchronized } }
                        out?.start()
                        val outR = out!!.rate
                        mixA.fill(0f, 0, block * 2)
                        val more = v0.mixInto(mixA, block, outR)
                        if (!v0.started) { v0.started = true; events.addLast(written to v0.start) }
                        if (!more) { voice = null; events.addLast(written + block to v0.done) }
                        written += block
                        frames = block
                        exact = false
                        o = out
                        return@synchronized
                    }
                    if (c == null || paused) {
                        if (paused && c != null) out?.stop()
                        lock.wait(20)
                        return@synchronized
                    }
                    if (!c.ready) { lock.wait(5); return@synchronized }
                    if (reopen) c.wantRate = 0
                    if (out == null || reopen || out?.rate != desiredRate(c)) {
                        if (System.currentTimeMillis() - failedAt < 1500) { lock.wait(50); return@synchronized }
                        if (!ensureOutput(c)) { failedAt = System.currentTimeMillis(); listener?.onError(c.key, "No sound output could be opened"); return@synchronized }
                    }
                    val outR = out!!.rate
                    preload(c)
                    // Automix: time to start blending into the next song?
                    val plan = nextPlan
                    if (plan != null && blend == null && nextItem != null && c.songMs() >= plan.switchAt) {
                        startBlend(c, plan, outR)
                    }
                    mixA.fill(0f, 0, block * 2)
                    var got = c.render(mixA, block, outR) { r, ch -> if (nextPlan == null) takeNextIfReady(r, ch) else null }
                    var songMs = c.songMs()
                    var key = c.key
                    var tempo = c.tempo
                    var dur = c.dec.durationMs
                    val b = blend
                    val inc = incoming
                    if (b != null && inc != null) {
                        // The blend: both songs, with the style's volumes and effects.
                        val x0 = ((written - b.startFrame).toFloat() / b.frames).coerceIn(0f, 1f)
                        val x1 = ((written + block - b.startFrame).toFloat() / b.frames).coerceIn(0f, 1f)
                        AutomixCore.mixAt(b.plan.style, x0, b.mix)
                        val in0 = b.mix.inVol; val out0 = b.mix.outVol
                        AutomixCore.mixAt(b.plan.style, x1, b.mix)
                        val in1 = b.mix.inVol; val out1 = b.mix.outVol
                        c.chain.fxLowCut = b.mix.outLowCut
                        c.chain.fxHighpassHz = b.mix.outHighpassHz
                        c.chain.fxEchoSend = b.mix.outEchoSend
                        c.chain.fxDry = b.mix.outDry
                        inc.chain.fxLowCut = b.mix.inLowCut
                        mixB.fill(0f, 0, block * 2)
                        val gotIn = inc.render(mixB, block, outR) { _, _ -> null }
                        if (got < 0) got = 0
                        for (f in 0 until block) {
                            val t = f.toFloat() / block
                            val vo = out0 + (out1 - out0) * t
                            val vi = in0 + (in1 - in0) * t
                            mixA[f * 2] = mixA[f * 2] * vo + mixB[f * 2] * vi
                            mixA[f * 2 + 1] = mixA[f * 2 + 1] * vo + mixB[f * 2 + 1] * vi
                        }
                        got = block
                        exact = false
                        songMs = inc.songMs(); key = inc.key; tempo = inc.tempo; dur = inc.dec.durationMs
                        blendView = BlendState(b.fromKey, b.toKey, x1, b.plan.style, b.plan.beatMatched, b.plan.fadeMs)
                        if (x1 >= 1f || gotIn < 0) finishBlend(outR)
                    } else if (got < 0) {
                        // The song is over and nothing followed in the same lane.
                        c.dec.error?.let { err -> val k = c.key; events.addLast(written to { listener?.onError(k, err) }) }
                        val next = takeNext(0)
                        c.close()
                        if (next != null) {
                            val lane = Lane(next)
                            cur = lane
                            val k = next.item.key
                            events.addLast(written to { listener?.onAdvanced(k) })
                        } else {
                            cur = null
                            paused = true
                            events.addLast(written to { listener?.onEnded() })
                        }
                        got = 0
                    } else if (got == 0) {
                        lock.wait(3)
                    }
                    frames = got
                    if (frames <= 0) return@synchronized
                    if (c.altered || (incoming?.altered == true)) exact = false
                    // Volume (and the duck under the DJ's voice), glided so nothing clicks.
                    val bp = bitPerfectNow()
                    val vol = if (bp) 1f else volume.pow(2)
                    val step = 4f / outR
                    var any = false
                    for (f in 0 until frames) {
                        if (volNow != vol) { volNow = if (abs(vol - volNow) <= step) vol else volNow + if (vol > volNow) step else -step }
                        if (duckNow != duckTarget) { duckNow = if (abs(duckTarget - duckNow) <= step) duckTarget else duckNow + if (duckTarget > duckNow) step else -step }
                        val g = volNow * duckNow
                        if (g != 1f) {
                            any = true
                            mixA[f * 2] *= g
                            mixA[f * 2 + 1] *= g
                        }
                    }
                    if (any) exact = false
                    voice?.let { v ->
                        mixV.fill(0f, 0, frames * 2)
                        val more = v.mixInto(mixV, frames, outR)
                        if (!v.started && !v.paused) { v.started = true; events.addLast(written to v.start) }
                        for (i in 0 until frames * 2) mixA[i] += mixV[i] * volNow
                        exact = false
                        if (!more) { voice = null; events.addLast(written + frames to v.done) }
                    }
                    if (!exact) {
                        // Two songs or a voice on top can add up past full scale: a gentle safety clip.
                        for (i in 0 until frames * 2) {
                            val v = mixA[i]
                            if (v > 0.98f) mixA[i] = 0.98f + 0.02f * kotlin.math.tanh((v - 0.98f) / 0.02f)
                            else if (v < -0.98f) mixA[i] = -0.98f - 0.02f * kotlin.math.tanh((-v - 0.98f) / 0.02f)
                        }
                    }
                    written += frames
                    marks.addLast(Mark(written, key, songMs, tempo, dur))
                    while (marks.size > 400) marks.removeFirst()
                    info = describe(c, out!!)
                    o = out
                }
                val output = o
                if (output == null || frames <= 0) continue
                output.write(mixA, frames, exact)
                synchronized(spectrum) {
                    var i = 0
                    while (i < frames) {
                        spectrum.push((mixA[i * 2] + mixA[i * 2 + 1]) * 0.5f)
                        i += 2
                    }
                    spectrum.sampleRate = output.rate / 2
                    spectrum.lastPush = System.currentTimeMillis()
                }
                track(output)
            } catch (e: Throwable) {
                Thread.sleep(100)
            }
        }
    }

    private fun takeNextIfReady(rate: Int, channels: Int): Decoder? {
        val item = nextItem ?: return null
        val d = nextDec ?: return null
        if (!d.opened || d.item.key != item.key || d.rate != rate || d.channels != channels) return null
        nextDec = null
        nextItem = null
        nextPlan = null
        events.addLast(written to { listener?.onAdvanced(item.key) })
        return d
    }

    /** Works out what the speakers are playing now, and fires the events they've reached. */
    private fun track(o: AudioOut) {
        val played = o.framesPlayed()
        val fire = ArrayList<() -> Unit>()
        synchronized(lock) {
            while (events.isNotEmpty() && events.first().first <= played) fire += events.removeFirst().second
            while (marks.size > 1 && marks[1].frame <= played) marks.removeFirst()
            val m = marks.firstOrNull { it.frame >= played } ?: marks.lastOrNull()
            if (m != null) {
                val behind = (m.frame - played).coerceAtLeast(0)
                audibleKey = m.key
                audiblePos = m.songMs - behind * 1000.0 / o.rate * m.tempo
                audibleDur = m.durationMs
            }
        }
        fire.forEach { runCatching { it() } }
    }

    private fun describe(c: Lane, o: AudioOut): String {
        val f = c.dec.format ?: return ""
        fun khz(r: Int) = if (r % 1000 == 0) "${r / 1000} kHz" else "${r / 100 / 10.0} kHz"
        val src = if (f.lossless) "${f.codec} ${f.bits}-bit ${khz(f.rate)}" else "${f.codec} ${if (f.kbps > 0) "${f.kbps} kbps" else khz(f.rate)}"
        val untouched = !c.altered && volume >= 0.999f
        val path = when {
            o.rate != f.rate -> "resampled to ${khz(o.rate)}"
            untouched && o.mode != "shared" -> "bit-perfect"
            untouched -> "untouched at ${khz(o.rate)}"
            else -> "${khz(o.rate)} ${o.bits}-bit"
        }
        val m = when (o.mode) { "exclusive" -> ", exclusive"; "direct" -> ", direct to the device"; else -> "" }
        return "$src → $path$m"
    }

    fun shutdown() {
        running = false
        stop()
        synchronized(lock) { runCatching { out?.close() }; out = null }
        Outputs.shutdown()
    }
}
