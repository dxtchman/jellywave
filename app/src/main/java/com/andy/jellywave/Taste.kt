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

    val GENRES = listOf(
        Genre("hiphop", "Hip-Hop & Rap", 0xFF232526, 0xFFE52D27, listOf("hip hop", "hip-hop", "hiphop", "rap", "trap", "drill", "grime", "boom bap", "dirty south", "crunk", "horrorcore")),
        Genre("pop", "Pop", 0xFFFF5F6D, 0xFFFFC371, listOf("pop", "electropop", "synthpop", "synth-pop", "k-pop", "kpop", "j-pop", "europop", "country pop")),
        Genre("rock", "Rock", 0xFF603813, 0xFFB29F94, listOf("rock", "grunge", "post-grunge", "shoegaze", "britpop", "rock and roll", "rock n roll")),
        Genre("alternative", "Alternative", 0xFF4B6CB7, 0xFF182848, listOf("alternative", "alternative rock", "alt rock", "alt-rock", "alternative metal", "grunge", "post-grunge", "nu metal", "rap rock")),
        Genre("indie", "Indie", 0xFF56AB2F, 0xFFA8E063, listOf("indie", "indie rock", "indie pop", "indie folk", "indietronica", "indie electronic", "bedroom pop", "dream pop")),
        Genre("metal", "Metal", 0xFF141414, 0xFF8E0E00, listOf("metal", "metalcore", "deathcore", "djent", "post-hardcore", "screamo", "grindcore")),
        Genre("punk", "Punk & Emo", 0xFFED213A, 0xFF93291E, listOf("punk", "pop punk", "punk rock", "emo", "skate punk", "post-punk", "pop-punk", "easycore")),
        Genre("electronic", "Electronic & Dance", 0xFF8E2DE2, 0xFF4A00E0, listOf("electronic", "electronica", "edm", "electro", "dance", "idm", "big room", "electroclash")),
        Genre("bass", "Dubstep & Bass", 0xFF00B09B, 0xFF96C93D, listOf("dubstep", "brostep", "riddim", "bass music", "future bass", "melodic bass", "tearout", "wonky", "midtempo bass")),
        Genre("dnb", "Drum & Bass", 0xFFFC466B, 0xFF3F5EFB, listOf("drum and bass", "drum n bass", "drum'n'bass", "drumnbass", "dnb", "d and b", "liquid funk", "jungle", "neurofunk", "jump up")),
        Genre("house", "House", 0xFFF953C6, 0xFFB91D73, listOf("house")),
        Genre("trance", "Trance", 0xFF00C6FF, 0xFF0072FF, listOf("trance", "psytrance", "psy-trance", "goa")),
        Genre("techno", "Techno", 0xFF2C3E50, 0xFF4CA1AF, listOf("techno", "minimal techno", "minimal")),
        Genre("hardstyle", "Hardstyle", 0xFFCB2D3E, 0xFFEF473A, listOf("hardstyle", "rawstyle", "hard dance", "hardcore techno", "gabber", "frenchcore")),
        Genre("rnb", "R&B", 0xFF6A3093, 0xFFA044FF, listOf("r and b", "r&b", "rnb", "rhythm and blues", "neo soul", "neo-soul", "contemporary r&b")),
        Genre("soul", "Soul & Funk", 0xFFF7971E, 0xFFFFD200, listOf("soul", "funk", "disco", "motown", "boogie", "nu-disco", "nu disco")),
        Genre("country", "Country", 0xFFB79891, 0xFF94716B, listOf("country", "americana", "bluegrass", "country pop", "country rock", "outlaw country", "honky tonk")),
        Genre("folk", "Folk & Acoustic", 0xFF5A3F37, 0xFF2C7744, listOf("folk", "acoustic", "singer-songwriter", "singer songwriter", "folk rock", "indie folk")),
        Genre("chill", "Chill & Lo-fi", 0xFF3A7BD5, 0xFF00D2FF, listOf("lo-fi", "lofi", "lo fi", "chillhop", "chillout", "chill", "downtempo", "trip hop", "trip-hop", "ambient", "chillwave", "chillstep")),
        Genre("jazz", "Jazz", 0xFF3E5151, 0xFFDECBA4, listOf("jazz", "bebop", "swing", "big band", "jazz fusion", "acid jazz")),
        Genre("blues", "Blues", 0xFF1E3C72, 0xFF2A5298, listOf("blues", "blues rock", "delta blues")),
        Genre("classical", "Classical", 0xFF614385, 0xFF516395, listOf("classical", "orchestral", "baroque", "opera", "symphony", "modern classical", "neoclassical", "contemporary classical")),
        Genre("soundtrack", "Soundtracks", 0xFF16222A, 0xFF3A6073, listOf("soundtrack", "score", "film score", "video game music", "game", "anime", "musical", "show tunes")),
        Genre("reggae", "Reggae", 0xFF11998E, 0xFF38EF7D, listOf("reggae", "ska", "dancehall", "roots reggae", "dub")),
        Genre("latin", "Latin", 0xFFFF416C, 0xFFFF4B2B, listOf("latin", "reggaeton", "salsa", "bachata", "cumbia", "latin pop", "latin trap", "urbano latino", "regional mexican")),
        Genre("christian", "Christian & Gospel", 0xFF8360C3, 0xFF2EBF91, listOf("christian", "gospel", "worship", "ccm", "christian rock", "christian rap")),
    )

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
    fun genresOfTag(tag: String): Set<String> {
        val t = normTag(tag)
        if (t.isEmpty()) return emptySet()
        return tagCache.getOrPut(t) {
            GENRES.filter { g -> g.words.any { w -> t == w || t.endsWith(" $w") || t.endsWith("-$w") } }.map { it.id }.toSet()
        }
    }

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
