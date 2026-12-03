package com.andy.jellywave

import com.andy.jellywave.mix.Daylist
import com.andy.jellywave.mix.MixPlay
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.PromptMix
import com.andy.jellywave.mix.Sonic
import com.andy.jellywave.mix.SoundMap
import org.json.JSONArray
import org.json.JSONObject
import com.andy.jellywave.ui.UiState
import kotlinx.coroutines.launch
import java.util.Calendar
import java.util.TimeZone

/** Connects the shared Daylist and sentence playlists (shared/common SmartMix.kt) to the Android library. */
object SmartMixes {
    /** A song's own tags (split properly, ";" lists too) plus the familiar genres it was filed under (Genres). */
    private fun genresOf(t: Track, families: Map<String, Set<String>>) =
        com.andy.jellywave.mix.GenreFamilies.splitTags(t.genres.ifEmpty { t.genre }).let { tags -> if (tags.size > 6) emptyList() else tags } +
            families[t.key].orEmpty()

    /** The library as the shared playlist makers see it, with plays, favorites and measurements. */
    fun songs(tracks: List<Track>, history: List<PlayLog.Play>, withTaste: Boolean = true): List<MixSong> {
        val make = songMaker(tracks, history, withTaste)
        return tracks.map(make)
    }

    /** [songs], with [breathe] called as it goes (on the web it lets the page draw: see Mixes). */
    suspend fun songs(tracks: List<Track>, history: List<PlayLog.Play>, withTaste: Boolean = true, breathe: suspend () -> Unit): List<MixSong> {
        val make = songMaker(tracks, history, withTaste)
        val out = ArrayList<MixSong>(tracks.size)
        for (i in tracks.indices) {
            out += make(tracks[i])
            if (i and 255 == 255) breathe()
        }
        return out
    }

    private fun songMaker(tracks: List<Track>, history: List<PlayLog.Play>, withTaste: Boolean): (Track) -> MixSong {
        val last = HashMap<String, Long>()
        history.forEach { p -> if (p.at > (last[p.key] ?: 0L)) last[p.key] = p.at }
        val counts = Library.playCounts
        val families = Genres.of(tracks)
        val taste = YourTaste.model
        return { t ->
            val f = Analysis.get(t.key)
            MixSong(
                key = t.key, title = t.title, artist = t.artist, albumArtist = t.albumArtist, album = t.album,
                genres = genresOf(t, families), year = t.year, durationMs = t.durationMs, addedAt = t.addedAt,
                bpm = f?.bpm ?: 0, energy = f?.energy ?: -1f,
                plays = counts[t.key] ?: 0, favorite = Library.isFavorite(t), lastPlayedAt = last[t.key] ?: 0L,
            ).let { m -> if (withTaste && !taste.isEmpty()) m.copy(taste = taste.score(m, families[t.key].orEmpty())) else m }
        }
    }

    fun daylist(tracks: List<Track>): Mix? {
        val history = PlayLog.all()
        return daylistOf(tracks, history, songs(tracks, history))
    }

    /** [daylist], with [breathe] called as it goes (see [songs]). */
    suspend fun daylist(tracks: List<Track>, breathe: suspend () -> Unit): Mix? {
        val history = PlayLog.all()
        val songs = songs(tracks, history, breathe = breathe)
        breathe()
        return daylistOf(tracks, history, songs)
    }

