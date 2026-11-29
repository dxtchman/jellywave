package com.andy.jellywave

import org.json.JSONArray
import java.io.File
import java.text.Normalizer

/**
 * Jellyfin names songs by where their file is. When files move (Lidarr renaming the library, say), every song
 * comes back from the next sync with a new id, and everything Jellywave kept by the old ids would be orphaned.
 * This matches each song that disappeared to its new copy (same title, artist, album, disc and track, or the
 * same title and artist at the same length) and moves it all across: your playlists, downloads, play history
 * and counts, favorites, the saved queue, resume spots, unsent plays, saved lyrics, waveforms and analysis.
 *
 * Songs that vanish without a match yet (a sync in the middle of a server rescan) are remembered and tried again
 * on later syncs for a month.
 */
object IdMigration {
    private val notLetters = Regex("[^\\p{L}\\p{N}]")
    private const val KEEP_MS = 30L * 24 * 3600 * 1000
    private fun limboFile() = File(Library.app.filesDir, "id_limbo.json")

    /** Pure matching, for tests: old track id -> new track id. */
    fun match(gone: List<Track>, now: List<Track>): Map<String, String> {
        // One compiled pattern and one answer per distinct string: this runs over the whole library on every sync.
        val seen = HashMap<String, String>()
        fun n(s: String) = seen.getOrPut(s) { Normalizer.normalize(s, Normalizer.Form.NFKD).lowercase().replace(notLetters, "") }
        fun who(t: Track) = n(t.albumArtist.ifBlank { t.artist })
        val exact = now.groupBy { "${n(it.title)}|${who(it)}|${n(it.album)}|${it.discNo}|${it.trackNo}" }
        val loose = now.groupBy { "${n(it.title)}|${n(it.artist)}" }
        val taken = HashSet<String>()
        val out = HashMap<String, String>()
        for (o in gone) {
            val c1 = exact["${n(o.title)}|${who(o)}|${n(o.album)}|${o.discNo}|${o.trackNo}"].orEmpty()
            val c2 = loose["${n(o.title)}|${n(o.artist)}"].orEmpty()
            val pick = (c1.ifEmpty { c2 })
                .filter { it.id !in taken && (o.durationMs <= 0 || it.durationMs <= 0 || kotlin.math.abs(it.durationMs - o.durationMs) <= 3000) }
                .minByOrNull { kotlin.math.abs(it.durationMs - o.durationMs) }
            if (pick != null) {
                out[o.id] = pick.id
                taken += pick.id
            }
        }
        return out
    }

    /**
     * Called by a sync with the songs it had before and the ones it got. Returns how many songs were carried
     * over. Safe to call on every sync.
     */
    suspend fun run(before: List<Track>, after: List<Track>, serverFavorites: MutableSet<String>): Int {
        val p = Server.kind.keyPrefix
        val nowIds = after.mapTo(HashSet()) { it.id }
        val limbo = readLimbo().filter { it.second > System.currentTimeMillis() - KEEP_MS }
        val gone = (before.filter { it.source == Source.JELLYFIN && it.id !in nowIds } +
            limbo.map { it.first }.filter { it.id !in nowIds }).distinctBy { it.id }
        if (gone.isEmpty()) {
            if (limbo.isNotEmpty()) writeLimbo(emptyList())
            return 0
        }
        val ids = match(gone, after)
        // Unmatched ones wait for a later sync (the server may still be adding them back).
        val since = limbo.associate { it.first.id to it.second }
        writeLimbo(gone.filter { it.id !in ids }.map { it to (since[it.id] ?: System.currentTimeMillis()) })
        if (ids.isEmpty()) return 0
        val keys = ids.entries.associate { (o, n) -> "$p:$o" to "$p:$n" }
        val wasFav = gone.filter { it.id in Library.jfFavorites } // before the ids below are swapped

        Library.remapKeys(keys, ids)
        Downloads.remap(ids)
        Lyrics.remap(keys)
        Analysis.remap(keys)
        Waveforms.remap(keys, after.associate { it.key to it.durationMs })
        remapPlayLog(keys)
        remapPrefs(keys, ids)

        // Favorites: the server usually brings them back by itself; any it didn't are set again on the new copy.
        for (o in wasFav) {
            val n = ids[o.id] ?: continue
            if (n !in serverFavorites) {
                runCatching { Server.api.setFavorite(n, true) }.onSuccess { serverFavorites += n }
            }
        }
        return ids.size
    }

