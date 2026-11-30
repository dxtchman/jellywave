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
import androidx.compose.runtime.mutableStateOf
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
                src.startsWith("http") -> ex.setDataSource(src, mapOf("User-Agent" to "Sonicwave"))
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

    /** Where each server song's waveform sits in the server's waves file (record number), by key. */
    private val serverWave = ConcurrentHashMap<String, Int>()
    @Volatile private var wavesFile = ""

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
            useServer(parseServer(serverFile().readText()))
        } catch (e: Exception) {
        }
        updateCount()
    }

    private class ServerData(val feats: Map<String, Feat>, val waveIndex: Map<String, Int>, val wavesFile: String, val fans: Map<String, Int>, val moved: Map<String, String> = emptyMap())

    /** Songs the server says got new ids (old id -> new id) after their files moved; see [IdMigration.applyServerMap]. */
    @Volatile var serverMoved: Map<String, String> = emptyMap()
        private set

    /**
     * How many fans each artist in the server library has on Deezer, keyed by [Taste.normName]
     * (from the PC's nightly popularity lookup). Empty for servers without it.
     */
    var artistFans by mutableStateOf<Map<String, Int>>(emptyMap())
        private set

    private fun useServer(d: ServerData) {
        server.clear()
        server.putAll(d.feats)
        serverWave.clear()
        serverWave.putAll(d.waveIndex)
        wavesFile = d.wavesFile
        serverMoved = d.moved
        main.post { artistFans = d.fans }
    }

    /**
     * Where to fetch this song's waveform from the server: the waves file's URL and the byte range of its
     * bars, or null if the server didn't draw it.
     */
    fun serverWaveRange(key: String): Pair<String, LongRange>? {
        val file = wavesFile
        val i = serverWave[key] ?: return null
        if (file.isEmpty()) return null
        val start = i.toLong() * Waveform.BARS
        return Settings.server.trimEnd('/') + "/jellywave/" + file to (start until start + Waveform.BARS)
    }

    fun get(key: String): Feat? = server[key] ?: map[key]?.takeIf { it.energy >= 0f }

    private fun updateCount() {
        val n = server.size + map.count { (k, f) -> f.energy >= 0f && !server.containsKey(k) }
        main.post { count = n }
    }

    /**
     * The PC analyzer's file: {"version":1,"waves":"waves-<hash>.bin","bars":140,
     * "songs":{"<jellyfin id>":[bpm,energy,period,phase,waveRecord?],...}}
     */
    private fun parseServer(text: String): ServerData {
        val o = JSONObject(text)
        if (o.optInt("version") != 1) throw IllegalArgumentException("unknown analysis version")
        val songs = o.getJSONObject("songs")
        val out = HashMap<String, Feat>(songs.length() * 2)
        val waves = HashMap<String, Int>(songs.length() * 2)
        // Only use waveforms drawn with the same number of bars, from a file name that's safe to put in a URL.
        val file = o.optString("waves").takeIf { o.optInt("bars") == Waveform.BARS && Regex("waves-[0-9a-f]{16}\\.bin").matches(it) }.orEmpty()
        for (id in songs.keys()) {
            val a = songs.getJSONArray(id)
            out["jf:$id"] = Feat(a.getInt(0), a.getDouble(1).toFloat(), a.getDouble(2).toFloat(), a.getDouble(3).toFloat())
            if (file.isNotEmpty() && a.length() > 4) waves["jf:$id"] = a.getInt(4)
        }
        val fans = HashMap<String, Int>()
        o.optJSONObject("artists")?.let { a ->
            for (name in a.keys()) {
                val k = Taste.normName(name)
                if (k.isNotEmpty()) fans[k] = maxOf(fans[k] ?: 0, a.optInt(name))
            }
        }
        val moved = HashMap<String, String>()
        o.optJSONObject("moved")?.let { m -> m.keys().forEach { k -> m.optString(k).takeIf { it.isNotEmpty() }?.let { moved[k] = it } } }
        return ServerData(out, waves, file, fans, moved)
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
        if (!Server.online() || !Server.hasCompanion) return
        val prefs = Settings.prefs
        val etag = if (serverFile().exists()) prefs.getString("analysis_server_etag", "").orEmpty() else ""
        val req = Request.Builder()
            .url(Settings.server.trimEnd('/') + "/jellywave/analysis.json")
            .header("Authorization", Server.authHeader())
            .apply { if (etag.isNotEmpty()) header("If-None-Match", etag) }
            .build()
        Server.http.newCall(req).execute().use { r ->
            if (r.code == 304 || !r.isSuccessful) return
            val text = r.body?.string() ?: return
            val parsed = parseServer(text)
            val tmp = File(Library.app.filesDir, "analysis_server.json.tmp")
            tmp.writeText(text)
            tmp.renameTo(serverFile())
            prefs.edit().putString("analysis_server_etag", r.header("ETag").orEmpty()).apply()
            useServer(parsed)
            updateCount()
        }
    }

    /** Forgets the server's measurements (after signing out). */
    fun clearServer() {
        server.clear()
        serverWave.clear()
        wavesFile = ""
        main.post { artistFans = emptyMap() }
        runCatching { serverFile().delete() }
        Settings.prefs.edit().remove("analysis_server_etag").apply()
        updateCount()
    }

    /** A file the decoder can open for this song, or null if it only exists as a stream. */
    fun source(t: Track): String? = when (t.source) {
        Source.LOCAL -> t.uri.ifEmpty { null }
        Source.JELLYFIN -> Downloads.file(t.id)?.path
            ?: if (Settings.analyzeStreams && Server.owns(t) && Server.online() && !Server.onMeteredNetwork()) Server.api.originalUrl(t) else null
        Source.PODCAST -> null
    }

    /** Songs got new ids on the server (see [IdMigration]): moves what was measured on the phone along. */
    fun remap(keys: Map<String, String>) {
        var changed = false
        for ((o, n) in keys) map.remove(o)?.let { map[n] = it; changed = true }
        if (changed) runCatching { save() }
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

/**
 * The shape of a song's loudness over time, drawn as the seek bar. Songs on the phone and downloads are drawn
 * here; streamed songs use the server's drawing (a 140-byte piece of its waves file), when it has one.
 */
object Waveforms {
    private const val N = Waveform.BARS
    private val mem = HashMap<String, FloatArray>()

    private fun cacheFile(key: String, durationMs: Long) =
        File(File(Library.app.filesDir, "wave"), Integer.toHexString(key.hashCode()) + "_" + durationMs + ".w")

    /** Songs got new ids on the server (see [IdMigration]): moves their saved waveforms along. */
    fun remap(keys: Map<String, String>, durations: Map<String, Long>) {
        for ((o, n) in keys) {
            val d = durations[n] ?: continue
            synchronized(mem) { mem.remove(o)?.let { mem[n] = it } }
            val f = cacheFile(o, d)
            val dest = cacheFile(n, d)
            if (f.exists() && !dest.exists()) f.renameTo(dest)
        }
    }

    /** This song's waveform if it's in memory already (so a screen can show it in its very first frame). */
    fun cached(key: String): FloatArray? = synchronized(mem) { mem[key] }

    /** This song's waveform: from memory, its saved copy, the server, or drawn from the file (on [on]). */
    suspend fun load(t: Track, on: kotlinx.coroutines.CoroutineDispatcher = Dispatchers.IO): FloatArray? = withContext(on) {
        val cached = synchronized(mem) { mem[t.key] }
        if (cached != null) return@withContext cached
        if (t.durationMs < 5_000 || t.durationMs > 1_500_000) return@withContext null
        val dir = File(Library.app.filesDir, "wave").apply { mkdirs() }
        val f = File(dir, Integer.toHexString(t.key.hashCode()) + "_" + t.durationMs + ".w")
        val w: FloatArray? = if (f.exists() && f.length() == N.toLong()) {
            Waveform.fromBytes(f.readBytes())
        } else {
            val src = Analysis.source(t)?.takeIf { !it.startsWith("http") }
            val drawn = if (src != null) {
                Waveform.compute(t.durationMs) { s, m, cb -> AudioDecode.decode(src, s, m, cb) }?.let(Waveform::toBytes)
            } else if (t.source == Source.JELLYFIN) {
                runCatching { fetch(t) }.getOrNull()
            } else null
            drawn?.let { b ->
                runCatching { f.writeBytes(b) }
                Waveform.fromBytes(b)
            }
        }
        if (w != null) synchronized(mem) {
            if (mem.size > 30) mem.clear()
            mem[t.key] = w
        }
        w
    }

    /** This song's bars from the server's waves file, or null if the server has none for it. */
    private fun fetch(t: Track): ByteArray? {
        if (!Server.online()) return null
        val (url, range) = Analysis.serverWaveRange(t.key) ?: return null
        val req = Request.Builder()
            .url(url)
            .header("Authorization", Server.authHeader())
            .header("Range", "bytes=${range.first}-${range.last}")
            .build()
        Server.http.newCall(req).execute().use { r ->
            // Anything but the exact piece (a server that ignores Range sends the whole file) is skipped.
            if (r.code != 206) return null
            val b = r.body?.bytes() ?: return null
            return b.takeIf { it.size == N }
        }
    }
}
