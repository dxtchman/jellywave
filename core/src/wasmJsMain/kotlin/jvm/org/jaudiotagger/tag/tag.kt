package org.jaudiotagger.tag

enum class FieldKey { TITLE, ARTIST, ALBUM_ARTIST, ALBUM, GENRE, YEAR, TRACK, DISC_NO, COMPOSER, LYRICS, COMMENT, BPM, MUSICBRAINZ_TRACK_ID, MUSICBRAINZ_RELEASEID, ARTISTS, ORIGINAL_YEAR, KEY, MOOD, ISRC }

interface Tag {
    fun getFirst(key: FieldKey): String
    fun getFirst(id: String): String
    fun getAll(key: FieldKey): List<String>
    val firstArtwork: org.jaudiotagger.tag.images.Artwork?
    fun getFirstArtwork() = firstArtwork
}
