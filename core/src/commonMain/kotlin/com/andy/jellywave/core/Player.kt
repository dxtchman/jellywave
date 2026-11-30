package com.andy.jellywave.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

@Serializable
private data class SavedQueue(val keys: List<String>, val index: Int, val positionMs: Long)

/**
 * The queue and what's playing, on top of the platform's [AudioEngine]: shuffle, repeat, next/previous, telling
 * the server what's playing, and the lyrics of the current song. The playhead lives in its own state
 * ([positionMs]) so only the progress bar and lyrics redraw while a song plays.
 */
class PlayerController(private val app: AppState, val engine: AudioEngine) : AudioEngine.Listener {
    var queue by mutableStateOf(emptyList<Track>())
        private set
    var index by mutableStateOf(-1)
        private set
    var playing by mutableStateOf(false)
        private set
    var shuffle by mutableStateOf(false)
        private set
    /** 0 off, 1 the whole queue, 2 this song. */
    var repeat by mutableStateOf(0)
        private set
    var positionMs by mutableLongStateOf(0L)
        private set
    var durationMs by mutableLongStateOf(0L)
        private set
    var lyrics by mutableStateOf<List<LyricLine>?>(null)
        private set
    var lyricsLoading by mutableStateOf(false)
        private set

    /** Sleep timer: when to stop (milliseconds since 1970), or stop at the end of this song; neither when off. */
    var sleepAtMs by mutableStateOf<Long?>(null)
        private set
    var sleepAfterSong by mutableStateOf(false)
        private set
    private var fading = false

    /** Stops after [minutes], or at the end of the song with [endOfSong]; 0 minutes and false turns it off. */
    fun setSleep(minutes: Int, endOfSong: Boolean = false) {
        sleepAfterSong = endOfSong
        sleepAtMs = if (minutes > 0 && !endOfSong) nowMs() + minutes * 60_000L else null
        if (fading) { engine.setVolume(app.volume); fading = false }
        // At the end of the song: nothing lined up after it, so it just stops there.
        queueNext()
    }

    private fun sleepNow() {
        sleepAtMs = null
        sleepAfterSong = false
        if (engine.isPlaying()) toggle()
        if (fading) { engine.setVolume(app.volume); fading = false }
    }

    /**
     * Radio: what happens when the queue is about to run out ("off", or one of [RadioModes.modes]). Hold the repeat
     * button to pick. The songs it adds are remembered, so "the queue you chose" never includes them.
     */
    var radioMode by mutableStateOf(app.platform.settings.getString("radio_mode", "off"))
        private set
    private val radioAdded = HashSet<String>()
    private var radioBusy = false

    fun changeRadio(mode: String) {
        radioMode = mode
        app.platform.settings.putString("radio_mode", mode)
        topUp()
    }

    /** With radio on and two songs or fewer left, adds more. */
    private fun topUp() {
        if (radioMode == "off" || radioBusy || repeat != 0) return
        val cur = current ?: return
        if (queue.size - index - 1 > 2) return
        radioBusy = true
        val original = queue.filter { it.key !in radioAdded }
        val inQueue = queue.map { it.key }.toSet()
        app.scope.launch {
            val more = runCatching { RadioModes.more(app, radioMode, original, cur, inQueue) }.getOrDefault(emptyList())
            radioBusy = false
            if (more.isEmpty() || current?.key != cur.key) return@launch
            more.forEach { radioAdded += it.key }
            val wasLast = nextIndex() == null
            queue = queue + more
            if (wasLast) queueNext()
        }
    }

    /** When the song playing began (seconds since 1970), for scrobbling. */
    private var startedAt = 0L

    /** The queue in its original order, to go back to when shuffle is turned off. */
    private var ordered: List<Track> = emptyList()
    private var reported: Track? = null
    private var lastReport = 0L
    private val lyricCache = HashMap<String, List<LyricLine>>()
    private var lyricJob: Job? = null

    val current: Track? get() = queue.getOrNull(index)

    init {
        engine.setListener(this)
        app.scope.launch {
            while (isActive) {
                delay(200)
                tick()
            }
        }
    }

    private fun tick() {
        sleepAtMs?.let { at ->
            val left = at - nowMs()
            // The last 15 seconds fade out, so it doesn't stop with a jolt.
            if (left <= 0) sleepNow()
            else if (left < 15_000 && engine.isPlaying()) { fading = true; engine.setVolume(app.volume * left / 15_000f) }
        }
        if (current == null) return
        playing = engine.isPlaying()
        positionMs = engine.positionMs()
        val d = engine.durationMs()
        durationMs = if (d > 0) d else current?.durationMs ?: 0
        val t = reported ?: return
        if (app.privateSession) return
        if (playing && positionMs - lastReport > 10_000 || positionMs < lastReport) {
            lastReport = positionMs
            val pos = positionMs
            app.scope.launch { app.server?.reportProgress(t.id, pos, !playing, t.durationMs) }
        }
        if (positionMs > 0 && positionMs % 15_000 < 200) saveQueue()
    }

