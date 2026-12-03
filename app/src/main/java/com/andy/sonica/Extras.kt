package com.andy.sonica

import android.content.Context
import android.media.MediaScannerConnection
import android.net.Uri
import androidx.compose.runtime.mutableStateMapOf
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.jaudiotagger.audio.AudioFileIO
import org.jaudiotagger.tag.FieldKey
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.Calendar
import java.util.concurrent.ConcurrentHashMap

// ---------------- Cover art for songs that have none ----------------

/** Looks up missing album covers on the iTunes catalog (free, no account) and remembers them. */
object ArtLookup {
    /** Album key -> cover URL ("" = looked up, nothing found). */
    val urls = mutableStateMapOf<String, String>()
    private val asked = ConcurrentHashMap.newKeySet<String>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private var loaded = false

    private fun load() {
        if (loaded) return
        loaded = true
        try {
            val o = JSONObject(Settings.prefs.getString("art_lookup", "{}")!!)
            o.keys().forEach { urls[it] = o.getString(it) }
        } catch (e: Exception) {
        }
    }

    private fun save() {
        val o = JSONObject()
        urls.forEach { (k, v) -> o.put(k, v) }
        Settings.prefs.edit().putString("art_lookup", o.toString()).apply()
    }

    fun urlFor(t: Track): String? {
        load()
        return urls[t.albumKey]?.takeIf { it.isNotEmpty() }
    }

    /** Asks for a cover for this song's album (once per album). */
    fun request(t: Track) {
        load()
        if (!Settings.artLookup || Settings.offline) return
        val key = t.albumKey
        if (urls.containsKey(key) || !asked.add(key)) return
        val album = t.album.takeUnless { it.isBlank() || it.startsWith("Unknown") }
        val artist = t.artistOrAlbumArtist.split(", ").first().takeUnless { it.startsWith("Unknown") } ?: ""
        scope.launch {
            val url = try {
                if (album != null) search("$artist $album", "album", album) else search("$artist ${t.title}", "song", null)
            } catch (e: Exception) {
                asked.remove(key)
                return@launch
            }
            withContext(Dispatchers.Main) {
                urls[key] = url ?: ""
                save()
            }
        }
    }

    private fun norm(s: String) = s.lowercase().replace(Regex("""\(.*?\)|\[.*?]"""), "").replace(Regex("[^a-z0-9]"), "")

    private fun search(term: String, entity: String, album: String?): String? {
        val req = Request.Builder().url("https://itunes.apple.com/search?term=${Uri.encode(term.trim())}&entity=$entity&limit=8").build()
        val body = Server.http.newCall(req).execute().use { it.body?.string() } ?: return null
        val results = JSONObject(body).optJSONArray("results") ?: return null
        val list = (0 until results.length()).map { results.getJSONObject(it) }
        val best = if (album != null) list.firstOrNull { norm(it.str("collectionName")).let { n -> n.isNotEmpty() && (n.contains(norm(album)) || norm(album).contains(n)) } } else list.firstOrNull()
        return best?.str("artworkUrl100")?.takeIf { it.isNotEmpty() }?.replace("100x100bb", "600x600bb")
    }
}

// ---------------- Editing tags of songs on the phone ----------------

object TagEditor {
    data class Tags(val title: String, val artist: String, val album: String, val albumArtist: String, val genre: String, val year: String, val track: String)

    fun canWrite(): Boolean = android.os.Environment.isExternalStorageManager()

    suspend fun read(t: Track): Tags = withContext(Dispatchers.IO) {
        try {
            val tag = AudioFileIO.read(File(t.path)).tag
            if (tag == null) fallback(t) else Tags(
                tag.getFirst(FieldKey.TITLE).ifBlank { t.title },
                tag.getFirst(FieldKey.ARTIST),
                tag.getFirst(FieldKey.ALBUM),
                tag.getFirst(FieldKey.ALBUM_ARTIST),
                tag.getFirst(FieldKey.GENRE),
                tag.getFirst(FieldKey.YEAR),
                tag.getFirst(FieldKey.TRACK),
            )
        } catch (e: Throwable) {
            fallback(t)
        }
    }

    private fun fallback(t: Track) = Tags(t.title, t.artist, t.album, t.albumArtist, t.genre, if (t.year > 0) t.year.toString() else "", if (t.trackNo > 0) t.trackNo.toString() else "")

