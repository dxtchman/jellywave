package com.andy.jellywave.mix

/**
 * Familiar genres that messy tags are sorted into, for the Genres tab, sentence playlists, the DJ and the
 * first-run picker. Real libraries have tags like "West Coast Hip Hop", "Dubstep;Electronic", "Dance-Pop" and
 * whole-album lists like "Dance;Dance-Pop;Drum And Bass;Electro House;…" (one string, nineteen genres), so
 * showing tags as they are makes a mess. Plain Kotlin, shared by every app.
 */
object GenreFamilies {
    class Family(val id: String, val name: String, val c1: Long, val c2: Long, val words: List<String>)

    val ALL = listOf(
        Family("hiphop", "Hip-Hop & Rap", 0xFF232526, 0xFFE52D27, listOf("hip hop", "hip-hop", "hiphop", "rap", "trap", "drill", "grime", "boom bap", "dirty south", "crunk", "horrorcore")),
        Family("pop", "Pop", 0xFFFF5F6D, 0xFFFFC371, listOf("pop", "electropop", "synthpop", "synth-pop", "k-pop", "kpop", "j-pop", "europop", "country pop")),
        Family("rock", "Rock", 0xFF603813, 0xFFB29F94, listOf("rock", "grunge", "post-grunge", "shoegaze", "britpop", "rock and roll", "rock n roll")),
        Family("alternative", "Alternative", 0xFF4B6CB7, 0xFF182848, listOf("alternative", "alternative rock", "alt rock", "alt-rock", "alternative metal", "grunge", "post-grunge", "nu metal", "rap rock")),
        Family("indie", "Indie", 0xFF56AB2F, 0xFFA8E063, listOf("indie", "indie rock", "indie pop", "indie folk", "indietronica", "indie electronic", "bedroom pop", "dream pop")),
        Family("metal", "Metal", 0xFF141414, 0xFF8E0E00, listOf("metal", "metalcore", "deathcore", "djent", "post-hardcore", "screamo", "grindcore")),
        Family("punk", "Punk & Emo", 0xFFED213A, 0xFF93291E, listOf("punk", "pop punk", "punk rock", "emo", "skate punk", "post-punk", "pop-punk", "easycore")),
        Family("electronic", "Electronic & Dance", 0xFF8E2DE2, 0xFF4A00E0, listOf("electronic", "electronica", "edm", "electro", "dance", "idm", "big room", "electroclash")),
        Family("bass", "Dubstep & Bass", 0xFF00B09B, 0xFF96C93D, listOf("dubstep", "brostep", "riddim", "bass music", "future bass", "melodic bass", "tearout", "wonky", "midtempo bass", "melodic dubstep", "trap edm")),
        Family("dnb", "Drum & Bass", 0xFFFC466B, 0xFF3F5EFB, listOf("drum and bass", "drum n bass", "drum'n'bass", "drumnbass", "dnb", "d and b", "liquid funk", "jungle", "neurofunk", "jump up")),
        Family("house", "House", 0xFFF953C6, 0xFFB91D73, listOf("house")),
        Family("trance", "Trance", 0xFF00C6FF, 0xFF0072FF, listOf("trance", "psytrance", "psy-trance", "goa")),
        Family("techno", "Techno", 0xFF2C3E50, 0xFF4CA1AF, listOf("techno", "minimal techno", "minimal")),
        Family("hardstyle", "Hardstyle", 0xFFCB2D3E, 0xFFEF473A, listOf("hardstyle", "rawstyle", "hard dance", "hardcore techno", "gabber", "frenchcore")),
        Family("rnb", "R&B", 0xFF6A3093, 0xFFA044FF, listOf("r and b", "r&b", "rnb", "rhythm and blues", "neo soul", "neo-soul", "contemporary r&b", "contemporary r and b", "alternative r and b")),
        Family("soul", "Soul & Funk", 0xFFF7971E, 0xFFFFD200, listOf("soul", "funk", "disco", "motown", "boogie", "nu-disco", "nu disco")),
        Family("country", "Country", 0xFFB79891, 0xFF94716B, listOf("country", "americana", "bluegrass", "country pop", "country rock", "outlaw country", "honky tonk")),
        Family("folk", "Folk & Acoustic", 0xFF5A3F37, 0xFF2C7744, listOf("folk", "acoustic", "singer-songwriter", "singer songwriter", "folk rock", "indie folk")),
        Family("chill", "Chill & Lo-fi", 0xFF3A7BD5, 0xFF00D2FF, listOf("lo-fi", "lofi", "lo fi", "chillhop", "chillout", "chill", "downtempo", "trip hop", "trip-hop", "ambient", "chillwave", "chillstep")),
        Family("jazz", "Jazz", 0xFF3E5151, 0xFFDECBA4, listOf("jazz", "bebop", "swing", "big band", "jazz fusion", "acid jazz")),
        Family("blues", "Blues", 0xFF1E3C72, 0xFF2A5298, listOf("blues", "blues rock", "delta blues")),
        Family("classical", "Classical", 0xFF614385, 0xFF516395, listOf("classical", "orchestral", "baroque", "opera", "symphony", "modern classical", "neoclassical", "contemporary classical")),
        Family("soundtrack", "Soundtracks", 0xFF16222A, 0xFF3A6073, listOf("soundtrack", "score", "film score", "video game music", "game", "anime", "musical", "show tunes")),
        Family("reggae", "Reggae", 0xFF11998E, 0xFF38EF7D, listOf("reggae", "ska", "dancehall", "roots reggae", "dub")),
        Family("latin", "Latin", 0xFFFF416C, 0xFFFF4B2B, listOf("latin", "reggaeton", "salsa", "bachata", "cumbia", "latin pop", "latin trap", "urbano latino", "regional mexican")),
        Family("christian", "Christian & Gospel", 0xFF8360C3, 0xFF2EBF91, listOf("christian", "gospel", "worship", "ccm", "christian rock", "christian rap")),
    )

