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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import kotlin.math.abs

/**
 * Finds lyrics automatically, in this order:
 * Jellyfin's own lyrics → a .lrc file next to a phone song → saved copy → LRCLIB (free online lyrics database).
 */
object Lyrics {
    private val memory = java.util.concurrent.ConcurrentHashMap<String, List<LyricLine>>()
    private val tag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val meta = Regex("""^\[[a-zA-Z]+:.*]$""")
    private val offsetTag = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)
    private val timedLine = Regex("""^\s*\[\d{1,3}:\d{1,2}""", RegexOption.MULTILINE)
    private val entity = Regex("""&(#x?[0-9a-fA-F]+|quot|amp|apos|lt|gt|nbsp);""")
    private val wordTag = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")
    private const val RETRY_MS = 7L * 24 * 3600 * 1000

    fun canReadLrcFiles(): Boolean = Environment.isExternalStorageManager()

    // "lyrics3": copies saved by older versions (which could keep words-only lyrics when timed ones existed, or
    // borrow timings from another version of the song) are dropped, so they're looked up again.
    private fun dir(): File = File(Library.app.filesDir, "lyrics3").apply {
        if (!exists()) listOf("lyrics", "lyrics2").forEach { File(Library.app.filesDir, it).deleteRecursively() }
        mkdirs()
    }

    private fun hash(s: String): String =
        MessageDigest.getInstance("SHA-1").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }.take(20)

    /** Goes up when a song's lyrics get better (timed by your PC), so screens showing them load them again. */
    var updated by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    /** This song's lyrics if they're in memory already (so a screen can show them in its very first frame). */
    fun cached(key: String): List<LyricLine>? = memory[key]

    suspend fun load(t: Track): List<LyricLine> = withContext(Dispatchers.IO) {
        memory[t.key]?.let { return@withContext it }
        val text = find(t)
        val lines = text?.let { parse(it) } ?: emptyList()
        memory[t.key] = lines
        if (text != null && isAi(text)) aiKeys += t.key
        // Words not timed one by one: have the PC time every word against the singer (in the background, or
        // instantly if it already did), then swap them in. Line times, when there are any, are sent along so each
        // line's words are found inside its own time window. No lyrics anywhere: the PC hears the singer and
        // writes them (Whisper), marked "AI transcribed".
        if (text == null || lines.isEmpty() || !hasWordTimes(text)) {
            AiKaraoke.timeLyrics(t, if (lines.isEmpty()) "" else text.orEmpty()) { lrc ->
                if (isAi(lrc)) aiKeys += t.key else aiKeys -= t.key
                val timed = parse(lrc)
                if (timed.isNotEmpty() && timed.first().timeMs >= 0 && timed.any { it.cues.isNotEmpty() }) {
                    runCatching { File(dir(), hash(t.key) + ".lrc").writeText(lrc) }
                    memory[t.key] = timed
                    updated++
                }
            }
        }
        lines
    }

    /** Songs got new ids on the server (see [IdMigration]): moves their saved lyrics along. */
    fun remap(keys: Map<String, String>) {
        for ((o, n) in keys) {
            memory.remove(o)?.let { memory[n] = it }
            for (ext in listOf(".lrc", ".none")) {
                val f = File(dir(), hash(o) + ext)
                val dest = File(dir(), hash(n) + ext)
                if (f.exists() && !dest.exists()) f.renameTo(dest)
            }
        }
    }

    fun forget(t: Track) {
        memory.remove(t.key)
        File(dir(), hash(t.key) + ".lrc").delete()
        File(dir(), hash(t.key) + ".none").delete()
    }

    /** True when the lyrics time each word (`<mm:ss.xx>` tags), not just each line. */
    fun hasWordTimes(text: String?): Boolean = text != null && wordTag.containsMatchIn(text)

    /** Lyrics the PC wrote by listening (Whisper) start with this line. */
    private const val AI_TAG = "[jw:ai]"
    fun isAi(text: String?): Boolean = text != null && text.trimStart().startsWith(AI_TAG)
    /** Songs whose lyrics were transcribed by AI (the lyrics view says so). */
    val aiKeys: MutableSet<String> = java.util.concurrent.ConcurrentHashMap.newKeySet()

    /** True when the text has line timings (so it can scroll along with the song). */
    fun isTimed(text: String?): Boolean = text != null && timedLine.containsMatchIn(text)

    private suspend fun find(t: Track): String? {
        // Lyrics with only the words (many lyric downloaders save these) are kept as a fallback: timed lyrics
        // from LRCLIB win over them, so the lyrics can follow the song.
        var plain: String? = null
        // 0. Word-timed lyrics from your PC, saved earlier: the best there is. Only the PC's current timing counts
        // (it marks its lines with [jw:conf:…]); older timings were often off, so those are asked for again.
        val saved = File(dir(), hash(t.key) + ".lrc")
        if (saved.exists()) saved.readText().takeIf { hasWordTimes(it) && it.contains("[jw:conf:") }?.let { return it }
        // 1. The media server
        if (Server.owns(t) && Server.signedIn && !Settings.offline) {
            try {
                Server.api.lyrics(t.id)?.let { if (isTimed(it)) return it else plain = it }
            } catch (e: Exception) {
            }
        }
        // 2. .lrc next to the file
        if (t.source == Source.PODCAST) return plain
        if (t.source == Source.LOCAL) localLrc(t.path)?.let { if (isTimed(it)) return it else plain = plain ?: it }
        // 3. saved from an earlier lookup
        if (saved.exists()) {
            val text = saved.readText()
            // Words-only copies are checked again weekly, in case someone adds timings to LRCLIB.
            if (isTimed(text) || System.currentTimeMillis() - saved.lastModified() < RETRY_MS) return if (isTimed(text) || plain == null) text else plain
            plain = plain ?: text
        }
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

    private suspend fun httpGet(url: String): String? {
        val req = Request.Builder().url(url).header("User-Agent", "Sonicwave (https://github.com/dxtchman/jellywave)").build()
        Server.http.newCall(req).await().use { r ->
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

    /**
     * LRCLIB often has several copies of a song, some timed and some with only the words; its exact lookup can
     * hand back an untimed copy even when timed ones exist (it picks whichever is within 2 seconds). So the
     * exact copy is used only if it's timed; otherwise every copy is searched for a timed one of the same length,
     * and words-only lyrics are the last resort.
     */
    private suspend fun lrclib(t: Track): String? {
        // Band names can contain "&" (Above & Beyond, Simon & Garfunkel), so the full name is tried before the
        // first of several credited artists.
        val names = listOf(t.albumArtist, t.artist.split(", ", "; ").first(), mainArtist(t.artist))
            .map { it.trim() }.filter { it.isNotEmpty() && !it.equals("various artists", true) }.distinctBy { it.lowercase() }
        var plain: String? = null
        for (artist in names) {
            val r = lrclib(t, artist)
            if (isTimed(r)) return r
            if (plain == null && r != null) plain = r
        }
        return plain
    }

    private suspend fun lrclib(t: Track, artist: String): String? {
        val title = clean(t.title)
        val secs = t.durationMs / 1000.0
        val base = "https://lrclib.net/api"
        val exact = httpGet(
            "$base/get?track_name=${Uri.encode(title)}&artist_name=${Uri.encode(artist)}" +
                "&album_name=${Uri.encode(t.album)}" + (if (secs > 0) "&duration=${secs.toLong()}" else ""),
        )?.let { JSONObject(it) }
        if (exact != null) {
            if (exact.optBoolean("instrumental")) return pick(exact)
            if (exact.str("syncedLyrics").isNotBlank()) return exact.str("syncedLyrics")
        }

        val results = ArrayList<JSONObject>()
        suspend fun search(query: String) {
            val body = httpGet("$base/search?$query") ?: return
            val arr = JSONArray(body)
            for (i in 0 until arr.length()) results += arr.getJSONObject(i)
        }
        search("track_name=${Uri.encode(title)}&artist_name=${Uri.encode(artist)}")
        if (results.none { it.str("syncedLyrics").isNotBlank() }) search("q=${Uri.encode("$artist $title")}")
        fun gap(o: JSONObject) = if (secs <= 0) 0.0 else abs(o.optDouble("duration", 0.0) - secs)
        val timed = results.filter { it.str("syncedLyrics").isNotBlank() && gap(it) <= 5 && sameSong(it, title, artist) }
            .minByOrNull { gap(it) }
        if (timed != null) return timed.str("syncedLyrics")

        // No timed copy of this recording: just the words (from this length if possible, else any version).
        exact?.str("plainLyrics")?.takeIf { it.isNotBlank() }?.let { return it }
        val words = results.filter { it.str("plainLyrics").isNotBlank() && sameSong(it, title, artist) }
        return (words.minByOrNull { gap(it) } ?: words.firstOrNull())?.str("plainLyrics")
    }

    /** The free-text search can return other songs: checks the title and artist really match. */
    private fun sameSong(o: JSONObject, title: String, artist: String): Boolean {
        fun n(s: String) = s.lowercase().replace(Regex("[^\\p{L}\\p{N}]"), "")
        val t = n(clean(o.str("trackName")))
        val a = n(o.str("artistName"))
        val wantT = n(title)
        val wantA = n(artist)
        return t.isNotEmpty() && (t == wantT || t.startsWith(wantT) || wantT.startsWith(t)) &&
            (a.contains(wantA) || wantA.contains(a))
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
            // Credits that lyric sites put in among the words ("作词 : …", "Lyrics by …", "© 2014 …") aren't sung.
            if (isCredit(line.replace(tag, "").replace(wordTag, ""))) return@forEach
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

    private val creditLine = Regex(
        "^\\s*(?:" +
            "(?:lyrics|words|music|written|composed|produced|arranged|mixed|mastered|recorded|engineered|lyricist|composer|producer|arranger|songwriters?|writers?|vocals|publisher|label)" +
            "(?:\\s+(?:and|&)\\s+\\w+)?(?:\\s+by)?\\s*[:：]" +
            "|(?:lyrics|words|music|written|composed|produced|arranged|mixed|mastered)(?:\\s+(?:and|&)\\s+\\w+)?\\s+by\\s+\\S" +
            "|(?:作词|作曲|编曲|作詞|編曲|制作人|製作人|监制|監製|词|曲|和声|混音|母带|录音|吉他|贝斯|鼓|键盘|出品|发行|OP|SP)\\s*[:：]" +
            "|(?:lyrics (?:provided|licensed|powered) by|paroles de|letra de|songtexte? von)\\b" +
            "|[©℗(]\\s*(?:c\\)|p\\))?\\s*\\d{4}\\b" +
            ")",
        RegexOption.IGNORE_CASE,
    )

    /** A line that's a credit, not a lyric. Short lines only, so a sung line like "Written by the river" stays. */
    fun isCredit(line: String): Boolean {
        val l = line.trim()
        return l.length in 3..90 && creditLine.containsMatchIn(l)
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
            .filter { it.pos <= clean.length }.distinctBy { it.pos } // a tag at the very end = when the line ends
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
        // A cue at the very end of the line says when the last word finishes (word-timed lyrics from your PC have
        // the end of every word, so the light fills each word while it's sung and waits in the gaps).
        val endCue = line.cues.lastOrNull()?.takeIf { it.pos >= text.length }
        val cues = if (endCue != null) line.cues.dropLast(1) else line.cues
        if (cues.isNotEmpty()) {
            val lastStart = cues.last().timeMs
            val tailChars = text.length - cues.last().pos
            val end = endCue?.timeMs?.coerceAtLeast(lastStart + 1)
                ?: minOf(gapEnd, lastStart + (tailChars * 90L).coerceIn(250L, 1500L)).coerceAtLeast(lastStart + 1)
            val first = if (cues.first().pos > 0) listOf(LyricCue(0, line.timeMs)) else emptyList()
            return (first + cues) to end
        }
        val words = Regex("""\S+""").findAll(text).toList()
        if (words.isEmpty()) return emptyList<LyricCue>() to line.timeMs
        val letters = words.sumOf { it.value.length + 2 }
        val sungMs = (letters * 70L).coerceIn(700L, 8000L)
        val end = minOf(gapEnd - 120, line.timeMs + sungMs).coerceAtLeast(line.timeMs + 300)
        val span = (end - line.timeMs).toDouble()
        var acc = 0
        val estimated = words.map { w ->
            val c = LyricCue(w.range.first, line.timeMs + (span * acc / letters).toLong())
            acc += w.value.length + 2
            c
        }
        return estimated to end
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
