package com.andy.jellywave.core

import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.Sonic
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.random.Random

/**
 * Radio: what happens when your queue is about to run out (the same modes as the Android app). Off by default; hold
 * the repeat button to pick one. Songs given a thumbs down never come up.
 */
object RadioModes {
    data class Mode(val id: String, val title: String, val subtitle: String)

    val modes = listOf(
        Mode("sonic", "Sonic", "Adds songs that sound like the ones playing, from your PC's sound map"),
        Mode("similar", "Similar", "Adds songs like the ones you queued up"),
        Mode("continuous", "Continuous", "Adds songs like the one playing now"),
        Mode("album", "Album mix", "Adds whole albums similar to this one"),
        Mode("reshuffle", "Reshuffle", "Plays your queue again in a new order"),
        Mode("random", "Random", "Adds random songs from your queue"),
    )

    fun title(id: String) = modes.firstOrNull { it.id == id }?.title ?: "Off"

    /** The next songs to add: [original] is the queue you chose, [current] the song playing, [inQueue] what's queued. */
    suspend fun more(app: AppState, mode: String, original: List<Track>, current: Track, inQueue: Set<String>): List<Track> {
        val library = app.allowed(app.tracks)
        val favs = app.favorites
        val map = app.sound.map
        return withContext(Dispatchers.Default) {
            val avoid = inQueue + app.disliked
            val fresh = { list: List<Track> -> list.filter { it.key !in avoid }.distinctBy { it.key } }
            when (mode) {
                "sonic" -> {
                    val seeds = (original.takeLast(3) + current).distinctBy { it.key }.map { it.key }
                    val byKey = library.associateBy { it.key }
                    val sonic = if (map == null) emptyList() else Sonic.radio(map, library.map { mixSong(it, favs) }, seeds, avoid, 20, Random.nextInt()).mapNotNull { byKey[it] }
                    sonic.ifEmpty { fresh(similarTo(current, library, favs).drop(1)).take(20) }
                }
                "similar" -> {
                    val seeds = original.ifEmpty { listOf(current) }.shuffled().take(4)
                    fresh(seeds.flatMap { similarTo(it, library, favs).drop(1).take(8) }).shuffled().take(20)
                }
                "continuous" -> fresh(similarTo(current, library, favs).drop(1)).take(20)
                "album" -> {
                    val byKey = library.associateBy { it.key }
                    val have = inQueue.mapNotNull { byKey[it]?.albumKey }.toHashSet() + current.albumKey
                    val albums = similarTo(current, library, favs).drop(1).map { it.albumKey }.filter { it !in have }.distinct().take(2)
                    val byAlbum = library.groupBy { it.albumKey }
                    albums.flatMap { key -> byAlbum[key].orEmpty().sortedWith(compareBy<Track>({ it.discNo }, { it.trackNo }, { it.title.lowercase() })) }
                }
                "reshuffle" -> {
                    // The whole queue again in a new order, not starting with the song that just played.
                    val again = original.ifEmpty { listOf(current) }.filter { it.key !in app.disliked }.shuffled()
                    if (again.size > 1 && again.first().key == current.key) again.drop(1) + again.first() else again
                }
                "random" -> {
                    val pool = original.ifEmpty { listOf(current) }.filter { it.key !in app.disliked }.ifEmpty { listOf(current) }
                    val out = ArrayList<Track>()
                    var last = current.key
                    repeat(20) {
                        val t = if (pool.size > 1) pool.filter { it.key != last }.random() else pool.first()
                        out += t
                        last = t.key
                    }
                    out
                }
                else -> emptyList()
            }
        }
    }

    private fun mixSong(t: Track, favs: Set<String>) = MixSong(
        key = t.key, title = t.title, artist = t.artist, albumArtist = t.albumArtist, album = t.album, genres = t.genreList,
        year = t.year, durationMs = t.durationMs, addedAt = t.addedAt, favorite = t.id in favs,
    )

    /** "Song radio": [seed] first, then songs that go with it (same artist or genre, its era), no artist taking over. */
    fun similarTo(seed: Track, library: List<Track>, favs: Set<String>, r: Random = Random.Default): List<Track> {
        val sArtist = seed.artistOrAlbumArtist.lowercase()
        val sGenres = seed.genreList.map { it.trim().lowercase() }.toSet()
        val scored = library.filter { it.key != seed.key }.map { t ->
            var s = r.nextDouble() * 1.5
            if (t.artistOrAlbumArtist.lowercase() == sArtist) s += 3.0
            if (sGenres.isNotEmpty() && t.genreList.any { it.trim().lowercase() in sGenres }) s += 3.0
            if (t.albumKey == seed.albumKey) s += 0.5
            if (seed.year > 0 && t.year > 0 && kotlin.math.abs(t.year - seed.year) <= 5) s += 1.0
            if (t.id in favs) s += 0.5
            t to s
        }.filter { it.second >= 3.0 }.sortedByDescending { it.second }.map { it.first }
        val seen = HashMap<String, Int>()
        val out = arrayListOf(seed)
        for (t in scored) {
            val a = t.artistOrAlbumArtist.lowercase()
            val n = seen[a] ?: 0
            if (n >= (if (a == sArtist) 6 else 3)) continue
            seen[a] = n + 1
            out += t
            if (out.size >= 50) break
        }
        return out
    }
}
