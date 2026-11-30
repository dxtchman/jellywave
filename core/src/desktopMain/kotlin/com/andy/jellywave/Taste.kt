package com.andy.jellywave

import java.text.Normalizer

/**
 * The first-run picker's choices: which well-known genres your library has, and which well-known artists play
 * them. Plain Kotlin, so it's unit tested.
 *
 * Genre tags in real libraries are messy ("West Coast Hip Hop", "Dubstep;Electronic", "Dance-Pop"), so tags
 * are sorted into a fixed list of familiar genres instead of being shown as they are. Artists count as well
 * known when they have at least [MIN_FANS] fans on Deezer (looked up nightly on the PC, see
 * analyzer/popularity.py); artists with no number yet count if your library has a real amount of them.
 */
object Taste {
    class Genre(val id: String, val name: String, val c1: Long, val c2: Long, val words: List<String>)

    /** The familiar genres (shared with the other apps and the sentence playlists: mix/GenreFamilies.kt). */
    val GENRES = com.andy.jellywave.mix.GenreFamilies.ALL.map { Genre(it.id, it.name, it.c1, it.c2, it.words) }

    private val byId = GENRES.associateBy { it.id }
    fun genre(id: String): Genre? = byId[id]

    /** Deezer fans an artist needs to be offered. Deezer undercounts electronic artists, so it's kept low. */
    const val MIN_FANS = 3000

    /** Share of an artist's songs that must be in a genre for them to count as playing it. */
    const val MIN_SHARE = 0.3

    /** A song whose tags land in more genres than this is tag spam ("Dance;Pop;Trance;Techno;…") and is ignored. */
    private const val MAX_GENRES_PER_SONG = 4

    private val various = setOf("various artists", "various", "va", "unknown artist", "unknown", "soundtrack")

    /** A tag lowercased with "&" spelled out, so "Drum & Bass" and "drum and bass" match. */
    fun normTag(tag: String): String =
        tag.lowercase().replace('_', ' ').replace(" & ", " and ").replace(" n' ", " n ").trim().replace(Regex("\\s+"), " ")

    /** The separate tags in a genre field (Jellyfin uses "|", badly tagged files use ";", "/" or ","). */
    fun splitTags(s: String): List<String> = s.split('|', ';', '/', ',').map { it.trim() }.filter { it.isNotEmpty() }

    private val tagCache = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()

    /**
     * The genres one tag belongs to. A tag matches a genre word when it is that word or ends with it
     * ("west coast hip hop" is hip-hop, "dance-pop" is pop, "pop rap" is rap and not pop).
     */
    fun genresOfTag(tag: String): Set<String> = com.andy.jellywave.mix.GenreFamilies.ofTag(tag)

    fun genresOf(t: Track): Set<String> {
        val tags = splitTags(t.genres.ifBlank { t.genre })
        if (tags.isEmpty()) return emptySet()
        if (tags.size == 1) return genresOfTag(tags[0])
        val out = HashSet<String>()
        tags.forEach { out += genresOfTag(it) }
        return if (out.size > MAX_GENRES_PER_SONG) emptySet() else out
    }

    /** An artist name for matching: no accents, case, "the" or punctuation (the same as popularity.py). */
    private val nameCache = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun normName(name: String): String = nameCache.getOrPut(name) { normNameUncached(name) }

    private fun normNameUncached(name: String): String {
        var s = Normalizer.normalize(name, Normalizer.Form.NFKD).replace(Regex("\\p{M}+"), "").lowercase()
        s = s.replace("&", " and ").replace("$", "s").trim()
        s = s.removePrefix("the ")
        return s.replace(Regex("[^a-z0-9]+"), "")
    }

    /** Whose song this is for the picker: the album artist, else the first credited artist. Null for compilations. */
    fun artistOf(t: Track): String? {
        val name = t.albumArtist.ifBlank { t.artist.substringBefore(", ") }.trim()
        if (name.isEmpty() || name.lowercase() in various) return null
        return name
    }

