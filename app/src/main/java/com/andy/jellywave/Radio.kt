package com.andy.jellywave

import android.os.Bundle
import androidx.media3.common.MediaItem

/**
 * Radio: what happens when your queue is about to run out. Off by default; hold the repeat button on the
 * now playing screen to pick a mode. Songs radio adds are marked, so "the original queue" is always the
 * songs you chose yourself.
 */
object Radio {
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

    private const val EXTRA = "jw_radio"

    fun isRadio(item: MediaItem) = item.requestMetadata.extras?.getBoolean(EXTRA) == true

    fun mark(item: MediaItem): MediaItem {
        val extras = Bundle(item.requestMetadata.extras ?: Bundle()).apply { putBoolean(EXTRA, true) }
        return item.buildUpon().setRequestMetadata(item.requestMetadata.buildUpon().setExtras(extras).build()).build()
    }

    /**
     * The next songs to add. [original] is the queue you chose (radio's own songs left out), [current] the song
     * playing, [inQueue] the keys already queued.
     */
    fun more(mode: String, original: List<Track>, current: Track, inQueue: Set<String>): List<Track> =
        moreAll(mode, original, current, inQueue + YourTaste.model.avoid).filter { it.key !in YourTaste.model.avoid }

    private fun moreAll(mode: String, original: List<Track>, current: Track, inQueue: Set<String>): List<Track> {
        val fresh = { list: List<Track> -> list.filter { it.key !in inQueue }.distinctBy { it.key } }
        return when (mode) {
            "sonic" -> {
                // The sound map, steered by the last few songs; without it, like "continuous".
                val seeds = (original.takeLast(3) + current).distinctBy { it.key }
                SmartMixes.sonicRadio(seeds, inQueue, 20).ifEmpty { fresh(Mixes.radio(current).drop(1)).take(20) }
            }
            "similar" -> {
                val seeds = original.ifEmpty { listOf(current) }.shuffled().take(4)
                fresh(seeds.flatMap { Mixes.radio(it).drop(1).take(8) }).shuffled().take(20)
            }
            "continuous" -> fresh(Mixes.radio(current).drop(1)).take(20)
            "album" -> {
                val have = inQueue.mapNotNull { Library.get(it)?.albumKey }.toHashSet() + current.albumKey
                val albums = Mixes.radio(current).drop(1).map { it.albumKey }.filter { it !in have }.distinct().take(2)
                val byAlbum = Library.visible().groupBy { it.albumKey }
                albums.flatMap { key ->
                    byAlbum[key].orEmpty().sortedWith(compareBy<Track>({ it.discNo }, { it.trackNo }, { it.title.lowercase() }))
                }
            }
            "reshuffle" -> {
                // The whole queue again in a new order, not starting with the song that just played.
                val again = original.ifEmpty { listOf(current) }.shuffled()
                if (again.size > 1 && again.first().key == current.key) again.drop(1) + again.first() else again
            }
            "random" -> {
                val pool = original.ifEmpty { listOf(current) }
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
