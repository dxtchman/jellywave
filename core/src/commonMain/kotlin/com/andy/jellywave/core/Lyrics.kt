package com.andy.jellywave.core

import kotlin.math.abs

/** LRC lyrics: parsing (with word timings and [offset:]), karaoke timing, and finding them online (LRCLIB). */
object Lyrics {
    private val tag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val meta = Regex("""^\[[a-zA-Z]+:.*]$""")
    private val offsetTag = Regex("""^\[offset:\s*([+-]?\d+)\s*]$""", RegexOption.IGNORE_CASE)
    private val timedLine = Regex("""^\s*\[\d{1,3}:\d{1,2}""", RegexOption.MULTILINE)
    private val entity = Regex("""&(#x?[0-9a-fA-F]+|quot|amp|apos|lt|gt|nbsp);""")
    private val wordTag = Regex("""<(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?>""")

    /** Lines are shown this much before their time, so your eyes are on them as they're sung. */
    const val LEAD_MS = 100L

    fun isTimed(text: String?): Boolean = text != null && timedLine.containsMatchIn(text)

    /** Synced lines have timeMs >= 0; plain lyrics come back with timeMs = -1. */
    fun parse(text: String): List<LyricLine> {
        val synced = ArrayList<LyricLine>()
        val plain = ArrayList<LyricLine>()
        var offset = 0L
        for (rawLine in text.lines()) {
            val line = unescape(rawLine).trim()
            val off = offsetTag.matchEntire(line)
            if (off != null) {
                offset = off.groupValues[1].replace("+", "").toLongOrNull() ?: 0L
                continue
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

    private fun codePoint(code: Int): String =
        if (code < 0x10000) code.toChar().toString()
        else {
            val c = code - 0x10000
            charArrayOf((0xD800 + (c shr 10)).toChar(), (0xDC00 + (c and 0x3FF)).toChar()).concatToString()
        }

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
                    code?.takeIf { it in 1..0x10FFFF }?.let { codePoint(it) } ?: m.value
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
        val lead = sb.length - sb.trimStart().length
        val clean = sb.toString().trim()
        val fixed = cues.map { it.copy(pos = (it.pos - lead).coerceIn(0, clean.length)) }.filter { it.pos <= clean.length }.distinctBy { it.pos }
        return clean to fixed
    }

    /** The line being sung at [ms] (index into [lines]), or -1 before the first. */
    fun current(lines: List<LyricLine>, ms: Long): Int {
        if (lines.isEmpty() || lines[0].timeMs < 0) return -1
        val t = ms + LEAD_MS
        var lo = 0
        var hi = lines.size - 1
        var ans = -1
        while (lo <= hi) {
            val mid = (lo + hi) / 2
            if (lines[mid].timeMs <= t) { ans = mid; lo = mid + 1 } else hi = mid - 1
        }
        return ans
    }

    // ---------- LRCLIB ----------

    private const val UA = "Sonicwave/0.2 (https://github.com/dxtchman/jellywave)"

    private fun clean(s: String) = s
        .replace(Regex("""\s*[(\[](feat\.?|ft\.?|with|remaster(ed)?|\d{4} remaster|live|explicit|bonus)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE), "")
        .trim()

    private fun mainArtist(s: String) = s.split(", ", " & ", " feat. ", " ft. ", " x ", " X ", "; ").first().trim()

    private suspend fun get(url: String): String? {
        val r = runCatching { Http.get(url, mapOf("User-Agent" to UA)) }.getOrNull() ?: return null
        return if (r.ok) r.body else null
    }

    /** Timed lyrics from LRCLIB when there are any, else just the words, else null. */
    suspend fun online(t: Track): String? {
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
        val exact = get(
            "$base/get?track_name=${urlEnc(title)}&artist_name=${urlEnc(artist)}&album_name=${urlEnc(t.album)}" +
                (if (secs > 0) "&duration=${secs.toLong()}" else ""),
        )?.let { parseObj(it) }
        if (exact != null) {
            if (exact.bool("instrumental")) return "[00:00.00]♪ Instrumental ♪"
            if (exact.str("syncedLyrics").isNotBlank()) return exact.str("syncedLyrics")
        }
        val results = ArrayList<kotlinx.serialization.json.JsonObject>()
        suspend fun search(q: String) { get("$base/search?$q")?.let { results += parseArr(it).objs() } }
        search("track_name=${urlEnc(title)}&artist_name=${urlEnc(artist)}")
        if (results.none { it.str("syncedLyrics").isNotBlank() }) search("q=${urlEnc("$artist $title")}")
        fun gap(o: kotlinx.serialization.json.JsonObject) = if (secs <= 0) 0.0 else abs(o.double("duration") - secs)
        fun same(o: kotlinx.serialization.json.JsonObject): Boolean {
            val tt = norm(clean(o.str("trackName")))
            val a = norm(o.str("artistName"))
            val wt = norm(title)
            val wa = norm(artist)
            return tt.isNotEmpty() && (tt == wt || tt.startsWith(wt) || wt.startsWith(tt)) && (a.contains(wa) || wa.contains(a))
        }
        results.filter { it.str("syncedLyrics").isNotBlank() && gap(it) <= 5 && same(it) }.minByOrNull { gap(it) }?.let { return it.str("syncedLyrics") }
        exact?.str("plainLyrics")?.takeIf { it.isNotBlank() }?.let { return it }
        val words = results.filter { it.str("plainLyrics").isNotBlank() && same(it) }
        return (words.minByOrNull { gap(it) } ?: words.firstOrNull())?.str("plainLyrics")
    }
}
