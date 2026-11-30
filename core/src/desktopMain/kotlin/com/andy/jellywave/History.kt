package com.andy.jellywave

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import com.andy.jellywave.mix.ImportBatch
import com.andy.jellywave.mix.ImportMatcher
import com.andy.jellywave.mix.Importers
import com.andy.jellywave.mix.Listen
import com.andy.jellywave.mix.ListenFile
import com.andy.jellywave.mix.ListenStats
import com.andy.jellywave.mix.Xlsx
import com.andy.jellywave.mix.mergeListens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.Calendar
import java.util.TimeZone
import java.util.zip.ZipInputStream

/**
 * Your whole listening history: plays in Sonicwave (PlayLog) plus history imported from other services (shared
 * importers in shared/common Imports.kt), for Stats, Wrapped, the daylist and mixes.
 */
object History {
    private fun file() = File(Library.app.filesDir, Servers.pk("imported_listens.tsv"))

    /** Another account is active: its own imported history is read next time. */
    fun accountChanged() { imported = null }

    @Volatile private var imported: List<Listen>? = null

    fun imported(): List<Listen> = imported ?: runCatching { ListenFile.read(file().readText()) }.getOrDefault(emptyList()).also { imported = it }

    /** Plays in Sonicwave, as listens. */
    private fun local(): List<Listen> = PlayLog.all().mapNotNull { p ->
        val t = Library.get(p.key) ?: return@mapNotNull null
        Listen(p.at, p.ms, t.artistOrAlbumArtist, t.title, t.album.takeUnless { it.startsWith("Unknown") }.orEmpty(), t.genre, t.key, "jellywave")
    }

    /** Everything, oldest first. */
    fun all(): List<Listen> = (local() + imported()).sortedBy { it.at }

    fun offsetSec(): Int = TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000

