package com.andy.jellywave

import java.util.Calendar
import kotlin.random.Random

/** A generated playlist, like Spotify's Daily Mixes and mood playlists. */
data class Mix(
    val id: String,
    val kind: String,
    val title: String,
    val subtitle: String,
    val c1: Long,
    val c2: Long,
    val tracks: List<Track>,
)

/**
 * Builds mixes from your own library and listening history. Mood mixes use genre tags
 * (from Jellyfin or your files), so better-tagged music gives better moods.
 * Mixes reshuffle once a day.
 */
object Mixes {
    private class Mood(val id: String, val title: String, val sub: String, val c1: Long, val c2: Long, val words: List<String>)

    private val moods = listOf(
        Mood("chill", "Chill", "Laid-back and easy", 0xFF3A7BD5, 0xFF00D2FF,
            listOf("chill", "lo-fi", "lofi", "ambient", "downtempo", "trip hop", "trip-hop", "acoustic", "jazz", "bossa", "chillhop", "chillwave", "soul", "chillstep")),
        Mood("hype", "Hype", "Heavy drops, high energy", 0xFFFF416C, 0xFFFF4B2B,
            listOf("dubstep", "riddim", "drum and bass", "drum & bass", "drum n bass", "dnb", "hardstyle", "trap", "bass music", "metal", "hardcore", "brostep", "punk", "tearout", "neurofunk", "jungle")),
        Mood("party", "Party", "Dance floor ready", 0xFF8E2DE2, 0xFFFF00CC,
            listOf("house", "dance", "edm", "electro", "disco", "techno", "club", "future bass", "reggaeton", "big room", "trance", "electronic")),
        Mood("focus", "Focus", "Fewer words, more flow", 0xFF11998E, 0xFF38EF7D,
            listOf("classical", "instrumental", "ambient", "soundtrack", "score", "piano", "post-rock", "minimal", "lo-fi", "lofi", "new age")),
        Mood("night", "Late Night", "After-hours vibes", 0xFF141E30, 0xFF6A3093,
            listOf("r&b", "rnb", "synthwave", "darkwave", "deep house", "neo soul", "neo-soul", "slowed", "witch house", "phonk", "vaporwave")),
        Mood("feelgood", "Feel Good", "Instant mood boost", 0xFFF7971E, 0xFFFFD200,
            listOf("funk", "pop", "reggae", "motown", "ska", "country", "afrobeat", "k-pop", "kpop", "j-pop", "disco")),
        Mood("rap", "Rap Caviar", "Bars on bars", 0xFF232526, 0xFFE52D27,
            listOf("hip hop", "hip-hop", "rap", "drill", "grime", "trap")),
        Mood("rock", "Rock Out", "Guitars up", 0xFF603813, 0xFFB29F94,
            listOf("rock", "alternative", "grunge", "emo", "indie", "metalcore", "pop punk")),
    )

    private var cacheKey = ""
    private var cache: List<Mix> = emptyList()

    private fun day(): Int {
        val c = Calendar.getInstance()
        return c.get(Calendar.YEAR) * 1000 + c.get(Calendar.DAY_OF_YEAR)
    }

    /** All mixes for today. Cheap to call repeatedly. */
    fun build(): List<Mix> {
        val tracks = Library.visible()
        val counts = Library.playCounts
        val recent = Library.recentPlays
        val key = "${day()}|${tracks.size}|${counts.size}|${recent.firstOrNull()}|${Library.localFavorites.size + Library.jfFavorites.size}"
        if (key == cacheKey) return cache
        val out = generate(tracks, counts, recent)
        cacheKey = key
        cache = out
        return out
    }

    fun byId(id: String): Mix? = build().firstOrNull { it.id == id }

    private fun rnd(id: String) = Random(day() * 31 + id.hashCode())

    /** Keeps any one artist from taking over a mix. */
    private fun spread(list: List<Track>, perArtist: Int, limit: Int): List<Track> {
        val seen = HashMap<String, Int>()
        val out = ArrayList<Track>()
        for (t in list) {
            val a = t.artistOrAlbumArtist.lowercase()
            val n = seen[a] ?: 0
            if (n >= perArtist) continue
            seen[a] = n + 1
            out += t
            if (out.size >= limit) break
        }
        return out
    }

    private fun matches(t: Track, words: List<String>): Boolean {
        val g = t.genre.lowercase()
        if (g.isBlank()) return false
        return words.any { w -> g == w || g.contains(w) }
    }