    private fun item(t: Track, startMs: Long = 0): EngineItem? {
        // A radio station: its own live stream (nothing to do with the server).
        if (RadioBrowser.isRadio(t)) return EngineItem(key = t.key, url = t.uri, durationMs = 0, gainDb = null, title = t.title, artist = t.artist, album = t.album, artUrl = t.art)
        val s = app.server ?: return null
        val plain = s.streamUrl(t, app.quality, app.platform.stream)
        val offset = if (startMs > 0 && !s.seekable(plain)) startMs else 0
        return EngineItem(
            key = t.key,
            url = if (offset > 0) s.streamUrl(t, app.quality, app.platform.stream, offset) else plain,
            offsetMs = offset,
            durationMs = t.durationMs,
            gainDb = t.gainDb,
            title = t.title,
            artist = t.artist,
            album = t.album,
            artUrl = t.art?.let { s.imageUrl(it, 600) },
        )
    }

    private fun nextIndex(): Int? = when {
        queue.isEmpty() -> null
        repeat == 2 -> index
        index + 1 < queue.size -> index + 1
        repeat == 1 -> 0
        else -> null
    }

    private fun startAt(i: Int, startMs: Long = 0, autoPlay: Boolean = true) {
        val t = queue.getOrNull(i) ?: return
        index = i
        positionMs = startMs
        durationMs = t.durationMs
        val it = item(t, startMs) ?: return
        app.scope.launch {
            app.server?.prepareStream(it.url)
            engine.play(it, startMs, autoPlay)
            playing = autoPlay
            queueNext()
            onStarted(t)
        }
    }

    private fun queueNext() {
        val n = (if (sleepAfterSong) null else nextIndex())?.let { queue.getOrNull(it) }
        val it = n?.let { item(it) }
        app.scope.launch {
            if (it != null) app.server?.prepareStream(it.url)
            engine.setNext(it)
        }
    }

    private fun onStarted(t: Track) {
        val prev = reported
        val prevPos = positionMs
        if (prev != null && prev.key != t.key) Scrobbler.listened(app, prev, prevPos, startedAt)
        reported = t
        lastReport = 0
        startedAt = kotlinx.datetime.Clock.System.now().epochSeconds
        Scrobbler.nowPlaying(app, t)
        topUp()
        app.scope.launch {
            if (app.privateSession) return@launch
            val s = app.server ?: return@launch
            if (prev != null && prev.key != t.key && !RadioBrowser.isRadio(prev)) s.reportStop(prev.id, prevPos, prev.durationMs)
            if (!RadioBrowser.isRadio(t)) s.reportStart(t.id, t.durationMs)
        }
        loadLyrics(t)
        saveQueue()
    }

    fun play(list: List<Track>, start: Int = 0, shuffled: Boolean = false) {
        if (list.isEmpty()) return
        radioAdded.clear()
        app.remember(list)
        ordered = list
        shuffle = shuffled
        if (shuffled) {
            val first = list[start.coerceIn(0, list.size - 1)]
            queue = listOf(first) + (list - first).shuffled()
            startAt(0)
        } else {
            queue = list
            startAt(start.coerceIn(0, list.size - 1))
        }
    }

    fun playAt(i: Int) = startAt(i)

    fun toggle() {
        if (current == null) return
        if (engine.isPlaying()) engine.pause() else engine.resume()
        playing = engine.isPlaying()
        val t = reported ?: return
        if (app.privateSession) return
        val pos = positionMs
        app.scope.launch { app.server?.reportProgress(t.id, pos, !playing, t.durationMs) }
    }

    fun next() {
        if (queue.isEmpty()) return
        val n = if (index + 1 < queue.size) index + 1 else if (repeat != 0) 0 else return
        startAt(n)
    }

    fun previous() {
        if (queue.isEmpty()) return
        if (positionMs > 3000 || index == 0) seek(0) else startAt(index - 1)
    }

    fun seek(ms: Long) {
        val to = ms.coerceAtLeast(0)
        val t = current ?: return
        val s = app.server ?: return
        positionMs = to
        if (s.seekable(s.streamUrl(t, app.quality, app.platform.stream))) {
            engine.seek(to)
            return
        }
        // A live conversion: ask the server for a new one starting here.
        val it = item(t, to) ?: return
        val autoPlay = engine.isPlaying()
        app.scope.launch {
            s.prepareStream(it.url)
            engine.play(it, to, autoPlay)
            queueNext()
        }
    }

    fun toggleShuffle() {
        val cur = current ?: run { shuffle = !shuffle; return }
        shuffle = !shuffle
        queue = if (shuffle) listOf(cur) + (queue - cur).shuffled() else ordered.ifEmpty { queue }
        index = queue.indexOfFirst { it.key == cur.key }.coerceAtLeast(0)
        queueNext()
    }

    fun cycleRepeat() {
        repeat = (repeat + 1) % 3
        queueNext()
    }

    fun playNext(t: Track) {
        if (current == null) return play(listOf(t))
        queue = queue.toMutableList().apply { add(index + 1, t) }
        ordered = ordered + t
        queueNext()
    }

