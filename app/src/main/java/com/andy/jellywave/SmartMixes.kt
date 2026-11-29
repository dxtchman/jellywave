package com.andy.jellywave

import com.andy.jellywave.mix.Daylist
import com.andy.jellywave.mix.MixPlay
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.PromptMix
import java.util.Calendar
import java.util.TimeZone

/** Connects the shared Daylist and sentence playlists (shared/common SmartMix.kt) to the Android library. */
object SmartMixes {
    private fun genresOf(t: Track) = t.genres.ifEmpty { t.genre }.split('|').map { it.trim() }.filter { it.isNotEmpty() }

    /** The library as the shared playlist makers see it, with plays, favorites and measurements. */
    fun songs(tracks: List<Track>, history: List<PlayLog.Play>): List<MixSong> {
        val last = HashMap<String, Long>()
        history.forEach { p -> if (p.at > (last[p.key] ?: 0L)) last[p.key] = p.at }
        val counts = Library.playCounts
        return tracks.map { t ->
            val f = Analysis.get(t.key)
            MixSong(
                key = t.key, title = t.title, artist = t.artist, albumArtist = t.albumArtist, album = t.album,
                genres = genresOf(t), year = t.year, durationMs = t.durationMs, addedAt = t.addedAt,
                bpm = f?.bpm ?: 0, energy = f?.energy ?: -1f,
                plays = counts[t.key] ?: 0, favorite = Library.isFavorite(t), lastPlayedAt = last[t.key] ?: 0L,
            )
        }
    }

    fun daylist(tracks: List<Track>): Mix? {
        val history = PlayLog.all()
        val c = Calendar.getInstance()
        val dow = ((c.get(Calendar.DAY_OF_WEEK) + 5) % 7) + 1 // Monday = 1
        val r = Daylist.build(
            songs(tracks, history), history.map { MixPlay(it.key, it.at) }, dow, c.get(Calendar.HOUR_OF_DAY),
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

    /** A playlist from a sentence: what was understood (with "closest" when nothing really fit), and the songs. */
    fun prompt(text: String, seed: Int): Pair<PromptMix.Query, List<Track>> {
        val tracks = Library.visible()
        val genres = tracks.flatMap { genresOf(it) }.toSet()
        val artists = tracks.flatMap { listOf(it.artistOrAlbumArtist) + it.artist.split(", ") }.toSet()
        val q = PromptMix.parse(text, genres, artists)
        val r = PromptMix.make(q, songs(tracks, PlayLog.all()), System.currentTimeMillis() / 1000, seed)
        val byKey = tracks.associateBy { it.key }
        val shown = if (r.exact) q else q.copy(closest = true)
        return shown to r.keys.mapNotNull { byKey[it] }
    }
}
