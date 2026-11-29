package com.andy.jellywave.mix

/*
 * Reading listening history, liked songs and playlists that other services let you download (Spotify,
 * YouTube Music via Google Takeout, Apple Music, Deezer) or fetch (Last.fm, ListenBrainz, Plex), in plain
 * Kotlin for every app. Each app unzips and picks files itself and saves what comes out.
 */

data class ImportedSong(val artist: String, val title: String, val album: String = "")
data class ImportedPlaylist(val name: String, val songs: List<ImportedSong>)

/** What one file (or page) held. [notes] explain anything skipped. */
data class ImportBatch(
    val listens: List<Listen> = emptyList(),
    val playlists: List<ImportedPlaylist> = emptyList(),
    val liked: List<ImportedSong> = emptyList(),
    val notes: List<String> = emptyList(),
) {
    operator fun plus(o: ImportBatch) = ImportBatch(listens + o.listens, playlists + o.playlists, liked + o.liked, notes + o.notes)
    val isEmpty: Boolean get() = listens.isEmpty() && playlists.isEmpty() && liked.isEmpty()
}

object Importers {
    /** Plays shorter than this don't count (Spotify's own rule for a stream). */
    const val MIN_MS = 30_000L
    /** Length used for a play when the service doesn't say (YouTube). */
    const val GUESS_MS = 210_000L

    /** Reads one downloaded file (JSON or CSV). Unknown files give an empty batch with a note. */
    fun read(fileName: String, text: String): ImportBatch {
        val name = fileName.substringAfterLast('/').substringAfterLast('\\')
        val t = text.trimStart('﻿').trim()
        return runCatching {
            when {
                t.startsWith("[") || t.startsWith("{") -> readJson(name, MiniJson.parse(t))
                else -> readTable(name, Csv.parse(t))
            }
        }.getOrElse { ImportBatch(notes = listOf("$name: couldn't read it (${it.message})")) }
    }

