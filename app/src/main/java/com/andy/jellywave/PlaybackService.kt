package com.andy.jellywave

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Handler
import android.os.Looper
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.Tracks
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.DefaultHttpDataSource
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.Renderer
import androidx.media3.exoplayer.RenderersFactory
import androidx.media3.exoplayer.audio.DefaultAudioSink
import androidx.media3.exoplayer.audio.MediaCodecAudioRenderer
import androidx.media3.exoplayer.mediacodec.MediaCodecSelector
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.session.LibraryResult
import androidx.media3.session.MediaLibraryService
import androidx.media3.session.MediaSession
import com.google.common.collect.ImmutableList
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import com.google.common.util.concurrent.SettableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/** The player lives here, so music keeps going with the app closed. */
object Engine {
    @Volatile var player: ExoPlayer? = null
}

@UnstableApi
class PlaybackService : MediaLibraryService() {
    private var session: MediaLibrarySession? = null
    private lateinit var player: ExoPlayer
    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var reportedId: String? = null
    private var reportedDuration = 0L
    private var lastPos = 0L
    private var countedKey: String? = null
    private var localGainPending = false
    private var errorsInARow = 0

    // Volume is made of a few parts multiplied together, so fades, DJ voice-overs and the sleep timer don't fight.
    private var fadeVol = 1f
    private var duckVol = 1f
    private fun applyVolume() { player.volume = (fadeVol * duckVol).coerceIn(0f, 1f) }

    // ---------- setup ----------

