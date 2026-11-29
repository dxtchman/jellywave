package com.andy.jellywave.core

import kotlinx.serialization.Serializable

/**
 * One song on the active media server. [key] is "<jf|emby|plex>:<id>" (the same keys as the Android app), and
 * [id] is what the server calls it ("<ns>~<id>" for Emby and Plex, see [ServerAccount.ns]).
 */
@Serializable
data class Track(
    val key: String,
    val title: String,
    val artist: String,
    val album: String,
    val albumKey: String,
    val albumArtist: String = "",
    val durationMs: Long = 0,
    val trackNo: Int = 0,
    val discNo: Int = 1,
    val year: Int = 0,
    /** Jellyfin/Emby: the item id. Plex: the media part to stream ("/library/parts/..."). */
    val uri: String = "",
    /** "jfimg:<itemId>:<tag>" (Jellyfin, Emby) or "plximg:<path>" (Plex). */
    val art: String? = null,
    val container: String = "",
    val genre: String = "",
    /** Every genre, "|"-separated, when there's more than one. */
    val genres: String = "",
    val addedAt: Long = 0,
    val gainDb: Float? = null,
) {
    val id: String get() = key.substringAfter(':')
    val artistOrAlbumArtist: String get() = albumArtist.ifBlank { artist }
    val genreList: List<String> get() = genres.ifEmpty { genre }.split('|').filter { it.isNotBlank() }
}

data class Album(val key: String, val title: String, val artist: String, val year: Int, val art: String?, val tracks: List<Track>)

data class Artist(val name: String, val tracks: List<Track>) {
    val albumCount: Int get() = tracks.map { it.albumKey }.distinct().size
    val art: String? get() = tracks.firstNotNullOfOrNull { it.art }
}

@Serializable
data class RemotePlaylist(val id: String, val name: String, val count: Int, val art: String? = null)

/** One lyric line; [timeMs] is -1 for plain (untimed) lyrics. [cues] time single words when the file has them. */
data class LyricLine(val timeMs: Long, val text: String, val cues: List<LyricCue> = emptyList())

/** A word starting at character [pos] of its line, sung at [timeMs]. */
data class LyricCue(val pos: Int, val timeMs: Long)

fun formatTime(ms: Long): String {
    if (ms < 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    fun two(n: Long) = n.toString().padStart(2, '0')
    return if (h > 0) "$h:${two(m)}:${two(sec)}" else "$m:${two(sec)}"
}

/** Groups songs into albums, newest first within nothing: sorted by artist, then year, then title. */
fun albumsOf(tracks: List<Track>): List<Album> = tracks.groupBy { it.albumKey }.map { (key, ts) ->
    val sorted = ts.sortedWith(compareBy({ it.discNo }, { it.trackNo }, { it.title.lowercase() }))
    val f = sorted.first()
    Album(key, f.album, f.artistOrAlbumArtist, sorted.maxOf { it.year }, sorted.firstNotNullOfOrNull { it.art }, sorted)
}.sortedWith(compareBy({ it.artist.lowercase() }, { it.year }, { it.title.lowercase() }))

fun artistsOf(tracks: List<Track>): List<Artist> =
    tracks.groupBy { it.artistOrAlbumArtist.trim() }.filterKeys { it.isNotEmpty() }
        .map { (n, ts) -> Artist(n, ts) }.sortedBy { it.name.lowercase() }

/** Case- and accent-light text for searching and matching names. */
fun norm(s: String): String = s.lowercase().filter { it.isLetterOrDigit() }