    @Suppress("UNCHECKED_CAST")
    private fun readJson(name: String, root: Any?): ImportBatch {
        fun Map<*, *>.s(k: String) = (this[k] as? String).orEmpty()
        fun Map<*, *>.n(k: String) = (this[k] as? Number)?.toLong() ?: 0L
        if (root is List<*>) {
            val objs = root.filterIsInstance<Map<*, *>>()
            val first = objs.firstOrNull() ?: return ImportBatch(notes = listOf("$name: empty"))
            return when {
                // Spotify extended streaming history (Streaming_History_Audio_*.json).
                "ms_played" in first && "ts" in first -> {
                    var podcasts = 0
                    val ls = objs.mapNotNull { o ->
                        val title = o.s("master_metadata_track_name")
                        if (title.isEmpty()) { podcasts++; return@mapNotNull null }
                        val ms = o.n("ms_played")
                        if (ms < MIN_MS) return@mapNotNull null
                        val at = Dates.parse(o.s("ts")) ?: return@mapNotNull null
                        Listen(at, ms, o.s("master_metadata_album_artist_name"), title, o.s("master_metadata_album_album_name"), source = "spotify")
                    }
                    ImportBatch(ls, notes = if (podcasts > 0) listOf("$name: skipped $podcasts podcast and video plays") else emptyList())
                }
                // Spotify account data (StreamingHistory_music_*.json).
                "msPlayed" in first && "endTime" in first -> ImportBatch(objs.mapNotNull { o ->
                    val ms = o.n("msPlayed")
                    val title = o.s("trackName")
                    if (ms < MIN_MS || title.isEmpty() || o.s("artistName").isEmpty()) return@mapNotNull null
                    val end = Dates.parse(o.s("endTime")) ?: return@mapNotNull null
                    Listen(end - ms / 1000, ms, o.s("artistName"), title, source = "spotify")
                })
                // Google Takeout: YouTube and YouTube Music watch history.
                "header" in first && "title" in first -> {
                    val music = objs.filter { it.s("header") == "YouTube Music" || it.s("titleUrl").contains("music.youtube.com") }
                    ImportBatch(music.mapNotNull { o ->
                        val title = o.s("title").removePrefix("Watched ").trim()
                        val subs = (o["subtitles"] as? List<*>)?.filterIsInstance<Map<*, *>>()
                        val artist = subs?.firstOrNull()?.s("name")?.removeSuffix(" - Topic")?.trim().orEmpty()
                        val at = Dates.parse(o.s("time")) ?: return@mapNotNull null
                        if (title.isEmpty() || title.startsWith("https://")) null else Listen(at, GUESS_MS, artist, title, source = "youtube")
                    }, notes = if (music.isEmpty()) listOf("$name: no YouTube Music plays in it (only videos)") else emptyList())
                }
                // ListenBrainz export (listens.json).
                "listened_at" in first && "track_metadata" in first -> ImportBatch(objs.mapNotNull { listenBrainz(it) })
                // A Last.fm export made with a scrobble backup tool.
                "artist" in first && "track" in first && ("date" in first || "uts" in first) -> ImportBatch(objs.mapNotNull { o ->
                    val at = (o["uts"] as? Number)?.toLong() ?: Dates.parse(o.s("date")) ?: return@mapNotNull null
                    Listen(at, GUESS_MS, o.s("artist"), o.s("track"), o.s("album"), source = "lastfm")
                })
                else -> ImportBatch(notes = listOf("$name: not a format Jellywave knows"))
            }
        }
        val o = root as? Map<*, *> ?: return ImportBatch(notes = listOf("$name: not a format Jellywave knows"))
        var batch = ImportBatch()
        // Spotify YourLibrary.json: liked songs.
        (o["tracks"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.let { ts ->
            batch += ImportBatch(liked = ts.mapNotNull { t -> t.s("track").takeIf { it.isNotEmpty() }?.let { ImportedSong(t.s("artist"), it, t.s("album")) } })
        }
        // Spotify Playlist1.json.
        (o["playlists"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.let { pls ->
            batch += ImportBatch(playlists = pls.mapNotNull { p ->
                val songs = (p["items"] as? List<*>)?.filterIsInstance<Map<*, *>>()?.mapNotNull { it["track"] as? Map<*, *> }
                    ?.mapNotNull { tr -> tr.s("trackName").takeIf { it.isNotEmpty() }?.let { ImportedSong(tr.s("artistName"), it, tr.s("albumName")) } }.orEmpty()
                if (songs.isEmpty()) null else ImportedPlaylist(p.s("name").ifBlank { "Imported playlist" }, songs)
            })
        }
        // A ListenBrainz API page.
        ((o["payload"] as? Map<*, *>)?.get("listens") as? List<*>)?.filterIsInstance<Map<*, *>>()?.let { ls ->
            batch += ImportBatch(ls.mapNotNull { listenBrainz(it) })
        }
        return if (batch.isEmpty && batch.notes.isEmpty()) ImportBatch(notes = listOf("$name: nothing Jellywave can use in it")) else batch
    }

    private fun listenBrainz(o: Map<*, *>): Listen? {
        val at = (o["listened_at"] as? Number)?.toLong() ?: return null
        val m = o["track_metadata"] as? Map<*, *> ?: return null
        val title = m["track_name"] as? String ?: return null
        val ms = ((m["additional_info"] as? Map<*, *>)?.get("duration_ms") as? Number)?.toLong() ?: GUESS_MS
        return Listen(at, ms, (m["artist_name"] as? String).orEmpty(), title, (m["release_name"] as? String).orEmpty(), source = "listenbrainz")
    }

    /** A page of Last.fm's user.getRecentTracks: the plays, and how many pages there are. */
    fun lastFmPage(text: String): Pair<List<Listen>, Int> {
        val root = MiniJson.parse(text) as? Map<*, *> ?: return emptyList<Listen>() to 0
        val rt = root["recenttracks"] as? Map<*, *> ?: return emptyList<Listen>() to 0
        val pages = ((rt["@attr"] as? Map<*, *>)?.get("totalPages") as? String)?.toIntOrNull() ?: 1
        val list = (rt["track"] as? List<*> ?: listOfNotNull(rt["track"])).filterIsInstance<Map<*, *>>().mapNotNull { t ->
            val at = ((t["date"] as? Map<*, *>)?.get("uts") as? String)?.toLongOrNull() ?: return@mapNotNull null // the song playing now has no date
            fun text(k: String) = ((t[k] as? Map<*, *>)?.get("#text") as? String).orEmpty()
            Listen(at, GUESS_MS, text("artist"), (t["name"] as? String).orEmpty(), text("album"), source = "lastfm")
        }
        return list to pages
    }

    /** Plex's play history (/status/sessions/history/all) as listens. */
    fun plexHistory(text: String): List<Listen> {
        val root = MiniJson.parse(text) as? Map<*, *> ?: return emptyList()
        val items = ((root["MediaContainer"] as? Map<*, *>)?.get("Metadata") as? List<*>)?.filterIsInstance<Map<*, *>>().orEmpty()
        return items.filter { it["type"] == "track" }.mapNotNull { m ->
            val at = (m["viewedAt"] as? Number)?.toLong() ?: return@mapNotNull null
            Listen(at, GUESS_MS, (m["grandparentTitle"] as? String).orEmpty(), (m["title"] as? String).orEmpty(), (m["parentTitle"] as? String).orEmpty(), source = "plex")
        }
    }

    /** Reads a table: a CSV file or a spreadsheet sheet (Deezer's export), by its column names. */
    fun readTable(name: String, rows: List<List<String>>): ImportBatch {
        val header = rows.firstOrNull()?.map { norm(it) } ?: return ImportBatch(notes = listOf("$name: empty"))
        fun col(vararg names: String) = names.map { norm(it) }.firstNotNullOfOrNull { n -> header.indexOf(n).takeIf { it >= 0 } } ?: -1
        val data = rows.drop(1).filter { r -> r.any { it.isNotBlank() } }
        fun List<String>.at(i: Int) = if (i in indices) this[i].trim() else ""

        // Apple Music: "Apple Music - Play History Daily Tracks.csv" (one row per song per day).
        val desc = col("Track Description")
        val datePlayed = col("Date Played")
        if (desc >= 0 && datePlayed >= 0) {
            val count = col("Play Count")
            val dur = col("Play Duration Milliseconds")
            val hours = col("Hours")
            val out = ArrayList<Listen>()
            for (r in data) {
                val d = r.at(desc)
                val artist = d.substringBefore(" - ", "")
                val title = d.substringAfter(" - ")
                val day = Dates.parse(r.at(datePlayed)) ?: continue
                val hour = r.at(hours).split(',').firstOrNull()?.trim()?.toIntOrNull() ?: 12
                val n = r.at(count).toIntOrNull()?.coerceIn(1, 50) ?: 1
                val ms = (r.at(dur).toLongOrNull() ?: (GUESS_MS * n)) / n
                if (ms < MIN_MS || title.isEmpty()) continue
                repeat(n) { i -> out += Listen(day + hour * 3600 + i * 240, ms, artist, title, source = "apple") }
            }
            return ImportBatch(out)
        }
        val title = col("Song Title", "Song Name", "Track Name", "Track", "Title", "trackName", "master_metadata_track_name", "Song")
        val artist = col("Artist Name(s)", "Artist Name 1", "Artist Name", "Artist", "Artists", "artistName", "Container Artist Name")
        val album = col("Album Title", "Album Name", "Album", "Container Album Name", "albumName")
        val time = col("Event Start Timestamp", "Date", "Played At", "Timestamp", "ts", "Time", "Listened At", "uts", "Date Played", "Play Date UTC")
        val dur = col("Play Duration Milliseconds", "ms_played", "Listening Time", "Duration (ms)", "msPlayed")
        if (title < 0) {
            return if (col("Video ID") >= 0) ImportBatch(notes = listOf("$name: YouTube playlist files list only video ids, so their songs can't be matched"))
            else ImportBatch(notes = listOf("$name: no song title column"))
        }
        val src = when {
            norm(name).contains("deezer") || col("ISRC") >= 0 && col("Listening Time") >= 0 -> "deezer"
            col("Container Album Name") >= 0 || col("Event Start Timestamp") >= 0 -> "apple"
            else -> "import"
        }
        if (time >= 0) {
            val out = data.mapNotNull { r ->
                val tt = r.at(title).ifEmpty { return@mapNotNull null }
                val at = Dates.parse(r.at(time)) ?: return@mapNotNull null
                val raw = r.at(dur).toLongOrNull()
                // Deezer gives seconds, the others milliseconds.
                val ms = when { raw == null -> GUESS_MS; src == "deezer" || raw < 10_000 -> raw * 1000; else -> raw }
                if (ms < MIN_MS) null else Listen(at, ms, r.at(artist).split(", ").first(), tt, r.at(album), source = src)
            }
            return ImportBatch(out)
        }
        // No times: a list of songs. Liked songs or a playlist, named after the file.
        val songs = data.mapNotNull { r -> r.at(title).takeIf { it.isNotEmpty() }?.let { ImportedSong(r.at(artist).split(", ").first().split(";").first(), it, r.at(album)) } }
        val base = name.substringBeforeLast('.').replace('_', ' ').trim()
        val liked = Regex("(liked|favou?rite|library|saved)", RegexOption.IGNORE_CASE).containsMatchIn(base)
        return if (liked) ImportBatch(liked = songs) else ImportBatch(playlists = listOf(ImportedPlaylist(base.ifBlank { "Imported playlist" }, songs)))
    }
}

/** Parsing the dates the services use, to seconds since 1970 (UTC). */
object Dates {
    private val iso = Regex("""(\d{4})-(\d{2})-(\d{2})(?:[T ](\d{2}):(\d{2})(?::(\d{2})(?:\.\d+)?)?)?\s*(Z|[+-]\d{2}:?\d{2}|UTC)?""")
    private val compact = Regex("""^(\d{4})(\d{2})(\d{2})$""")
    private val months = listOf("jan", "feb", "mar", "apr", "may", "jun", "jul", "aug", "sep", "oct", "nov", "dec")
    private val text = Regex("""(\d{1,2}) (\w{3})\w* (\d{4}),? (\d{1,2}):(\d{2})""")

    /** Days from 1970-01-01 to y-m-d (Howard Hinnant's algorithm). */
    fun days(y: Int, m: Int, d: Int): Long {
        val yy = if (m <= 2) y - 1 else y
        val era = (if (yy >= 0) yy else yy - 399) / 400
        val yoe = yy - era * 400
        val doy = (153 * (if (m > 2) m - 3 else m + 9) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468
    }

    fun parse(s: String): Long? {
        val t = s.trim()
        if (t.isEmpty()) return null
        compact.matchEntire(t)?.let { m -> return days(m.groupValues[1].toInt(), m.groupValues[2].toInt(), m.groupValues[3].toInt()) * 86400 }
        t.toLongOrNull()?.let { n -> return if (n > 100_000_000_000L) n / 1000 else if (n > 100_000_000L) n else null }
        iso.find(t)?.let { m ->
            val g = m.groupValues
            var sec = days(g[1].toInt(), g[2].toInt(), g[3].toInt()) * 86400 +
                (g[4].toIntOrNull() ?: 0) * 3600 + (g[5].toIntOrNull() ?: 0) * 60 + (g[6].toIntOrNull() ?: 0)
            val z = g[7]
            if (z.startsWith("+") || z.startsWith("-")) {
                val digits = z.drop(1).replace(":", "")
                val off = digits.take(2).toInt() * 3600 + digits.drop(2).toInt() * 60
                sec -= if (z.startsWith("+")) off else -off
            }
            return sec
        }
        text.find(t)?.let { m ->
            val mon = months.indexOf(m.groupValues[2].lowercase().take(3)) + 1
            if (mon > 0) return days(m.groupValues[3].toInt(), mon, m.groupValues[1].toInt()) * 86400 + m.groupValues[4].toInt() * 3600 + m.groupValues[5].toInt() * 60
        }
        return null
    }
}

/** A small JSON reader: objects become maps, arrays lists, numbers Double or Long. */
object MiniJson {
    fun parse(s: String): Any? {
        val p = P(s)
        p.ws()
        return p.value()
    }

    private class P(val s: String) {
        var i = 0
        fun ws() { while (i < s.length && s[i].isWhitespace()) i++ }
        fun value(): Any? {
            ws()
            if (i >= s.length) return null
            return when (s[i]) {
                '{' -> obj()
                '[' -> arr()
                '"' -> str()
                't' -> { i += 4; true }
                'f' -> { i += 5; false }
                'n' -> { i += 4; null }
                else -> num()
            }
        }
        fun obj(): Map<String, Any?> {
            val m = LinkedHashMap<String, Any?>()
            i++
            ws()
            if (s[i] == '}') { i++; return m }
            while (true) {
                ws()
                val k = str()
                ws()
                i++ // :
                m[k] = value()
                ws()
                if (s[i] == ',') { i++; continue }
                i++ // }
                return m
            }
        }
        fun arr(): List<Any?> {
            val l = ArrayList<Any?>()
            i++
            ws()
            if (s[i] == ']') { i++; return l }
            while (true) {
                l += value()
                ws()
                if (s[i] == ',') { i++; continue }
                i++ // ]
                return l
            }
        }
        fun str(): String {
            i++ // opening quote
            val sb = StringBuilder()
            while (true) {
                val c = s[i++]
                when (c) {
                    '"' -> return sb.toString()
                    '\\' -> {
                        when (val e = s[i++]) {
                            'n' -> sb.append('\n')
                            't' -> sb.append('\t')
                            'r' -> sb.append('\r')
                            'b' -> sb.append('\b')
                            'f' -> sb.append('\u000C')
                            'u' -> { sb.append(s.substring(i, i + 4).toInt(16).toChar()); i += 4 }
                            else -> sb.append(e)
                        }
                    }
                    else -> sb.append(c)
                }
            }
        }
        fun num(): Number {
            val start = i
            while (i < s.length && (s[i].isDigit() || s[i] in "+-.eE")) i++
            val t = s.substring(start, i)
            return if (t.any { it == '.' || it == 'e' || it == 'E' }) t.toDouble() else t.toLongOrNull() ?: t.toDouble()
        }
    }
}

/** CSV with quotes; commas, semicolons or tabs. */
object Csv {
    fun parse(text: String): List<List<String>> {
        val firstLine = text.substringBefore('\n')
        val sep = listOf(',', ';', '\t').maxByOrNull { c -> firstLine.count { it == c } } ?: ','
        val rows = ArrayList<List<String>>()
        var row = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < text.length) {
            val c = text[i]
            if (quoted) {
                if (c == '"') {
                    if (i + 1 < text.length && text[i + 1] == '"') { cell.append('"'); i++ } else quoted = false
                } else cell.append(c)
            } else when (c) {
                '"' -> quoted = true
                sep -> { row += cell.toString(); cell.clear() }
                '\r' -> {}
                '\n' -> { row += cell.toString(); cell.clear(); rows += row; row = ArrayList() }
                else -> cell.append(c)
            }
            i++
        }
        if (cell.isNotEmpty() || row.isNotEmpty()) { row += cell.toString(); rows += row }
        return rows
    }
}

/** Spreadsheets (.xlsx, as Deezer exports): the app unzips, this reads the sheet's XML. */
object Xlsx {
    private val si = Regex("<si>([\\s\\S]*?)</si>")
    private val tText = Regex("<t[^>]*>([\\s\\S]*?)</t>")
    private val rowRe = Regex("<row[^>]*>([\\s\\S]*?)</row>")
    private val cellRe = Regex("<c ([^>]*?)(?:/>|>([\\s\\S]*?)</c>)")
    private val vRe = Regex("<v>([\\s\\S]*?)</v>")

    private fun unescape(s: String) = s.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").replace("&amp;", "&")

    fun sharedStrings(xml: String): List<String> = si.findAll(xml).map { m -> unescape(tText.findAll(m.groupValues[1]).joinToString("") { it.groupValues[1] }) }.toList()

    fun rows(sheetXml: String, strings: List<String>): List<List<String>> = rowRe.findAll(sheetXml).map { r ->
        val cells = HashMap<Int, String>()
        cellRe.findAll(r.groupValues[1]).forEach { c ->
            val attrs = c.groupValues[1]
            val ref = Regex("r=\"([A-Z]+)").find(attrs)?.groupValues?.get(1) ?: return@forEach
            val col = ref.fold(0) { acc, ch -> acc * 26 + (ch - 'A' + 1) } - 1
            val inner = c.groupValues[2]
            val v = vRe.find(inner)?.groupValues?.get(1)
            val value = when {
                attrs.contains("t=\"s\"") -> v?.toIntOrNull()?.let { strings.getOrNull(it) }.orEmpty()
                attrs.contains("t=\"inlineStr\"") -> unescape(tText.findAll(inner).joinToString("") { it.groupValues[1] })
                else -> unescape(v.orEmpty())
            }
            cells[col] = value
        }
        val max = cells.keys.maxOrNull() ?: -1
        (0..max).map { cells[it].orEmpty() }
    }.toList()
}

/** Turns imported songs into library songs, and counts what isn't there. */
class ImportMatcher(songs: List<MixSong>) {
    private val index = SongMatch.Index(songs)
    private val byKey = songs.associateBy { it.key }

    data class Result(
        val listens: List<Listen>,
        val matchedListens: Int,
        val playlists: List<Pair<String, List<String>>>,
        val liked: List<String>,
        /** Songs not in the library, most played first: (artist, title, plays). */
        val missing: List<Triple<String, String, Int>>,
    )

    fun match(b: ImportBatch): Result {
        val cache = HashMap<String, String?>()
        fun find(artist: String, title: String) = cache.getOrPut(SongMatch.artistKey(artist) + "|" + SongMatch.titleKey(title)) { index.find(artist, title) }
        var matched = 0
        val missing = HashMap<String, Triple<String, String, Int>>()
        val listens = b.listens.map { l ->
            val k = find(l.artist, l.title)
            if (k != null) {
                matched++
                val s = byKey[k]
                l.copy(key = k, album = l.album.ifEmpty { s?.album.orEmpty() }, genre = s?.genres?.firstOrNull().orEmpty(),
                    ms = if (l.ms == Importers.GUESS_MS && s != null && s.durationMs > 0) s.durationMs else l.ms)
            } else {
                val id = l.songId
                val m = missing[id]
                missing[id] = Triple(l.artist, l.title, (m?.third ?: 0) + 1)
                l
            }
        }
        val pls = b.playlists.map { p -> p.name to p.songs.mapNotNull { s -> find(s.artist, s.title).also { if (it == null) { val id = SongMatch.artistKey(s.artist) + "|" + SongMatch.titleKey(s.title); missing.getOrPut(id) { Triple(s.artist, s.title, 0) } } } }.distinct() }
        val liked = b.liked.mapNotNull { find(it.artist, it.title) }.distinct()
        return Result(listens, matched, pls.filter { it.second.isNotEmpty() }, liked, missing.values.sortedByDescending { it.third })
    }
}

/** Merging new listens into saved ones without counting the same play twice (importing a file again). */
fun mergeListens(old: List<Listen>, new: List<Listen>): List<Listen> {
    val seen = old.mapTo(HashSet()) { "${it.source}|${it.at}|${it.songId}" }
    return old + new.filter { seen.add("${it.source}|${it.at}|${it.songId}") }
}

/** One line per listen, tab-separated, for saving. */
object ListenFile {
    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ')
    fun write(list: List<Listen>): String = buildString {
        for (l in list) append(l.source).append('\t').append(l.at).append('\t').append(l.ms).append('\t').append(l.key.orEmpty()).append('\t')
            .append(clean(l.artist)).append('\t').append(clean(l.title)).append('\t').append(clean(l.album)).append('\t').append(clean(l.genre)).append('\n')
    }
    fun read(text: String?): List<Listen> = text.orEmpty().lineSequence().mapNotNull { line ->
        val p = line.split('\t')
        if (p.size < 7) null else Listen(p[1].toLongOrNull() ?: return@mapNotNull null, p[2].toLongOrNull() ?: 0, p[4], p[5], p[6], p.getOrElse(7) { "" }, p[3].ifEmpty { null }, p[0])
    }.toList()
}
