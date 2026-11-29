package com.andy.jellywave

import android.app.PendingIntent
import android.content.Context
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
    /** True while music is playing on a Chromecast. */
    @Volatile var casting = false
    /** True while sending untouched audio to a USB DAC. */
    @Volatile var bitPerfect = false
    /** Asks the service to rebuild audio output (after USB or bit-perfect changes). */
    @Volatile var reconfigure: (() -> Unit)? = null
    /** The sleep timer's fade-out level, multiplied into the player volume. */
    @Volatile var sleepVol = 1f
    /** Asks the service to re-apply the volume (after [sleepVol] changes). */
    @Volatile var volumeChanged: (() -> Unit)? = null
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
    private fun applyVolume() { player.volume = (fadeVol * duckVol * Engine.sleepVol).coerceIn(0f, 1f) }

    // ---------- setup ----------

    private fun buildPlayer(ctx: Context, processor: AudioProcessor, handleFocus: Boolean, floatOut: Boolean = false): ExoPlayer {
        val sink = DefaultAudioSink.Builder(ctx).setAudioProcessors(arrayOf(processor)).setEnableFloatOutput(floatOut).build()
        val renderers = RenderersFactory { handler, _, audioListener, _, _ ->
            arrayOf<Renderer>(MediaCodecAudioRenderer(ctx, MediaCodecSelector.DEFAULT, handler, audioListener, sink))
        }
        val http = DefaultHttpDataSource.Factory()
            .setUserAgent("Jellywave/0.2")
            .setAllowCrossProtocolRedirects(true)
            .setConnectTimeoutMs(15_000)
            .setReadTimeoutMs(30_000)
        // The PC's AI karaoke stems sit behind the Jellyfin sign-in: only those requests get the sign-in header.
        // Plex converted streams need a decision request first (this runs on the loading thread, so it can wait).
        // At home, songs come straight from the server on the same Wi-Fi (HomeRoute); the cache key stays the
        // normal address, so cached songs are found either way.
        val authed = androidx.media3.datasource.ResolvingDataSource.Factory(http) { spec ->
            val url = spec.uri.toString()
            PlexApi.prepareTranscode(url)
            val home = HomeRoute.rewrite(url)
            val routed = if (home != url) spec.withUri(android.net.Uri.parse(home)) else spec
            if (AiKaraoke.isStemsUrl(url)) routed.withAdditionalHeaders(mapOf("Authorization" to Server.authHeader())) else routed
        }
        // Audio is small, so buffer far ahead (up to 10 minutes or 48 MB): a song keeps playing through a dead zone.
        val load = androidx.media3.exoplayer.DefaultLoadControl.Builder()
            .setBufferDurationsMs(60_000, 600_000, 2_500, 5_000)
            .setTargetBufferBytes(48 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .build()
        return ExoPlayer.Builder(ctx, renderers)
            .setLoadControl(load)
            .setMediaSourceFactory(DefaultMediaSourceFactory(Preload.dataSourceFactory(ctx, authed)))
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
        OutputRoute.start(this)

        HomeRoute.start(this)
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
        Engine.reconfigure = { main.post { reconfigureOutput() } }
        Engine.volumeChanged = { main.post { applyVolume() } }
        main.post(crossfadeTick)
        main.post(lyricTick)
        Widget.refresh(this)
        setupCast()
        reconfigureOutput()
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
        reportedId?.let { id -> val pos = lastPos; io.launch { Server.api.reportStop(id, pos) } }
        main.removeCallbacksAndMessages(null)
        Engine.player = null
        Engine.reconfigure = null
        Engine.volumeChanged = null
        if (Engine.casting) { Engine.casting = false; LocalServer.stop() }
        runCatching { BitPerfect.clear(this) }
        OutputRoute.stop()
        tail?.release()
        tail = null
        session?.release()
        session = null
        castPlayer?.release()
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
            reportedId?.let { id -> val pos = lastPos; io.launch { Server.api.reportProgress(id, pos, false) } }
            countPlayIfHalfway()
            saveResume()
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
            if (privateSession()) return
            Library.notePlayed(key)
            val t = Library.get(key) ?: return
            if (Server.owns(t) && !Server.online()) Library.addPendingPlay(t.id)
            PlayLog.add(t, minOf(dur, player.currentPosition.coerceAtLeast(dur / 2)))
            Scrobbler.scrobble(t, startedAt)
        }
    }

    private var lastKey: String? = null
    private var startedAt = 0L

    private fun saveResume() {
        val key = player.currentMediaItem?.mediaId ?: return
        val t = Library.get(key) ?: return
        if (Resume.isLongForm(t)) Resume.save(key, player.currentPosition, player.duration.coerceAtLeast(t.durationMs))
    }

    private val listener = object : Player.Listener {
        override fun onMediaItemTransition(mediaItem: MediaItem?, reason: Int) {
            // Updating the lock-screen lyric line replaces the item; that isn't a new song.
            if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED && mediaItem?.mediaId != null && mediaItem.mediaId == lastKey) return
            lastKey?.let { prev -> Library.get(prev)?.let { pt -> if (Resume.isLongForm(pt)) Resume.save(prev, lastPos, pt.durationMs) } }
            lastKey = mediaItem?.mediaId
            startedAt = System.currentTimeMillis() / 1000
            Library.get(mediaItem?.mediaId)?.let { t ->
                if (Resume.isLongForm(t)) {
                    val r = Resume.get(t.key)
                    if (r > 5_000) main.post { if (player.currentMediaItem?.mediaId == t.key && player.currentPosition < 3_000) player.seekTo(r) }
                }
                Scrobbler.nowPlaying(t)
                DiscordShare.songStarted(t)
            }
            val stopPos = if (reason == Player.MEDIA_ITEM_TRANSITION_REASON_AUTO) reportedDuration else lastPos
            reportedId?.let { id -> io.launch { Server.api.reportStop(id, stopPos) } }
            val t = Library.get(mediaItem?.mediaId)
            reportedId = t?.takeIf { Server.owns(it) }?.id
            reportedDuration = t?.durationMs ?: 0L
            lastPos = 0L
            reportedId?.let { id -> io.launch { Server.api.reportStart(id) } }
            applyGain(t)
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) saveQueue()
            djOnTransition(mediaItem?.mediaId)
            Widget.refresh(this@PlaybackService)
            Preload.update(this@PlaybackService, player)
            // Credits for this song and the next two, so the Credits sheet opens filled in.
            val idx = player.currentMediaItemIndex
            Credits.prefetch((idx until minOf(player.mediaItemCount, idx + 3)).mapNotNull { Library.get(player.getMediaItemAt(it).mediaId) })
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            // After a seek, the large widget's running clock needs a new starting point.
            if (reason == Player.DISCONTINUITY_REASON_SEEK) Widget.refresh(this@PlaybackService)
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {
            if (reason == Player.TIMELINE_CHANGE_REASON_PLAYLIST_CHANGED) Preload.update(this@PlaybackService, player)
        }

        override fun onShuffleModeEnabledChanged(shuffleModeEnabled: Boolean) = Preload.update(this@PlaybackService, player)

        override fun onRepeatModeChanged(repeatMode: Int) = Preload.update(this@PlaybackService, player)

        override fun onTracksChanged(tracks: Tracks) {
            if (Engine.bitPerfect) {
                for (g in tracks.groups) if (g.type == C.TRACK_TYPE_AUDIO && g.length > 0) {
                    val sr = g.getTrackFormat(0).sampleRate
                    if (sr > 0) runCatching { BitPerfect.apply(this@PlaybackService, sr) }
                }
            }
            if (!localGainPending || !Settings.replayGain) return
            var trackGain: Float? = null
            var albumGain: Float? = null
            for (group in tracks.groups) {
                if (group.type != C.TRACK_TYPE_AUDIO || group.length == 0) continue
                val md = group.getTrackFormat(0).metadata ?: continue
                for (i in 0 until md.length()) {
                    val entry = md.get(i).toString()
                    if (trackGain == null) trackGain = parseGain(trackGainRegex, entry)
                    if (albumGain == null) albumGain = parseGain(albumGainRegex, entry)
                }
            }
            val gain = (if (Settings.rgMode == 1) albumGain ?: trackGain else trackGain ?: albumGain) ?: return
            localGainPending = false
            Eq.setReplayGain(gain + Settings.rgPreamp + Settings.rgLevel)
        }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            lastPos = player.currentPosition
            reportedId?.let { id -> val pos = lastPos; io.launch { Server.api.reportProgress(id, pos, !isPlaying) } }
            main.removeCallbacks(tick)
            if (isPlaying) {
                errorsInARow = 0
                main.postDelayed(tick, 10_000)
            } else {
                saveQueue()
                saveResume()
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
            // AI karaoke stems this phone can't play: back to the normal song, same spot.
            if (AiKaraoke.recover()) return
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
        if (!Settings.replayGain || t == null || Engine.bitPerfect) {
            localGainPending = false
            Eq.setReplayGain(0f)
            return
        }
        val albumG = if (Settings.rgMode == 1 && t.source == Source.JELLYFIN) Server.albumId(t.albumKey)?.let { Library.albumGain[it] } else null
        val g = albumG ?: t.gainDb
        if (g != null) {
            localGainPending = false
            Eq.setReplayGain(g + Settings.rgPreamp + Settings.rgLevel)
        } else {
            localGainPending = true
            Eq.setReplayGain(Settings.rgPreamp.coerceAtMost(0f))
        }
    }

    private val trackGainRegex = Regex("""replaygain_track_gain\D{0,40}?(-?\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE)
    private val albumGainRegex = Regex("""replaygain_album_gain\D{0,40}?(-?\d+(?:[.,]\d+)?)""", RegexOption.IGNORE_CASE)

    private fun parseGain(regex: Regex, entry: String): Float? =
        regex.find(entry)?.groupValues?.get(1)?.replace(',', '.')?.toFloatOrNull()?.coerceIn(-24f, 24f)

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
    private val tailProcessor = EqProcessor(false)
    private var armedFor: String? = null
    private var fading = false
    private var fadeStep = 0

    private fun tailPlayer(): ExoPlayer = tail ?: buildPlayer(this, tailProcessor, handleFocus = false).also { tail = it }

    private var autoplayFor: String? = null

    /** True when at most one more song is queued after this one. */
    private fun nearEnd(): Boolean {
        val next = player.nextMediaItemIndex
        if (next == C.INDEX_UNSET) return true
        return player.currentTimeline.getNextWindowIndex(next, Player.REPEAT_MODE_OFF, player.shuffleModeEnabled) == C.INDEX_UNSET
    }
    private var planned: Plan? = null

    /** A transition that has been lined up: where to switch, how long to blend, and (for beat-matching) how. */
    private class Plan(val instance: String, val switchAt: Long, val fadeMs: Long, val ratio: Float, val nextStart: Long, val beatPeriod: Float)

    /** Checks several times a second whether it's time to start blending into the next song. */
    private val crossfadeTick = object : Runnable {
        override fun run() {
            main.postDelayed(this, 100)
            if (fading || !player.isPlaying || Engine.casting) return
            val cur = player.currentMediaItem ?: return
            val instance = "${player.currentMediaItemIndex}:${cur.mediaId}"
            val dur = player.duration
            if (dur == C.TIME_UNSET || dur <= 0) return
            val pos = player.currentPosition

            // Radio: when the queue is down to its last song or two, add more in the chosen mode. Adding a song
            // ahead (not at the very end) shows it in the queue and lets it pre-load.
            val radio = Settings.radioMode
            if (radio != "off" && !Dj.active && player.repeatMode == Player.REPEAT_MODE_OFF && autoplayFor != instance && nearEnd()) {
                autoplayFor = instance
                Library.get(cur.mediaId)?.let { seed ->
                    val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
                    val original = items.filterNot(Radio::isRadio).mapNotNull { Library.get(it.mediaId) }
                    val more = Radio.more(radio, original, seed, items.map { it.mediaId }.toHashSet())
                        .mapNotNull { Library.mediaItemFor(it.key)?.let(Radio::mark) }
                    if (more.isNotEmpty()) player.addMediaItems(more)
                }
            }

            // "Stop at the end of this song" needs the song to really end; a crossfade would skip past it.
            if (SleepTimer.endOfTrack) {
                if (armedFor != null && !fading) cancelCrossfade()
                return
            }
            // The DJ talks like Spotify's: over the last seconds of this song and on into the start of the next.
            if (djTalkOver(instance, cur, pos, dur)) return
            if (player.repeatMode == Player.REPEAT_MODE_ONE || !player.hasNextMediaItem() || Engine.bitPerfect) return
            val nextItem = player.getMediaItemAt(player.nextMediaItemIndex)
            val plan = planned?.takeIf { it.instance == instance } ?: makePlan(instance, cur, nextItem, dur)?.also { planned = it } ?: return
            val speed = player.playbackParameters.speed
            val untilSwitch = ((plan.switchAt - pos) / speed).toLong()
            if (untilSwitch <= 3000 && armedFor != instance) {
                // Get a second player ready, paused exactly where the switch happens, so the old song carries on seamlessly.
                armedFor = instance
                val t = tailPlayer()
                t.setMediaItem(cur)
                t.playbackParameters = player.playbackParameters
                t.seekTo(plan.switchAt)
                t.playWhenReady = false
                t.prepare()
            }
            if (armedFor != instance) return
            if (untilSwitch in 0..140) {
                fading = true
                main.postDelayed({ startTransition(plan) }, untilSwitch)
            } else if (untilSwitch in -1500..-1) {
                fading = true
                startTransition(plan)
            }
        }
    }

    private fun makePlan(instance: String, cur: MediaItem, next: MediaItem, dur: Long): Plan? {
        // No blend into a song the DJ talks before: the talk-over is the transition there.
        if (djWantsTalk(next.mediaId)) return null
        val a = Analysis.get(cur.mediaId)
        val b = Analysis.get(next.mediaId)
        // Beat-matched DJ transition: line up the beats, match the tempo, blend over 16 beats.
        if (Dj.active && Settings.beatmatch && a != null && b != null && a.period > 200f && b.period > 200f) {
            var ratio = b.period / a.period
            while (ratio > 1.45f) ratio /= 2f
            while (ratio < 0.69f) ratio *= 2f
            if (ratio in 0.92f..1.08f) {
                val fade = (16 * a.period).toLong()
                val last = dur - fade - 1500
                if (last > 30_000) {
                    val bar = 4 * a.period
                    val k = kotlin.math.floor((last - a.phase) / bar).toLong()
                    val switchAt = (a.phase + k * bar).toLong()
                    if (switchAt > player.currentPosition + 4000) {
                        val nextStart = (((b.phase % b.period) + b.period) % b.period).toLong()
                        return Plan(instance, switchAt, fade, ratio, nextStart, a.period)
                    }
                }
            }
        }
        val sec = if (Dj.active && Settings.crossfadeSec == 0) 6 else Settings.crossfadeSec
        if (sec <= 0 || dur < sec * 2000L + 5000) return null
        if (!Settings.crossfadeSameAlbum && !Dj.active) {
            val x = Library.get(cur.mediaId)?.albumKey
            val y = Library.get(next.mediaId)?.albumKey
            if (x != null && x == y) return null
        }
        val switchAt = dur - sec * 1000L
        if (switchAt <= player.currentPosition + 3500) return null
        return Plan(instance, switchAt, sec * 1000L, 1f, 0L, 0f)
    }

    private fun startTransition(plan: Plan) {
        val t = tail
        if (t == null || armedFor != plan.instance || player.currentMediaItem == null || !player.hasNextMediaItem()) {
            fading = false
            return
        }
        t.volume = player.volume
        t.play()
        fadeVol = 0f
        applyVolume()
        val base = PlaybackParameters(Settings.speed, Settings.pitch)
        if (plan.ratio != 1f) {
            player.seekTo(player.nextMediaItemIndex, plan.nextStart)
            player.playbackParameters = PlaybackParameters(plan.ratio * base.speed, base.pitch)
            main.postDelayed({ nudgeBeats(plan) }, 800)
        } else {
            player.seekToNextMediaItem()
        }
        fadeStep = 0
        val steps = (plan.fadeMs / 100).toInt().coerceAtLeast(1)
        main.post(object : Runnable {
            override fun run() {
                if (!fading) return
                fadeStep++
                val x = (fadeStep.toFloat() / steps).coerceIn(0f, 1f)
                fadeVol = sin(x * PI / 2).toFloat()
                applyVolume()
                t.volume = (cos(x * PI / 2).toFloat() * duckVol * Engine.sleepVol).coerceIn(0f, 1f)
                if (x >= 1f) {
                    finishCrossfade()
                    if (plan.ratio != 1f) easeTempo(plan.ratio * base.speed, base)
                } else {
                    main.postDelayed(this, 100)
                }
            }
        })
    }

    /** Fixes small timing slips after a beat-matched start by briefly nudging the new song's speed. */
    private fun nudgeBeats(plan: Plan) {
        val t = tail ?: return
        if (!fading || plan.beatPeriod <= 0f) return
        val elapsedOut = t.currentPosition - plan.switchAt
        val expected = plan.nextStart + (elapsedOut * plan.ratio).toLong()
        val period = plan.beatPeriod / plan.ratio
        val raw = (player.currentPosition - expected).toFloat()
        val drift = ((raw % period) + period * 1.5f) % period - period / 2f
        if (kotlin.math.abs(drift) < 20f) return
        val cur = player.playbackParameters
        val adj = if (drift > 0) 0.96f else 1.04f
        player.playbackParameters = PlaybackParameters(cur.speed * adj, cur.pitch)
        val ms = (kotlin.math.abs(drift) / 0.04f).toLong().coerceAtMost(4000)
        main.postDelayed({ if (fading) player.playbackParameters = cur }, ms)
    }

    /** After a beat-matched blend, eases the new song back to its normal tempo over a few seconds. */
    private fun easeTempo(from: Float, base: PlaybackParameters) {
        val steps = 20
        for (i in 1..steps) {
            main.postDelayed({
                if (!fading) player.playbackParameters = PlaybackParameters(from + (base.speed - from) * i / steps, base.pitch)
            }, i * 400L)
        }
    }

    private fun finishCrossfade() {
        fading = false
        planned = null
        tail?.let { it.stop(); it.clearMediaItems() }
        fadeVol = 1f
        applyVolume()
    }

    private fun cancelCrossfade() {
        armedFor = null
        planned = null
        if (fading) finishCrossfade() else tail?.let { if (it.mediaItemCount > 0) { it.stop(); it.clearMediaItems() } }
    }

    // ---------- lyrics on the lock screen ----------

    private var lyricKey: String? = null
    private var lyricLines: List<LyricLine> = emptyList()
    private var lyricShown = -2
    private var lyricVersion = 0

    private val lyricTick = object : Runnable {
        override fun run() {
            main.postDelayed(this, 100)
            if (!Settings.lockLyrics || Engine.casting) return
            val item = player.currentMediaItem ?: return
            val key = item.mediaId
            if (Lyrics.updated != lyricVersion) { lyricVersion = Lyrics.updated; lyricKey = null }
            if (key != lyricKey) {
                lyricKey = key
                lyricLines = emptyList()
                lyricShown = -2
                val t = Library.get(key) ?: return
                ui.launch {
                    val l = Lyrics.load(t).filter { it.timeMs >= 0 }
                    if (lyricKey == key) lyricLines = l
                }
                return
            }
            if (lyricLines.isEmpty() || !player.isPlaying) return
            val pos = player.currentPosition
            val idx = lyricLines.indexOfLast { it.timeMs <= pos + Lyrics.LEAD_MS }
            if (idx == lyricShown) return
            lyricShown = idx
            val t = Library.get(key) ?: return
            val line = lyricLines.getOrNull(idx)?.text?.takeIf { it.isNotBlank() }
            val md = Library.metadata(t).buildUpon()
                .setArtist(if (line != null) "♪ $line" else t.artist)
                .setSubtitle(t.artist)
                .build()
            runCatching { player.replaceMediaItem(player.currentMediaItemIndex, item.buildUpon().setMediaMetadata(md).build()) }
        }
    }

    // ---------- Chromecast ----------

    private var castPlayer: androidx.media3.cast.CastPlayer? = null

    private fun setupCast() {
        try {
            val ctx = com.google.android.gms.cast.framework.CastContext.getSharedInstance(this)
            val cp = androidx.media3.cast.CastPlayer(ctx)
            cp.setSessionAvailabilityListener(object : androidx.media3.cast.SessionAvailabilityListener {
                override fun onCastSessionAvailable() = switchToCast(cp)
                override fun onCastSessionUnavailable() = switchFromCast(cp)
            })
            castPlayer = cp
            if (cp.isCastSessionAvailable) switchToCast(cp)
        } catch (e: Throwable) {
            castPlayer = null
        }
    }

    private fun switchToCast(cp: Player) {
        val keys = (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId }
        val idx = player.currentMediaItemIndex
        val pos = player.currentPosition
        val playing = player.playWhenReady
        cancelCrossfade()
        Engine.casting = true
        val items = keys.mapNotNull { CastItems.item(it) }
        player.pause()
        if (items.isNotEmpty()) {
            cp.setMediaItems(items, idx.coerceIn(0, items.size - 1), pos)
            cp.prepare()
            cp.playWhenReady = playing
        }
        session?.player = cp
        Library.toast("Casting to ${CastDevices.castingTo ?: "your TV"}")
    }

    private fun switchFromCast(cp: Player) {
        if (!Engine.casting) return
        val keys = (0 until cp.mediaItemCount).map { cp.getMediaItemAt(it).mediaId }
        val idx = cp.currentMediaItemIndex
        val pos = cp.currentPosition
        Engine.casting = false
        LocalServer.stop()
        val items = keys.mapNotNull { Library.mediaItemFor(it) }
        if (items.isNotEmpty()) {
            player.setMediaItems(items, idx.coerceIn(0, items.size - 1), pos)
            player.prepare()
        }
        session?.player = player
    }

    // ---------- USB DAC bit-perfect output ----------

    private var floatOut = false

    /** Rebuilds the audio output when a USB DAC is plugged in or out, or bit-perfect is switched. */
    private fun reconfigureOutput() {
        val want = Settings.bitPerfect && BitPerfect.usbConnected(this) && android.os.Build.VERSION.SDK_INT >= 34
        if (!want) runCatching { BitPerfect.clear(this) }
        Engine.bitPerfect = want
        Eq.version++
        if (want == floatOut || Engine.casting) return
        floatOut = want
        val old = player
        val items = (0 until old.mediaItemCount).map { old.getMediaItemAt(it) }
        val idx = old.currentMediaItemIndex
        val pos = old.currentPosition
        val playing = old.playWhenReady
        val repeat = old.repeatMode
        cancelCrossfade()
        val fresh = buildPlayer(this, Eq.processor, handleFocus = true, floatOut = want)
        fresh.skipSilenceEnabled = Settings.skipSilence && !want
        fresh.playbackParameters = if (want) PlaybackParameters.DEFAULT else PlaybackParameters(Settings.speed, Settings.pitch)
        fresh.repeatMode = repeat
        fresh.pauseAtEndOfMediaItems = SleepTimer.endOfTrack
        fresh.volume = (fadeVol * duckVol * Engine.sleepVol).coerceIn(0f, 1f)
        old.removeListener(listener)
        old.stop()
        fresh.addListener(listener)
        player = fresh
        Engine.player = fresh
        session?.player = fresh
        if (items.isNotEmpty()) {
            fresh.setMediaItems(items, idx.coerceIn(0, items.size - 1), pos)
            fresh.prepare()
            fresh.playWhenReady = playing
        }
        old.release()
        Library.toast(if (want) "Bit-perfect USB output on" else "Normal audio output")
    }

    // ---------- DJ ----------

    @Volatile private var djFilling = false
    private var talkedFor: String? = null

    private fun djWantsTalk(nextKey: String) = Dj.active && Settings.djVoice && PcVoice.usable() && Dj.intros.containsKey(nextKey)

    /**
     * Spotify's DJ doesn't wait for the next song to start: the song that's ending drops down, the DJ starts
     * talking over its last few seconds, and the next song comes in under the voice and rises when the DJ is
     * done. When the next song has a line (a new set, or a mid-set comment) that the PC has already made, this
     * starts it so about 40% of it is over the ending and the rest over the next song's intro. Returns true from
     * then until the song changes, so no crossfade is armed meanwhile. Lines that aren't ready in time are
     * said as their song starts instead (djOnTransition).
     */
    private fun djTalkOver(instance: String, cur: MediaItem, pos: Long, dur: Long): Boolean {
        if (!Dj.active || !Settings.djVoice || !player.hasNextMediaItem() || player.repeatMode == Player.REPEAT_MODE_ONE) return false
        if (talkedFor == instance) return true
        val nextKey = player.getMediaItemAt(player.nextMediaItemIndex).mediaId
        val line = Dj.intros[nextKey] ?: return false
        if (!PcVoice.usable() || !PcVoice.ready(line)) return false
        val speed = player.playbackParameters.speed.coerceAtLeast(0.25f)
        val left = ((dur - pos) / speed).toLong()
        // Saved lines are read into memory a little ahead, so their length is known and they start instantly.
        if (left < 25_000 && PcVoice.lengthMs(line) == 0L) PcVoice.prepare(line)
        val len = PcVoice.lengthMs(line).takeIf { it > 0 } ?: 8_000L
        // Fit the line into the end of this song plus the quiet start of the next (from its waveform): a song
        // with a long build-up takes most of the talking; one that starts straight in gets it said beforehand.
        val intro = Dj.introMs[nextKey] ?: 0L
        val lead = (len - intro * 0.85).toLong().coerceIn(2_500L, 9_000L)
        if (left > lead) return false
        talkedFor = instance
        Dj.intros.remove(nextKey)
        if (armedFor == instance && !fading) cancelCrossfade()
        val curKey = cur.mediaId
        speak(line, stillWanted = {
            val k = player.currentMediaItem?.mediaId
            k == curKey || (k == nextKey && player.currentPosition < 15_000)
        })
        return true
    }

    private fun djOnTransition(key: String?) {
        if (!Dj.active) return
        Dj.onTrackStarted(key)
        // Keep the PC's voice awake for the whole session (it unloads after 10 quiet minutes, and loading it again
        // takes over half a minute, which is what made lines come late or not at all).
        DjVoice.warmUp()
        val opener = Dj.opener?.also { Dj.opener = null }
        val line = key?.let { Dj.intros.remove(it) }
        if (Settings.djVoice && key != null) {
            // A line belongs to its song: said as it starts, or a little late if it was still being made, but only
            // while the song is still in its quiet start. Past that it's dropped: talking over the vocals (or a
            // whole short track) is what a real DJ never does.
            val window = ((Dj.introMs[key] ?: 0L) - 1_500L).coerceIn(7_000L, 20_000L)
            val wanted = { player.currentMediaItem?.mediaId == key && player.currentPosition < window }
            when {
                opener != null && line != null -> speak(opener, wanted) { speak(line, wanted) }
                opener != null -> speak(opener, wanted)
                line != null -> speak(line, wanted)
            }
        }
        // Keep the DJ going: add another set when we're close to the end (made off the main thread).
        val left = player.mediaItemCount - player.currentMediaItemIndex - 1
        if (left < 3 && !djFilling) {
            djFilling = true
            io.launch {
                val more = runCatching { Dj.nextSet() }.getOrDefault(emptyList())
                main.post {
                    djFilling = false
                    if (!Dj.active) return@post
                    val items = more.mapNotNull { Library.mediaItemFor(it.key) }
                    if (items.isNotEmpty()) player.addMediaItems(items)
                }
            }
        }
    }

    private fun speak(text: String, stillWanted: () -> Boolean = { true }, then: (() -> Unit)? = null) {
        DjVoice.speak(text, stillWanted, onStart = {
            duckVol = 0.25f
            applyVolume()
        }) {
            if (then != null) then() else unduck()
        }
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
        ): ListenableFuture<MutableList<MediaItem>> = future {
            Library.awaitLoaded()
            mediaItems.flatMap { resolve(it) }.toMutableList()
        }

        override fun onSetMediaItems(
            mediaSession: MediaSession,
            controller: MediaSession.ControllerInfo,
            mediaItems: MutableList<MediaItem>,
            startIndex: Int,
            startPositionMs: Long,
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
            Library.awaitLoaded()
            val single = mediaItems.singleOrNull()
            val id = single?.mediaId.orEmpty()
            val query = single?.requestMetadata?.searchQuery
            val expanded: Pair<List<Track>, Int>? = when {
                single == null -> null
                id == AutoTree.DJ -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { Dj.begin() } to 0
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
        ): ListenableFuture<MediaSession.MediaItemsWithStartPosition> = future {
            Library.awaitLoaded()
            val saved = Queue.load()
            val items = saved.keys.mapNotNull { Library.mediaItemFor(it) }
            if (items.isEmpty()) throw UnsupportedOperationException("Nothing to resume")
            MediaSession.MediaItemsWithStartPosition(items, saved.index.coerceIn(0, items.size - 1), saved.positionMs)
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
            Library.awaitLoaded()
            LibraryResult.ofItemList(page(AutoTree.children(parentId), page, pageSize), params)
        }

        override fun onGetItem(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            mediaId: String,
        ): ListenableFuture<LibraryResult<MediaItem>> = future {
            Library.awaitLoaded()
            val t = Library.get(mediaId.substringAfterLast('|'))
            if (t != null) LibraryResult.ofItem(AutoTree.trackItem(mediaId.substringBeforeLast('|', "songs"), t), null)
            else LibraryResult.ofError(LibraryResult.RESULT_ERROR_BAD_VALUE)
        }

        override fun onSearch(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<Void>> {
            Library.whenLoaded { session.notifySearchResultChanged(browser, query, AutoTree.search(query).size, params) }
            return Futures.immediateFuture(LibraryResult.ofVoid())
        }

        override fun onGetSearchResult(
            session: MediaLibrarySession,
            browser: MediaSession.ControllerInfo,
            query: String,
            page: Int,
            pageSize: Int,
            params: LibraryParams?,
        ): ListenableFuture<LibraryResult<ImmutableList<MediaItem>>> = future {
            Library.awaitLoaded()
            val items = AutoTree.search(query).map { AutoTree.trackItem("search:$query", it) }
            LibraryResult.ofItemList(page(items, page, pageSize), params)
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
    /** Bumped on cancel, so fade steps already queued stop instead of pausing anyway. */
    private var fadeGen = 0
    private val fire = Runnable { fadeOut(0, fadeGen) }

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
        fadeGen++
        setVolume(1f)
        endsAt = 0L
        if (endOfTrack) {
            endOfTrack = false
            Engine.player?.pauseAtEndOfMediaItems = false
        }
    }

    private fun setVolume(v: Float) {
        Engine.sleepVol = v
        Engine.volumeChanged?.invoke()
    }

    private fun fadeOut(step: Int, gen: Int) {
        if (gen != fadeGen) return
        val p = Engine.player ?: run { endsAt = 0L; setVolume(1f); return }
        val steps = 20
        if (step >= steps) {
            p.pause()
            setVolume(1f)
            endsAt = 0L
            return
        }
        setVolume(1f - step.toFloat() / steps)
        h.postDelayed({ fadeOut(step + 1, gen) }, 300)
    }
}