    private fun generate(tracks: List<Track>, counts: Map<String, Int>, recent: List<String>): List<Mix> {
        if (tracks.isEmpty()) return emptyList()
        val out = ArrayList<Mix>()
        val byKey = tracks.associateBy { it.key }
        val recentTop = recent.take(60).toSet()

        // On Repeat: what you've played most lately.
        val onRepeat = recent.take(150).mapNotNull { byKey[it] }.distinct()
            .sortedByDescending { counts[it.key] ?: 0 }.take(50)
        if (onRepeat.size >= 5) out += Mix("onrepeat", "onrepeat", "On Repeat", "Songs you can't stop playing", 0xFFFF5F6D, 0xFFFFC371, onRepeat)

        // Daily Mixes: built around your top genres (or biggest genres if there's no history yet).
        val genreScore = HashMap<String, Int>()
        tracks.forEach { t ->
            val g = t.genre.trim().lowercase()
            if (g.isNotEmpty()) genreScore[g] = (genreScore[g] ?: 0) + 1 + (counts[t.key] ?: 0) * 5
        }
        val topGenres = genreScore.entries.sortedByDescending { it.value }.map { it.key }.take(4)
        val dailyColors = listOf(0xFF7F00FF to 0xFFE100FF, 0xFF00B09B to 0xFF96C93D, 0xFFFC466B to 0xFF3F5EFB, 0xFFF12711 to 0xFFF5AF19)
        topGenres.forEachIndexed { i, g ->
            val r = rnd("daily$i")
            val pool = tracks.filter { it.genre.trim().lowercase() == g }
            if (pool.size < 8) return@forEachIndexed
            val known = pool.filter { (counts[it.key] ?: 0) > 0 || Library.isFavorite(it) }.shuffled(r)
            val unknown = pool.filter { (counts[it.key] ?: 0) == 0 && !Library.isFavorite(it) }.shuffled(r)
            val mixed = ArrayList<Track>()
            val ki = known.iterator()
            val ui = unknown.iterator()
            while (mixed.size < 80 && (ki.hasNext() || ui.hasNext())) {
                if (ki.hasNext()) mixed += ki.next()
                if (ki.hasNext()) mixed += ki.next()
                if (ui.hasNext()) mixed += ui.next()
            }
            val list = spread(mixed, 3, 40)
            val artists = list.map { it.artistOrAlbumArtist }.distinct().take(3).joinToString(", ")
            val (a, b) = dailyColors[i % dailyColors.size]
            out += Mix("daily$i", "daily", "Daily Mix ${i + 1}", artists.ifBlank { g.replaceFirstChar { it.uppercase() } }, a, b, list)
        }

        // Rediscover: songs you used to play or hearted but haven't heard lately.
        val rediscover = tracks.filter { ((counts[it.key] ?: 0) >= 1 || Library.isFavorite(it)) && it.key !in recentTop }
            .shuffled(rnd("rediscover"))
        val rd = spread(rediscover, 2, 40)
        if (rd.size >= 8) out += Mix("rediscover", "rediscover", "Rediscover", "Old favorites worth another spin", 0xFF4568DC, 0xFFB06AB3, rd)

        // Fresh finds: recently added and never played.
        val newest = tracks.filter { (counts[it.key] ?: 0) == 0 }.sortedByDescending { it.addedAt }.take(150).shuffled(rnd("fresh"))
        val fresh = spread(newest, 3, 40)
        if (fresh.size >= 8) out += Mix("fresh", "fresh", "Fresh Finds", "New in your library", 0xFF56AB2F, 0xFFA8E063, fresh)

        // Favorites shuffled.
        val favs = tracks.filter { Library.isFavorite(it) }.shuffled(rnd("favs"))
        if (favs.size >= 8) out += Mix("favorites", "favorites", "Liked Mix", "Your hearted songs, shuffled", 0xFFED213A, 0xFF93291E, favs.take(60))

        // Moods
        moods.forEach { m ->
            val pool = tracks.filter { matches(it, m.words) }.shuffled(rnd(m.id))
            val list = spread(pool, 3, 50)
            if (list.size >= 8) out += Mix("mood_${m.id}", "mood", m.title, m.sub, m.c1, m.c2, list)
        }

        // Decades
        tracks.filter { it.year in 1950..2100 }.groupBy { it.year / 10 * 10 }
            .entries.sortedByDescending { it.key }
            .forEach { (decade, ts) ->
                if (ts.size < 20) return@forEach
                val list = spread(ts.shuffled(rnd("dec$decade")), 3, 50)
                out += Mix("decade_$decade", "decade", "${decade % 100}s Mix".let { if (decade >= 2000) "${decade}s Mix" else it }, "Throwbacks from the ${decade}s", 0xFF16222A, 0xFF3A6073, list)
            }

        return out
    }
}
