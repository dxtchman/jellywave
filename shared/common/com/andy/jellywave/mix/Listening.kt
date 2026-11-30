package com.andy.jellywave.mix

import kotlin.math.max

/**
 * One time a song was listened to: from Sonicwave itself or imported from another service. [key] is the song in
 * your library when it's there; imported songs you don't own still count (by artist and title).
 */
data class Listen(
    val at: Long,
    val ms: Long,
    val artist: String,
    val title: String,
    val album: String = "",
    val genre: String = "",
    val key: String? = null,
    /** "jellywave", "spotify", "youtube", "apple", "deezer", "lastfm", "listenbrainz", "plex", "jellyfin"... */
    val source: String = "jellywave",
) {
    /** The same song across sources: by library key, else by normalized artist and title. */
    val songId: String get() = key ?: (SongMatch.artistKey(artist) + "|" + SongMatch.titleKey(title))
}

/** Stats and Wrapped from listens, shared by every app. Times are seconds since 1970; [utcOffsetSec] is local time. */
object ListenStats {
    data class Ranked(val name: String, val sub: String, val plays: Int, val minutes: Long, val key: String? = null)

    data class Stats(
        val minutes: Long,
        val plays: Int,
        val topSongs: List<Ranked>,
        val topArtists: List<Ranked>,
        val topAlbums: List<Ranked>,
        val topGenres: List<Ranked>,
        val byHour: IntArray,
        /** Monday = 0. */
        val byWeekday: IntArray,
        val artistCount: Int,
        val songCount: Int,
        val newArtists: Int,
        /** Days since 1970 (local) of the day with the most minutes, or -1. */
        val busiestDay: Long,
        val busiestDayMinutes: Long,
        val longestStreak: Int,
        val peakHour: Int,
        val personality: Personality,
        /** Plays per source ("spotify" to 12000...). */
        val sources: Map<String, Int>,
        val firstListen: Listen?,
    )

    data class Personality(val name: String, val line: String)

    private fun day(at: Long, off: Int) = (at + off).floorDiv(86400L)

    fun compute(all: List<Listen>, fromSec: Long, toSec: Long, utcOffsetSec: Int): Stats {
        val plays = all.filter { it.at in fromSec until toSec }.sortedBy { it.at }
        val before = all.asSequence().filter { it.at < fromSec }.map { SongMatch.artistKey(it.artist) }.toHashSet()

        fun <K> rank(keyOf: (Listen) -> K?, name: (K, List<Listen>) -> Pair<String, String>, keyField: (List<Listen>) -> String? = { null }): List<Ranked> =
            plays.mapNotNull { p -> keyOf(p)?.let { it to p } }.groupBy({ it.first }, { it.second })
                .map { (k, ls) -> val (n, s) = name(k, ls); Ranked(n, s, ls.size, ls.sumOf { it.ms } / 60000, keyField(ls)) }
                .sortedWith(compareByDescending<Ranked> { it.plays }.thenByDescending { it.minutes }).take(10)

        val topSongs = rank({ it.songId }, { _, ls -> ls.first().title to ls.first().artist }, { ls -> ls.firstNotNullOfOrNull { it.key } })
        val topArtists = rank({ SongMatch.artistKey(it.artist).ifEmpty { null } }, { _, ls -> ls.groupingBy { it.artist }.eachCount().maxBy { it.value }.key to "" })
        val topAlbums = rank({ p -> p.album.takeIf { it.isNotBlank() && !it.startsWith("Unknown") }?.let { norm(it) + "|" + SongMatch.artistKey(p.artist) } },
            { _, ls -> ls.first().album to ls.first().artist })
        val topGenres = rank({ p -> p.genre.takeIf { it.isNotBlank() }?.let { norm(it) } }, { _, ls -> ls.groupingBy { it.genre }.eachCount().maxBy { it.value }.key to "" })

        val byHour = IntArray(24)
        val byWeekday = IntArray(7)
        plays.forEach {
            val local = it.at + utcOffsetSec
            byHour[(local.mod(86400L) / 3600).toInt()]++
            // 1970-01-01 was a Thursday (3 when Monday is 0).
            byWeekday[(day(it.at, utcOffsetSec) + 3).mod(7L).toInt()]++
        }
        val minutesByDay = plays.groupBy { day(it.at, utcOffsetSec) }.mapValues { e -> e.value.sumOf { it.ms } / 60000 }
        val busiest = minutesByDay.maxByOrNull { it.value }
        val days = minutesByDay.keys.sorted()
        var streak = 0
        var run = 0
        var prev = Long.MIN_VALUE
        for (d in days) { run = if (d == prev + 1) run + 1 else 1; streak = max(streak, run); prev = d }

        val artists = plays.map { SongMatch.artistKey(it.artist) }.filter { it.isNotEmpty() }.toSet()
        val newArtists = if (before.isEmpty()) 0 else (artists - before).size
        val peak = byHour.indices.maxByOrNull { byHour[it] } ?: 0
        val stats = Stats(
            minutes = plays.sumOf { it.ms } / 60000,
            plays = plays.size,
            topSongs = topSongs, topArtists = topArtists, topAlbums = topAlbums, topGenres = topGenres,
            byHour = byHour, byWeekday = byWeekday,
            artistCount = artists.size,
            songCount = plays.map { it.songId }.toSet().size,
            newArtists = newArtists,
            busiestDay = busiest?.key ?: -1, busiestDayMinutes = busiest?.value ?: 0,
            longestStreak = streak, peakHour = peak,
            personality = Personality("", ""),
            sources = plays.groupingBy { it.source }.eachCount(),
            firstListen = plays.firstOrNull(),
        )
        return stats.copy(personality = personality(stats))
    }

