package com.andy.jellywave.desktop

import com.andy.jellywave.core.AudioEngine
import com.andy.jellywave.core.EngineItem
import com.andy.jellywave.core.EqDsp
import com.andy.jellywave.core.EqSettings
import org.bytedeco.ffmpeg.global.avutil
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FrameGrabber
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.SourceDataLine
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sin

private const val RATE = 48_000
private const val CH = 2

/**
 * One song being decoded by FFmpeg on its own thread into 48 kHz stereo floats, a few seconds ahead of where
 * it's being played. FFmpeg reads the server's stream itself (and reconnects if the network drops).
 */
private class Decoder(val item: EngineItem, startMs: Long) {
    private val chunks = ConcurrentLinkedQueue<FloatArray>()
    private val queued = AtomicLong(0)
    private val generation = AtomicInteger(0)
    /** A stream that already starts at [startMs] isn't seeked. */
    @Volatile private var seekTo = if (startMs > 0 && item.offsetMs == 0L) startMs else -1L
    @Volatile private var stopped = false
    @Volatile var eof = false
        private set
    @Volatile var error: String? = null
        private set
    @Volatile var durationMs = item.durationMs
        private set
    @Volatile var opened = false
        private set

    /** Frames handed to the mixer so far (the song's position, before the sound card's delay). */
    val framesRead = AtomicLong(startMs * RATE / 1000)
    private var leftover: FloatArray? = null
    private var leftoverPos = 0
    val gain: Float = item.gainDb?.let { 10f.pow(it / 20f) } ?: 1f

    private val thread = Thread({ run() }, "jw-decode").apply { isDaemon = true; start() }

    private fun run() {
        var g: FFmpegFrameGrabber? = null
        try {
            g = FFmpegFrameGrabber(item.url).apply {
                sampleMode = FrameGrabber.SampleMode.FLOAT
                sampleRate = RATE
                audioChannels = CH
                setOption("reconnect", "1")
                setOption("reconnect_streamed", "1")
                setOption("reconnect_on_network_error", "1")
                setOption("reconnect_delay_max", "10")
                setOption("rw_timeout", "20000000")
                setOption("user_agent", "Jellywave/0.2")
            }
            g.start()
            opened = true
            if (g.lengthInTime > 0 && item.offsetMs == 0L) durationMs = g.lengthInTime / 1000
            while (!stopped) {
                val s = seekTo
                if (s >= 0) {
                    seekTo = -1
                    runCatching { g.timestamp = s * 1000 }
                }
                if (queued.get() > RATE * CH * 6L) { // six seconds ahead is plenty
                    Thread.sleep(10)
                    continue
                }
                val gen = generation.get()
                val f = g.grabSamples() ?: break
                val samples = f.samples ?: continue
                val chunk = interleave(samples) ?: continue
                if (gen != generation.get()) continue // a seek happened while this was decoded
                chunks.add(chunk)
                queued.addAndGet(chunk.size.toLong())
            }
            if (!stopped) eof = true
        } catch (e: Throwable) {
            if (!stopped) {
                error = e.message ?: e.toString()
                eof = true
            }
        } finally {
            runCatching { g?.stop() }
            runCatching { g?.release() }
        }
    }

    private fun interleave(samples: Array<java.nio.Buffer>): FloatArray? {
        if (samples.size == 1) {
            val fb = samples[0] as? FloatBuffer ?: return null
            val n = fb.limit()
            return FloatArray(n).also { fb.get(0, it, 0, n) }
        }
        // Planar: one buffer per channel.
        val bufs = samples.take(CH).map { it as? FloatBuffer ?: return null }
        val frames = bufs.minOf { it.limit() }
        val out = FloatArray(frames * CH)
        for (c in 0 until CH) {
            val b = bufs.getOrElse(c) { bufs[0] }
            for (i in 0 until frames) out[i * CH + c] = b.get(i)
        }
        return out
    }

