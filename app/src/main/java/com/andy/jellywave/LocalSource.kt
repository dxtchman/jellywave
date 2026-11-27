package com.andy.jellywave

import android.content.ContentUris
import android.content.Context
import android.net.Uri
import android.provider.MediaStore

/** Reads the songs on the phone from Android's media library. */
object LocalSource {
    private val albumArtBase: Uri = Uri.parse("content://media/external/audio/albumart")

    fun scan(ctx: Context, minMs: Long): List<Track> {
        val out = ArrayList<Track>()
        val collection = MediaStore.Audio.Media.getContentUri(MediaStore.VOLUME_EXTERNAL)
        val projection = arrayOf(
            MediaStore.Audio.Media._ID,
            MediaStore.Audio.Media.TITLE,
            MediaStore.Audio.Media.ARTIST,
            MediaStore.Audio.Media.ALBUM,
            MediaStore.Audio.Media.ALBUM_ID,
            MediaStore.Audio.Media.ALBUM_ARTIST,
            MediaStore.Audio.Media.DURATION,
            MediaStore.Audio.Media.TRACK,
            MediaStore.Audio.Media.YEAR,
            MediaStore.Audio.Media.RELATIVE_PATH,
            MediaStore.Audio.Media.DATA,
            MediaStore.Audio.Media.DATE_ADDED,
            MediaStore.Audio.Media.DISPLAY_NAME,
            MediaStore.Audio.Media.GENRE,
        )
        val selection = "${MediaStore.Audio.Media.IS_MUSIC} != 0 AND ${MediaStore.Audio.Media.DURATION} >= ?"
        val cursor = try {
            ctx.contentResolver.query(collection, projection, selection, arrayOf(minMs.toString()), null)
        } catch (e: Exception) {
            null
        } ?: return out

        cursor.use { c ->
            val iId = c.getColumnIndexOrThrow(MediaStore.Audio.Media._ID)
            val iTitle = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TITLE)
            val iArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ARTIST)
            val iAlbum = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM)
            val iAlbumId = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ID)
            val iAlbumArtist = c.getColumnIndexOrThrow(MediaStore.Audio.Media.ALBUM_ARTIST)
            val iDuration = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DURATION)
            val iTrack = c.getColumnIndexOrThrow(MediaStore.Audio.Media.TRACK)
            val iYear = c.getColumnIndexOrThrow(MediaStore.Audio.Media.YEAR)
            val iRel = c.getColumnIndexOrThrow(MediaStore.Audio.Media.RELATIVE_PATH)
            val iData = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATA)
            val iAdded = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DATE_ADDED)
            val iName = c.getColumnIndexOrThrow(MediaStore.Audio.Media.DISPLAY_NAME)
            val iGenre = c.getColumnIndex(MediaStore.Audio.Media.GENRE)

            while (c.moveToNext()) {
                val id = c.getLong(iId)
                val uri = ContentUris.withAppendedId(collection, id).toString()
                val albumId = c.getLong(iAlbumId)
                val rawTrack = c.getInt(iTrack)
                val name = c.getString(iName) ?: ""
                val artist = c.getString(iArtist)?.takeUnless { it.isBlank() || it == "<unknown>" } ?: "Unknown artist"
                val album = c.getString(iAlbum)?.takeUnless { it.isBlank() } ?: "Unknown album"
                out += Track(
                    key = "local:$id",
                    source = Source.LOCAL,
                    title = c.getString(iTitle)?.takeUnless { it.isBlank() } ?: name.substringBeforeLast('.'),
                    artist = artist,
                    album = album,
                    albumKey = "local:album:$albumId",
                    albumArtist = c.getString(iAlbumArtist)?.takeUnless { it.isBlank() || it == "<unknown>" } ?: "",
                    durationMs = c.getLong(iDuration),
                    trackNo = rawTrack % 1000,
                    discNo = (rawTrack / 1000).coerceAtLeast(1),
                    year = c.getInt(iYear),
                    uri = uri,
                    art = uri,
                    notifArt = ContentUris.withAppendedId(albumArtBase, albumId).toString(),
                    folder = c.getString(iRel) ?: "",
                    path = c.getString(iData) ?: "",
                    gainDb = null,
                    addedAt = c.getLong(iAdded),
                    container = name.substringAfterLast('.', "").lowercase(),
                    genre = if (iGenre >= 0) c.getString(iGenre) ?: "" else "",
                )
            }
        }
        return out
    }
}
