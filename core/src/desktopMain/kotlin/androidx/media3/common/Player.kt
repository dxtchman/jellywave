package androidx.media3.common

import android.net.Uri
import android.os.Bundle

// Desktop stand-ins for the parts of Media3 the Android code uses. The real work is in com.andy.jellywave.QueuePlayer.

object C {
    const val TIME_UNSET = Long.MIN_VALUE + 1
    const val INDEX_UNSET = -1
    const val TRACK_TYPE_AUDIO = 1
}

class MediaMetadata private constructor(
    val title: CharSequence?, val artist: CharSequence?, val albumTitle: CharSequence?, val albumArtist: CharSequence?,
    val subtitle: CharSequence?, val artworkUri: Uri?, val durationMs: Long?,
) {
    fun buildUpon() = Builder().setTitle(title).setArtist(artist).setAlbumTitle(albumTitle).setAlbumArtist(albumArtist)
        .setSubtitle(subtitle).setArtworkUri(artworkUri).setDurationMs(durationMs)

    class Builder {
        private var title: CharSequence? = null
        private var artist: CharSequence? = null
        private var albumTitle: CharSequence? = null
        private var albumArtist: CharSequence? = null
        private var subtitle: CharSequence? = null
        private var artworkUri: Uri? = null
        private var durationMs: Long? = null
        fun setTitle(v: CharSequence?) = apply { title = v }
        fun setArtist(v: CharSequence?) = apply { artist = v }
        fun setAlbumTitle(v: CharSequence?) = apply { albumTitle = v }
        fun setAlbumArtist(v: CharSequence?) = apply { albumArtist = v }
        fun setSubtitle(v: CharSequence?) = apply { subtitle = v }
        fun setArtworkUri(v: Uri?) = apply { artworkUri = v }
        fun setDurationMs(v: Long?) = apply { durationMs = v }
        fun setDisplayTitle(v: CharSequence?) = this
        fun setIsPlayable(v: Boolean?) = this
        fun setIsBrowsable(v: Boolean?) = this
        fun setMediaType(v: Int?) = this
        fun setTrackNumber(v: Int?) = this
        fun setReleaseYear(v: Int?) = this
        fun setGenre(v: CharSequence?) = this
        fun setExtras(v: Bundle?) = this
        fun build() = MediaMetadata(title, artist, albumTitle, albumArtist, subtitle, artworkUri, durationMs)
    }

    companion object {
        val EMPTY = Builder().build()
        const val MEDIA_TYPE_MUSIC = 1
        const val MEDIA_TYPE_PLAYLIST = 2
        const val MEDIA_TYPE_FOLDER_MIXED = 3
    }
}

class MediaItem private constructor(
    val mediaId: String,
    val uri: Uri?,
    val mediaMetadata: MediaMetadata,
    val requestMetadata: RequestMetadata,
) {
    class LocalConfiguration(val uri: Uri)
    val localConfiguration: LocalConfiguration? get() = uri?.let { LocalConfiguration(it) }

    class RequestMetadata private constructor(val extras: Bundle?, val searchQuery: String?, val mediaUri: Uri?) {
        fun buildUpon() = Builder().setExtras(extras).setSearchQuery(searchQuery).setMediaUri(mediaUri)
        class Builder {
            private var extras: Bundle? = null
            private var searchQuery: String? = null
            private var mediaUri: Uri? = null
            fun setExtras(v: Bundle?) = apply { extras = v }
            fun setSearchQuery(v: String?) = apply { searchQuery = v }
            fun setMediaUri(v: Uri?) = apply { mediaUri = v }
            fun build() = RequestMetadata(extras, searchQuery, mediaUri)
        }
        companion object { val EMPTY = Builder().build() }
    }

    fun buildUpon(): Builder = Builder().setMediaId(mediaId).setUri(uri).setMediaMetadata(mediaMetadata).setRequestMetadata(requestMetadata)

    class Builder {
        private var id = ""
        private var uri: Uri? = null
        private var md = MediaMetadata.EMPTY
        private var rm = RequestMetadata.EMPTY
        fun setMediaId(v: String) = apply { id = v }
        fun setUri(v: Uri?) = apply { uri = v }
        fun setUri(v: String?) = apply { uri = v?.let { Uri.parse(it) } }
        fun setMediaMetadata(v: MediaMetadata) = apply { md = v }
        fun setRequestMetadata(v: RequestMetadata) = apply { rm = v }
        fun setMimeType(v: String?) = this
        fun setCustomCacheKey(v: String?) = this
        fun build() = MediaItem(id, uri, md, rm)
    }

    companion object {
        fun fromUri(uri: String) = Builder().setUri(uri).build()
    }
}

