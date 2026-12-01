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
        Family("rock", "Rock", 0xFF603813, 0xFFB29F94, listOf("rock", "grunge", "post-grunge", "shoegaze", "britpop", "rock and roll", "rock n roll", "blues rock", "rockabilly", "surf")),
        Family("alternative", "Alternative", 0xFF4B6CB7, 0xFF182848, listOf("alternative", "alternative rock", "alt rock", "alt-rock", "alternative metal", "grunge", "post-grunge", "nu metal", "rap rock")),
        Family("indie", "Indie", 0xFF56AB2F, 0xFFA8E063, listOf("indie", "indie rock", "indie pop", "indie folk", "indietronica", "indie electronic", "bedroom pop", "dream pop")),
        Family("metal", "Metal", 0xFF141414, 0xFF8E0E00, listOf("metal", "metalcore", "deathcore", "djent", "post-hardcore", "screamo", "grindcore", "nu metal", "alternative metal")),
        Family("punk", "Punk & Emo", 0xFFED213A, 0xFF93291E, listOf("punk", "pop punk", "punk rock", "emo", "skate punk", "post-punk", "pop-punk", "easycore")),
        Family("electronic", "Electronic & Dance", 0xFF8E2DE2, 0xFF4A00E0, listOf("electronic", "electronica", "edm", "electro", "dance", "idm", "big room", "electroclash", "breakbeat", "breaks", "uk garage", "garage", "glitch", "glitch hop", "complextro", "synthwave", "club")),
        Family("bass", "Dubstep & Bass", 0xFF00B09B, 0xFF96C93D, listOf("dubstep", "brostep", "riddim", "bass music", "future bass", "melodic bass", "tearout", "wonky", "midtempo bass", "melodic dubstep", "trap edm", "hybrid trap", "drumstep", "deathstep", "colour bass", "color bass")),
        Family("dnb", "Drum & Bass", 0xFFFC466B, 0xFF3F5EFB, listOf("drum and bass", "drum n bass", "drum'n'bass", "drumnbass", "dnb", "d and b", "liquid funk", "jungle", "neurofunk", "jump up")),
        Family("house", "House", 0xFFF953C6, 0xFFB91D73, listOf("house")),
        Family("trance", "Trance", 0xFF00C6FF, 0xFF0072FF, listOf("trance", "psytrance", "psy-trance", "goa")),
        Family("techno", "Techno", 0xFF2C3E50, 0xFF4CA1AF, listOf("techno", "minimal techno", "minimal")),
        Family("hardstyle", "Hardstyle", 0xFFCB2D3E, 0xFFEF473A, listOf("hardstyle", "rawstyle", "hard dance", "hardcore techno", "gabber", "frenchcore")),
        Family("rnb", "R&B", 0xFF6A3093, 0xFFA044FF, listOf("r and b", "r&b", "rnb", "rhythm and blues", "neo soul", "neo-soul", "contemporary r&b", "contemporary r and b", "alternative r and b", "hip hop soul", "trap soul", "new jack swing")),
        Family("soul", "Soul & Funk", 0xFFF7971E, 0xFFFFD200, listOf("soul", "funk", "disco", "motown", "boogie", "nu-disco", "nu disco")),
        Family("country", "Country", 0xFFB79891, 0xFF94716B, listOf("country", "americana", "bluegrass", "country pop", "country rock", "outlaw country", "honky tonk")),
        Family("folk", "Folk & Acoustic", 0xFF5A3F37, 0xFF2C7744, listOf("folk", "acoustic", "singer-songwriter", "singer songwriter", "folk rock", "indie folk")),
        Family("chill", "Chill & Lo-fi", 0xFF3A7BD5, 0xFF00D2FF, listOf("lo-fi", "lofi", "lo fi", "chillhop", "chillout", "chill", "downtempo", "trip hop", "trip-hop", "ambient", "chillwave", "chillstep")),
        Family("jazz", "Jazz", 0xFF3E5151, 0xFFDECBA4, listOf("jazz", "bebop", "swing", "big band", "jazz fusion", "acid jazz")),
        Family("blues", "Blues", 0xFF1E3C72, 0xFF2A5298, listOf("blues", "delta blues", "chicago blues", "electric blues")),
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
        collapseSpaces(tag.lowercase().replace('_', ' ').replace(" & ", " and ").replace(" n' ", " n ").trim())

    /**
     * Each run of whitespace as one space: the same as replacing the regex \s+ (space, tab, newline, vertical tab, form
     * feed, return) with " ", without a regex (it runs for every tag of every song, and a regex is slow in a browser).
     */
    private fun collapseSpaces(s: String): String {
        var i = 0
        while (i < s.length) {
            val c = s[i]
            if (c == '\t' || c == '\n' || c == '\u000B' || c == '\u000C' || c == '\r' || (c == ' ' && i + 1 < s.length && isSpace(s[i + 1]))) break
            i++
        }
        if (i == s.length) return s
        val sb = StringBuilder(s.length)
        var prev = false
        for (ch in s) {
            if (isSpace(ch)) { if (!prev) sb.append(' '); prev = true } else { sb.append(ch); prev = false }
        }
        return sb.toString()
    }

    private fun isSpace(c: Char) = c == ' ' || c == '\t' || c == '\n' || c == '\u000B' || c == '\u000C' || c == '\r'

    /** The separate tags in a genre field (Jellyfin uses "|", badly tagged files ";", "/" or ","). */
    fun splitTags(s: String): List<String> = s.split('|', ';', '/', ',').map { it.trim() }.filter { it.isNotEmpty() }

    // Copy-on-write so it's safe from any thread without locks (shared with iOS, which has no synchronized).
    private var tagCache: Map<String, Set<String>> = emptyMap()

    /**
     * The families one tag belongs to: a family word it is exactly, or else the most specific family word it ends
     * with (the last words say what it is): "west coast hip hop" is hip-hop, "dance-pop" is pop, "pop rap" is rap and
     * not pop, "blues rock" is rock and not blues, "rhythm and blues" is R&B.
     */
    fun ofTag(tag: String): Set<String> {
        val t = normTag(tag)
        if (t.isEmpty()) return emptySet()
        tagCache[t]?.let { return it }
        val exact = ALL.filter { g -> t in g.words }.map { it.id }.toSet()
        val out = exact.ifEmpty {
            var bestLen = 0
            val best = HashSet<String>()
            for (g in ALL) for (w in g.words) {
                if (!t.endsWith(" $w") && !t.endsWith("-$w")) continue
                if (w.length > bestLen) { bestLen = w.length; best.clear(); best += g.id } else if (w.length == bestLen) best += g.id
            }
            best
        }
        tagCache = tagCache + (t to out)
        return out
    }

    /** Tags that say little on their own (anything can be "rock" or "electronic"): they count for less. */
    private val broad = setOf("electronic", "electronica", "dance", "edm", "rock", "pop", "alternative", "indie", "club")

    /** Tags that describe how something's played more than its genre: they count for even less. */
    private val descriptive = setOf("singer-songwriter", "singer songwriter", "acoustic", "chill")

    /** How much one tag says about a song, out of the [count] tags it has. */
    private fun weight(tag: String, count: Int): Double {
        val t = normTag(tag)
        val w = when {
            t in descriptive -> 0.5
            t in broad -> 0.6
            t.contains(' ') || t.contains('-') -> 1.25
            else -> 1.0
        }
        // A whole album's list of tags pasted on every song: each tag says less.
        return if (count > 6) w * 6.0 / count else w
    }

    /** How strongly a song's own tags point at each family (adding up to 1), or empty when it has none. */
    private fun ownScores(field: String): Map<String, Double> {
        val tags = splitTags(field)
        val out = HashMap<String, Double>()
        for (tag in tags) {
            val fams = ofTag(tag)
            if (fams.isEmpty()) continue
            val w = weight(tag, tags.size) / fams.size
            fams.forEach { out[it] = (out[it] ?: 0.0) + w }
        }
        val total = out.values.sum()
        return if (total <= 0) emptyMap() else out.mapValues { it.value / total }
    }

    /**
     * Each song's families, best first, with how strongly: its own tags (specific ones like "East Coast Hip Hop"
     * count more than "Rock", a whole album's pasted list less), steadied by what the artist's songs are tagged
     * overall. So one odd tag ("Blues" on a 50 Cent album, "Indie Folk" on a rapper's) doesn't move a song.
     * [songs] = (key, main artist, genre field).
     */
    fun classify(songs: List<Triple<String, String, String>>): Map<String, List<Pair<String, Double>>> {
        val own = HashMap<String, Map<String, Double>>(songs.size)
        val artist = HashMap<String, HashMap<String, Double>>()
        // Thousands of songs share the same genre field ("Hip-Hop|Rap"): each one is worked out once.
        val byField = HashMap<String, Map<String, Double>>()
        for ((key, a, field) in songs) {
            val o = byField.getOrPut(field) { ownScores(field) }
            own[key] = o
            if (o.isEmpty()) continue
            val m = artist.getOrPut(a.lowercase()) { HashMap() }
            o.forEach { (f, v) -> m[f] = (m[f] ?: 0.0) + v }
        }
        val artistShare = artist.mapValues { (_, m) -> val total = m.values.sum(); m.mapValues { it.value / total } }
        return songs.associate { (key, a, _) ->
            val o = own[key].orEmpty()
            val art = artistShare[a.lowercase()].orEmpty()
            val score = HashMap<String, Double>()
            o.forEach { (f, v) -> score[f] = v }
            art.forEach { (f, v) -> score[f] = (score[f] ?: 0.0) + v * 0.8 }
            key to score.entries.sortedByDescending { it.value }.map { it.key to it.value }
        }
    }

    /** Each song's one main family (the Genres tab files every song under exactly one), or null when nothing says. */
    fun primary(songs: List<Triple<String, String, String>>): Map<String, String?> =
        classify(songs).mapValues { it.value.firstOrNull()?.first }

    /** The families of a song's genre field; empty when it has none or it's a whole-album list. */
    fun ofField(field: String): Set<String> {
        val tags = splitTags(field)
        if (tags.isEmpty()) return emptySet()
        val out = HashSet<String>()
        tags.forEach { out += ofTag(it) }
        return if (out.size > MAX_PER_SONG) emptySet() else out
    }

    /**
     * Families for a whole library, keyed by song (for mixes, the DJ and sentence playlists): the main one, plus up
     * to two more that are nearly as strong (an "Indie Folk" song is indie and folk). See [classify].
     * [songs] = (key, main artist, genre field).
     */
    fun library(songs: List<Triple<String, String, String>>): Map<String, Set<String>> =
        classify(songs).mapValues { (_, ranked) -> familiesOf(ranked) }

    /** [library] and [primary] together, classifying the library once (asking each separately classifies it twice). */
    fun libraryAndPrimary(songs: List<Triple<String, String, String>>): Pair<Map<String, Set<String>>, Map<String, String?>> {
        val ranked = classify(songs)
        return ranked.mapValues { (_, r) -> familiesOf(r) } to ranked.mapValues { it.value.firstOrNull()?.first }
    }

    /** The main family plus up to two more nearly as strong, from a song's ranked families. */
    private fun familiesOf(ranked: List<Pair<String, Double>>): Set<String> {
        val top = ranked.firstOrNull()?.second ?: return emptySet()
        return ranked.take(3).filterIndexed { i, (_, v) -> i == 0 || v >= top * 0.6 }.map { it.first }.toSet()
    }
}
