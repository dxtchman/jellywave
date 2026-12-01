package com.andy.jellywave

import com.andy.jellywave.mix.GenreFamilies

/**
 * Which familiar genres (mix/GenreFamilies) each song in the library is in, worked out once per library and
 * kept: from its own tags, else its artist's, else (with the PC's sound map) what it clearly sounds like.
 * Used by the Genres tab, sentence playlists and the DJ. Builds off the main thread; ask from a background
 * thread, or use [cached] on the main thread.
 */
object Genres {
    /** [families]: a song's families (for mixes, the DJ and sentence playlists); [primary]: its one main family (the Genres tab). */
    private class Index(val source: List<Track>, val families: Map<String, Set<String>>, val primary: Map<String, String?>)
    @Volatile private var index: Index? = null

    /** Sound-map tags that mean a family, for songs nobody tagged. */
    private val soundTag = mapOf(
        "rap" to "hiphop", "edm" to "electronic", "house" to "house", "trance" to "trance", "dubstep" to "bass", "dnb" to "dnb",
        "rock" to "rock", "metal" to "metal", "punk" to "punk", "emo" to "punk", "pop" to "pop", "rnb" to "rnb", "jazz" to "jazz",
        "classical" to "classical", "country" to "country", "lofi" to "chill",
    )

    private fun build(tracks: List<Track>): Index {
        val songs = tracks.map { Triple(it.key, it.artistOrAlbumArtist, it.genres.ifBlank { it.genre }) }
        val (fromTags, primary) = GenreFamilies.libraryAndPrimary(songs)
        val main = HashMap(primary)
        val m = Sound.map
        val z = if (m == null) emptyMap() else soundTag.keys.mapNotNull { tag -> m.tagScores(tag)?.let { tag to it } }.toMap()
        val out = HashMap<String, Set<String>>(fromTags.size)
        for (t in tracks) {
            val f = fromTags[t.key].orEmpty()
            if (f.isNotEmpty() || m == null) { out[t.key] = f; continue }
            val row = m.rowOfKey(t.key)
            val heard = if (row < 0) null else z.maxByOrNull { it.value[row] }?.takeIf { it.value[row] > 1.8f }?.key
            out[t.key] = heard?.let { setOf(soundTag.getValue(it)) } ?: emptySet()
            if (heard != null && main[t.key] == null) main[t.key] = soundTag.getValue(heard)
        }
        return Index(tracks, out, main)
    }

    /** Families per song for [tracks] (normally Library.visible()). Blocking the first time for a new library. */
    fun of(tracks: List<Track> = Library.visible()): Map<String, Set<String>> {
        val i = index
        // One index for the whole library: asking about a few songs (a mix, a request) looks them up in it.
        if (i != null && (i.source === tracks || tracks.all { i.families.containsKey(it.key) })) return i.families
        val all = Library.visible().let { v -> if (v.size >= tracks.size) v else tracks }
        return WebHost.timed("sorting genres") { build(all) }.also { index = it }.families
    }

    /** Each song's one main family (the Genres tab files every song under exactly one). Blocking the first time. */
    fun primaryOf(tracks: List<Track> = Library.visible()): Map<String, String?> {
        of(tracks)
        return index?.primary.orEmpty()
    }

    /** What's ready without working (empty until the first [of]). */
    fun cached(): Map<String, Set<String>> = index?.families.orEmpty()

    fun familiesOf(t: Track): Set<String> = (index?.families ?: of())[t.key].orEmpty()

    /** Songs per family (each song in its one main family), biggest first. */
    fun byFamily(tracks: List<Track>): List<Pair<GenreFamilies.Family, List<Track>>> {
        val main = primaryOf(tracks)
        val groups = HashMap<String, MutableList<Track>>()
        for (t in tracks) main[t.key]?.let { groups.getOrPut(it) { ArrayList() } += t }
        return groups.mapNotNull { (id, ts) -> GenreFamilies.family(id)?.let { it to ts.toList() } }
            .filter { it.second.size >= 5 }
            .sortedByDescending { it.second.size }
    }

    /** The most common real tags inside a family, for narrowing it down ("Progressive House", "Deep House"…). */
    fun subGenres(family: String, tracks: List<Track>, max: Int = 12): List<Pair<String, Int>> {
        val counts = HashMap<String, Int>()
        val names = HashMap<String, String>()
        for (t in tracks) {
            val tags = GenreFamilies.splitTags(t.genres.ifBlank { t.genre })
            if (tags.size > 6) continue
            for (tag in tags) {
                if (family !in GenreFamilies.ofTag(tag)) continue
                val k = GenreFamilies.normTag(tag)
                counts[k] = (counts[k] ?: 0) + 1
                names.putIfAbsent(k, tag.split(' ', '-').joinToString(" ") { w -> w.replaceFirstChar { it.uppercase() } })
            }
        }
        return counts.entries.filter { it.value >= 3 }.sortedByDescending { it.value }.take(max).map { names.getValue(it.key) to it.value }
    }

    /** True when a song's tags include [tag] (as its own tag, not just a family). */
    fun hasTag(t: Track, tag: String): Boolean {
        val want = GenreFamilies.normTag(tag)
        return GenreFamilies.splitTags(t.genres.ifBlank { t.genre }).any { GenreFamilies.normTag(it) == want }
    }
}