    /**
     * The server's own list of moved songs (old id -> new id, published with the song analysis), for when the
     * phone already synced the new ids before it could match them itself. Applied once per list.
     */
    fun applyServerMap(moved: Map<String, String>, now: List<Track>): Int {
        val p = Server.kind.keyPrefix
        if (moved.isEmpty()) return 0
        val stamp = moved.size.toString() + ":" + moved.entries.sumOf { (it.key + it.value).hashCode().toLong() }
        if (Settings.prefs.getString("id_moved_applied", "") == stamp) return 0
        val nowIds = now.mapTo(HashSet()) { it.id }
        val ids = moved.filter { (o, n) -> o !in nowIds && n in nowIds }
        if (ids.isNotEmpty()) {
            val keys = ids.entries.associate { (o, n) -> "$p:$o" to "$p:$n" }
            Library.remapKeys(keys, ids)
            Downloads.remap(ids)
            Lyrics.remap(keys)
            Analysis.remap(keys)
            Waveforms.remap(keys, now.associate { it.key to it.durationMs })
            remapPlayLog(keys)
            remapPrefs(keys, ids)
        }
        Settings.prefs.edit().putString("id_moved_applied", stamp).apply()
        return ids.size
    }

    private fun remapPlayLog(keys: Map<String, String>) {
        val f = File(Library.app.filesDir, "plays.log")
        if (!f.exists()) return
        runCatching {
            val lines = f.readLines().map { l ->
                val k = l.substringBefore('|')
                keys[k]?.let { it + l.substring(k.length) } ?: l
            }
            val tmp = File(f.path + ".tmp")
            tmp.writeText(lines.joinToString("\n", postfix = if (lines.isEmpty()) "" else "\n"))
            tmp.renameTo(f)
        }
    }

    private fun remapPrefs(keys: Map<String, String>, ids: Map<String, String>) {
        val p = Settings.prefs
        val e = p.edit()
        // Saved queue.
        val q = p.getString("q_keys", "").orEmpty()
        if (q.isNotEmpty()) e.putString("q_keys", q.split('\n').joinToString("\n") { keys[it] ?: it })
        // Plays made offline, not sent to Jellyfin yet ("itemId|time").
        val pending = p.getString(Servers.pk("pending_plays"), "").orEmpty()
        if (pending.isNotEmpty()) {
            e.putString(Servers.pk("pending_plays"), pending.split('\n').joinToString("\n") { l -> ids[l.substringBefore('|')]?.let { it + "|" + l.substringAfter('|') } ?: l })
        }
        // Resume spots in long tracks.
        for ((o, n) in keys) {
            if (p.contains("resume_$o")) e.putLong("resume_$n", p.getLong("resume_$o", 0L)).remove("resume_$o")
            if (p.contains("finished_$o")) e.putBoolean("finished_$n", true).remove("finished_$o")
        }
        e.apply()
    }

    private fun readLimbo(): List<Pair<Track, Long>> = runCatching {
        val a = JSONArray(limboFile().readText())
        (0 until a.length()).mapNotNull { i ->
            val o = a.getJSONObject(i)
            val t = runCatching { Track.fromJson(o.getJSONObject("t")) }.getOrNull() ?: return@mapNotNull null
            t to o.getLong("since")
        }
    }.getOrDefault(emptyList())

    private fun writeLimbo(list: List<Pair<Track, Long>>) {
        runCatching {
            if (list.isEmpty()) { limboFile().delete(); return }
            val a = JSONArray()
            list.forEach { (t, since) -> a.put(org.json.JSONObject().put("t", t.toJson()).put("since", since)) }
            limboFile().writeText(a.toString())
        }
    }
}