    /** Copies up to [len] samples into [dst]. Returns how many, 0 when it's still loading, -1 when it's done. */
    fun read(dst: FloatArray, len: Int): Int {
        var n = 0
        while (n < len) {
            var cur = leftover
            if (cur == null || leftoverPos >= cur.size) {
                cur = chunks.poll() ?: break
                queued.addAndGet(-cur.size.toLong())
                leftover = cur
                leftoverPos = 0
            }
            val take = minOf(len - n, cur.size - leftoverPos)
            System.arraycopy(cur, leftoverPos, dst, n, take)
            leftoverPos += take
            n += take
        }
        if (n == 0 && eof && chunks.isEmpty()) return -1
        framesRead.addAndGet((n / CH).toLong())
        return n
    }

    fun seek(ms: Long) {
        generation.incrementAndGet()
        chunks.clear()
        queued.set(0)
        leftover = null
        framesRead.set(ms * RATE / 1000)
        eof = false
        seekTo = ms
    }

    val positionMs: Long get() = framesRead.get() * 1000 / RATE
    val remainingMs: Long get() = if (durationMs > 0) durationMs - positionMs else Long.MAX_VALUE

    fun close() {
        stopped = true
        chunks.clear()
        queued.set(0)
    }
}

/**
 * The desktop player: FFmpeg decodes, this mixes and sends the sound to the system's audio output (Java Sound:
 * WASAPI/DirectSound on Windows, Core Audio on macOS, ALSA/PulseAudio/PipeWire on Linux). The next song starts
 * decoding before the current one ends, so albums play without gaps, or fade into each other with crossfade.
 */
class DesktopEngine : AudioEngine {
    override val supportsEq = true
    override val supportsCrossfade = true

    private val lock = Object()
    private var listener: AudioEngine.Listener? = null
    private var current: Decoder? = null
    private var nextItem: EngineItem? = null
    private var next: Decoder? = null
    @Volatile private var paused = true
    @Volatile private var running = true
    @Volatile private var crossfadeSec = 0
    @Volatile private var eq = EqSettings()
    @Volatile private var volume = 1f
    @Volatile private var dspDirty = true
    private var line: SourceDataLine? = null
    private val dsp = EqDsp(CH, RATE)

    init {
        Thread({ mix() }, "jw-mixer").apply { isDaemon = true; priority = Thread.MAX_PRIORITY; start() }
        // Loading FFmpeg's libraries takes a moment: do it now rather than on the first song.
        Thread({ runCatching { avutil.av_log_set_level(avutil.AV_LOG_ERROR) } }, "jw-ffmpeg-load").apply { isDaemon = true; start() }
    }

    override fun setListener(listener: AudioEngine.Listener) { this.listener = listener }

    override fun play(item: EngineItem, startMs: Long, autoPlay: Boolean) {
        synchronized(lock) {
            current?.close()
            next?.close()
            next = null
            nextItem = null
            current = Decoder(item, startMs)
            paused = !autoPlay
            line?.let { it.stop(); it.flush(); if (autoPlay) it.start() }
            dsp.reset()
        }
    }

    override fun setNext(item: EngineItem?) {
        synchronized(lock) {
            if (next?.item?.key == item?.key && next?.item?.url == item?.url) return
            next?.close()
            next = null
            nextItem = item
        }
    }

    override fun pause() { paused = true; line?.stop() }
    override fun resume() { if (current != null) { paused = false; line?.start() } }

    override fun seek(ms: Long) {
        synchronized(lock) {
            val c = current ?: return
            line?.let { val was = it.isRunning; it.stop(); it.flush(); if (was || !paused) it.start() }
            c.seek(ms)
            dsp.reset()
        }
    }

    override fun stop() {
        synchronized(lock) {
            current?.close(); current = null
            next?.close(); next = null
            nextItem = null
            paused = true
            line?.let { it.stop(); it.flush() }
        }
    }

    override fun isPlaying() = !paused && current != null