    class ArtistInfo(
        val name: String,
        val key: String,
        val songs: Int,
        val albums: Int,
        /** Deezer fans, or null if there's no number for this artist. 0 means Deezer doesn't know them. */
        val fans: Int?,
        /** How many of the artist's songs are in each genre. */
        val genreSongs: Map<String, Int>,
        /** The cover of the artist's biggest album, to show when the artist has no photo. */
        val art: String?,
    ) {
        /** Well known: enough fans, or (with no number) a real amount of them in the library. */
        val known: Boolean get() = if (fans != null && fans > 0) fans >= MIN_FANS else albums >= 2 && songs >= 10

        /** For sorting: fans, or a stand-in from library size when there's no number. */
        val weight: Long get() = if (fans != null && fans > 0) fans.toLong() else songs * 1500L

        /** Plays this genre: at least [MIN_SHARE] of their songs, so a few remixes don't count. */
        fun plays(genre: String): Boolean {
            val n = genreSongs[genre] ?: 0
            return n >= 3 && n >= songs * MIN_SHARE
        }

        /** The genre most of their songs are in. */
        val mainGenre: String? get() = genreSongs.maxByOrNull { it.value }?.key
    }

    /** Every artist in [tracks], with their song counts by genre and fans (keyed by [normName]). */
    fun artists(tracks: List<Track>, fans: Map<String, Int>): List<ArtistInfo> {
        class Acc(val name: String) {
            var songs = 0
            val albums = HashMap<String, Int>()
            val genres = HashMap<String, Int>()
            val art = HashMap<String, String>()
        }
        val acc = HashMap<String, Acc>()
        for (t in tracks) {
            val name = artistOf(t) ?: continue
            val key = normName(name).ifEmpty { name.lowercase() }
            val a = acc.getOrPut(key) { Acc(name) }
            a.songs++
            a.albums[t.albumKey] = (a.albums[t.albumKey] ?: 0) + 1
            t.art?.let { a.art.putIfAbsent(t.albumKey, it) }
            for (g in genresOf(t)) a.genres[g] = (a.genres[g] ?: 0) + 1
        }
        return acc.map { (key, a) ->
            val biggest = a.albums.entries.sortedByDescending { it.value }.firstNotNullOfOrNull { a.art[it.key] }
            ArtistInfo(a.name, key, a.songs, a.albums.size, fans[key], a.genres, biggest)
        }
    }

    class GenreChoice(val genre: Genre, val songs: Int, val artists: List<ArtistInfo>)

    /**
     * The genres to offer: ones with at least [minArtists] well-known artists in them, biggest first.
     * Their artists come along so the tile can show who's in it.
     */
    fun genreChoices(artists: List<ArtistInfo>, minArtists: Int = 3): List<GenreChoice> =
        GENRES.mapNotNull { g ->
            val inIt = artists.filter { it.known && it.plays(g.id) }.sortedByDescending { it.weight }
            if (inIt.size < minArtists) null
            else GenreChoice(g, artists.sumOf { it.genreSongs[g.id] ?: 0 }, inIt)
        }.sortedByDescending { it.songs }

    /**
     * Well-known artists who play any of [genres], most popular first, taking turns between the genres so
     * each one you picked shows up near the top.
     */
    fun artistChoices(artists: List<ArtistInfo>, genres: List<String>, limit: Int = 60): List<ArtistInfo> {
        val lists = genres.map { g -> artists.filter { it.known && it.plays(g) }.sortedByDescending { it.weight } }
        val out = LinkedHashMap<String, ArtistInfo>()
        var i = 0
        while (out.size < limit && lists.any { i < it.size }) {
            // Each round adds the next few from every genre, most popular of the round first.
            lists.mapNotNull { it.getOrNull(i) }.sortedByDescending { it.weight }.forEach { if (out.size < limit) out.putIfAbsent(it.key, it) }
            i++
        }
        return out.values.toList()
    }

    /** Well-known artists whose name contains [query], for the search box. */
    fun searchArtists(artists: List<ArtistInfo>, query: String, limit: Int = 30): List<ArtistInfo> {
        val q = normName(query)
        if (q.isEmpty()) return emptyList()
        return artists.filter { it.known && it.key.contains(q) }
            .sortedWith(compareByDescending<ArtistInfo> { it.key.startsWith(q) }.thenByDescending { it.weight })
            .take(limit)
    }
}