    /** Writes the tags into the file, then has Android re-read it. */
    suspend fun write(ctx: Context, t: Track, tags: Tags) = withContext(Dispatchers.IO) {
        val f = AudioFileIO.read(File(t.path))
        val tag = f.tagOrCreateAndSetDefault
        fun set(k: FieldKey, v: String) {
            if (v.isBlank()) runCatching { tag.deleteField(k) } else tag.setField(k, v.trim())
        }
        set(FieldKey.TITLE, tags.title)
        set(FieldKey.ARTIST, tags.artist)
        set(FieldKey.ALBUM, tags.album)
        set(FieldKey.ALBUM_ARTIST, tags.albumArtist)
        set(FieldKey.GENRE, tags.genre)
        set(FieldKey.YEAR, tags.year)
        set(FieldKey.TRACK, tags.track)
        AudioFileIO.write(f)
        MediaScannerConnection.scanFile(ctx, arrayOf(t.path), null) { _, _ -> android.os.Handler(android.os.Looper.getMainLooper()).post { Library.scanLocal() } }
    }
}

// ---------------- Playlists as .m3u files, and full backups ----------------

object Files {
    fun exportM3u(ctx: Context, uri: Uri, tracks: List<Track>) {
        val sb = StringBuilder("#EXTM3U\n")
        tracks.forEach { t ->
            sb.append("#EXTINF:${t.durationMs / 1000},${t.artist} - ${t.title}\n")
            sb.append(
                when (t.source) {
                    Source.LOCAL -> t.path
                    Source.JELLYFIN -> if (Server.kind == ServerKind.JELLYFIN) "${Settings.server.trimEnd('/')}/Audio/${t.id}/stream?static=true" else t.key
                    Source.PODCAST -> t.uri
                },
            ).append('\n')
        }
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(sb.toString().toByteArray()) }
    }

    /** Reads an .m3u/.m3u8 and matches its songs to your library. Returns (name, matched, missed). */
    fun importM3u(ctx: Context, uri: Uri): Triple<String, List<Track>, Int> {
        val text = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: return Triple("Imported", emptyList(), 0)
        val all = Library.local + Library.remote
        val byPath = Library.local.associateBy { it.path }
        val byFile = Library.local.associateBy { it.path.substringAfterLast('/').lowercase() }
        fun clean(s: String) = s.lowercase().replace(Regex("[^a-z0-9]"), "")
        val byName = all.groupBy { clean(it.artist.split(", ").first()) + "|" + clean(it.title) }
        val out = ArrayList<Track>()
        var missed = 0
        var info: String? = null
        for (raw in text.lines()) {
            val line = raw.trim().removePrefix("﻿")
            if (line.isEmpty() || line == "#EXTM3U") continue
            if (line.startsWith("#EXTINF", true)) { info = line.substringAfter(',', ""); continue }
            if (line.startsWith("#")) continue
            val jfId = Regex("""/Audio/([0-9a-fA-F]{32})/""").find(line)?.groupValues?.get(1)
            val match = (jfId?.let { Library.get("jf:$it") })
                ?: byPath[line]
                ?: byFile[line.substringAfterLast('/').substringAfterLast('\\').lowercase()]
                ?: info?.let { i ->
                    val a = i.substringBefore(" - ", "")
                    val t = i.substringAfter(" - ", i)
                    byName[clean(a.split(", ").first()) + "|" + clean(t)]?.firstOrNull()
                }
            if (match != null) out += match else missed++
            info = null
        }
        val name = (uri.lastPathSegment ?: "Imported").substringAfterLast('/').substringAfterLast(':').substringBeforeLast('.')
        return Triple(name, out, missed)
    }

    private val skipKeys = setOf("token", "q_keys", "q_index", "q_pos")

    /** Listening files that go in a backup: plays, imported history, and each user's taste log. */
    private val backupFiles = Regex("""^(plays\.log|imported_listens\.tsv|(s_[A-Za-z0-9]+_)?taste_[0-9a-z]+\.log)$""")

    private fun backupJson(): String {
        val o = JSONObject()
        Settings.prefs.all.forEach { (k, v) ->
            if (k in skipKeys) return@forEach
            val e = JSONObject()
            when (v) {
                is String -> e.put("t", "s").put("v", v)
                is Boolean -> e.put("t", "b").put("v", v)
                is Int -> e.put("t", "i").put("v", v)
                is Long -> e.put("t", "l").put("v", v)
                is Float -> e.put("t", "f").put("v", v.toDouble())
                else -> return@forEach
            }
            o.put(k, e)
        }
        val root = JSONObject().put("app", "Jellywave") // the first name (Jellywave, then Sonicwave, now Sonica), so every build can read every backup
            .put("version", 2).put("at", System.currentTimeMillis()).put("prefs", o)
        val files = JSONObject()
        Library.app.filesDir.listFiles()?.filter { it.isFile && backupFiles.matches(it.name) }?.forEach { files.put(it.name, it.readText()) }
        root.put("files", files)
        PlayLog.file().takeIf { it.exists() }?.let { root.put("plays", it.readText()) }
        return root.toString()
    }

    fun backup(ctx: Context, uri: Uri) {
        ctx.contentResolver.openOutputStream(uri, "wt")?.use { it.write(backupJson().toByteArray()) }
    }

    private fun autoDir() = File(Library.app.filesDir, "backups").apply { mkdirs() }

    /**
     * A backup on the phone once a day (the last 5 kept), so there's always one to go back to without having
     * saved one yourself. Call off the main thread.
     */
    fun autoBackup() {
        runCatching {
            val newest = lastBackup()
            if (newest != null && System.currentTimeMillis() - newest.lastModified() < 20 * 3600_000L) return
            if (Settings.prefs.all.isEmpty()) return
            val f = File(autoDir(), "backup-${java.text.SimpleDateFormat("yyyyMMdd-HHmm", java.util.Locale.US).format(java.util.Date())}.json")
            val tmp = File(f.path + ".tmp")
            tmp.writeText(backupJson())
            tmp.renameTo(f)
            autoDir().listFiles { x -> x.name.endsWith(".json") }?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
        }
    }

    /** The newest automatic backup, or null. */
    fun lastBackup(): File? = autoDir().listFiles { x -> x.name.endsWith(".json") }?.maxByOrNull { it.lastModified() }

    /** Restores the newest automatic backup. The app should be restarted afterwards. */
    fun restoreLast(): Int = restoreJson(lastBackup()?.readText() ?: throw IllegalStateException("There's no backup on this phone yet"))

    /** Restores settings, playlists, favorites and history. The app should be restarted afterwards. */
    fun restore(ctx: Context, uri: Uri): Int =
        restoreJson(ctx.contentResolver.openInputStream(uri)?.use { it.readBytes().toString(Charsets.UTF_8) } ?: "{}")

    private fun restoreJson(text: String): Int {
        val root = JSONObject(text)
        if (root.optString("app") !in setOf("Jellywave", "Sonicwave", "Sonica")) throw IllegalArgumentException("That isn't a Sonica backup")
        val o = root.getJSONObject("prefs")
        val e = Settings.prefs.edit()
        var n = 0
        o.keys().forEach { k ->
            val x = o.getJSONObject(k)
            when (x.getString("t")) {
                "s" -> e.putString(k, x.getString("v"))
                "b" -> e.putBoolean(k, x.getBoolean("v"))
                "i" -> e.putInt(k, x.getInt("v"))
                "l" -> e.putLong(k, x.getLong("v"))
                "f" -> e.putFloat(k, x.getDouble("v").toFloat())
            }
            n++
        }
        e.commit()
        root.optJSONObject("files")?.let { files ->
            files.keys().forEach { name -> if (backupFiles.matches(name)) File(Library.app.filesDir, name).writeText(files.getString(name)) }
        }
        if (root.optJSONObject("files")?.has("plays.log") != true) {
            root.optString("plays").takeIf { it.isNotEmpty() }?.let { PlayLog.file().writeText(it) }
        }
        return n
    }
}

