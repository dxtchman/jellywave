package com.andy.jellywave.desktop.audio

import com.andy.jellywave.core.EngineItem
import org.bytedeco.ffmpeg.global.avcodec
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FrameGrabber
import java.nio.Buffer
import java.nio.FloatBuffer
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong

/** What a song really is, for the player's quality tag ("FLAC 24-bit 96 kHz"). */
data class SourceFormat(val codec: String, val rate: Int, val bits: Int, val channels: Int, val kbps: Int, val lossless: Boolean)

/**
 * One song decoded by FFmpeg on its own thread, a few seconds ahead of where it's being played: at the song's own
 * sample rate (no resampling here), as floats, stereo (mono is doubled, surround folded down; 4-channel karaoke
 * stems stay 4). FFmpeg reads the server's stream itself, reconnects if the network drops, and trims MP3/AAC
 * encoder padding so albums are gapless.
 */
class Decoder(val item: EngineItem, startMs: Long) {
    private companion object { val LOG = System.getenv("JELLYWAVE_DEBUG") != null }

    private val chunks = ConcurrentLinkedQueue<FloatArray>()
    private val queued = AtomicLong(0)
    private val generation = AtomicInteger(0)
    @Volatile private var seekTo = if (startMs > 0 && item.offsetMs == 0L) startMs else -1L
    @Volatile private var stopped = false
    @Volatile var eof = false
        private set
    @Volatile var error: String? = null
        private set
    @Volatile var durationMs = item.durationMs
        private set
    /** Sample rate and channel count, known once [opened]. */
    @Volatile var rate = 0
        private set
    @Volatile var channels = 2
        private set
    @Volatile var opened = false
        private set
    @Volatile var format: SourceFormat? = null
        private set
    /** The file's own ReplayGain track gain, in dB, if tagged. */
    @Volatile var tagGainDb: Float? = null
        private set

    /** Frames handed out so far, as a position in the song (starts at where playback started). */
    @Volatile private var framesOut = 0L
    @Volatile private var baseMs = startMs
    private var leftover: FloatArray? = null
    private var leftoverPos = 0

    private val thread = Thread({ run() }, "jw-decode").apply { isDaemon = true; start() }