    /** A fun label for how you listen, like Wrapped's listening personality. */
    fun personality(s: Stats): Personality {
        if (s.plays < 10) return Personality("Just getting started", "Keep listening and your personality will show")
        val total = s.plays.toDouble()
        val night = (listOf(22, 23, 0, 1, 2, 3, 4).sumOf { s.byHour[it] }) / total
        val morning = ((5..9).sumOf { s.byHour[it] }) / total
        val weekend = (s.byWeekday[5] + s.byWeekday[6]) / total
        val topArtistShare = (s.topArtists.firstOrNull()?.plays ?: 0) / total
        val topSong = s.topSongs.firstOrNull()
        val explorer = s.artistCount > 0 && s.newArtists.toDouble() / s.artistCount >= 0.4
        return when {
            topSong != null && topSong.plays >= 30 && topSong.plays / total >= 0.03 -> Personality("The Repeater", "Once you love a song, you really love it")
            topArtistShare >= 0.2 -> Personality("The Loyalist", "${s.topArtists.first().name} can count on you")
            night >= 0.35 -> Personality("The Night Owl", "Your music comes alive after dark")
            morning >= 0.3 -> Personality("The Early Bird", "You start the day with a soundtrack")
            explorer -> Personality("The Explorer", "Always chasing new sounds: ${s.newArtists} new artists")
            weekend >= 0.45 -> Personality("The Weekender", "Saturdays and Sundays are for music")
            s.artistCount >= 200 -> Personality("The Collector", "${s.artistCount} artists and counting")
            else -> Personality("The All-Rounder", "A bit of everything, all day long")
        }
    }
}

/** Matching songs from other services to your library by artist and title. */
object SongMatch {
    private val noise = Regex("""\s*[(\[](feat\.?|ft\.?|featuring|with|prod\.?|remaster(ed)?|\d{4} remaster(ed)?|remastered \d{4}|live|explicit|clean|bonus track|single version|radio edit|mono|stereo)[^)\]]*[)\]]""", RegexOption.IGNORE_CASE)
    private val dashNoise = Regex("""\s+-\s+(\d{4} )?(remaster(ed)?|live|single version|radio edit|mono|stereo|bonus track)( \d{4})?.*$""", RegexOption.IGNORE_CASE)

    fun titleKey(title: String): String = norm(title.replace(noise, "").replace(dashNoise, "")).replace(" ", "")

    /** The main artist: the first of several ("A, B", "A & B", "A feat. B"), without "The". */
    fun artistKey(artist: String): String {
        val first = artist.split(", ", " & ", " feat. ", " feat ", " ft. ", " x ", " X ", "; ", " / ", " and ").first()
        return norm(first).removePrefix("the ").replace(" ", "")
    }

    /** Finds library songs by artist and title. */
    class Index(songs: List<MixSong>) {
        private val byBoth = HashMap<String, String>()
        private val byTitle = HashMap<String, MutableList<MixSong>>()

        init {
            for (s in songs) {
                val t = titleKey(s.title)
                if (t.isEmpty()) continue
                for (a in (listOf(s.artist, s.albumArtist) + s.artist.split(", ")).map { artistKey(it) }.filter { it.isNotEmpty() }.distinct()) {
                    byBoth.getOrPut("$a|$t") { s.key }
                }
                byTitle.getOrPut(t) { ArrayList() } += s
            }
        }

        fun find(artist: String, title: String): String? {
            val t = titleKey(title)
            if (t.isEmpty()) return null
            val a = artistKey(artist)
            byBoth["$a|$t"]?.let { return it }
            val same = byTitle[t] ?: return null
            // A credited artist spelled a little differently ("Beyonce" / "Beyoncé & Jay-Z").
            same.firstOrNull { s -> a.isNotEmpty() && (artistKey(s.artist).contains(a) || a.contains(artistKey(s.artist))) }?.let { return it.key }
            return null
        }
    }
}
