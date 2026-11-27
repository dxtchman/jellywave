package com.andy.jellywave

import android.app.PendingIntent
import android.content.Intent
import android.os.Handler
import android.os.Looper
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
import androidx.media3.session.MediaSession
import androidx.media3.session.MediaSessionService
import com.google.common.util.concurrent.Futures
import com.google.common.util.concurrent.ListenableFuture
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch

/** The player lives here, so music keeps going with the app closed. */
object Engine {
    @Volatile var player: ExoPlayer? = null
}

@UnstableApi
class PlaybackService : MediaSessionService() {
    private var session: MediaSession? = null
    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    private var reportedId: String? = null
    private var reportedDuration = 0L
    private var lastPos = 0L
    private var countedKey: String? = null
    private var localGainPending = false
    private var errorsInARow = 0

    override fun onCreate() {
        super.onCreate()
        Library.init(this)
        Eq.load()

        val sink = DefaultAudioSink.Builder(this)
            .setAudioProcessors(arrayOf<AudioProcessor>(Eq.processor))
            .build()
        val ctx = this
        val renderers = RenderersFactory { handler, _, audioListener, _, _ ->
            arrayOf<Renderer>(MediaCodecAudioRenderer(ctx, MediaCodecSelector.DEFAULT, handler, audioListener, sink))
        }
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Jellywave/0.1")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        val player = ExoPlayer.Builder(this, renderers)
            .setMediaSourceFactory(DefaultMediaSourceFactory(DefaultDataSource.Factory(this, http)))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MUSIC).build(),
                true,
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .build()
        player.skipSilenceEnabled = Settings.skipSilence
        player.playbackParameters = PlaybackParameters(Settings.speed, Settings.pitch)
        player.addListener(listener)

        val open = PendingIntent.getActivity(
            this, 0,
            Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        session = MediaSession.Builder(this, player)
            .setCallback(SessionCallback())
            .setSessionActivity(open)
            .build()
        Engine.player = player
    }

    override fun onGetSession(controllerInfo: MediaSession.ControllerInfo): MediaSession? = session

    override fun onTaskRemoved(rootIntent: Intent?) {
        val p = session?.player
        if (p == null || !p.playWhenReady || p.mediaItemCount == 0) {
            saveQueue()
            stopSelf()
        }
    }

    override fun onDestroy() {
        saveQueue()
        reportedId?.let { id -> val pos = lastPos; io.launch { Jellyfin.reportStop(id, pos) } }
        main.removeCallbacks(tick)
        Engine.player = null
        session?.run {
            player.release()
            release()
        }
        session = null
        io.launch { kotlinx.coroutines.delay(3000); io.cancel() }
        super.onDestroy()
    }

    private val tick = object : Runnable {
        override fun run() {
            val p = session?.player ?: return
            lastPos = p.currentPosition
            reportedId?.let { id -> val pos = lastPos; io.launch { Jellyfin.reportProgress(id, pos, false) } }
            countPlayIfHalfway(p)
            main.postDelayed(this, 10_000)
        }
    }

    /** Counts a play once you've heard half of a song (or 4 minutes), like most players do. */
    private fun countPlayIfHalfway(p: Player) {
        val key = p.currentMediaItem?.mediaId ?: return
        if (key == countedKey) return
        val dur = p.duration.takeIf { it > 0 } ?: return
        if (p.currentPosition >= minOf(dur / 2, 240_000L)) {
            countedKey = key
            Library.notePlayed(key)
        }
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            val p = session?.player
            val stopPos = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) reportedDuration else lastPos
            reportedId?.let { id -> io.launch { Jellyfin.reportStop(id, stopPos) } }
            val t = Library.get(mediaItem?.mediaId)
            reportedId = t?.takeIf { it.source == Source.JELLYFIN }?.id
            reportedDuration = t?.durationMs ?: 0L
            lastPos = 0L
            reportedId?.let { id -> io.launch { Jellyfin.reportStart(id) } }
            applyGain(t)
            if (p != null && reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) saveQueue()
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
            val p = session?.player ?: return
            lastPos = p.currentPosition
            reportedId?.let { id -> val pos = lastPos; io.launch { Jellyfin.reportProgress(id, pos, !isPlaying) } }
            main.removeCallbacks(tick)
            if (isPlaying) {
                errorsInARow = 0
                main.postDelayed(tick, 10_000)
            } else {
                saveQueue()
            }
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && SleepTimer.endOfTrack) {
                SleepTimer.cancel()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val p = session?.player ?: return
            errorsInARow++
            val title = Library.get(p.currentMediaItem?.mediaId)?.title ?: "song"
            Library.toast("Couldn't play $title: ${error.errorCodeName}")
            if (errorsInARow < 5 && p.hasNextMediaItem()) {
                p.seekToNextMediaItem()
                p.prepare()
                p.play()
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
        val p = session?.player ?: return
        Queue.save(
            (0 until p.mediaItemCount).map { p.getMediaItemAt(it).mediaId },
            p.currentMediaItemIndex,
            p.currentPosition,
        )
    }

    private inner class SessionCallback : MediaSession.Callback {
        override fun onAddMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
        ): ListenableFuture<MutableList<MediaItem>> =
            Futures.immediateFuture(mediaItems.mapNotNull { Library.mediaItemFor(it.mediaId) }.toMutableList())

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
        Engine.player?.volume = 1f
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