    private fun run() {
        var g: FFmpegFrameGrabber? = null
        var stream: StreamSource? = null
        try {
            item.prepare?.invoke()
            // Songs on a server are downloaded by the app and read from a file here (instant seeking); FFmpeg reads
            // other addresses (live transcodes) itself.
            stream = StreamSource.open(item.url, item.headers, fillAll = true)
            g = (if (stream != null) FFmpegFrameGrabber(stream, Int.MAX_VALUE) else FFmpegFrameGrabber(item.url)).apply {
                sampleMode = FrameGrabber.SampleMode.FLOAT
                setOption("reconnect", "1")
                setOption("reconnect_streamed", "1")
                setOption("reconnect_on_network_error", "1")
                setOption("reconnect_delay_max", "10")
                setOption("rw_timeout", "20000000")
                setOption("user_agent", "Sonicwave/0.3")
                if (item.headers.isNotEmpty()) setOption("headers", item.headers.entries.joinToString("") { "${it.key}: ${it.value}\r\n" })
                // MP3: jump by the file's table of contents or its constant bitrate (one read) instead of reading
                // through it to find the spot.
                setOption("fflags", "fastseek")
            }
            g.start()
            rate = g.sampleRate.takeIf { it > 0 } ?: 44_100
            val srcCh = g.audioChannels.coerceAtLeast(1)
            channels = if (srcCh == 4 && item.stems) 4 else 2
            format = describe(g, srcCh)
            tagGainDb = (g.getAudioMetadata("REPLAYGAIN_TRACK_GAIN") ?: g.getMetadata("REPLAYGAIN_TRACK_GAIN"))
                ?.let { Regex("""-?\d+(?:[.,]\d+)?""").find(it)?.value?.replace(',', '.')?.toFloatOrNull()?.coerceIn(-24f, 24f) }
            if (g.lengthInTime > 0 && item.offsetMs == 0L) durationMs = g.lengthInTime / 1000
            opened = true
            // A radio station: what it says is playing (its ICY "StreamTitle"), every few seconds.
            val radio = stream == null && item.key.startsWith("radio:")
            var titleAt = 0L
            while (!stopped) {
                if (radio && System.currentTimeMillis() - titleAt > 3000) {
                    titleAt = System.currentTimeMillis()
                    streamTitle(g)?.let { t -> javax.swing.SwingUtilities.invokeLater { if (com.andy.jellywave.PlayerUi.currentKey == item.key) com.andy.jellywave.PlayerUi.streamTitle = t } }
                }
                val s = seekTo
                if (s >= 0) {
                    seekTo = -1
                    val t0 = System.nanoTime()
                    runCatching { g.timestamp = s * 1000 }
                    if (LOG) System.err.println("[decode] seek to ${s / 1000}s: FFmpeg took ${(System.nanoTime() - t0) / 1_000_000} ms, ${(System.nanoTime() - askedAt) / 1_000_000} ms since asked")
                    firstAfterSeek = true
                }
                if (queued.get() > rate.toLong() * channels * 8) { // eight seconds ahead is plenty
                    Thread.sleep(10)
                    continue
                }
                val gen = generation.get()
                val f = g.grabSamples() ?: break
                val samples = f.samples ?: continue
                val chunk = convert(samples, srcCh) ?: continue
                if (gen != generation.get()) continue // a seek happened while this was decoded
                chunks.add(chunk)
                queued.addAndGet(chunk.size.toLong())
                if (firstAfterSeek) {
                    firstAfterSeek = false
                    if (LOG) System.err.println("[decode] first sound after the seek: ${(System.nanoTime() - askedAt) / 1_000_000} ms since asked")
                }
            }
            if (!stopped) eof = true
        } catch (e: Throwable) {
            if (!stopped) {
                error = e.message ?: e.toString()
                eof = true
            }
        } finally {
            // Streamed whole: kept for next time (and offline) when "Keep played music" is on. First: letting go of
            // FFmpeg closes the stream, which deletes its file.
            stream?.let { s ->
                if (LOG) System.err.println("[keep] letting go of ${item.key}: whole=${s.complete}")
                runCatching { if (s.complete) com.andy.jellywave.PlayedCache.offer(item.key, item.url) { dest -> s.keepTo(dest).also { ok -> if (LOG) System.err.println("[keep] saved=$ok") } } }
                    .onFailure { if (LOG) System.err.println("[keep] failed: $it") }
            }
            runCatching { g?.stop() }
            runCatching { g?.release() }
            stream?.close()
        }
    }

    /** The station's current "StreamTitle" from the ICY metadata FFmpeg has read, or null. */
    private fun streamTitle(g: FFmpegFrameGrabber): String? = runCatching {
        val pb = g.formatContext?.pb() ?: return null
        val out = org.bytedeco.javacpp.PointerPointer<org.bytedeco.javacpp.BytePointer>(1L)
        if (org.bytedeco.ffmpeg.global.avutil.av_opt_get(pb, org.bytedeco.javacpp.BytePointer("icy_metadata_packet"), org.bytedeco.ffmpeg.global.avutil.AV_OPT_SEARCH_CHILDREN, out) < 0) return null
        val p = out.get(org.bytedeco.javacpp.BytePointer::class.java, 0L) ?: return null
        val text = p.string
        org.bytedeco.ffmpeg.global.avutil.av_free(p)
        Regex("""StreamTitle='(.*?)';""").find(text)?.groupValues?.get(1)?.trim()?.ifBlank { null }
    }.getOrNull()

    private fun describe(g: FFmpegFrameGrabber, srcCh: Int): SourceFormat {
        val par = runCatching { g.formatContext.streams(g.audioStream).codecpar() }.getOrNull()
        val id = par?.codec_id() ?: 0
        val name = runCatching { avcodec.avcodec_get_name(id).string }.getOrDefault(g.audioCodecName ?: "")
        val lossless = name.startsWith("pcm_") || name in setOf("flac", "alac", "wavpack", "ape", "tta", "mlp", "truehd", "wmalossless")
        val raw = par?.bits_per_raw_sample() ?: 0
        val coded = par?.bits_per_coded_sample() ?: 0
        val bits = when {
            !lossless -> 0
            raw > 0 -> raw
            coded > 0 -> coded
            else -> 16
        }
        val kbps = ((par?.bit_rate() ?: 0L).takeIf { it > 0 } ?: g.audioBitrate.toLong()).let { (it / 1000).toInt() }
        val label = when {
            name.startsWith("pcm_") -> "WAV"
            name == "mp3float" || name == "mp3" -> "MP3"
            name.startsWith("aac") -> "AAC"
            name == "libopus" || name == "opus" -> "Opus"
            name == "vorbis" -> "Vorbis"
            else -> name.uppercase()
        }
        return SourceFormat(label, g.sampleRate, bits, srcCh, kbps, lossless)
    }