    private fun daylistOf(tracks: List<Track>, history: List<PlayLog.Play>, songs: List<MixSong>): Mix? {
        val c = Calendar.getInstance()
        val dow = ((c.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1 // Monday = 1
        val r = Daylist.build(
            songs, history.map { MixPlay(it.key, it.at) }, dow, c.get(Calendar.HOUR_OF_DAY),
            TimeZone.getDefault().getOffset(System.currentTimeMillis()) / 1000, c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR),
        ) ?: return null
        val byKey = tracks.associateBy { it.key }
        val (c1, c2) = when (r.part) {
            Daylist.Part.LATE_NIGHT -> 0xFF0F2027 to 0xFF2C5364
            Daylist.Part.EARLY_MORNING -> 0xFFFFB88C to 0xFFDE6262
            Daylist.Part.MORNING -> 0xFFF7971E to 0xFFFFD200
            Daylist.Part.AFTERNOON -> 0xFF56CCF2 to 0xFF2F80ED
            Daylist.Part.EVENING -> 0xFFEE0979 to 0xFFFF6A00
            Daylist.Part.NIGHT -> 0xFF41295A to 0xFF2F0743
        }
        return Mix("daylist", "daylist", "daylist • ${r.title}", r.subtitle, c1, c2, r.keys.mapNotNull { byKey[it] })
    }

    /**
     * A playlist from a sentence: what was understood (with "closest" when nothing really fit), and the songs.
     * With the sound map, the PC hears the sentence and songs are matched by how they sound. Blocking.
     */
    fun prompt(text: String, seed: Int): Pair<PromptMix.Query, List<Track>> {
        val tracks = Library.visible()
        val families = Genres.of(tracks)
        val genres = tracks.flatMap { genresOf(it, families) }.toSet()
        val artists = tracks.flatMap { listOf(it.artistOrAlbumArtist) + it.artist.split(", ") }.toSet()
        val q = PromptMix.parse(text, genres, artists)
        val sound = Sound.map?.let { m ->
            val (main, excl) = PromptMix.captions(text, q)
            val vecs = Sound.textVectors(main + excl)
            PromptMix.SoundInput(m, vecs?.take(main.size)?.let { SoundMap.average(it) }, vecs?.drop(main.size).orEmpty())
        }
        val r = PromptMix.make(q, songs(tracks, PlayLog.all()), System.currentTimeMillis() / 1000, seed, sound)
        val byKey = tracks.associateBy { it.key }
        val shown = q.copy(closest = !r.exact, heard = r.heard)
        val nope = YourTaste.disliked
        val list = r.keys.mapNotNull { byKey[it] }.filter { it.key !in nope }
        PromptHistory.add(text, shown.summary, list)
        return shown to list
    }

    /** Sonic radio: songs that sound like [seeds] (the last ones count most), or empty without the sound map. */
    fun sonicRadio(seeds: List<Track>, avoid: Set<String>, size: Int = 40): List<Track> {
        val m = Sound.map ?: return emptyList()
        val tracks = Library.visible()
        val recent = PlayLog.all().takeLast(150).map { it.key }.toSet()
        val keys = Sonic.radio(m, songs(tracks, emptyList()), seeds.map { it.key }, avoid + recent, size, kotlin.random.Random.nextInt())
        val byKey = tracks.associateBy { it.key }
        return keys.mapNotNull { byKey[it] }
    }

    /** Sonic Adventure: a path of songs from [from] to [to], each a small step from the last. */
    fun adventure(from: Track, to: Track): List<Track> {
        val m = Sound.map ?: return emptyList()
        val tracks = Library.visible()
        val keys = Sonic.adventure(m, songs(tracks, emptyList()), from.key, to.key)
        val byKey = tracks.associateBy { it.key }
        return keys.mapNotNull { byKey[it] }
    }
}

/**
 * The sentences you've made playlists from, newest first (30 kept), with what was understood and the first songs.
 * Kept on the phone and in your Sonicwave settings on the server, so they can be looked at to make the playlist
 * maker smarter.
 */
object PromptHistory {
    data class Entry(val text: String, val at: Long, val summary: String, val count: Int, val first: List<String>)

    fun all(): List<Entry> = runCatching {
        val a = JSONArray(Settings.prefs.getString(Servers.pk("prompt_history"), "[]"))
        (0 until a.length()).map { a.getJSONObject(it) }.map { o ->
            Entry(o.str("t"), o.optLong("at"), o.str("s"), o.optInt("n"), o.optJSONArray("f")?.let { f -> (0 until f.length()).map { f.optString(it) } }.orEmpty())
        }
    }.getOrDefault(emptyList())

    fun add(text: String, summary: String, songs: List<Track>) {
        val e = Entry(text.trim(), System.currentTimeMillis() / 1000, summary, songs.size, songs.take(8).map { "${it.artist} - ${it.title}" })
        val list = (listOf(e) + all().filter { !it.text.equals(e.text, true) }).take(30)
        val a = JSONArray()
        list.forEach { x -> a.put(JSONObject().put("t", x.text).put("at", x.at).put("s", x.summary).put("n", x.count).put("f", JSONArray(x.first))) }
        val json = a.toString()
        Settings.prefs.edit().putString(Servers.pk("prompt_history"), json).apply()
        if (Server.signedIn && !Settings.offline) UiState.scope.launch { runCatching { Server.api.setServerPref("jellywavePrompts", json) } }
    }

}