data class PlaybackParameters(val speed: Float, val pitch: Float = 1f) {
    companion object { val DEFAULT = PlaybackParameters(1f, 1f) }
}

open class PlaybackException(message: String?, val errorCode: Int = 1000) : Exception(message) {
    val errorCodeName: String get() = message ?: "ERROR_CODE_UNSPECIFIED"
}

interface Player {
    open class PositionInfo(val mediaItem: MediaItem?, val mediaItemIndex: Int, val positionMs: Long)

    class Events(private val set: Set<Int>) {
        fun contains(e: Int) = e in set
        fun containsAny(vararg e: Int) = e.any { it in set }
    }

    interface Listener {
        fun onEvents(player: Player, events: Events) {}
        fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {}
        fun onPositionDiscontinuity(oldPosition: PositionInfo, newPosition: PositionInfo, reason: Int) {}
        fun onTimelineChanged(timeline: Timeline, reason: Int) {}
        fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) {}
        fun onRepeatModeChanged(repeatMode: Int) {}
        fun onIsPlayingChanged(isPlaying: Boolean) {}
        fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {}
        fun onPlaybackStateChanged(playbackState: Int) {}
        fun onPlayerError(error: PlaybackException) {}
    }

    companion object {
        const val REPEAT_MODE_OFF = 0
        const val REPEAT_MODE_ONE = 1
        const val REPEAT_MODE_ALL = 2
        const val STATE_IDLE = 1
        const val STATE_BUFFERING = 2
        const val STATE_READY = 3
        const val STATE_ENDED = 4
        const val DISCONTINUITY_REASON_AUTO_TRANSITION = 0
        const val DISCONTINUITY_REASON_SEEK = 1
        const val DISCONTINUITY_REASON_REMOVE = 4
        const val MEDIA_ITEM_TRANSITION_REASON_REPEAT = 0
        const val MEDIA_ITEM_TRANSITION_REASON_AUTO = 1
        const val MEDIA_ITEM_TRANSITION_REASON_SEEK = 2
        const val MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED = 3
        const val TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED = 0
        const val PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST = 1
        const val PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM = 5
        const val EVENT_TIMELINE_CHANGED = 0
        const val EVENT_MEDIA_ITEM_TRANSITION = 1
        const val EVENT_PLAYBACK_STATE_CHANGED = 4
        const val EVENT_PLAY_WHEN_READY_CHANGED = 5
        const val EVENT_IS_PLAYING_CHANGED = 7
        const val EVENT_REPEAT_MODE_CHANGED = 8
        const val EVENT_SHUFFLE_MODE_ENABLED_CHANGED = 9
        const val EVENT_POSITION_DISCONTINUITY = 11
        const val EVENT_PLAYBACK_PARAMETERS_CHANGED = 12
    }
}

/** The queue's order (no shuffle order: Sonicwave shuffles the queue itself). */
class Timeline(private val count: Int) {
    fun getNextWindowIndex(i: Int, repeatMode: Int, shuffle: Boolean): Int = when {
        repeatMode == Player.REPEAT_MODE_ONE -> i
        i + 1 < count -> i + 1
        repeatMode == Player.REPEAT_MODE_ALL && count > 0 -> 0
        else -> C.INDEX_UNSET
    }
    fun getPreviousWindowIndex(i: Int, repeatMode: Int, shuffle: Boolean): Int = when {
        repeatMode == Player.REPEAT_MODE_ONE -> i
        i - 1 >= 0 -> i - 1
        repeatMode == Player.REPEAT_MODE_ALL && count > 0 -> count - 1
        else -> C.INDEX_UNSET
    }
    val windowCount: Int get() = count
    fun isEmpty() = count == 0
}
