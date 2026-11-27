package com.andy.jellywave

import android.content.ComponentName
import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.content.ContextCompat
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.session.MediaController
import androidx.media3.session.SessionToken
import kotlin.random.Random

/** The screen's remote control for the player in [PlaybackService]. */
object PlayerUi {
    var controller by mutableStateOf<MediaController?>(null)
        private set
    var currentKey by mutableStateOf<String?>(null)
        private set
    var isPlaying by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)
        private set
    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    /** Playlist (window) indices in the order they'll play. */
    var order by mutableStateOf(listOf<Int>())
        private set
    var keys by mutableStateOf(listOf<String>())
        private set
    var index by mutableIntStateOf(0)
        private set
    var speed by mutableStateOf(1f)
        private set
    var pitch by mutableStateOf(1f)
        private set

    private var connecting = false

    val current: Track? get() = Library.get(currentKey)

    fun connect(ctx: Context) {
        if (controller != null || connecting) return
        connecting = true
        val token = SessionToken(ctx, ComponentName(ctx, PlaybackService::class.java))
        val future = MediaController.Builder(ctx, token).buildAsync()
        future.addListener({
            connecting = false
            val c = try {
                future.get()
            } catch (e: Exception) {
                return@addListener
            }
            controller = c
            c.addListener(listener)
            syncAll(c)
            if (c.mediaItemCount == 0 && Settings.resumeOnStart) restore(c)
        }, ContextCompat.getMainExecutor(ctx))
    }

    fun release() {
        controller?.removeListener(listener)
        controller?.release()
        controller = null
    }

    private val listener = object : Player.Listener {
        override fun onEvents(player: Player, events: Player.Events) {
            val c = controller ?: return
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) {
                syncQueue(c)
            }
            syncState(c)
        }
    }

    private fun syncAll(c: MediaController) {
        syncQueue(c)
        syncState(c)
    }

    private fun syncState(c: MediaController) {
        currentKey = c.currentMediaItem?.mediaId
        isPlaying = c.isPlaying
        buffering = c.playbackState == Player.STATE_BUFFERING
        shuffle = c.shuffleModeEnabled
        repeat = c.repeatMode
        index = c.currentMediaItemIndex
        speed = c.playbackParameters.speed
        pitch = c.playbackParameters.pitch
    }

    private fun syncQueue(c: MediaController) {
        val n = c.mediaItemCount
        keys = (0 until n).map { c.getMediaItemAt(it).mediaId }
        val tl = c.currentTimeline
        if (tl.isEmpty) {
            order = emptyList()
            return
        }
        val list = ArrayList<Int>(n)
        var i = tl.getFirstWindowIndex(c.shuffleModeEnabled)
        while (i != C.INDEX_UNSET && list.size < n) {
            list += i
            i = tl.getNextWindowIndex(i, Player.REPEAT_MODE_OFF, c.shuffleModeEnabled)
        }
        order = list
    }

    private fun restore(c: MediaController) {
        val saved = Queue.load()
        val items = saved.keys.mapNotNull { Library.get(it) }.map { item(it) }
        if (items.isEmpty()) return
        c.setMediaItems(items, saved.index.coerceIn(0, items.size - 1), saved.positionMs)
        c.prepare()
    }

    private fun item(t: Track): MediaItem =
        MediaItem.Builder().setMediaId(t.key).setMediaMetadata(Library.metadata(t)).build()

    // ---------- Actions ----------

    fun play(tracks: List<Track>, start: Int = 0, shuffled: Boolean = false, dj: Boolean = false) {
        val c = controller ?: return Library.toast("Player is still starting, try again")
        if (tracks.isEmpty()) return
        if (!dj) Dj.stop()
        c.shuffleModeEnabled = shuffled
        val s = if (shuffled) Random.nextInt(tracks.size) else start.coerceIn(0, tracks.size - 1)
        c.setMediaItems(tracks.map { item(it) }, s, 0L)
        c.prepare()
        c.play()
    }

    fun playNext(tracks: List<Track>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(tracks)
        c.addMediaItems((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), tracks.map { item(it) })
        Library.toast(if (tracks.size == 1) "Playing next: ${tracks[0].title}" else "Playing ${tracks.size} songs next")
    }

    fun addToQueue(tracks: List<Track>) {
        val c = controller ?: return
        if (c.mediaItemCount == 0) return play(tracks)
        c.addMediaItems(tracks.map { item(it) })
        Library.toast(if (tracks.size == 1) "Added ${tracks[0].title} to queue" else "Added ${tracks.size} songs to queue")
    }

    fun toggle() {
        val c = controller ?: return
        if (c.isPlaying) {
            c.pause()
        } else {
            if (c.playbackState == Player.STATE_IDLE) c.prepare()
            if (c.playbackState == Player.STATE_ENDED) c.seekToDefaultPosition(0)
            c.play()
        }
    }

    fun startDj() {
        val tracks = Dj.begin()
        if (tracks.isEmpty()) return Library.toast("Add some music first, then the DJ can play it")
        play(tracks, 0, shuffled = false, dj = true)
    }

    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }
    fun seekTo(ms: Long) { controller?.seekTo(ms) }
    fun position(): Long = controller?.currentPosition ?: 0L
    fun duration(): Long = controller?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: (current?.durationMs ?: 0L)

    fun toggleShuffle() { controller?.let { it.shuffleModeEnabled = !it.shuffleModeEnabled } }

    fun cycleRepeat() {
        val c = controller ?: return
        c.repeatMode = when (c.repeatMode) {
            Player.REPEAT_MODE_OFF -> Player.REPEAT_MODE_ALL
            Player.REPEAT_MODE_ALL -> Player.REPEAT_MODE_ONE
            else -> Player.REPEAT_MODE_OFF
        }
    }

    fun jumpTo(windowIndex: Int) {
        val c = controller ?: return
        c.seekToDefaultPosition(windowIndex)
        c.play()
    }

    fun removeAt(windowIndex: Int) { controller?.removeMediaItem(windowIndex) }

    fun move(from: Int, to: Int) {
        val c = controller ?: return
        if (from in 0 until c.mediaItemCount && to in 0 until c.mediaItemCount) c.moveMediaItem(from, to)
    }

    fun clearUpcoming() {
        val c = controller ?: return
        val cur = c.currentMediaItemIndex
        if (cur + 1 < c.mediaItemCount) c.removeMediaItems(cur + 1, c.mediaItemCount)
        if (cur > 0) c.removeMediaItems(0, cur)
    }

    fun setPlayback(speed: Float, pitch: Float) {
        controller?.playbackParameters = PlaybackParameters(speed, pitch)
        Settings.speed = speed
        Settings.pitch = pitch
        this.speed = speed
        this.pitch = pitch
    }

    fun setSkipSilence(on: Boolean) {
        Settings.skipSilence = on
        Engine.player?.skipSilenceEnabled = on
    }
}
