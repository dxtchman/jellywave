package com.andy.jellywave

import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Timeline
import com.andy.jellywave.core.AudioEngine
import com.andy.jellywave.core.EngineItem
import javax.swing.SwingUtilities

/** The Android code calls the player a MediaController (screens) or an ExoPlayer (the service): here they're one. */
typealias MediaController = QueuePlayer
typealias ExoPlayer = QueuePlayer

/**
 * The queue and its player for the desktop, with the same behaviour and calls as Media3's player on the phone
 * (so the Android app's playback code runs unchanged), playing through the desktop [AudioEngine]: the engine
 * plays the current song and has the next one ready, gapless or blended as [plan] says. Main thread only.
 */
class QueuePlayer(
    val engine: AudioEngine,
    /** How to play an item (stream address, volume leveling), or null if it can't be played. */
    private val resolve: (MediaItem) -> EngineItem?,
) : Player, AudioEngine.Listener {
    private val items = ArrayList<MediaItem>()
    private var index = C.INDEX_UNSET
    private val listeners = ArrayList<Player.Listener>()
    private var state = Player.STATE_IDLE
    private var pendingPos = 0L
    /** What the engine is playing (item identity), and what it has queued next. */
    private var loaded: MediaItem? = null
    private var queuedNext: MediaItem? = null
    private var queuedPlan: AutomixCore.Plan? = null

    /** Automix: works out how to move from the current item into the next (null = gapless). */
    var planner: ((MediaItem, MediaItem) -> AutomixCore.Plan?)? = null
    /** Remote buttons (media keys, lock screen, MPRIS). */
    var onRemote: ((String) -> Unit)? = null

    init { engine.setListener(this) }

    // ------------------------------------------------------------------ reading

    val mediaItemCount: Int get() = items.size
    fun getMediaItemAt(i: Int): MediaItem = items[i]
    val currentMediaItem: MediaItem? get() = items.getOrNull(index)
    val currentMediaItemIndex: Int get() = if (items.isEmpty()) 0 else index.coerceIn(0, items.size - 1)
    val currentTimeline: Timeline get() = Timeline(items.size)
    val nextMediaItemIndex: Int get() = if (items.isEmpty()) C.INDEX_UNSET else currentTimeline.getNextWindowIndex(currentMediaItemIndex, repeatMode, false)
    val previousMediaItemIndex: Int get() = if (items.isEmpty()) C.INDEX_UNSET else currentTimeline.getPreviousWindowIndex(currentMediaItemIndex, repeatMode, false)
    fun hasNextMediaItem() = nextMediaItemIndex != C.INDEX_UNSET
    fun hasPreviousMediaItem() = previousMediaItemIndex != C.INDEX_UNSET
    val playbackState: Int get() = state
    val isPlaying: Boolean get() = playWhenReady && state == Player.STATE_READY && engine.isPlaying()
    val isLoading: Boolean get() = false
    val currentPosition: Long get() = if (loaded != null && loaded === currentMediaItem) engine.positionMs() else pendingPos
    val duration: Long get() = if (loaded != null && loaded === currentMediaItem) engine.durationMs().takeIf { it > 0 } ?: C.TIME_UNSET else C.TIME_UNSET
    val contentPosition: Long get() = currentPosition
    val bufferedPosition: Long get() = currentPosition

    var playWhenReady = false
        set(v) {
            if (field == v) return
            field = v
            if (v) { if (state == Player.STATE_READY) engine.resume() } else engine.pause()
            emit(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_IS_PLAYING_CHANGED) {
                it.onPlayWhenReadyChanged(v, Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST); it.onIsPlayingChanged(isPlaying)
            }
        }

    var repeatMode = Player.REPEAT_MODE_OFF
        set(v) {
            if (field == v) return
            field = v
            refreshNext()
            emit(Player.EVENT_REPEAT_MODE_CHANGED) { it.onRepeatModeChanged(v) }
        }

    var shuffleModeEnabled = false
        set(v) {
            if (field == v) return
            field = v
            emit(Player.EVENT_SHUFFLE_MODE_ENABLED_CHANGED) { it.onShuffleModeEnabledChanged(v) }
        }

    var playbackParameters = PlaybackParameters.DEFAULT
        set(v) {
            field = v
            engine.setSpeed(v.speed, v.pitch)
            emit(Player.EVENT_PLAYBACK_PARAMETERS_CHANGED) {}
        }

    var volume = 1f
        set(v) { field = v.coerceIn(0f, 1f); applyVolume() }
    /** The app's volume slider (desktop), multiplied with [volume] (fades, DJ, sleep timer). */
    var userVolume = 1f
        set(v) { field = v.coerceIn(0f, 1f); applyVolume() }
    private fun applyVolume() = engine.setVolume(volume * userVolume)

    var skipSilenceEnabled = false
    var pauseAtEndOfMediaItems = false
        set(v) { field = v; refreshNext() }

    fun addListener(l: Player.Listener) { listeners += l }
    fun removeListener(l: Player.Listener) { listeners -= l }

    // ------------------------------------------------------------------ the queue

    fun setMediaItems(list: List<MediaItem>, startIndex: Int = 0, startPositionMs: Long = 0L) {
        val old = position()
        items.clear()
        items.addAll(list)
        index = if (list.isEmpty()) C.INDEX_UNSET else (if (startIndex == C.INDEX_UNSET) 0 else startIndex).coerceIn(0, list.size - 1)
        pendingPos = if (startPositionMs == C.TIME_UNSET) 0 else startPositionMs.coerceAtLeast(0)
        loaded = null
        if (list.isEmpty()) { engine.stop(); state = Player.STATE_IDLE }
        else if (state != Player.STATE_IDLE) load(pendingPos)
        timelineChanged()
        emit(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY) {
            it.onMediaItemTransition(currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            it.onPositionDiscontinuity(old, position(), Player.DISCONTINUITY_REASON_REMOVE)
        }
    }

    fun setMediaItems(list: List<MediaItem>) = setMediaItems(list, 0, 0L)
    fun setMediaItem(item: MediaItem) = setMediaItems(listOf(item), 0, 0L)

    fun addMediaItems(list: List<MediaItem>) = addMediaItems(items.size, list)

    fun addMediaItems(at: Int, list: List<MediaItem>) {
        if (list.isEmpty()) return
        val p = at.coerceIn(0, items.size)
        val wasEmpty = items.isEmpty()
        items.addAll(p, list)
        if (wasEmpty) index = 0 else if (p <= index) index += list.size
        timelineChanged()
        if (wasEmpty) emit(Player.EVENT_MEDIA_ITEM_TRANSITION) { it.onMediaItemTransition(currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) }
    }

    fun addMediaItem(item: MediaItem) = addMediaItems(listOf(item))

    fun removeMediaItems(from: Int, to: Int) {
        val f = from.coerceIn(0, items.size)
        val t = to.coerceIn(f, items.size)
        if (f == t) return
        val cur = currentMediaItem
        val old = position()
        val removingCurrent = index in f until t
        repeat(t - f) { items.removeAt(f) }
        if (items.isEmpty()) {
            index = C.INDEX_UNSET
            loaded = null
            engine.stop()
            state = Player.STATE_IDLE
        } else if (removingCurrent) {
            index = f.coerceAtMost(items.size - 1)
            loaded = null
            if (state != Player.STATE_IDLE) load(0)
        } else if (index >= t) index -= (t - f)
        timelineChanged()
        if (removingCurrent || cur == null) emit(Player.EVENT_MEDIA_ITEM_TRANSITION, Player.EVENT_POSITION_DISCONTINUITY) {
            it.onMediaItemTransition(currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED)
            it.onPositionDiscontinuity(old, position(), Player.DISCONTINUITY_REASON_REMOVE)
        }
    }

    fun removeMediaItem(i: Int) = removeMediaItems(i, i + 1)

    fun moveMediaItem(from: Int, to: Int) {
        if (from !in items.indices || to !in items.indices || from == to) return
        val it = items.removeAt(from)
        items.add(to, it)
        index = when {
            index == from -> to
            from < index && to >= index -> index - 1
            from > index && to <= index -> index + 1
            else -> index
        }
        timelineChanged()
    }

    fun moveMediaItems(from: Int, to: Int, newIndex: Int) {
        val moving = items.subList(from, to).toList()
        repeat(moving.size) { items.removeAt(from) }
        val cur = currentMediaItem
        items.addAll(newIndex.coerceIn(0, items.size), moving)
        index = items.indexOfFirst { it === cur }.coerceAtLeast(0)
        timelineChanged()
    }

    fun replaceMediaItem(i: Int, item: MediaItem) = replaceMediaItems(i, i + 1, listOf(item))

    fun replaceMediaItems(from: Int, to: Int, list: List<MediaItem>) {
        val f = from.coerceIn(0, items.size)
        val t = to.coerceIn(f, items.size)
        val curInside = index in f until t
        val curOffset = index - f
        repeat(t - f) { items.removeAt(f) }
        items.addAll(f, list)
        if (curInside) {
            index = (f + curOffset).coerceAtMost(f + list.size - 1).coerceAtLeast(0)
            // The same song swapped for another version of it (karaoke stems): keep playing what's loaded until
            // the code that swapped it seeks.
        } else if (index >= t) index += list.size - (t - f)
        timelineChanged()
    }

    fun clearMediaItems() = setMediaItems(emptyList())

    // ------------------------------------------------------------------ transport

    fun prepare() {
        if (items.isEmpty()) return
        if (state == Player.STATE_IDLE || loaded == null) load(pendingPos)
    }

    fun play() {
        playWhenReady = true
        if (state == Player.STATE_READY) engine.resume()
    }

    fun pause() { playWhenReady = false }

    fun stop() {
        engine.stop()
        pendingPos = currentPosition
        loaded = null
        state = Player.STATE_IDLE
        emit(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED) { it.onPlaybackStateChanged(state); it.onIsPlayingChanged(false) }
    }

    fun release() { stop(); listeners.clear() }

    fun seekTo(ms: Long) {
        val cur = currentMediaItem ?: return
        val old = position()
        val to = ms.coerceAtLeast(0)
        if (loaded === cur && state == Player.STATE_READY) engine.seek(to) else { pendingPos = to; if (state == Player.STATE_ENDED) load(to) }
        emit(Player.EVENT_POSITION_DISCONTINUITY) { it.onPositionDiscontinuity(old, PositionNow(cur, index, to), Player.DISCONTINUITY_REASON_SEEK) }
    }

    fun seekTo(i: Int, ms: Long) {
        if (i !in items.indices) return
        if (i == index && loaded === currentMediaItem) return seekTo(ms)
        val old = position()
        index = i
        pendingPos = if (ms == C.TIME_UNSET) 0 else ms.coerceAtLeast(0)
        if (state != Player.STATE_IDLE) load(pendingPos) else loaded = null
        emit(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_MEDIA_ITEM_TRANSITION) {
            it.onPositionDiscontinuity(old, position(), Player.DISCONTINUITY_REASON_SEEK)
            it.onMediaItemTransition(currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_SEEK)
        }
    }

    fun seekToDefaultPosition(i: Int) = seekTo(i, 0)
    fun seekToDefaultPosition() = seekTo(0)

    fun seekToNext() {
        val n = nextMediaItemIndex.takeIf { it != C.INDEX_UNSET && it != index } ?: if (currentMediaItemIndex + 1 < items.size) currentMediaItemIndex + 1 else return
        seekTo(n, 0)
    }

    fun seekToNextMediaItem() = seekToNext()

    fun seekToPrevious() {
        val prev = if (currentMediaItemIndex > 0) currentMediaItemIndex - 1 else C.INDEX_UNSET
        if (currentPosition > 3000 || prev == C.INDEX_UNSET) seekTo(0) else seekTo(prev, 0)
    }

    fun seekToPreviousMediaItem() { if (currentMediaItemIndex > 0) seekTo(currentMediaItemIndex - 1, 0) }

    // ------------------------------------------------------------------ the engine

    private class PositionNow(item: MediaItem?, i: Int, ms: Long) : Player.PositionInfo(item, i, ms)
    private fun position() = Player.PositionInfo(currentMediaItem, currentMediaItemIndex, currentPosition)

    private fun load(startMs: Long) {
        val item = currentMediaItem ?: return
        val e = resolve(item)
        loaded = item
        queuedNext = null
        queuedPlan = null
        if (e == null) {
            state = Player.STATE_READY
            emit(0) { it.onPlayerError(PlaybackException("This song can't be played")) }
            return
        }
        val wasState = state
        engine.play(e, startMs, autoPlay = playWhenReady)
        state = Player.STATE_READY
        if (wasState != state) emit(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED) { it.onPlaybackStateChanged(state); it.onIsPlayingChanged(isPlaying) }
        refreshNext()
    }

    /** Tells the engine what's next and how to get there (call again whenever the queue or Automix settings change). */
    fun refreshNext() {
        if (loaded == null || loaded !== currentMediaItem) return
        val ni = nextMediaItemIndex
        val next = if (ni == C.INDEX_UNSET || pauseAtEndOfMediaItems) null else items.getOrNull(ni)
        val plan = if (next != null && !pauseAtEndOfMediaItems) planner?.invoke(loaded!!, next) else null
        if (next === queuedNext && plan == queuedPlan) return
        queuedNext = next
        queuedPlan = plan
        engine.setNext(next?.let(resolve), plan)
    }

    private fun timelineChanged() {
        refreshNext()
        emit(Player.EVENT_TIMELINE_CHANGED) { it.onTimelineChanged(currentTimeline, Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) }
    }

    private inline fun emit(vararg events: Int, crossinline call: (Player.Listener) -> Unit) {
        val ev = Player.Events(events.toSet())
        for (l in listeners.toList()) {
            runCatching { call(l) }
            runCatching { l.onEvents(this, ev) }
        }
    }

    private fun onMain(block: () -> Unit) = if (SwingUtilities.isEventDispatchThread()) block() else SwingUtilities.invokeLater(block)

    override fun onAdvanced(key: String) = onMain {
        val next = queuedNext ?: return@onMain
        if (next.mediaId != key) return@onMain
        val old = position().let { Player.PositionInfo(it.mediaItem, it.mediaItemIndex, engine.durationMs()) }
        val ni = items.indexOfFirst { it === next }.takeIf { it >= 0 } ?: return@onMain
        val same = ni == index
        index = ni
        loaded = next
        queuedNext = null
        queuedPlan = null
        refreshNext()
        emit(Player.EVENT_POSITION_DISCONTINUITY, Player.EVENT_MEDIA_ITEM_TRANSITION) {
            it.onPositionDiscontinuity(old, Player.PositionInfo(next, ni, 0), Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
            it.onMediaItemTransition(next, if (same) Player.MEDIA_ITEM_TRANSITION_REASON_REPEAT else Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
        }
    }

    override fun onEnded() = onMain {
        if (pauseAtEndOfMediaItems && hasNextMediaItem()) {
            // "Stop at the end of this song": the next song is lined up, paused at its start.
            val old = position()
            index = nextMediaItemIndex
            pendingPos = 0
            playWhenReady = false
            load(0)
            emit(Player.EVENT_PLAY_WHEN_READY_CHANGED, Player.EVENT_MEDIA_ITEM_TRANSITION) {
                it.onPlayWhenReadyChanged(false, Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM)
                it.onPositionDiscontinuity(old, position(), Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
                it.onMediaItemTransition(currentMediaItem, Player.MEDIA_ITEM_TRANSITION_REASON_AUTO)
            }
            return@onMain
        }
        state = Player.STATE_ENDED
        pendingPos = 0
        loaded = null
        emit(Player.EVENT_PLAYBACK_STATE_CHANGED, Player.EVENT_IS_PLAYING_CHANGED) { it.onPlaybackStateChanged(state); it.onIsPlayingChanged(false) }
    }

    override fun onError(key: String, message: String) = onMain {
        emit(0) { it.onPlayerError(PlaybackException(message)) }
    }

    override fun onRemoteCommand(command: String) = onMain { onRemote?.invoke(command) }
}