    private val byId = ALL.associateBy { it.id }
    fun family(id: String): Family? = byId[id]

    /** A song whose tags land in more families than this is a whole-album tag list and says nothing about it. */
    const val MAX_PER_SONG = 4

    /** A tag lowercased with "&" spelled out, so "Drum & Bass" and "drum and bass" match. */
    fun normTag(tag: String): String =
        tag.lowercase().replace('_', ' ').replace(" & ", " and ").replace(" n' ", " n ").trim().replace(Regex("\\s+"), " ")

    /** The separate tags in a genre field (Jellyfin uses "|", badly tagged files ";", "/" or ","). */
    fun splitTags(s: String): List<String> = s.split('|', ';', '/', ',').map { it.trim() }.filter { it.isNotEmpty() }

    // Copy-on-write so it's safe from any thread without locks (shared with iOS, which has no synchronized).
    private var tagCache: Map<String, Set<String>> = emptyMap()

    /**
     * The families one tag belongs to: it is a family word or ends with one ("west coast hip hop" is hip-hop,
     * "dance-pop" is pop, "pop rap" is rap and not pop).
     */
    fun ofTag(tag: String): Set<String> {
        val t = normTag(tag)
        if (t.isEmpty()) return emptySet()
        tagCache[t]?.let { return it }
        val out = ALL.filter { g -> g.words.any { w -> t == w || t.endsWith(" $w") || t.endsWith("-$w") } }.map { it.id }.toSet()
        tagCache = tagCache + (t to out)
        return out
    }

    /** The families of a song's genre field; empty when it has none or it's a whole-album list. */
    fun ofField(field: String): Set<String> {
        val tags = splitTags(field)
        if (tags.isEmpty()) return emptySet()
        val out = HashSet<String>()
        tags.forEach { out += ofTag(it) }
        return if (out.size > MAX_PER_SONG) emptySet() else out
    }

    /**
     * Families for a whole library, keyed by song. Songs whose own tags say nothing (none, or a whole-album
     * list) get their artist's: the families at least 35% of that artist's other songs are in.
     * [songs] = (key, main artist, genre field).
     */
    fun library(songs: List<Triple<String, String, String>>): Map<String, Set<String>> {
        val own = HashMap<String, Set<String>>(songs.size)
        val byArtist = HashMap<String, HashMap<String, Int>>()
        val artistSongs = HashMap<String, Int>()
        for ((key, artist, field) in songs) {
            val f = ofField(field)
            own[key] = f
            if (f.isEmpty()) continue
            val a = artist.lowercase()
            artistSongs[a] = (artistSongs[a] ?: 0) + 1
            val m = byArtist.getOrPut(a) { HashMap() }
            f.forEach { m[it] = (m[it] ?: 0) + 1 }
        }
        val artistFamilies = byArtist.mapValues { (a, m) ->
            val n = artistSongs[a] ?: 1
            m.filter { it.value >= n * 0.35 }.keys
        }
        return songs.associate { (key, artist, _) ->
            key to (own[key]?.takeIf { it.isNotEmpty() } ?: artistFamilies[artist.lowercase()].orEmpty())
        }
    }
}
