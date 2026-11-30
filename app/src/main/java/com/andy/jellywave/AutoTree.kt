package com.andy.jellywave

import android.net.Uri
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata

/**
 * What Android Auto (and other media browsers) see when browsing Sonicwave.
 * Songs inside a list get ids like "<listId>|<trackKey>", so tapping one plays the whole list from there.
 */
object AutoTree {
    const val ROOT = "root"
    const val DJ = "action:dj"
    const val SHUFFLE = "action:shuffle"

    private fun folder(id: String, title: String, subtitle: String? = null, art: String? = null, type: Int = MediaMetadata.MEDIA_TYPE_FOLDER_MIXED): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setArtworkUri(artUri(art))
                    .setIsBrowsable(true)
                    .setIsPlayable(false)
                    .setMediaType(type)
                    .build(),
            )
            .build()

    private fun action(id: String, title: String, subtitle: String): MediaItem =
        MediaItem.Builder()
            .setMediaId(id)
            .setMediaMetadata(
                MediaMetadata.Builder()
                    .setTitle(title)
                    .setSubtitle(subtitle)
                    .setIsBrowsable(false)
                    .setIsPlayable(true)
                    .setMediaType(MediaMetadata.MEDIA_TYPE_PLAYLIST)
                    .build(),
            )
            .build()

    private fun artUri(art: String?): Uri? = when {
        art == null -> null
        Server.isServerArt(art) -> Server.imageUrl(art, 300)?.let { Uri.parse(it) }
        else -> null
    }

    fun root(): MediaItem = folder(ROOT, "Sonicwave")

    fun trackItem(parent: String, t: Track): MediaItem =
        MediaItem.Builder().setMediaId("$parent|${t.key}").setMediaMetadata(Library.metadata(t)).build()

    suspend fun children(parentId: String): List<MediaItem> = when (parentId) {
        ROOT -> listOf(
            action(DJ, "DJ", "Endless mix with a voice host"),
            action(SHUFFLE, "Shuffle all", "${Library.visible().size} songs"),
            folder("foryou", "Made for you"),
            folder("recent", "Recently played"),
            folder("favorites", "Favorites"),
            folder("playlists", "Playlists", type = MediaMetadata.MEDIA_TYPE_FOLDER_PLAYLISTS),
            folder("albums", "Albums", type = MediaMetadata.MEDIA_TYPE_FOLDER_ALBUMS),
            folder("artists", "Artists", type = MediaMetadata.MEDIA_TYPE_FOLDER_ARTISTS),
        ) + if (Downloads.done.isNotEmpty()) listOf(folder("downloads", "Downloaded")) else emptyList()
        "foryou" -> Mixes.build().map { folder("mix:${it.id}", it.title, it.subtitle, it.tracks.firstNotNullOfOrNull { t -> t.art }, MediaMetadata.MEDIA_TYPE_PLAYLIST) }
        "playlists" ->
            Library.userPlaylists.map { folder("upl:${it.id}", it.name, "${it.keys.size} songs", type = MediaMetadata.MEDIA_TYPE_PLAYLIST) } +
                (if (Settings.offline) emptyList() else Library.remotePlaylists.map { folder("jfpl:${it.id}", it.name, "${it.count} songs", it.art, MediaMetadata.MEDIA_TYPE_PLAYLIST) })
        "albums" -> Library.albums(Library.visible()).sortedBy { it.title.lowercase() }
            .map { folder("album:${it.key}", it.title, it.artist, it.art, MediaMetadata.MEDIA_TYPE_ALBUM) }
        "artists" -> Library.artists(Library.visible())
            .map { folder("artist:${it.name}", it.name, "${it.tracks.size} songs", it.tracks.firstNotNullOfOrNull { t -> t.art }, MediaMetadata.MEDIA_TYPE_ARTIST) }
        else -> tracksFor(parentId).map { trackItem(parentId, it) }
    }

    /** The songs inside any list id. */
    suspend fun tracksFor(id: String): List<Track> {
        val vis = Library.visible()
        return when {
            id == "recent" -> Library.recentPlays.mapNotNull { Library.get(it) }.take(100)
            id == "favorites" -> vis.filter { Library.isFavorite(it) }.sortedBy { it.title.lowercase() }
            id == "downloads" -> Blocked.filter(Library.remote).filter { Downloads.has(it.id) }
            id == "songs" -> vis.sortedBy { it.title.lowercase() }
            id.startsWith("mix:") -> Mixes.byId(id.removePrefix("mix:"))?.tracks ?: emptyList()
            id.startsWith("upl:") -> Library.userPlaylists.firstOrNull { it.id == id.removePrefix("upl:") }?.keys?.mapNotNull { Library.get(it) } ?: emptyList()
            id.startsWith("jfpl:") -> try {
                Blocked.filter(Server.api.playlistTracks(id.removePrefix("jfpl:")).also { Library.remember(it) })
            } catch (e: Exception) {
                emptyList()
            }
            id.startsWith("album:") -> {
                val key = id.removePrefix("album:")
                vis.filter { it.albumKey == key }.sortedWith(compareBy({ it.discNo }, { it.trackNo }))
            }
            id.startsWith("artist:") -> {
                val n = id.removePrefix("artist:").lowercase()
                vis.filter { it.artistOrAlbumArtist.trim().lowercase() == n }.sortedWith(compareBy({ -it.year }, { it.album }, { it.discNo }, { it.trackNo }))
            }
            id.startsWith("search:") -> search(id.removePrefix("search:"))
            else -> emptyList()
        }
    }

    /** Used by voice search ("Hey Google, play … on Sonicwave") and the Auto search screen. */
    fun search(query: String): List<Track> {
        val q = query.trim().lowercase()
        val vis = Library.visible()
        if (q.isEmpty()) return vis.shuffled().take(100)
        val artist = vis.filter { it.artistOrAlbumArtist.lowercase() == q || it.artist.lowercase().contains(q) }
        val album = vis.filter { it.album.lowercase().contains(q) }.sortedWith(compareBy({ it.discNo }, { it.trackNo }))
        val title = vis.filter { it.title.lowercase().contains(q) }.sortedBy { if (it.title.lowercase() == q) 0 else 1 }
        val words = q.split(' ').filter { it.length > 1 }
        val loose = vis.filter { t -> val s = "${t.title} ${t.artist} ${t.album}".lowercase(); words.isNotEmpty() && words.all { s.contains(it) } }
        return when {
            title.any { it.title.lowercase() == q } -> (title + artist + loose).distinct()
            artist.size >= 3 -> artist.shuffled()
            album.isNotEmpty() -> album
            title.isNotEmpty() -> (title + loose).distinct()
            else -> loose
        }.take(200)
    }
}