    /** period: 0 = 7 days, 1 = 30 days, 2 = this year, 3 = last year, 4 = all time. */
    fun stats(period: Int): ListenStats.Stats {
        val now = System.currentTimeMillis() / 1000
        val year = Calendar.getInstance().apply { set(Calendar.DAY_OF_YEAR, 1); set(Calendar.HOUR_OF_DAY, 0); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0) }.timeInMillis / 1000
        val lastYear = Calendar.getInstance().apply { timeInMillis = year * 1000; add(Calendar.YEAR, -1) }.timeInMillis / 1000
        val (from, to) = when (period) {
            0 -> now - 7 * 86400 to now + 1
            1 -> now - 30 * 86400 to now + 1
            2 -> year to now + 1
            3 -> lastYear to year
            else -> 0L to now + 1
        }
        return ListenStats.compute(all(), from, to, offsetSec())
    }

    /** What an import found, before anything is saved. */
    class Preview(val batch: ImportBatch, val result: ImportMatcher.Result) {
        /** Where it came from, when the plays don't say (Spotify sign-in has playlists and likes but no plays). */
        var from: String? = null
        val sources: Map<String, Int> get() = batch.listens.groupingBy { it.source }.eachCount()
    }

    fun preview(batch: ImportBatch): Preview = Preview(batch, ImportMatcher(SmartMixes.songs(Library.visible(), PlayLog.all())).match(batch))

    /** Saves imported plays (a file imported twice counts once) and adds matched ones to play counts. */
    fun save(p: Preview): Int {
        val before = imported()
        val merged = mergeListens(before, p.result.listens)
        val added = merged.size - before.size
        file().writeText(ListenFile.write(merged))
        imported = merged
        val newOnes = merged.drop(before.size)
        val counts = newOnes.mapNotNull { it.key }.groupingBy { it }.eachCount()
        if (counts.isNotEmpty()) Library.addPlayCounts(counts)
        return added
    }

    /** Makes your playlists from the import (only the songs that are in your library). */
    fun savePlaylists(p: Preview, source: String): Int {
        p.result.playlists.forEach { (name, keys) -> Library.createPlaylist("$name ($source)", keys) }
        return p.result.playlists.size
    }

    fun forgetImported() {
        file().delete()
        imported = emptyList()
    }

    // ---------- Reading files ----------

    private fun displayName(ctx: Context, uri: Uri): String =
        runCatching { ctx.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c -> if (c.moveToFirst()) c.getString(0) else null } }.getOrNull()
            ?: uri.lastPathSegment?.substringAfterLast('/') ?: "file"

    /** Reads picked files: JSON, CSV, spreadsheets (.xlsx) and .zip downloads with those inside. */
    suspend fun readFiles(ctx: Context, uris: List<Uri>): ImportBatch = withContext(Dispatchers.IO) {
        var batch = ImportBatch()
        for (uri in uris) {
            val name = displayName(ctx, uri)
            val bytes = ctx.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: continue
            batch += readBytes(name, bytes)
        }
        batch
    }

    private fun readBytes(name: String, bytes: ByteArray): ImportBatch {
        val lower = name.lowercase()
        return when {
            lower.endsWith(".xlsx") -> readXlsx(name, bytes)
            lower.endsWith(".zip") || (bytes.size > 4 && bytes[0] == 'P'.code.toByte() && bytes[1] == 'K'.code.toByte()) -> {
                var b = ImportBatch()
                ZipInputStream(bytes.inputStream()).use { z ->
                    while (true) {
                        val e = z.nextEntry ?: break
                        val n = e.name.lowercase()
                        if (e.isDirectory || n.contains("__macosx")) continue
                        // Only files that can hold music history; Takeout zips are full of other things.
                        val useful = n.endsWith(".json") && (n.contains("stream") || n.contains("library") || n.contains("playlist") || n.contains("watch-history") || n.contains("listens")) ||
                            n.endsWith(".csv") && (n.contains("play") || n.contains("music") || n.contains("song") || n.contains("track")) ||
                            n.endsWith(".xlsx")
                        if (!useful) continue
                        val data = z.readBytes()
                        b += readBytes(e.name, data)
                    }
                }
                if (b.isEmpty && b.notes.isEmpty()) ImportBatch(notes = listOf("$name: no music history inside")) else b
            }
            else -> Importers.read(name, bytes.toString(Charsets.UTF_8))
        }
    }

    private fun readXlsx(name: String, bytes: ByteArray): ImportBatch {
        val files = HashMap<String, String>()
        ZipInputStream(bytes.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (e.name == "xl/sharedStrings.xml" || e.name.startsWith("xl/worksheets/sheet")) files[e.name] = z.readBytes().toString(Charsets.UTF_8)
            }
        }
        val strings = Xlsx.sharedStrings(files["xl/sharedStrings.xml"].orEmpty())
        var b = ImportBatch()
        files.keys.filter { it.startsWith("xl/worksheets/sheet") }.sorted().forEach { sheet ->
            val r = Importers.readTable(name, Xlsx.rows(files.getValue(sheet), strings))
            // Spreadsheets have other sheets (account info...): keep only the ones with songs.
            if (!r.isEmpty) b += r.copy(notes = emptyList())
        }
        return if (b.isEmpty) ImportBatch(notes = listOf("$name: no listening history in this spreadsheet")) else b
    }

    // ---------- Accounts ----------

    private fun get(url: String): String = Server.http.newCall(Request.Builder().url(url).header("User-Agent", "Sonicwave/0.2").build()).execute().use { r ->
        if (r.code == 404) throw IOException("That user wasn't found")
        if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
        r.body?.string().orEmpty()
    }

    /** Every scrobble of a Last.fm user (needs a free Last.fm API key). [progress] gets (page, pages). */
    suspend fun lastFm(user: String, apiKey: String, progress: (Int, Int) -> Unit): ImportBatch = withContext(Dispatchers.IO) {
        val out = ArrayList<Listen>()
        var page = 1
        var pages = 1
        while (page <= pages) {
            val (ls, total) = Importers.lastFmPage(get("https://ws.audioscrobbler.com/2.0/?method=user.getrecenttracks&user=${Uri.encode(user)}&api_key=${Uri.encode(apiKey)}&format=json&limit=200&page=$page"))
            out += ls
            pages = total.coerceAtLeast(1)
            withContext(Dispatchers.Main) { progress(page, pages) }
            page++
        }
        ImportBatch(out)
    }

    /** Every listen of a ListenBrainz user (public, no key needed). */
    suspend fun listenBrainz(user: String, progress: (Int) -> Unit): ImportBatch = withContext(Dispatchers.IO) {
        val out = ArrayList<Listen>()
        var maxTs = Long.MAX_VALUE
        while (true) {
            val url = "https://api.listenbrainz.org/1/user/${Uri.encode(user)}/listens?count=1000" + if (maxTs != Long.MAX_VALUE) "&max_ts=$maxTs" else ""
            val page = Importers.read("listens.json", get(url)).listens
            if (page.isEmpty()) break
            out += page
            withContext(Dispatchers.Main) { progress(out.size) }
            val oldest = page.minOf { it.at }
            if (oldest >= maxTs) break
            maxTs = oldest
        }
        ImportBatch(out)
    }

    /** Your history on the active media server: Plex keeps every play; Jellyfin and Emby keep play counts. */
    suspend fun fromServer(): ImportBatch = withContext(Dispatchers.IO) {
        val listens = Server.api.playHistory()
        // Plays Sonicwave already counted itself aren't added again.
        val mine = PlayLog.all().groupingBy { it.key }.eachCount().toMutableMap()
        val fresh = listens.filter { l ->
            val k = l.key ?: return@filter true
            val left = mine[k] ?: 0
            if (left > 0) { mine[k] = left - 1; false } else true
        }
        ImportBatch(fresh)
    }
}
