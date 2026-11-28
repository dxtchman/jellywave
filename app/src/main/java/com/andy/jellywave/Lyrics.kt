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
    private val offsetTag = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)
    private val timedLine = Regex("""^\s*\[\d{1,3}:\d{1,2}""", RegexOption.MULTILINE)
    private val entity = Regex("""&(#x?[0-9a-fA-F]+|quot|amp|apos|lt|gt|nbsp);""")
    private val wordTag = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private const val RETRY_MS = 7L * 24 * 3600 * 1000

    fun canReadLrcFiles(): Boolean = Environment.isExternalStorageManager()

    // "lyrics2": copies saved before lookups stopped borrowing timings from other versions of a song are dropped,
    // so they're looked up again.
    private fun dir(): File = File(Library.app.filesDir, "lyrics2").apply {
        if (!exists()) File(Library.app.filesDir, "lyrics").deleteRecursively()
        mkdirs()
    }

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

    /** True when the text has line timings (so it can scroll along with the song). */
    fun isTimed(text: String?): Boolean = text != null && timedLine.containsMatchIn(text)

    private suspend fun find(t: Track): String? {
        // Lyrics with only the words (many lyric downloaders save these) are kept as a fallback: timed lyrics
        // from LRCLIB win over them, so the lyrics can follow the song.
        var plain: String? = null
        // 1. Jellyfin
        if (t.source == Source.JELLYFIN && Jellyfin.signedIn && !Settings.offline) {
            try {
                Jellyfin.lyrics(t.id)?.let { if (isTimed(it)) return it else plain = it }
            } catch (e: Exception) {
            }
        }
        // 2. .lrc next to the file
        if (t.source == Source.PODCAST) return plain
        if (t.source == Source.LOCAL) localLrc(t.path)?.let { if (isTimed(it)) return it else plain = plain ?: it }
        // 3. saved from an earlier lookup
        val saved = File(dir(), hash(t.key) + ".lrc")
        if (saved.exists()) return saved.readText().let { if (isTimed(it) || plain == null) it else plain }
        val none = File(dir(), hash(t.key) + ".none")
        if (none.exists() && System.currentTimeMillis() - none.lastModified() < RETRY_MS) return plain
        // 4. LRCLIB
        if (!Settings.onlineLyrics || Settings.offline) return plain
        val found = try {
            lrclib(t)
        } catch (e: Exception) {
            return plain // network trouble: try again next time
        }
        if (found != null) saved.writeText(found) else none.writeText("")
        return if (isTimed(found) || plain == null) found else plain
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
        if (best != null) return pick(best)
        // Only other versions (live, remix, a different edit) were found: their timings wouldn't match this
        // recording, so take just the words.
        return results.firstOrNull { it.str("plainLyrics").isNotBlank() }?.str("plainLyrics")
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

    /**
     * Synced lines have timeMs >= 0. Plain (unsynced) lyrics come back with timeMs = -1. Understands word timings
     * (`<mm:ss.xx>` before each word, "enhanced LRC") and the `[offset:±ms]` tag.
     */
    fun parse(text: String): List<LyricLine> {
        val synced = ArrayList<LyricLine>()
        val plain = ArrayList<LyricLine>()
        var offset = 0L
        text.lines().forEach { rawLine ->
            val line = unescape(rawLine).trim()
            offsetTag.matchEntire(line)?.let { m ->
                // A positive offset makes the lyrics come sooner.
                offset = m.groupValues[1].replace("+", "").toLongOrNull() ?: 0L
                return@forEach
            }
            val tags = tag.findAll(line).toList()
            if (tags.isNotEmpty()) {
                val (words, cues) = wordCues(line.replace(tag, ""))
                tags.forEach { m -> synced += LyricLine(stamp(m), words, cues) }
            } else if (!meta.matches(line)) {
                plain += LyricLine(-1, wordCues(line).first)
            }
        }
        if (synced.isNotEmpty()) {
            return synced.sortedBy { it.timeMs }.map { l ->
                if (offset == 0L) l
                else l.copy(timeMs = (l.timeMs - offset).coerceAtLeast(0), cues = l.cues.map { it.copy(timeMs = (it.timeMs - offset).coerceAtLeast(0)) })
            }
        }
        return plain.dropWhile { it.text.isBlank() }.dropLastWhile { it.text.isBlank() }
    }

    /** Some lyric files have HTML codes in them (`&quot;` for a quote mark): turns them back into the characters. */
    private fun unescape(s: String): String {
        if (!s.contains('&')) return s
        return entity.replace(s) { m ->
            when (val e = m.groupValues[1]) {
                "quot" -> "\""
                "amp" -> "&"
                "apos" -> "'"
                "lt" -> "<"
                "gt" -> ">"
                "nbsp" -> " "
                else -> {
                    val code = if (e.startsWith("#x") || e.startsWith("#X")) e.drop(2).toIntOrNull(16) else e.drop(1).toIntOrNull()
                    code?.takeIf { it in 1..0x10FFFF }?.let { String(Character.toChars(it)) } ?: m.value
                }
            }
        }
    }

    private fun stamp(m: MatchResult): Long {
        val min = m.groupValues[1].toLong()
        val sec = m.groupValues[2].toLong()
        val f = m.groupValues[3]
        val frac = when (f.length) {
            0 -> 0L
            1 -> f.toLong() * 100
            2 -> f.toLong() * 10
            else -> f.take(3).toLong()
        }
        return min * 60_000 + sec * 1000 + frac
    }

    /** Takes the `<mm:ss.xx>` word timings out of a line: (clean text, where each timed word starts). */
    private fun wordCues(raw: String): Pair<String, List<LyricCue>> {
        if (!raw.contains('<')) return raw.trim() to emptyList()
        val sb = StringBuilder()
        val cues = ArrayList<LyricCue>()
        var last = 0
        wordTag.findAll(raw).forEach { m ->
            sb.append(raw, last, m.range.first)
            last = m.range.last + 1
            cues += LyricCue(sb.length, stamp(m))
        }
        sb.append(raw, last, raw.length)
        // Trim, keeping the cue positions pointing at the same letters.
        val lead = sb.length - sb.trimStart().length
        val clean = sb.toString().trim()
        val fixed = cues.map { it.copy(pos = (it.pos - lead).coerceIn(0, clean.length)) }
            .filter { it.pos < clean.length }.distinctBy { it.pos }
        return clean to fixed
    }

    /**
     * Word-by-word timing for karaoke: (character position, time) for every word, plus when the line is done
     * being sung. Uses the file's word timings when it has them; otherwise spreads the line's time over its
     * words by length (singing rarely fills a long instrumental gap, so the estimate is capped).
     */
    fun timing(line: LyricLine, nextMs: Long?): Pair<List<LyricCue>, Long> {
        val text = line.text
        val gapEnd = nextMs ?: (line.timeMs + 6000)
        if (line.cues.isNotEmpty()) {
            val lastStart = line.cues.last().timeMs
            val tailChars = text.length - line.cues.last().pos
            val end = minOf(gapEnd, lastStart + (tailChars * 90L).coerceIn(250L, 1500L)).coerceAtLeast(lastStart + 1)
            val first = if (line.cues.first().pos > 0) listOf(LyricCue(0, line.timeMs)) else emptyList()
            return (first + line.cues) to end
        }
        val words = Regex("""\S+""").findAll(text).toList()
        if (words.isEmpty()) return emptyList<LyricCue>() to line.timeMs
        val letters = words.sumOf { it.value.length + 2 }
        val sungMs = (letters * 70L).coerceIn(700L, 8000L)
        val end = minOf(gapEnd - 120, line.timeMs + sungMs).coerceAtLeast(line.timeMs + 300)
        val span = (end - line.timeMs).toDouble()
        var acc = 0
        val cues = words.map { w ->
            val c = LyricCue(w.range.first, line.timeMs + (span * acc / letters).toLong())
            acc += w.value.length + 2
            c
        }
        return cues to end
    }

    /**
     * How far through the line the singing is at [ms], in characters (fractional, 0..text length), from the
     * output of [timing].
     */
    fun sungChars(text: String, cues: List<LyricCue>, end: Long, ms: Long): Float {
        if (cues.isEmpty() || ms < cues.first().timeMs) return 0f
        if (ms >= end) return text.length.toFloat()
        val i = cues.indexOfLast { it.timeMs <= ms }
        val from = cues[i]
        val toPos = cues.getOrNull(i + 1)?.pos ?: text.length
        val toMs = cues.getOrNull(i + 1)?.timeMs ?: end
        val f = if (toMs > from.timeMs) (ms - from.timeMs).toFloat() / (toMs - from.timeMs) else 1f
        return from.pos + (toPos - from.pos) * f.coerceIn(0f, 1f)
    }

    /** Lines are shown this much before their time, so your eyes are on them as they're sung. */
    const val LEAD_MS = 100L
}