    override fun positionMs(): Long {
        val c = current ?: return 0
        val l = line
        val pending = if (l != null) (l.bufferSize - l.available()) / (CH * 2) else 0
        return ((c.framesRead.get() - pending).coerceAtLeast(0)) * 1000 / RATE
    }

    override fun durationMs(): Long = current?.durationMs ?: 0
    override fun setVolume(volume: Float) { this.volume = volume; dspDirty = true }
    override fun setEq(eq: EqSettings) { this.eq = eq; dspDirty = true }
    override fun setCrossfade(seconds: Int) { crossfadeSec = seconds }

    fun shutdown() {
        running = false
        stop()
        runCatching { line?.close() }
    }

    private fun openLine(): SourceDataLine {
        val fmt = AudioFormat(RATE.toFloat(), 16, CH, true, false)
        val l = AudioSystem.getSourceDataLine(fmt)
        l.open(fmt, RATE * CH * 2 / 5) // 200 ms
        return l
    }

    private fun mix() {
        val block = 1024 * CH
        val a = FloatArray(block)
        val b = FloatArray(block)
        val bytes = ByteArray(block * 2)
        while (running) {
            try {
                if (line == null) line = openLine().also { if (!paused) it.start() }
                val l = line!!
                val cur = synchronized(lock) { current?.takeIf { !paused } }
                if (cur == null) {
                    Thread.sleep(10)
                    continue
                }

                if (dspDirty) { dspDirty = false; dsp.configure(eq, 0f, volume) }
                // Start the next song early: in time to crossfade, and well before the end for gapless playback.
                val cf = crossfadeSec * 1000L
                synchronized(lock) {
                    val ni = nextItem
                    if (next == null && ni != null && cur.remainingMs < maxOf(30_000L, cf + 15_000L)) next = Decoder(ni, 0)
                }
                val n = cur.read(a, block)
                if (n < 0) {
                    advance(cur)
                    continue
                }
                if (n == 0) { Thread.sleep(5); continue }
                val ga = cur.gain
                for (i in 0 until n) a[i] *= ga

                val nx = next
                if (cf > 0 && nx != null && cur.durationMs > cf * 2 && cur.remainingMs <= cf) {
                    // Crossfade: equal-power curves, the next song rising as this one falls.
                    val got = nx.read(b, n)
                    if (got > 0) {
                        val gb = nx.gain
                        val frames = n / CH
                        for (fr in 0 until frames) {
                            val left = (cur.remainingMs - fr * 1000L / RATE).coerceIn(0, cf)
                            val p = 1.0 - left.toDouble() / cf
                            val fa = cos(p * PI / 2).toFloat()
                            val fb = sin(p * PI / 2).toFloat()
                            for (c in 0 until CH) {
                                val i = fr * CH + c
                                a[i] = a[i] * fa + (if (i < got) b[i] * gb * fb else 0f)
                            }
                        }
                    }
                }
                dsp.process(a, n)
                for (i in 0 until n) {
                    val s = (a[i] * 32767f).roundToInt().coerceIn(-32768, 32767)
                    bytes[i * 2] = s.toByte()
                    bytes[i * 2 + 1] = (s shr 8).toByte()
                }
                l.write(bytes, 0, n * 2)
            } catch (e: Throwable) {
                Thread.sleep(200)
            }
        }
    }

    /** The current song ran out: go straight on to the next one (no gap), or stop. */
    private fun advance(ended: Decoder) {
        var moved: String? = null
        var done = false
        synchronized(lock) {
            if (current !== ended) return
            ended.close()
            val ni = nextItem
            if (ni != null) {
                current = next ?: Decoder(ni, 0)
                next = null
                nextItem = null
                moved = ni.key
            } else {
                current = null
                paused = true
                done = true
            }
        }
        ended.error?.let { listener?.onError(ended.item.key, it) }
        moved?.let { listener?.onAdvanced(it) }
        if (done) listener?.onEnded()
    }
}