    fun addToQueue(t: Track) {
        if (current == null) return play(listOf(t))
        queue = queue + t
        ordered = ordered + t
        if (index == queue.size - 2) queueNext()
    }

    /** Moves the song at [from] to [to] (the one playing keeps playing). */
    fun move(from: Int, to: Int) {
        if (from !in queue.indices || to !in queue.indices || from == to) return
        val nextBefore = nextIndex()?.let { queue.getOrNull(it)?.key }
        val playingKey = current?.key
        val list = queue.toMutableList()
        val t = list.removeAt(from)
        list.add(to, t)
        queue = list
        index = when {
            from == index -> to
            from < index && to >= index -> index - 1
            from > index && to <= index -> index + 1
            else -> index
        }
        if (current?.key != playingKey) index = queue.indexOfFirst { it.key == playingKey }.coerceAtLeast(0)
        if (nextIndex()?.let { queue.getOrNull(it)?.key } != nextBefore) queueNext()
        saveQueue()
    }

    fun removeAt(i: Int) {
        if (i == index || i !in queue.indices) return
        queue = queue.toMutableList().apply { removeAt(i) }
        if (i < index) index-- else if (i == index + 1) queueNext()
    }

    fun stop() {
        engine.stop()
        reported?.let { t -> Scrobbler.listened(app, t, positionMs, startedAt) }
        reported?.takeIf { !app.privateSession }?.let { t -> val pos = positionMs; app.scope.launch { app.server?.reportStop(t.id, pos, t.durationMs) } }
        reported = null
        queue = emptyList()
        index = -1
        playing = false
        lyrics = null
    }

    // ---------- Engine callbacks (any thread) ----------

    override fun onAdvanced(key: String) {
        app.scope.launch {
            val n = nextIndex() ?: return@launch
            if (queue.getOrNull(n)?.key != key) return@launch
            val ended = reported
            index = n
            positionMs = 0
            durationMs = queue[n].durationMs
            if (ended != null) Scrobbler.listened(app, ended, ended.durationMs, startedAt)
            if (ended != null && !app.privateSession) app.server?.let { s -> launch { s.reportStop(ended.id, ended.durationMs, ended.durationMs) } }
            reported = null
            queueNext()
            onStarted(queue[n])
            // Sleep timer set to the end of the song: that song just ended.
            if (sleepAfterSong) sleepNow()
        }
    }

    override fun onRemoteCommand(command: String) {
        app.scope.launch {
            when {
                command == "toggle" -> toggle()
                command == "play" -> if (!engine.isPlaying()) toggle()
                command == "pause" -> if (engine.isPlaying()) toggle()
                command == "next" -> next()
                command == "previous" -> previous()
                command.startsWith("seek:") -> command.removePrefix("seek:").toLongOrNull()?.let { seek(it) }
            }
        }
    }

    override fun onEnded() {
        app.scope.launch {
            playing = false
            positionMs = 0
            // The sleep timer stopped it at the end of the song: the next one waits, paused, for the morning.
            if (sleepAfterSong) {
                sleepAfterSong = false
                nextIndex()?.let { startAt(it, autoPlay = false) }
            }
        }
    }

    override fun onError(key: String, message: String) {
        app.scope.launch { app.toast("Couldn't play that song: $message") }
    }

    // ---------- Lyrics ----------

    private fun loadLyrics(t: Track) {
        lyricJob?.cancel()
        if (RadioBrowser.isRadio(t)) { lyrics = emptyList(); lyricsLoading = false; return }
        lyricCache[t.key]?.let { lyrics = it; return }
        lyrics = null
        lyricsLoading = true
        lyricJob = app.scope.launch {
            val fromServer = runCatching { app.server?.lyrics(t.id) }.getOrNull()
            val text = if (Lyrics.isTimed(fromServer)) fromServer
            else (if (app.onlineLyrics) runCatching { Lyrics.online(t) }.getOrNull() else null)?.takeIf { Lyrics.isTimed(it) || fromServer == null } ?: fromServer
            val parsed = text?.let { Lyrics.parse(it) }.orEmpty()
            lyricCache[t.key] = parsed
            if (current?.key == t.key) {
                lyrics = parsed
                lyricsLoading = false
            }
        }
    }

    // ---------- Saved queue (picks up where it left off) ----------

    private fun saveQueue() {
        val q = SavedQueue(queue.map { it.key }, index, positionMs)
        app.files.write("queue.json", json.encodeToString(SavedQueue.serializer(), q))
    }

    /** Puts back the last queue (paused) once the library is in. */
    fun restore() {
        if (current != null) return
        val q = app.files.read("queue.json")?.let { runCatching { json.decodeFromString(SavedQueue.serializer(), it) }.getOrNull() } ?: return
        val list = q.keys.mapNotNull { app.track(it) }
        if (list.isEmpty()) return
        queue = list
        ordered = list
        startAt(q.index.coerceIn(0, list.size - 1), q.positionMs, autoPlay = false)
    }
}

private fun nowMs(): Long = kotlinx.datetime.Clock.System.now().toEpochMilliseconds()
