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
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.nio.ByteOrder
import java.nio.ShortBuffer
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread
import kotlin.math.pow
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
    private val map = ConcurrentHashMap<String, Feat>()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var running = false

    /**
     * Songs measured on the server by the PC analyzer (analyzer/), by key. They cover the whole Jellyfin
     * library, so these songs never need streaming to measure, and they win over the phone's own results.
     */
    private val server = ConcurrentHashMap<String, Feat>()

    /** Set once the server has been asked for its measurements this session; streamed songs wait for it. */
    @Volatile private var serverChecked = false

    /** How many songs have been measured. */
    var count by mutableIntStateOf(0)
        private set

    private fun file() = File(Library.app.filesDir, "analysis.json")
    private fun serverFile() = File(Library.app.filesDir, "analysis_server.json")

    fun init() {
        // Results from older analysis math are dropped, so songs get measured again the new way.
        val prefs = Settings.prefs
        if (prefs.getInt("analysis_algo", 1) != AnalysisCore.VERSION) {
            runCatching { file().delete() }
            prefs.edit().putInt("analysis_algo", AnalysisCore.VERSION).apply()
        }
        try {
            val o = JSONObject(file().readText())
            for (k in o.keys()) {
                val a = o.getJSONArray(k)
                map[k] = Feat(a.getInt(0), a.getDouble(1).toFloat(), a.optDouble(2, 0.0).toFloat(), a.optDouble(3, 0.0).toFloat())
            }
        } catch (e: Exception) {
        }
        try {
            server.putAll(parseServer(serverFile().readText()))
        } catch (e: Exception) {
        }
        updateCount()
    }

    fun get(key: String): Feat? = server[key] ?: map[key]?.takeIf { it.energy >= 0f }

    private fun updateCount() {
        val n = server.size + map.count { (k, f) -> f.energy >= 0f && !server.containsKey(k) }
        main.post { count = n }
    }

    /** The PC analyzer's file: {"version":1,"songs":{"<jellyfin id>":[bpm,energy,period,phase],...}} */
    private fun parseServer(text: String): Map<String, Feat> {
        val o = JSONObject(text)
        if (o.optInt("version") != 1) throw IllegalArgumentException("unknown analysis version")
        val songs = o.getJSONObject("songs")
        val out = HashMap<String, Feat>(songs.length() * 2)
        for (id in songs.keys()) {
            val a = songs.getJSONArray(id)
            out["jf:$id"] = Feat(a.getInt(0), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.getDouble(3).toFloat())
        }
        return out
    }

    /**
     * Downloads the server's measurements if this Jellyfin server offers them (Andyfin does, at
     * /jellywave/analysis.json, for signed-in users). Servers without it answer 404 and nothing changes.
     */
    suspend fun fetchServer() = withContext(Dispatchers.IO) {
        try {
            downloadServer()
        } finally {
            serverChecked = true
        }
    }

    private fun downloadServer() {
        if (!Jellyfin.online()) return
        val prefs = Settings.prefs
        val etag = if (serverFile().exists()) prefs.getString("analysis_server_etag", "").orEmpty() else ""
        val req = Request.Builder()
            .url(Settings.server.trimEnd('/') + "/jellywave/analysis.json")
            .header("Authorization", Jellyfin.authHeader())
            .apply { if (etag.isNotEmpty()) header("If-None-Match", etag) }
            .build()
        Jellyfin.http.newCall(req).execute().use { r ->
            if (r.code == 304 || !r.isSuccessful) return
            val text = r.body?.string() ?: return
            val parsed = parseServer(text)
            val tmp = File(Library.app.filesDir, "analysis_server.json.tmp")
            tmp.writeText(text)
            tmp.renameTo(serverFile())
            prefs.edit().putString("analysis_server_etag", r.header("ETag").orEmpty()).apply()
            server.clear()
            server.putAll(parsed)
            updateCount()
        }
    }

    /** Forgets the server's measurements (after signing out). */
    fun clearServer() {
        server.clear()
        runCatching { serverFile().delete() }
        Settings.prefs.edit().remove("analysis_server_etag").apply()
        updateCount()
    }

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
        updateCount()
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
                val todo = (Library.local + Library.remote.filter { Downloads.has(it.id) } + (if (Settings.analyzeStreams && serverChecked) streamPriority() else emptyList()))
                    .distinctBy { it.key }
                    .filter { !server.containsKey(it.key) }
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

    private fun analyze(src: String, durationMs: Long): Feat? =
        AnalysisCore.analyze(durationMs) { startUs, maxUs, onChunk -> AudioDecode.decode(src, startUs, maxUs, onChunk) }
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
