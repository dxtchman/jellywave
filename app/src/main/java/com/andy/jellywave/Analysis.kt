package com.andy.jellywave

import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.math.exp
import kotlin.math.ln
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Decodes a song file to raw audio so it can be measured (tempo, energy, waveform). */
object AudioDecode {
    /**
     * Hands 16-bit PCM chunks to [onChunk] (buffer, channels, sampleRate, time in microseconds).
     * Return false from onChunk to stop early. [maxUs] = 0 decodes to the end.
     */
    fun decode(src: String, startUs: Long, maxUs: Long, onChunk: (ShortBuffer, Int, Int, Long) -> Boolean): Boolean {
        val ex = MediaExtractor()
        var codec: MediaCodec? = null
        try {
            when {
                src.startsWith("content://") -> ex.setDataSource(Library.app, Uri.parse(src), null)
                src.startsWith("http") -> ex.setDataSource(src, mapOf("User-Agent" to "Jellywave"))
                else -> ex.setDataSource(src)
            }
            var format: MediaFormat? = null
            for (i in 0 until ex.trackCount) {
                val f = ex.getTrackFormat(i)
                if (f.getString(MediaFormat.KEY_MIME)?.startsWith("audio/") == true) {
                    ex.selectTrack(i)
                    format = f
                    break
                }
            }
            val fmt = format ?: return false
            if (startUs > 0) ex.seekTo(startUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
            val c = MediaCodec.createDecoderByType(fmt.getString(MediaFormat.KEY_MIME)!!)
            codec = c
            c.configure(fmt, null, null, 0)
            c.start()
            var sr = fmt.getInteger(MediaFormat.KEY_SAMPLE_RATE)
            var ch = fmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
            val info = MediaCodec.BufferInfo()
            var inDone = false
            var firstPts = -1L
            var idle = 0
            while (idle < 400) {
                var progressed = false
                if (!inDone) {
                    val ii = c.dequeueInputBuffer(5000)
                    if (ii >= 0) {
                        val buf = c.getInputBuffer(ii)!!
                        val n = ex.readSampleData(buf, 0)
                        if (n < 0) {
                            c.queueInputBuffer(ii, 0, 0, 0, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inDone = true
                        } else {
                            c.queueInputBuffer(ii, 0, n, ex.sampleTime, 0)
                            ex.advance()
                        }
                        progressed = true
                    }
                }
                val oi = c.dequeueOutputBuffer(info, 5000)
                if (oi >= 0) {
                    progressed = true
                    var go = true
                    if (info.size > 0) {
                        val ob = c.getOutputBuffer(oi)!!
                        ob.position(info.offset)
                        ob.limit(info.offset + info.size)
                        if (firstPts < 0) firstPts = info.presentationTimeUs
                        go = onChunk(ob.order(ByteOrder.nativeOrder()).asShortBuffer(), ch, sr, info.presentationTimeUs)
                    }
                    c.releaseOutputBuffer(oi, false)
                    if (info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM != 0) return true
                    if (!go) return true
                    if (maxUs > 0 && firstPts >= 0 && info.presentationTimeUs - firstPts > maxUs) return true
                } else if (oi == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                    val of = c.outputFormat
                    sr = of.getInteger(MediaFormat.KEY_SAMPLE_RATE)
                    ch = of.getInteger(MediaFormat.KEY_CHANNEL_COUNT)
                    if (of.containsKey(MediaFormat.KEY_PCM_ENCODING) && of.getInteger(MediaFormat.KEY_PCM_ENCODING) != AudioFormat.ENCODING_PCM_16BIT) return false
                    progressed = true
                }
                idle = if (progressed) 0 else idle + 1
            }
            return false
        } catch (e: Throwable) {
            return false
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { ex.release() }
        }
    }
}

/**
 * Measures each song's tempo (BPM) and energy so mixes can work without genre tags.
 * Works on songs stored on the phone and on downloads; runs quietly in the background.
 */
object Analysis {
    /** period = exact beat length in ms (0 = unknown), phase = time of one beat in ms from the start of the song. */
    class Feat(val bpm: Int, val energy: Float, val period: Float = 0f, val phase: Float = 0f)

    private val map = ConcurrentHashMap<String, Feat>()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false

    /** How many songs have been measured. */
    var count by mutableIntStateOf(0)
        private set

    private fun file() = File(Library.app.filesDir, "analysis.json")

    fun init() {
        try {
            val o = JSONObject(file().readText())
            for (k in o.keys()) {
                val a = o.getJSONArray(k)
                map[k] = Feat(a.getInt(0), a.getDouble(1).toFloat(), a.optDouble(2, 0.0).toFloat(), a.optDouble(3, 0.0).toFloat())
            }
        } catch (e: Exception) {
        }
        val n = map.values.count { it.energy >= 0f }
        main.post { count = n }
    }

    fun get(key: String): Feat? = map[key]?.takeIf { it.energy >= 0f }

    /** A file the decoder can open for this song, or null if it only exists as a stream. */
    fun source(t: Track): String? = when (t.source) {
        Source.LOCAL -> t.uri.ifEmpty { null }
        Source.JELLYFIN -> Downloads.file(t.id)?.path
            ?: if (Settings.analyzeStreams && Jellyfin.online() && !Jellyfin.onMeteredNetwork()) Jellyfin.originalUrl(t.id) else null
        Source.PODCAST -> null
    }

    private fun save() {
        val o = JSONObject()
        map.forEach { (k, f) -> o.put(k, JSONArray().put(f.bpm).put(if (f.energy.isFinite()) f.energy.toDouble() else -1.0).put(f.period.toDouble()).put(f.phase.toDouble())) }
        val tmp = File(Library.app.filesDir, "analysis.json.tmp")
        tmp.writeText(o.toString())
        tmp.renameTo(file())
        val n = map.values.count { it.energy >= 0f }
        main.post { count = n }
    }

    fun start() {
        // Before the saved results are loaded, a run would redo everything and overwrite them.
        if (running || !Settings.analyze || !Library.loaded) return
        running = true
        thread(name = "jw-analysis", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            try {
                var done = 0
                var streamed = 0
                // Phone songs and downloads first, then the streamed songs you actually listen to.
                // Songs measured before beat grids existed get redone once.
                val todo = (Library.local + Library.remote.filter { Downloads.has(it.id) } + (if (Settings.analyzeStreams) streamPriority() else emptyList()))
                    .distinctBy { it.key }
                    .filter { val f = map[it.key]; f == null || (f.energy >= 0f && f.period == 0f) }
                for (t in todo) {
                    if (!Settings.analyze) break
                    val src = source(t) ?: continue
                    if (src.startsWith("http")) {
                        // Each streamed song reads ~10 MB of the original file from the server, so cap each run.
                        if (streamed >= MAX_STREAMED_PER_RUN) break
                        streamed++
                        Thread.sleep(400)
                    }
                    val f = try { analyze(src, t.durationMs) } catch (e: Throwable) { null }
                    map[t.key] = f ?: Feat(0, -1f)
                    done++
                    if (done % 20 == 0) save()
                    Thread.sleep(40)
                }
                if (done > 0) save()
            } catch (e: Throwable) {
            } finally {
                running = false
            }
        }
    }

    /** Streamed songs measured per run, at most. A whole library would mean downloading hundreds of GB. */
    private const val MAX_STREAMED_PER_RUN = 150

    /**
     * The streamed (not downloaded) Jellyfin songs worth measuring, most useful first:
     * what's queued, what you've played recently or most, then your favorites.
     */
    private fun streamPriority(): List<Track> {
        val out = LinkedHashMap<String, Track>()
        fun add(t: Track?) { if (t != null && t.source == Source.JELLYFIN && !Downloads.has(t.id)) out.putIfAbsent(t.key, t) }
        Queue.load().keys.forEach { add(Library.get(it)) }
        Library.recentPlays.forEach { add(Library.get(it)) }
        Library.playCounts.entries.sortedByDescending { it.value }.take(300).forEach { add(Library.get(it.key)) }
        Library.remote.forEach { t ->
            if (t.id in Library.jfFavorites || t.albumKey in Library.favAlbums || t.artistOrAlbumArtist.lowercase() in Library.favArtists) add(t)
        }
        return out.values.toList()
    }

    /** Loudness envelope of a 40 s window, 200 values per second, plus where it starts in the song. */
    private class Window(val env: FloatArray, val n: Int, val startMs: Double, val sumSq: Double, val total: Long)

    private fun window(src: String, startUs: Long): Window? {
        val env = FloatArray(9000)
        var envN = 0
        var acc = 0.0
        var n = 0
        var frame = 0
        var sumSq = 0.0
        var total = 0L
        var first = -1L
        AudioDecode.decode(src, startUs, 40_000_000L) { buf, ch, sr, pts ->
            if (first < 0) first = pts
            if (frame == 0) frame = (sr / 200).coerceAtLeast(1)
            val c = ch.coerceAtLeast(1)
            while (buf.remaining() >= c) {
                var m = 0f
                for (i in 0 until c) m += buf.get()
                val x = m / (c * 32768f)
                val sq = (x * x).toDouble()
                acc += sq
                sumSq += sq
                total++
                n++
                if (n >= frame) {
                    if (envN < env.size) env[envN++] = sqrt(acc / n).toFloat()
                    acc = 0.0
                    n = 0
                }
            }
            envN < env.size
        }
        if (envN < 2000 || total == 0L || first < 0) return null
        return Window(env, envN, first / 1000.0, sumSq, total)
    }

    /** Returns (best beat length in 5 ms steps, beat offset in steps, onset strength 0..1, onset curve). */
    private fun beats(w: Window): Triple<Int, Int, Float> {
        val o = FloatArray(w.n)
        var mean = 0f
        for (i in 1 until w.n) {
            val d = ln(1f + 60f * w.env[i]) - ln(1f + 60f * w.env[i - 1])
            o[i] = if (d > 0f) d else 0f
            mean += o[i]
        }
        mean /= w.n
        val onset = (mean / 0.02f).coerceIn(0f, 1f)
        for (i in 0 until w.n) o[i] -= mean
        var best = 0.0
        var bestLag = 100
        for (lag in 67..200) {
            var s = 0.0
            val lim = w.n - lag
            var i = 0
            while (i < lim) {
                s += o[i] * o[i + lag]
                i++
            }
            val bpm = 12000.0 / lag
            val z = ln(bpm / 120.0) / ln(2.0) / 0.7
            val v = s / lim * exp(-0.5 * z * z)
            if (v > best) {
                best = v
                bestLag = lag
            }
        }
        // Where the beats fall: the offset whose evenly spaced points land on the most onsets.
        var bestOff = 0
        var bestSum = -1e9
        for (off in 0 until bestLag) {
            var s = 0.0
            var i = off
            while (i < w.n) {
                s += o[i]
                if (i > 0) s += 0.5 * o[i - 1]
                if (i + 1 < w.n) s += 0.5 * o[i + 1]
                i += bestLag
            }
            if (s > bestSum) {
                bestSum = s
                bestOff = off
            }
        }
        lastOnset = onset
        return Triple(bestLag, bestOff, onset)
    }

    private var lastOnset = 0f

    private fun analyze(src: String, durationMs: Long): Feat? {
        // Two 40 s windows (about 25% and 62% in) give tempo, energy, and an exact beat grid.
        val longEnough = durationMs > 150_000
        val wa = window(src, if (durationMs > 100_000) durationMs * 250L else 0L) ?: return null
        val (lagA, offA, onset) = beats(wa)
        val rmsDb = 10.0 * log10(wa.sumSq / wa.total + 1e-12)
        val loud = ((rmsDb + 28.0) / 20.0).coerceIn(0.0, 1.0)
        val energy = (0.65 * loud + 0.35 * onset).toFloat()
        val bpm = (12000.0 / lagA).roundToInt()
        val phaseA = wa.startMs + offA * 5.0
        var period = lagA * 5.0
        if (longEnough) {
            val wb = window(src, durationMs * 620L)
            if (wb != null) {
                val (lagB, offB, _) = beats(wb)
                if (kotlin.math.abs(lagB - lagA) <= 2) {
                    val coarse = (lagA + lagB) * 2.5
                    val phaseB = wb.startMs + offB * 5.0
                    val beatsBetween = ((phaseB - phaseA) / coarse).roundToInt()
                    if (beatsBetween > 20) {
                        val exact = (phaseB - phaseA) / beatsBetween
                        if (kotlin.math.abs(exact - coarse) / coarse < 0.03) period = exact
                    }
                }
            }
        }
        return Feat(if (period > 0) (60000.0 / period).roundToInt() else bpm, energy, period.toFloat(), phaseA.toFloat())
    }
}

/** The shape of a song's loudness over time, drawn as the seek bar. */
object Waveforms {
    private const val N = 140
    private val mem = HashMap<String, FloatArray>()

    suspend fun load(t: Track): FloatArray? = withContext(Dispatchers.IO) {
        val cached = synchronized(mem) { mem[t.key] }
        if (cached != null) return@withContext cached
        if (t.durationMs < 5_000 || t.durationMs > 1_500_000) return@withContext null
        val src = Analysis.source(t) ?: return@withContext null
        val dir = File(Library.app.filesDir, "wave").apply { mkdirs() }
        val f = File(dir, Integer.toHexString(t.key.hashCode()) + "_" + t.durationMs + ".w")
        val w: FloatArray? = if (f.exists() && f.length() == N.toLong()) {
            val b = f.readBytes()
            FloatArray(N) { (b[it].toInt() and 0xff) / 255f }
        } else {
            compute(src, t.durationMs)?.also { a ->
                runCatching { f.writeBytes(ByteArray(N) { (a[it] * 255f).toInt().coerceIn(0, 255).toByte() }) }
            }
        }
        if (w != null) synchronized(mem) {
            if (mem.size > 30) mem.clear()
            mem[t.key] = w
        }
        w
    }

    private fun compute(src: String, durationMs: Long): FloatArray? {
        val sums = DoubleArray(N)
        val counts = IntArray(N)
        val durUs = durationMs * 1000.0
        AudioDecode.decode(src, 0L, 0L) { buf, ch, _, pts ->
            val idx = (pts / durUs * N).toInt().coerceIn(0, N - 1)
            var s = 0.0
            var c = 0
            val step = ch.coerceAtLeast(1) * 4
            var i = buf.position()
            val end = buf.limit()
            while (i < end) {
                val x = buf.get(i) / 32768.0
                s += x * x
                c++
                i += step
            }
            if (c > 0) {
                sums[idx] += s / c
                counts[idx]++
            }
            true
        }
        if (counts.count { it > 0 } < N / 3) return null
        val out = FloatArray(N)
        var max = 0f
        for (i in 0 until N) {
            out[i] = if (counts[i] > 0) sqrt(sums[i] / counts[i]).toFloat() else if (i > 0) out[i - 1] else 0f
            if (out[i] > max) max = out[i]
        }
        if (max <= 0f) return null
        for (i in 0 until N) out[i] = (out[i] / max).toDouble().pow(0.8).toFloat().coerceIn(0.04f, 1f)
        return out
    }
}
