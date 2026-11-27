package com.andy.jellywave

import android.net.Uri
import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import kotlin.math.abs

/**
 * Finds lyrics automatically, in this order:
 * Jellyfin's own lyrics → a .lrc file next to a phone song → saved copy → LRCLIB (free online lyrics database).
 */
object Lyrics {
    private val memory = HashMap<String, List<LyricLine>>()
    private val tag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val meta = Regex("""^\[[a-zA-Z]+:.*]$""")
    private const val RETRY_MS = 7L * 24 * 3600 * 1000

    fun canReadLrcFiles(): Boolean = Environment.isExternalStorageManager()

    private fun dir(): File = File(Library.app.filesDir, "lyrics").apply { mkdirs() }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

    suspend fun load(t: Track): List<LyricLine> = withContext(Dispatchers.IO) {
        memory[t.key]?.let { return@withContext it }
        val lines = find(t)?.let { parse(it) } ?: emptyList()
        memory[t.key] = lines
        lines
    }

    fun forget(t: Track) {
        memory.remove(t.key)
        File(dir(), hash(t.key) + ".lrc").delete()
        File(dir(), hash(t.key) + ".none").delete()
    }

    private suspend fun find(t: Track): String? {
        // 1. Jellyfin
        if (t.source == Source.JELLYFIN && Jellyfin.signedIn && !Settings.offline) {
            try {
                Jellyfin.lyrics(t.id)?.let { return it }
            } catch (e: Exception) {
            }
        }
        // 2. .lrc next to the file
        if (t.source == Source.PODCAST) return null
        if (t.source == Source.LOCAL) localLrc(t.path)?.let { return it }
        // 3. saved from an earlier lookup
        val saved = File(dir(), hash(t.key) + ".lrc")
        if (saved.exists()) return saved.readText()
        val none = File(dir(), hash(t.key) + ".none")
        if (none.exists() && System.currentTimeMillis() - none.lastModified() < RETRY_MS) return null
        // 4. LRCLIB
        if (!Settings.onlineLyrics || Settings.offline) return null
        val found = try {
            lrclib(t)
        } catch (e: Exception) {
            return null // network trouble: try again next time
        }
        if (found != null) saved.writeText(found) else none.writeText("")
        return found
    }

    private fun clean(s: String) = s
        .replace(Regex("""\s*[(\[](feat|ft|with|prod)\.?\s[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .replace(Regex("""\s*-\s*(remaster(ed)?|\d{4} remaster(ed)?|radio edit|single version|explicit).*$""", RegexOption.IGNORE_CASE), "")
        .trim()

    private fun mainArtist(s: String) = s.split(", ", " & ", " feat. ", " ft. ", " x ", " X ", "; ").first().trim()

    private fun httpGet(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", "Jellywave (https://github.com/dxtchman/jellywave)").build()
        Jellyfin.http.newCall(req).execute().use { r ->
            if (r.code == 404) return null
            if (!r.isSuccessful) throw Exception("HTTP ${r.code}")
            return r.body?.string()
        }
    }

    private fun pick(o: JSONObject): String? {
        if (o.optBoolean("instrumental")) return "[00:00.00]♪ Instrumental ♪"
        val synced = o.str("syncedLyrics")
        if (synced.isNotBlank()) return synced
        return o.str("plainLyrics").ifBlank { null }
    }

    private fun lrclib(t: Track): String? {
        val title = clean(t.title)
        val artist = mainArtist(t.artist)
        val secs = t.durationMs / 1000
        val base = "https://lrclib.net/api"
        val exact = "$base/get?track_name=${Uri.encode(title)}&artist_name=${Uri.encode(artist)}" +
            "&album_name=${Uri.encode(t.album)}" + (if (secs > 0) "&duration=$secs" else "")
        httpGet(exact)?.let { body -> pick(JSONObject(body))?.let { return it } }

        val search = httpGet("$base/search?track_name=${Uri.encode(title)}&artist_name=${Uri.encode(artist)}") ?: return null
        val arr = JSONArray(search)
        val results = (0 until arr.length()).map { arr.getJSONObject(it) }
        val close = results.filter { secs <= 0 || abs(it.optDouble("duration", 0.0) - secs) <= 4 }
        val best = close.firstOrNull { it.str("syncedLyrics").isNotBlank() }
            ?: close.firstOrNull { it.str("plainLyrics").isNotBlank() }
            ?: results.firstOrNull { it.str("syncedLyrics").isNotBlank() }
        return best?.let { pick(it) }
    }

    private fun localLrc(path: String): String? {
        if (path.isEmpty() || !canReadLrcFiles()) return null
        return try {
            val f = File(path)
            val lrc = File(f.parentFile, f.nameWithoutExtension + ".lrc")
            val txt = File(f.parentFile, f.nameWithoutExtension + ".txt")
            when {
                lrc.exists() -> lrc.readText()
                txt.exists() -> txt.readText()
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Synced lines have timeMs >= 0. Plain (unsynced) lyrics come back with timeMs = -1. */
    fun parse(text: String): List<LyricLine> {
        val synced = ArrayList<LyricLine>()
        val plain = ArrayList<LyricLine>()
        text.lines().forEach { rawLine ->
            val line = rawLine.trim()
            val tags = tag.findAll(line).toList()
            if (tags.isNotEmpty()) {
                val words = line.replace(tag, "").trim()
                tags.forEach { m ->
                    val min = m.groupValues[1].toLong()
                    val sec = m.groupValues[2].toLong()
                    val fracStr = m.groupValues[3]
                    val frac = when (fracStr.length) {
                        0 -> 0L
                        1 -> fracStr.toLong() * 100
                        2 -> fracStr.toLong() * 10
                        else -> fracStr.take(3).toLong()
                    }
                    synced += LyricLine(min * 60_000 + sec * 1000 + frac, words)
                }
            } else if (!meta.matches(line)) {
                plain += LyricLine(-1, line)
            }
        }
        return if (synced.isNotEmpty()) synced.sortedBy { it.timeMs } else plain.dropWhile { it.text.isBlank() }.dropLastWhile { it.text.isBlank() }
    }
}
