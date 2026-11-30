package com.andy.jellywave

import kotlinx.coroutines.launch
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
    /** What a radio station says it's playing right now (from the stream), or null. */
    var streamTitle by mutableStateOf<String?>(null)
    var isPlaying by mutableStateOf(false)
        private set
    var buffering by mutableStateOf(false)
        private set

    /**
     * Shuffle is done by actually shuffling the queue (and remembering the original order),
     * so what you see in the queue is always the real play order and can be rearranged.
     */
    var shuffle by mutableStateOf(false)
        private set
    private var unshuffled: List<String> = emptyList()
    /** Songs Smart Shuffle slipped in as recommendations (shown with a ✨ in the queue). */
    var smartKeys by mutableStateOf(setOf<String>())
        private set

    /** Smart Shuffle: adds a recommended song after every few songs. */
    private fun withRecommendations(list: List<Track>): List<Track> {
        if (!Settings.smartShuffle || list.size < 3) { smartKeys = emptySet(); return list }
        val have = list.map { it.key }.toHashSet()
        val recs = list.shuffled().take(4).flatMap { Mixes.radio(it).drop(1) }.filter { it.key !in have }.distinctBy { it.key }.shuffled()
        if (recs.isEmpty()) { smartKeys = emptySet(); return list }
        val out = ArrayList<Track>()
        var r = 0
        list.forEachIndexed { i, t ->
            out += t
            if (i % 3 == 2 && r < recs.size) out += recs[r++]
        }
        smartKeys = recs.take(r).map { it.key }.toSet()
        return out
    }

    var repeat by mutableIntStateOf(Player.REPEAT_MODE_OFF)
        private set
    /** Queue positions in play order. */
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
            if (c.shuffleModeEnabled) c.shuffleModeEnabled = false
            shuffle = Settings.prefs.getBoolean(Servers.pk("shuffle_on"), false)
            unshuffled = Settings.prefs.getString(Servers.pk("shuffle_orig"), "")!!.split('\n').filter { it.isNotEmpty() }
            c.addListener(listener)
            syncAll(c)
            if (c.mediaItemCount == 0 && Settings.resumeOnStart) Library.whenLoaded { if (c.mediaItemCount == 0) restore(c) }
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
            if (events.containsAny(Player.EVENT_TIMELINE_CHANGED, Player.EVENT_REPEAT_MODE_CHANGED)) syncQueue(c)
            syncState(c)
        }
    }

    private fun syncAll(c: MediaController) {
        syncQueue(c)
        syncState(c)
    }

    /** The songs a skip shows next: the next two, and the one before. */
    fun around(): List<Track> {
        val c = controller ?: return emptyList()
        val i = c.currentMediaItemIndex
        return listOf(i + 1, i + 2, i - 1).filter { it in 0 until c.mediaItemCount }.mapNotNull { Library.get(c.getMediaItemAt(it).mediaId) }
    }

    private fun syncState(c: MediaController) {
        currentKey = c.currentMediaItem?.mediaId
        Upcoming.changed(currentKey, c.currentMediaItemIndex, c.mediaItemCount)
        val cur = Library.get(currentKey)
        streamTitle = if (!RadioBrowser.isRadio(cur)) null else c.mediaMetadata.title?.toString()?.trim()?.takeIf { it.isNotBlank() && it != cur?.title }
        isPlaying = c.isPlaying
        buffering = c.playbackState == Player.STATE_BUFFERING
        repeat = c.repeatMode
        index = c.currentMediaItemIndex
        speed = c.playbackParameters.speed
        pitch = c.playbackParameters.pitch
    }

    private fun syncQueue(c: MediaController) {
        val n = c.mediaItemCount
        keys = (0 until n).map { c.getMediaItemAt(it).mediaId }
        order = (0 until n).toList()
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

    private fun setShuffle(on: Boolean, original: List<String>) {
        shuffle = on
        unshuffled = original
        Settings.prefs.edit().putBoolean(Servers.pk("shuffle_on"), on).putString(Servers.pk("shuffle_orig"), original.joinToString("\n")).apply()
    }

    // ---------- Actions ----------

    fun play(tracks0: List<Track>, start0: Int = 0, shuffled: Boolean = false, dj: Boolean = false) {
        val c = controller ?: return Library.toast("Player is still starting, try again")
        // Blocked songs never play (the start moves to the same song in the list without them).
        val tracks = Blocked.filter(tracks0)
        val start = tracks0.getOrNull(start0)?.let { s -> tracks.indexOfFirst { it.key == s.key } }?.takeIf { it >= 0 } ?: 0
        if (tracks.isEmpty()) return
        if (!dj) Dj.stop()
        c.shuffleModeEnabled = false
        if (shuffled) {
            val first = Random.nextInt(tracks.size)
            val list = withRecommendations(listOf(tracks[first]) + mixShuffle(tracks.filterIndexed { i, _ -> i != first }, { it.key }, tracks[first].key))
            setShuffle(true, tracks.map { it.key })
            c.setMediaItems(list.map { item(it) }, 0, 0L)
        } else {
            setShuffle(false, emptyList())
            smartKeys = emptySet()
            c.setMediaItems(tracks.map { item(it) }, start.coerceIn(0, tracks.size - 1), 0L)
        }
        c.prepare()
        c.play()
    }

    fun playNext(tracks0: List<Track>) {
        val c = controller ?: return
        val tracks = Blocked.filter(tracks0).ifEmpty { return }
        if (c.mediaItemCount == 0) return play(tracks)
        c.addMediaItems((c.currentMediaItemIndex + 1).coerceAtMost(c.mediaItemCount), tracks.map { item(it) })
        Library.toast(if (tracks.size == 1) "Playing next: ${tracks[0].title}" else "Playing ${tracks.size} songs next")
    }

    fun addToQueue(tracks0: List<Track>) {
        val c = controller ?: return
        val tracks = Blocked.filter(tracks0).ifEmpty { return }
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

    /** Starts the DJ. Its first sets are worked out off the main thread (a big library takes a moment). */
    fun startDj(request: String? = null) {
        com.andy.jellywave.ui.UiState.scope.launch {
            Dj.workingLabel = if (request != null) "Finding ${request.trim().take(48)}…" else "Getting the DJ ready…"
            Dj.working = true
            val tracks = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching { Dj.begin(request) }.getOrDefault(emptyList()) }
            if (tracks.isEmpty()) { Dj.working = false; return@launch Library.toast("Add some music first, then the DJ can play it") }
            // The opening line is normally already on the phone (prepared in the background); if it's still being
            // made, give it a moment so the DJ talks from the first second.
            // No waiting: if the opening line isn't on the phone, the DJ greets with an always-ready line instead.
            Dj.firstSongPending = true
            Dj.working = false
            play(tracks, 0, shuffled = false, dj = true)
        }
    }

    /** "Switch it up" (like Spotify's DJ button): drops the rest of this set and jumps to a different kind of set. */
    fun djSwitch() {
        // Read on the main thread: the media controller refuses calls from others (that made Switch it up fail
        // without a word).
        val current = controller?.currentMediaItem?.mediaId
        Dj.workingLabel = "Switching it up…"
        djReplace { Dj.switchUp(current) }
    }

    /** Asks the DJ for something ("something chill from the 90s"): a set built from that sentence, right away. */
    fun djRequest(text: String) {
        if (text.isBlank()) return
        if (!Dj.active) return startDj(text)
        // Answer right away (the words are made ahead), like a real DJ, while the set is put together.
        Dj.ack().let { a -> if (PcVoice.ready(a)) Engine.djSay?.invoke(a) }
        Dj.workingLabel = "Finding ${text.trim().take(48)}…"
        djReplace { Dj.request(text) }
    }

    /**
     * Swaps what's queued after this song for a set made by [make] (off the main thread), waits a few seconds
     * for the PC to make the DJ's line so it's said right as the new set starts, then skips to it.
     */
    private fun djReplace(make: () -> List<Track>) {
        val c = controller ?: return
        if (Dj.working) return
        Dj.working = true
        com.andy.jellywave.ui.UiState.scope.launch {
            try {
                val set = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { runCatching(make).getOrDefault(emptyList()) }
                if (set.isEmpty()) return@launch Library.toast("The DJ couldn't find songs for that. Try saying it another way.")
                // The line is usually made already (a spare set is kept ready); if not, the PC takes a second or two.
                val line = Dj.intros[set[0].key]
                val waitUntil = System.currentTimeMillis() + 4_000
                while (line != null && Settings.djVoice && PcVoice.usable() && !PcVoice.ready(line) && System.currentTimeMillis() < waitUntil) {
                    kotlinx.coroutines.delay(150)
                }
                val at = c.currentMediaItemIndex + 1
                if (at < c.mediaItemCount) c.removeMediaItems(at, c.mediaItemCount)
                c.addMediaItems(set.map { item(it) })
                c.seekToNext()
                // The DJ always plays: switching or asking while paused starts the music too.
                if (c.playbackState == Player.STATE_IDLE) c.prepare()
                c.play()
            } finally {
                // Never left "working": that greyed out Switch it up for good after one failure.
                Dj.working = false
            }
        }
    }

    fun next() { controller?.seekToNext() }
    fun previous() { controller?.seekToPrevious() }
    fun seekTo(ms: Long) { controller?.seekTo(ms) }
    /**
     * Where the song is. Read straight from the player when it's in this app (exact, to the millisecond, which
     * lyrics need); the media controller's copy is an estimate that can drift between updates.
     */
    fun position(): Long {
        val p = Engine.player
        if (p != null && !Engine.casting && android.os.Looper.myLooper() == android.os.Looper.getMainLooper() && p.currentMediaItem != null) {
            return p.currentPosition
        }
        return controller?.currentPosition ?: 0L
    }
    fun duration(): Long = controller?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: (current?.durationMs ?: 0L)

    /** Shuffle on: the playing song stays, everything else is shuffled after it. Off: the original order comes back. */
    /**
     * A shuffle, or with Automix's "Pick songs that mix" one where neighbours have close tempos (so nearly every
     * change can blend beat to beat), starting from the song that's playing.
     */
    private fun <T> mixShuffle(list: List<T>, key: (T) -> String, startKey: String?): List<T> {
        if (!Settings.beatmatch || !Settings.automixPick || list.size < 3) return list.shuffled()
        val ids = list.indices.map { it.toString() }
        val bpm: (String) -> Double? = { id -> if (id == "start") startKey?.let(Automix::bpmOf) else Automix.bpmOf(key(list[id.toInt()])) }
        return Automix.order(listOf("start") + ids, bpm, "start").filter { it != "start" }.map { list[it.toInt()] }
    }

    /** Another account is signed in: its own shuffle state. */
    fun accountChanged() {
        shuffle = Settings.prefs.getBoolean(Servers.pk("shuffle_on"), false)
        unshuffled = Settings.prefs.getString(Servers.pk("shuffle_orig"), "")!!.split('\n').filter { it.isNotEmpty() }
        smartKeys = emptySet()
    }

    fun toggleShuffle() {
        val c = controller ?: return
        val n = c.mediaItemCount
        if (n == 0) return setShuffle(!shuffle, emptyList())
        val cur = c.currentMediaItemIndex.coerceIn(0, n - 1)
        val items = (0 until n).map { c.getMediaItemAt(it) }
        val others = items.filterIndexed { i, _ -> i != cur }
        if (!shuffle) {
            if (cur != 0) c.moveMediaItem(cur, 0)
            val shuffledOthers = mixShuffle(others, { it.mediaId }, items[cur].mediaId)
            val withRecs = if (Settings.smartShuffle) {
                val tracks = shuffledOthers.mapNotNull { Library.get(it.mediaId) }
                withRecommendations(tracks).map { item(it) }
            } else shuffledOthers
            if (n > 1) c.replaceMediaItems(1, n, withRecs)
            setShuffle(true, items.map { it.mediaId })
        } else {
            val curKey = items[cur].mediaId
            val pool = HashMap<String, ArrayDeque<MediaItem>>()
            others.forEach { pool.getOrPut(it.mediaId) { ArrayDeque() }.addLast(it) }
            val before = ArrayList<MediaItem>()
            val after = ArrayList<MediaItem>()
            var seenCur = false
            for (k in unshuffled) {
                if (!seenCur && k == curKey) { seenCur = true; continue }
                val it = pool[k]?.removeFirstOrNull() ?: continue
                if (seenCur) after += it else before += it
            }
            // Songs added while shuffled go to the end, in the order they're in now.
            val used = java.util.Collections.newSetFromMap(java.util.IdentityHashMap<MediaItem, Boolean>())
            used.addAll(before)
            used.addAll(after)
            others.forEach { if (it !in used && it.mediaId !in smartKeys) after += it }
            smartKeys = emptySet()
            if (cur != 0) c.moveMediaItem(cur, 0)
            if (n > 1) c.removeMediaItems(1, n)
            if (after.isNotEmpty()) c.addMediaItems(after)
            if (before.isNotEmpty()) c.addMediaItems(0, before)
            setShuffle(false, emptyList())
        }
    }

    /** Turns radio on in a mode, or off ("off"). Looping the queue is off while radio is on, like Finamp. */
    fun setRadio(mode: String) {
        val c = controller
        if (mode == "off") {
            if (Settings.radioMode != "off") c?.repeatMode = Settings.repeatBeforeRadio
        } else if (Settings.radioMode == "off") {
            Settings.repeatBeforeRadio = c?.repeatMode ?: Player.REPEAT_MODE_OFF
            c?.repeatMode = Player.REPEAT_MODE_OFF
        }
        Settings.radioMode = mode
    }

    fun cycleRepeat() {
        val c = controller ?: return
        // While radio is on, a tap turns it off and goes back to how looping was before.
        if (Settings.radioMode != "off") return setRadio("off")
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

    /** Takes every copy of a song out of the queue except the one playing (a blocked song). */
    fun removeAll(key: String) {
        val c = controller ?: return
        for (i in c.mediaItemCount - 1 downTo 0) if (i != c.currentMediaItemIndex && c.getMediaItemAt(i).mediaId == key) c.removeMediaItem(i)
    }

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
