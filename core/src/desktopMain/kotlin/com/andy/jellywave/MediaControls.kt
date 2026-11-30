package com.andy.jellywave

/**
 * The system's media controls (MPRIS on Linux, Now Playing and the media keys on the Mac): what's playing, and the
 * play/pause, next, previous, heart, thumbs-down, shuffle and repeat buttons. The desktop app sets [impl].
 */
object MediaControls {
    interface Impl {
        fun update(s: State)
    }

    data class State(
        val key: String?, val title: String, val artist: String, val album: String, val artUrl: String?, val lyric: String?,
        val playing: Boolean, val positionMs: Long, val durationMs: Long, val liked: Boolean, val disliked: Boolean,
        val shuffle: Boolean, val repeat: Int,
    )

    @Volatile var impl: Impl? = null

    fun update() {
        val i = impl ?: return
        val p = Engine.player ?: return
        val t = Library.get(p.currentMediaItem?.mediaId)
        runCatching {
            i.update(State(
                key = t?.key, title = t?.title.orEmpty(), artist = t?.artist.orEmpty(), album = t?.album.orEmpty(),
                artUrl = t?.art?.let { Server.imageUrl(it, 600) }, lyric = DesktopPlayback.lyricNow,
                playing = p.isPlaying, positionMs = p.currentPosition, durationMs = p.duration.coerceAtLeast(0),
                liked = t != null && Library.isFavorite(t), disliked = t != null && YourTaste.isDisliked(t),
                shuffle = PlayerUi.shuffle, repeat = p.repeatMode,
            ))
        }
        Engine.audio?.setMediaState(t != null && Library.isFavorite(t), t != null && YourTaste.isDisliked(t), PlayerUi.shuffle, p.repeatMode)
    }
}