    private fun buildPlayer(ctx: Context, processor: AudioProcessor, handleFocus: Boolean): ExoPlayer {
        val sink = DefaultAudioSink.Builder(ctx).setAudioProcessors(arrayOf(processor)).build()
        val renderers = RenderersFactory { handler, _, audioListener, _, _ ->
            arrayOf<Renderer>(MediaCodecAudioRenderer(ctx, MediaCodecSelector.DEFAULT, handler, audioListener, sink))
        }
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Jellywave/0.2")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        return ExoPlayer.Builder(ctx, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(ctx, http)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                handleFocus,
            )
            .setHandleAudioBecomingNoisy(handleFocus)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
    }

    override fun onCreate() {
        super.onCreate()
        Library.init(this)
        Eq.load()

        player = buildPlayer(this, Eq.processor, handleFocus = true)
        player.skipSilenceEnabled = Settings.skipSilence
        player.playbackParameters = PlaybackParameters(Settings.speed, Settings.pitch)
        player.addListener(listener)

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaLibrarySession.Builder(this, player, LibraryCallback())
            .setSessionActivity(open)
            .build()
        Engine.player = player
        main.post(crossfadeTick)
        Widget.refresh(this)
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaLibrarySession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        if (!player.playWhenReady || player.mediaItemCount == 0) {
            saveQueue()
            stopSelf()
        }
    }

    override fun onDestroy() {
        saveQueue()
        reportedId?.let { id -> val pos = lastPos; io.launch { Jellyfin.reportStop(id, pos) } }
        main.removeCallbacksAndMessages(null)
        Engine.player = null
        tail?.release()
        tail = null
        tts?.shutdown()
        tts = null
        session?.release()
        session = null
        player.release()
        Widget.refresh(this)
        io.launch { delay(3000); io.cancel() }
        ui.cancel()
        super.onDestroy()
    }

    // ---------- reporting / stats ----------

    private val tick = object : Runnable {
        override fun run() {
            lastPos = player.currentPosition
            reportedId?.let { id -> val pos = lastPos; io.launch { Jellyfin.reportProgress(id, pos, false) } }
            countPlayIfHalfway()
            main.postDelayed(this, 10_000)
        }
    }

    /** Counts a play once you've heard half of a song (or 4 minutes). */
    private fun countPlayIfHalfway() {
        val key = player.currentMediaItem?.mediaId ?: return
        if (key == countedKey) return
        val dur = player.duration.takeIf { it > 0 } ?: return
        if (player.currentPosition >= minOf(dur / 2, 240_000L)) {
            countedKey = key
            Library.notePlayed(key)
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val stopPos = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) reportedDuration else lastPos
            reportedId?.let { id -> io.launch { Jellyfin.reportStop(id, stopPos) } }
            val t = Library.get(mediaItem?.mediaId)
            reportedId = t?.takeIf { it.source == Source.JELLYFIN }?.id
            reportedDuration = t?.durationMs ?: 0L
            lastPos = 0L
            reportedId?.let { id -> io.launch { Jellyfin.reportStart(id) } }
            applyGain(t)
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) saveQueue()
            djOnTransition(mediaItem?.mediaId)
            Widget.refresh(this@PlaybackService)
        }

        override fun onTracksChanged(tracks: Tracks) {
            if (!localGainPending || !Settings.replayGain) return
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_AUDIO || group.length == 0) continue
                val md = group.getTrackFormat(0).metadata ?: continue
                for (i in 0 until md.length()) {
                    val gain = parseGain(md.get(i).toString())
                    if (gain != null) {
                        localGainPending = false
                        Eq.setReplayGain(gain + Settings.rgPreamp)
                        return
                    }
                }
            }
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            lastPos = player.currentPosition
            reportedId?.let { id -> val pos = lastPos; io.launch { Jellyfin.reportProgress(id, pos, !isPlaying) } }
            main.removeCallbacks(tick)
            if (isPlaying) {
                errorsInARow = 0
                main.postDelayed(tick, 10_000)
            } else {
                saveQueue()
                if (!player.playWhenReady) cancelCrossfade()
            }
            Widget.refresh(this@PlaybackService)
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && SleepTimer.endOfTrack) {
                SleepTimer.cancel()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            errorsInARow++
            val title = Library.get(player.currentMediaItem?.mediaId)?.title ?: "song"
            Library.toast("Couldn't play $title: ${error.errorCodeName}")
            if (errorsInARow < 5 && player.hasNextMediaItem()) {
                player.seekToNextMediaItem()
                player.prepare()
                player.play()
            }
        }
    }

    private fun applyGain(t: Track?) {
        if (!Settings.replayGain || t == null) {
            localGainPending = false
            Eq.setReplayGain(0f)
            return
        }
        val g = t.gainDb
        if (g != null) {
            localGainPending = false
            Eq.setReplayGain(g + Settings.rgPreamp)
        } else {
            localGainPending = true
            Eq.setReplayGain(Settings.rgPreamp.coerceAtMost(0f))
        }
    }

    private val gainRegex = Regex("""replaygain_track_gain\D{0,40}?(-?\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE)

    private fun parseGain(entry: String): Float? =
        gainRegex.find(entry)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()?.coerceIn(-24f, 24f)

    private fun saveQueue() {
        if (!::player.isInitialized) return
        Queue.save(
            (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId },
            player.currentMediaItemIndex,
            player.currentPosition,
        )
    }

    // ---------- crossfade ----------

    private var tail: ExoPlayer? = null
    private val tailProcessor = EqProcessor()
    private var armedFor: String? = null
    private var fading = false
    private var fadeStep = 0

    private fun tailPlayer(): ExoPlayer = tail ?: buildPlayer(this, tailProcessor, handleFocus = false).also { tail = it }

    /** Checks a few times a second whether it's time to start blending into the next song. */
    private val crossfadeTick = object : Runnable {
        override fun run() {
            main.postDelayed(this, 200)
            val sec = Settings.crossfadeSec
            if (sec <= 0 || fading || !player.isPlaying) return
            if (player.repeatMode == Player.REPEAT_MODE_ONE || !player.hasNextMediaItem()) return
            val dur = player.duration
            if (dur == C.TIME_UNSET || dur < sec * 2000L + 5000) return
            val cur = player.currentMediaItem ?: return
            val instance = "${player.currentMediaItemIndex}:${cur.mediaId}"
            if (!Settings.crossfadeSameAlbum) {
                val a = Library.get(cur.mediaId)?.albumKey
                val b = Library.get(player.getMediaItemAt(player.nextMediaItemIndex).mediaId)?.albumKey
                if (a != null && a == b) return
            }
            val remaining = (dur - player.currentPosition) / player.playbackParameters.speed
            val fadeMs = sec * 1000L
            if (remaining <= fadeMs + 3000 && armedFor != instance) {
                // Get a second player ready on the same song so the ending can keep going while the next one starts.
                armedFor = instance
                val t = tailPlayer()
                t.setMediaItem(cur)
                t.playbackParameters = player.playbackParameters
                t.seekTo(player.currentPosition)
                t.playWhenReady = false
                t.prepare()
            }
            if (remaining <= fadeMs && armedFor == instance) startCrossfade(fadeMs)
        }
    }

    private fun startCrossfade(fadeMs: Long) {
        val t = tail ?: return
        fading = true
        t.seekTo(player.currentPosition)
        t.volume = player.volume
        t.play()
        fadeVol = 0f
        applyVolume()
        player.seekToNextMediaItem()
        fadeStep = 0
        val steps = (fadeMs / 100).toInt().coerceAtLeast(1)
        main.post(object : Runnable {
            override fun run() {
                if (!fading) return
                fadeStep++
                val x = (fadeStep.toFloat() / steps).coerceIn(0f, 1f)
                fadeVol = sin(x * PI / 2).toFloat()
                applyVolume()
                t.volume = (cos(x * PI / 2).toFloat() * duckVol).coerceIn(0f, 1f)
                if (x >= 1f) finishCrossfade() else main.postDelayed(this, 100)
            }
        })
    }

    private fun finishCrossfade() {
        fading = false
        tail?.let { it.stop(); it.clearMediaItems() }
        fadeVol = 1f
        applyVolume()
    }

    private fun cancelCrossfade() {
        armedFor = null
        if (fading) finishCrossfade() else tail?.let { if (it.mediaItemCount > 0) { it.stop(); it.clearMediaItems() } }
    }

    // ---------- DJ ----------

    private var tts: TextToSpeech? = null
    private var ttsReady = false
    private var pendingSpeech: String? = null

    private fun djOnTransition(key: String?) {
        if (!Dj.active) return
        Dj.onTrackStarted(key)
        val line = key?.let { Dj.intros.remove(it) }
        if (line != null && Settings.djVoice) speak(line)
        // Keep the DJ going: add another set when we're close to the end.
        val left = player.mediaItemCount - player.currentMediaItemIndex - 1
        if (left < 3) {
            val more = Dj.nextSet().mapNotNull { Library.mediaItemFor(it.key) }
            if (more.isNotEmpty()) player.addMediaItems(more)
        }
    }

    private fun speak(text: String) {
        duckVol = 0.25f
        applyVolume()
        val engine = tts
        if (engine == null) {
            pendingSpeech = text
            tts = TextToSpeech(this) { status ->
                main.post {
                    ttsReady = status == TextToSpeech.SUCCESS
                    if (ttsReady) pendingSpeech?.let { speakNow(it) } else unduck()
                    pendingSpeech = null
                }
            }
            return
        }
        if (!ttsReady) {
            pendingSpeech = text
            return
        }
        speakNow(text)
    }

    private fun speakNow(text: String) {
        val engine = tts ?: return unduck()
        duckVol = 0.25f
        applyVolume()
        engine.setAudioAttributes(
            android.media.AudioAttributes.Builder()
                .setUsage(android.media.AudioAttributes.USAGE_MEDIA)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SPEECH)
                .build(),
        )
        engine.setSpeechRate(1.05f)
        engine.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
            override fun onStart(utteranceId: String?) {}
            override fun onDone(utteranceId: String?) { main.post { unduck() } }
            @Deprecated("Deprecated in Java")
            override fun onError(utteranceId: String?) { main.post { unduck() } }
        })
        engine.speak(text, TextToSpeech.QUEUE_FLUSH, null, "dj")
    }

    private fun unduck() {
        ui.launch {
            for (i in 1..8) {
                duckVol = 0.25f + 0.75f * i / 8f
                applyVolume()
                delay(80)
            }
            duckVol = 1f
            applyVolume()
        }
    }

    // ---------- session / Android Auto ----------

    private fun resolve(item: MediaItem): List<MediaItem> {
        val id = item.mediaId
        val query = item.requestMetadata.searchQuery
        return when {
            id.isEmpty() && query != null -> AutoTree.search(query).mapNotNull { Library.mediaItemFor(it.key) }
            id.contains('|') -> listOfNotNull(Library.mediaItemFor(id.substringAfterLast('|')))
            else -> listOfNotNull(Library.mediaItemFor(id))
        }
    }

    private fun <T> future(block: suspend () -> T): ListenableFuture<T> {
        val f = SettableFuture.create<T>()
        ui.launch {
            try {
                f.set(block())
            } catch (e: Throwable) {
                f.setException(e)
            }
        }
        return f
    }

    private fun page(list: List<MediaItem>, page: Int, size: Int): ImmutableList<MediaItem> {
        if (size <= 0 || size == Int.MAX_VALUE) return ImmutableList.copyOf(list)
        val from = (page * size).coerceAtMost(list.size)
        return ImmutableList.copyOf(list.subList(from, (from + size).coerceAtMost(list.size)))
    }

    private inner class LibraryCallback : MediaLibrarySession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.flatMap { resolve(it) }.toMutableList())

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
            val single = mediaItems.singleOrNull()
            val id = single?.mediaId.orEmpty()
            val query = single?.requestMetadata?.searchQuery
            val expanded: Pair<List<Track>, Int>? = when {
                single == null -> null
                id == AutoTree.DJ -> Dj.begin() to 0
                id == AutoTree.SHUFFLE -> { Dj.stop(); Library.visible().shuffled() to 0 }
                id.contains('|') -> {
                    Dj.stop()
                    val parent = id.substringBeforeLast('|')
                    val key = id.substringAfterLast('|')
                    val tracks = AutoTree.tracksFor(parent)
                    tracks to tracks.indexOfFirst { it.key == key }.coerceAtLeast(0)
                }
                id.isEmpty() && query != null -> { Dj.stop(); AutoTree.search(query) to 0 }
                else -> null
            }
            if (expanded != null) {
                val items = expanded.first.mapNotNull { Library.mediaItemFor(it.key) }
                if (id == AutoTree.SHUFFLE) player.shuffleModeEnabled = false
                MediaSession.MediaItemsWithStartPosition(items, expanded.second.coerceIn(0, (items.size - 1).coerceAtLeast(0)), C.TIME_UNSET)
            } else {
                val items = mediaItems.flatMap { resolve(it) }
                val start = if (startIndex == C.INDEX_UNSET) C.INDEX_UNSET else startIndex.coerceIn(0, (items.size - 1).coerceAtLeast(0))
                MediaSession.MediaItemsWithStartPosition(items, start, startPositionMs)
            }
        }

        override fun onPlaybackResumption(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> {
            val saved = Queue.load()
            val items = saved.keys.mapNotNull { Library.mediaItemFor(it) }
            if (items.isEmpty()) return Futures.immediateFailedFuture(UnsupportedOperationException("Nothing to resume"))
            return Futures.immediateFuture(
                MediaSession.MediaItemsWithStartPosition(items, saved.index.coerceIn(0, items.size - 1), saved.positionMs),
            )
        }

        override fun onGetLibraryRoot(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<MediaItem>> = Futures.immediateFuture(LibraryResult.ofItem(AutoTree.root(), params))

        override fun onGetChildren(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            parentId: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            LibraryResult.ofItemList(page(AutoTree.children(parentId), page, pageSize), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> {
            val t = Library.get(mediaId.substringAfterLast('|'))
            return Futures.immediateFuture(
                if (t != null) LibraryResult.ofItem(AutoTree.trackItem(mediaId.substringBeforeLast('|', "songs"), t), null)
                else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE),
            )
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            session.notifySearchResultChanged(browser, query, AutoTree.search(query).size, params)
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> {
            val items = AutoTree.search(query).map { AutoTree.trackItem("search:$query", it) }
            return Futures.immediateFuture(LibraryResult.ofItemList(page(items, page, pageSize), params))
        }
    }
}

/** Remembers what was playing so it comes back after a restart. */
object Queue {
    data class Saved(val keys: List<String>, val index: Int, val positionMs: Long)

    fun save(keys: List<String>, index: Int, positionMs: Long) {
        Settings.prefs.edit()
            .putString("q_keys", keys.joinToString("\n"))
            .putInt("q_index", index)
            .putLong("q_pos", positionMs)
            .apply()
    }

    fun load(): Saved {
        val p = Settings.prefs
        val keys = p.getString("q_keys", "")!!.split('\n').filter { it.isNotEmpty() }
        return Saved(keys, p.getInt("q_index", 0), p.getLong("q_pos", 0L))
    }
}

/** Pauses after a set time (with a short fade) or at the end of the current song. */
object SleepTimer {
    var endsAt by mutableLongStateOf(0L)
        private set
    var endOfTrack by mutableStateOf(false)
        private set

    private val h = Handler(Looper.getMainLooper())
    private val fire = Runnable { fadeOut(0) }

    val active: Boolean get() = endsAt > 0 || endOfTrack

    fun start(minutes: Int) {
        cancel()
        endsAt = System.currentTimeMillis() + minutes * 60_000L
        h.postDelayed(fire, minutes * 60_000L)
    }

    fun atEndOfTrack() {
        cancel()
        endOfTrack = true
        Engine.player?.pauseAtEndOfMediaItems = true
    }

    fun cancel() {
        h.removeCallbacks(fire)
        endsAt = 0L
        if (endOfTrack) {
            endOfTrack = false
            Engine.player?.pauseAtEndOfMediaItems = false
        }
    }

    private fun fadeOut(step: Int) {
        val p = Engine.player ?: run { endsAt = 0L; return }
        val steps = 20
        if (step >= steps) {
            p.pause()
            p.volume = 1f
            endsAt = 0L
            return
        }
        p.volume = 1f - step.toFloat() / steps
        h.postDelayed({ fadeOut(step + 1) }, 300)
    }
}