// ---------------- Listening history, stats and Wrapped ----------------

object PlayLog {
    data class Play(val key: String, val at: Long, val ms: Long)

    /** This account's plays (the first account keeps the old file name). */
    fun file() = File(Library.app.filesDir, Servers.pk("plays.log"))

    fun add(t: Track, listenedMs: Long) {
        if (privateSession()) return
        runCatching { file().appendText("${t.key}|${System.currentTimeMillis() / 1000}|$listenedMs\n") }
    }

    fun all(): List<Play> = try {
        file().readLines().mapNotNull { l ->
            val p = l.split('|')
            if (p.size < 3) null else Play(p[0], p[1].toLongOrNull() ?: return@mapNotNull null, p[2].toLongOrNull() ?: 0L)
        }
    } catch (e: Exception) {
        emptyList()
    }

    data class Stats(
        val minutes: Long,
        val plays: Int,
        val topSongs: List<Pair<Track, Int>>,
        val topArtists: List<Pair<String, Int>>,
        val topAlbums: List<Pair<String, Int>>,
        val topGenres: List<Pair<String, Int>>,
        val byHour: IntArray,
        val artistCount: Int,
        val newArtists: Int,
        val busiestDay: String?,
    )

    /** period: 0 = last 7 days, 1 = last 30 days, 2 = this year, 3 = all time */
    fun stats(period: Int): Stats {
        val now = System.currentTimeMillis() / 1000
        val start = when (period) {
            0 -> now - 7 * 86400
            1 -> now - 30 * 86400
            2 -> Calendar.getInstance().apply { set(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0) }.timeInMillis / 1000
            else -> 0L
        }
        val all = all()
        val plays = all.filter { it.at >= start }
        val tracks = plays.mapNotNull { p -> Library.get(p.key)?.let { p to it } }
        fun <T> top(f: (Track) -> T?) = tracks.mapNotNull { f(it.second) }.groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.take(10).map { it.key to it.value }
        val byHour = IntArray(24)
        val cal = Calendar.getInstance()
        plays.forEach { cal.timeInMillis = it.at * 1000; byHour[cal.get(Calendar.HOUR_OF_DAY)]++ }
        val earlierArtists = all.filter { it.at < start }.mapNotNull { Library.get(it.key)?.artistOrAlbumArtist?.lowercase() }.toSet()
        val periodArtists = tracks.map { it.second.artistOrAlbumArtist.lowercase() }.toSet()
        val dayFmt = java.text.SimpleDateFormat("EEEE, MMM d", java.util.Locale.US)
        val busiest = plays.groupBy { it.at / 86400 }.maxByOrNull { e -> e.value.sumOf { it.ms } }?.let { dayFmt.format(java.util.Date(it.key * 86400 * 1000 + 43200_000)) }
        return Stats(
            minutes = plays.sumOf { it.ms } / 60000,
            plays = plays.size,
            topSongs = tracks.groupBy { it.second.key }.entries.sortedByDescending { it.value.size }.take(10).map { it.value.first().second to it.value.size },
            topArtists = top { it.artistOrAlbumArtist },
            topAlbums = top { it.album.takeUnless { a -> a.startsWith("Unknown") } },
            topGenres = top { it.genre.takeIf { g -> g.isNotBlank() } },
            byHour = byHour,
            artistCount = periodArtists.size,
            newArtists = (periodArtists - earlierArtists).size,
            busiestDay = busiest,
        )
    }
}

/** Remembers where you stopped in long things (audiobooks, podcasts, mixes over 20 minutes). */
object Resume {
    fun isLongForm(t: Track): Boolean = (t.source == Source.PODCAST && !RadioBrowser.isRadio(t)) || t.durationMs > 20 * 60_000L || Library.isAudiobook(t)

    fun save(key: String, posMs: Long, durMs: Long) {
        val e = Settings.prefs.edit()
        if (durMs > 0 && posMs > durMs - 30_000) e.remove(Servers.pk("resume_$key")).putBoolean(Servers.pk("finished_$key"), true)
        else if (posMs > 5_000) e.putLong(Servers.pk("resume_$key"), posMs)
        e.apply()
    }

    fun get(key: String): Long = Settings.prefs.getLong(Servers.pk("resume_$key"), 0L)
    fun finished(key: String): Boolean = Settings.prefs.getBoolean(Servers.pk("finished_$key"), false)
    fun progress(t: Track): Float = if (finished(t.key)) 1f else if (t.durationMs > 0) (get(t.key).toFloat() / t.durationMs).coerceIn(0f, 1f) else 0f
}

@Suppress("unused")
private fun keep(a: JSONArray) = a
