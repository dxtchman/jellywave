package com.andy.jellywave

import org.json.JSONObject

enum class Source { LOCAL, JELLYFIN, PODCAST }

/**
 * One song, from either the phone or Jellyfin.
 * key is "local:<MediaStore id>", or "<jf|emby|plex>:<server item id>" for media server songs (Source.JELLYFIN,
 * which stands for any media server). Emby and Plex ids carry a server prefix: "<ns>~<id>".
 */
data class Track(
    val key: String,
    val source: Source,
    val title: String,
    val artist: String,
    val album: String,
    val albumKey: String,
    val albumArtist: String,
    val durationMs: Long,
    val trackNo: Int,
    val discNo: Int,
    val year: Int,
    /** Local: content:// uri of the file. Jellyfin: unused (stream url is built at play time). */
    val uri: String,
    /** Local: content:// uri of the file (thumbnail is read from it). Jellyfin/Emby: "jfimg:<itemId>:<tag>". Plex: "plximg:<path>". */
    val art: String?,
    /** Local: MediaStore album art uri, used for the notification. */
    val notifArt: String?,
    val folder: String,
    val path: String,
    val gainDb: Float?,
    val addedAt: Long,
    val container: String,
    val genre: String,
    /** Every genre tag, "|"-separated (Jellyfin songs often have several). [genre] is the first one. */
    val genres: String = "",
) {
    val id: String get() = key.substringAfter(':')
    val artistOrAlbumArtist: String get() = albumArtist.ifBlank { artist }

    fun toJson(): JSONObject = JSONObject().apply {
        put("k", key); put("s", source.name); put("t", title); put("a", artist); put("al", album)
        put("ak", albumKey); put("aa", albumArtist); put("d", durationMs); put("n", trackNo); put("dn", discNo)
        put("y", year); put("u", uri); put("art", art ?: ""); put("na", notifArt ?: ""); put("f", folder)
        put("p", path); if (gainDb != null) put("g", gainDb.toDouble()); put("at", addedAt); put("c", container)
        put("ge", genre)
        if (genres.isNotEmpty()) put("gs", genres)
    }

    companion object {
        // The web version reads saved songs with its own faster reader (core/src/wasmJsMain web/SavedTracks.kt), which
        // must read them exactly like this: a field added here goes there too.
        fun fromJson(o: JSONObject) = Track(
            key = o.getString("k"),
            source = Source.valueOf(o.getString("s")),
            title = o.optString("t"),
            artist = o.optString("a"),
            album = o.optString("al"),
            albumKey = o.optString("ak"),
            albumArtist = o.optString("aa"),
            durationMs = o.optLong("d"),
            trackNo = o.optInt("n"),
            discNo = o.optInt("dn"),
            year = o.optInt("y"),
            uri = o.optString("u"),
            art = o.optString("art").ifEmpty { null },
            notifArt = o.optString("na").ifEmpty { null },
            folder = o.optString("f"),
            path = o.optString("p"),
            gainDb = if (o.has("g")) o.getDouble("g").toFloat() else null,
            addedAt = o.optLong("at"),
            container = o.optString("c"),
            genre = o.optString("ge"),
            genres = o.optString("gs"),
        )
    }
}

data class Album(
    val key: String,
    val title: String,
    val artist: String,
    val year: Int,
    val art: String?,
    val source: Source,
    val tracks: List<Track>,
)

data class Artist(val name: String, val tracks: List<Track>) {
    val albumCount: Int get() = tracks.map { it.albumKey }.distinct().size
}

data class Folder(val path: String, val tracks: List<Track>) {
    val name: String get() = path.trimEnd('/').substringAfterLast('/').ifBlank { path }
}

data class UserPlaylist(val id: String, val name: String, val keys: List<String>)

data class RemotePlaylist(val id: String, val name: String, val count: Int, val art: String?)

/**
 * One line of lyrics. [timeMs] is -1 for plain (unsynced) lyrics. [cues] are word timings from the lyrics file when
 * it has them (character position in [text] -> time it's sung), empty otherwise.
 */
data class LyricLine(val timeMs: Long, val text: String, val cues: List<LyricCue> = emptyList())

/** A word starting at character [pos] of its line, sung at [timeMs]. */
data class LyricCue(val pos: Int, val timeMs: Long)

fun formatTime(ms: Long): String {
    if (ms < 0) return "0:00"
    val s = ms / 1000
    val h = s / 3600
    val m = (s % 3600) / 60
    val sec = s % 60
    return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
}

fun JSONObject.str(key: String, def: String = ""): String = if (isNull(key)) def else optString(key, def)