    private fun convert(samples: Array<Buffer>, srcCh: Int): FloatArray? {
        val outCh = channels
        if (samples.size == 1) {
            val fb = samples[0] as? FloatBuffer ?: return null
            val n = fb.limit()
            val inter = FloatArray(n).also { fb.get(0, it, 0, n) }
            if (srcCh == outCh) return inter
            return remix(n / srcCh, srcCh) { fr, c -> inter[fr * srcCh + c] }
        }
        // Planar: one buffer per channel.
        val bufs = samples.map { it as? FloatBuffer ?: return null }
        val frames = bufs.minOf { it.limit() }
        if (bufs.size == outCh) {
            val out = FloatArray(frames * outCh)
            for (c in 0 until outCh) { val b = bufs[c]; for (i in 0 until frames) out[i * outCh + c] = b.get(i) }
            return out
        }
        return remix(frames, bufs.size) { fr, c -> bufs[c].get(fr) }
    }

    /** Mono doubled; surround folded to stereo (ITU: centre and surrounds at -3 dB, the LFE left out). */
    private inline fun remix(frames: Int, srcCh: Int, get: (Int, Int) -> Float): FloatArray {
        val out = FloatArray(frames * 2)
        for (fr in 0 until frames) {
            var l: Float
            var r: Float
            when (srcCh) {
                1 -> { l = get(fr, 0); r = l }
                2 -> { l = get(fr, 0); r = get(fr, 1) }
                else -> {
                    val k = 0.7071f
                    val fl = get(fr, 0)
                    val fr2 = get(fr, 1)
                    when (srcCh) {
                        3 -> { val c = get(fr, 2) * k; l = (fl + c) / (1 + k); r = (fr2 + c) / (1 + k) }
                        4 -> { l = (fl + get(fr, 2) * k) / (1 + k); r = (fr2 + get(fr, 3) * k) / (1 + k) }
                        5 -> { val c = get(fr, 2) * k; l = (fl + c + get(fr, 3) * k) / (1 + 2 * k); r = (fr2 + c + get(fr, 4) * k) / (1 + 2 * k) }
                        else -> {
                            // 5.1 and up: FL FR FC LFE BL BR (SL SR)
                            val c = get(fr, 2) * k
                            var ls = get(fr, 4) * k
                            var rs = get(fr, 5) * k
                            if (srcCh >= 8) { ls += get(fr, 6) * k; rs += get(fr, 7) * k }
                            val norm = if (srcCh >= 8) 1f / (1 + 3 * k) else 1f / (1 + 2 * k)
                            l = (fl + c + ls) * norm; r = (fr2 + c + rs) * norm
                        }
                    }
                }
            }
            out[fr * 2] = l
            out[fr * 2 + 1] = r
        }
        return out
    }

    /** Copies up to [maxFrames] frames into [dst] at frame [at]. Returns frames copied, 0 while loading, -1 when done. */
    fun read(dst: FloatArray, maxFrames: Int, at: Int = 0): Int {
        val ch = channels
        val len = maxFrames * ch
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
            System.arraycopy(cur, leftoverPos, dst, at * ch + n, take)
            leftoverPos += take
            n += take
        }
        if (n == 0 && eof && chunks.isEmpty()) return -1
        framesOut += n / ch
        return n / ch
    }

    /** Frames ready to read without waiting. */
    fun ready(): Long = queued.get() / channels + ((leftover?.size ?: 0) - leftoverPos) / channels

    @Volatile private var askedAt = 0L
    @Volatile private var firstAfterSeek = false

    fun seek(ms: Long) {
        askedAt = System.nanoTime()
        generation.incrementAndGet()
        chunks.clear()
        queued.set(0)
        leftover = null
        baseMs = ms
        framesOut = 0
        eof = false
        seekTo = ms
    }

    /** Where in the song the next frame read is, in ms. */
    val positionMs: Double get() = baseMs + if (rate > 0) framesOut * 1000.0 / rate else 0.0
    val remainingMs: Long get() = if (durationMs > 0) (durationMs - positionMs).toLong() else Long.MAX_VALUE

    fun close() {
        stopped = true
        chunks.clear()
        queued.set(0)
    }
}
