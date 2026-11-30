package com.andy.jellywave

import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import com.andy.jellywave.core.AudioEngine
import com.andy.jellywave.core.EngineItem
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** The player lives here (the desktop's version of the phone's PlaybackService). */
object Engine {
    @Volatile var player: QueuePlayer? = null
    /** The sound card side (DJ voice, spectrum, outputs). */
    @Volatile var audio: AudioEngine? = null
    /** Never on the desktop (no Chromecast here yet). */
    @Volatile var casting = false
    /** True while sending untouched audio to the sound card (exclusive output with bit-perfect on). */
    @Volatile var bitPerfect = false
    @Volatile var reconfigure: (() -> Unit)? = null
    /** The sleep timer's fade-out level, multiplied into the player volume. */
    @Volatile var sleepVol = 1f
    @Volatile var volumeChanged: (() -> Unit)? = null
    /** Called just before another account is signed in: stops the music and saves the queue as the last account's. */
    @Volatile var leaveAccount: (() -> Unit)? = null
    /** Redraws the heart, thumbs down, shuffle and repeat buttons in the system's media controls. */
    @Volatile var buttonsChanged: (() -> Unit)? = null
    /** Has the DJ say something right now, over the music (ducked). */
    @Volatile var djSay: ((String) -> Unit)? = null
}

/**
 * Playback for the desktop: the same logic as the phone's PlaybackService (play counts, resume points, the DJ
 * talking over the ends of songs, radio topping up the queue, Automix, sleep timer, the saved queue), on the
 * [QueuePlayer] and the desktop audio engine. Blends are done by the engine itself, sample-accurately, from the
 * plan worked out here.
 */
object DesktopPlayback {
    lateinit var player: QueuePlayer
        private set
    private val main = Handler(Looper.getMainLooper())
    private val io = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val ui = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    private var reportedId: String? = null
    private var reportedDuration = 0L
    private var lastPos = 0L
    private var countedKey: String? = null
    private var errorsInARow = 0

    // Volume is made of a few parts multiplied together, so DJ voice-overs and the sleep timer don't fight.
    private var duckVol = 1f
    private fun applyVolume() {
        player.volume = Engine.sleepVol.coerceIn(0f, 1f)
        Engine.audio?.setDuck(duckVol)
    }

    fun start(engine: AudioEngine) {
        Engine.audio = engine
        player = QueuePlayer(engine, ::engineItem)
        player.planner = ::makePlan
        player.onRemote = ::onRemote
        player.playbackParameters = PlaybackParameters(Settings.speed, Settings.pitch)
        player.userVolume = Settings.prefs.getFloat("desktop_volume", 1f)
        player.addListener(listener)
        Engine.player = player
        Engine.volumeChanged = { main.post { applyVolume() } }
        Engine.buttonsChanged = { main.post { refreshButtons() } }
        Engine.reconfigure = { main.post { applySound() } }
        Engine.leaveAccount = {
            val run = {
                saveQueue()
                Speaker.stop()
                player.stop()
                player.clearMediaItems()
            }
            if (Looper.myLooper() == Looper.getMainLooper()) run() else main.post { run() }
        }
        Engine.djSay = { text -> main.post { if (Settings.djVoice) speak(text) } }
        applySound()
        main.post(crossfadeTick)
        main.post(lyricTick)
    }

    /** The EQ and everything in the sound chain changed (the EQ screen bumps [Eq.version]). */
    private var soundSeen = -1

    fun applySound() {
        soundSeen = Eq.version
        Engine.bitPerfect = Settings.bitPerfect && Settings.prefs.getBoolean("desktop_exclusive", false)
        Engine.audio?.setSound(Eq.soundSettings())
    }

    fun setUserVolume(v: Float) {
        player.userVolume = v
        Settings.prefs.edit().putFloat("desktop_volume", v).apply()
    }

    fun shutdown() {
        saveQueue()
        reportedId?.let { id -> val pos = lastPos; runCatching { kotlinx.coroutines.runBlocking { kotlinx.coroutines.withTimeoutOrNull(1500) { Server.api.reportStop(id, pos) } } } }
    }

    // ---------- how a song is played ----------

    /** A queue item as the engine plays it: its stream, and volume leveling (track or album, preamp, target level). */
    private fun engineItem(item: MediaItem): EngineItem? {
        val t = Library.get(item.mediaId)
        val url = item.localConfiguration?.uri?.toString() ?: Library.mediaItemFor(item.mediaId)?.localConfiguration?.uri?.toString() ?: return null
        val level = Settings.replayGain && !Engine.bitPerfect
        val albumG = if (level && t != null && Settings.rgMode == 1 && t.source == Source.JELLYFIN) Server.albumId(t.albumKey)?.let { Library.albumGain[it] } else null
        val g = if (!level || t == null) null else (albumG ?: t.gainDb)?.let { it + Settings.rgPreamp + Settings.rgLevel }
        val stems = AiKaraoke.isStemsUrl(url)
        val headers = if (stems || url.contains("/jellywave/")) mapOf("Authorization" to Server.authHeader()) else emptyMap()
        return EngineItem(
            key = item.mediaId,
            url = url,
            prepare = { runCatching { PlexApi.prepareTranscode(url) } },
            durationMs = t?.durationMs ?: 0L,
            gainDb = g,
            title = t?.title.orEmpty(),
            artist = t?.artist.orEmpty(),
            album = t?.album.orEmpty(),
            artUrl = t?.art?.let { Server.imageUrl(it, 600) },
            tagGainOffsetDb = if (level && g == null) Settings.rgPreamp + Settings.rgLevel else null,
            headers = headers,
            stems = stems,
        )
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
            lastKey?.let { prev -> Library.get(prev)?.let { pt -> if (Resume.isLongForm(pt)) Resume.save(prev, lastPos, pt.durationMs) } }
            if (mediaItem?.mediaId == lastKey && reason == Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) return
            lastKey = mediaItem?.mediaId
            startedAt = System.currentTimeMillis() / 1000
            refreshButtons()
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
            if (reason != Player.MEDIA_ITEM_TRANSITION_REASON_PLAYLIST_CHANGED) saveQueue()
            djOnTransition(mediaItem?.mediaId)
            // Credits for this song and the next two, so the Credits sheet opens filled in.
            val idx = player.currentMediaItemIndex
            Credits.prefetch((idx until minOf(player.mediaItemCount, idx + 3)).mapNotNull { Library.get(player.getMediaItemAt(it).mediaId) })
            MediaControls.update()
        }

        override fun onPositionDiscontinuity(oldPosition: Player.PositionInfo, newPosition: Player.PositionInfo, reason: Int) {
            // Skipped while the DJ is talking: the DJ stops right away and the music comes back up.
            if (reason == Player.DISCONTINUITY_REASON_SEEK && oldPosition.mediaItemIndex != newPosition.mediaItemIndex) {
                Speaker.stop()
                if (duckVol < 1f) unduck()
            }
            // A song was left or ended: tell the taste model how much of it was heard and whether it was skipped.
            val oldKey = oldPosition.mediaItem?.mediaId
            if (oldKey != null && oldKey != newPosition.mediaItem?.mediaId &&
                (reason == Player.DISCONTINUITY_REASON_AUTO_TRANSITION || reason == Player.DISCONTINUITY_REASON_SEEK)
            ) {
                val dur = Library.get(oldKey)?.durationMs ?: 0L
                YourTaste.listened(oldKey, oldPosition.positionMs, dur, userLeft = reason != Player.DISCONTINUITY_REASON_AUTO_TRANSITION)
            }
            MediaControls.update()
        }

        override fun onTimelineChanged(timeline: androidx.media3.common.Timeline, reason: Int) {}

        override fun onRepeatModeChanged(repeatMode: Int) { refreshButtons() }

        override fun onIsPlayingChanged(isPlaying: Boolean) {
            // Pausing pauses the DJ too, and playing picks it back up.
            if (isPlaying) Speaker.resume() else if (!player.playWhenReady) Speaker.pause()
            lastPos = player.currentPosition
            reportedId?.let { id -> val pos = lastPos; io.launch { Server.api.reportProgress(id, pos, !isPlaying) } }
            main.removeCallbacks(tick)
            if (isPlaying) {
                errorsInARow = 0
                main.postDelayed(tick, 10_000)
            } else {
                saveQueue()
                saveResume()
            }
            MediaControls.update()
        }

        override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
            if (reason == Player.PLAY_WHEN_READY_CHANGE_REASON_END_OF_MEDIA_ITEM && SleepTimer.endOfTrack) SleepTimer.cancel()
        }

        override fun onPlayerError(error: PlaybackException) {
            // AI karaoke stems that won't play: back to the normal song, same spot.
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

    fun saveQueue() {
        if (!::player.isInitialized) return
        Queue.save(
            (0 until player.mediaItemCount).map { player.getMediaItemAt(it).mediaId },
            player.currentMediaItemIndex,
            player.currentPosition,
        )
    }

    // ---------- Automix ----------

    private var autoplayFor: String? = null
    private var pickedFor: String? = null
    private val picker = AutomixCore.StylePicker()
    private var lastOptions = ""

    /** True when at most one more song is queued after this one. */
    private fun nearEnd(): Boolean {
        val next = player.nextMediaItemIndex
        if (next == C.INDEX_UNSET) return true
        return player.currentTimeline.getNextWindowIndex(next, Player.REPEAT_MODE_OFF, false) == C.INDEX_UNSET
    }

    /**
     * Automix in a playlist (not shuffled, not the DJ, not one album): when the next song won't blend with this one,
     * the best-blending song from the next dozen comes forward to play next. Once per song, early.
     */
    private fun pickNextThatMixes(instance: String, curKey: String) {
        if (pickedFor == instance) return
        pickedFor = instance
        if (!Settings.beatmatch || !Settings.automixPick || PlayerUi.shuffle || Dj.active) return
        val cur = player.currentMediaItemIndex
        val n = player.mediaItemCount
        if (cur + 2 >= n) return
        val upcoming = (cur + 1 until minOf(n, cur + 13)).map { it to player.getMediaItemAt(it).mediaId }
        val here = Library.get(curKey) ?: return
        val albums = upcoming.mapNotNull { Library.get(it.second)?.albumKey }.toSet() + here.albumKey
        if (albums.size <= 1) return
        val a = Automix.bpmOf(curKey) ?: return
        val reach = kotlin.math.ln(1 + Settings.automixStretch.coerceIn(2, 16) / 100.0)
        Automix.bpmOf(upcoming[0].second)?.let { if (Automix.distance(a, it) <= reach) return }
        val best = upcoming.drop(1).mapNotNull { (i, k) -> Automix.bpmOf(k)?.let { i to Automix.distance(a, it) } }
            .filter { it.second <= reach }.minByOrNull { it.second } ?: return
        player.moveMediaItem(best.first, cur + 1)
    }

    /** How to move from [cur] into [next]: a beat-matched blend, a crossfade, or straight on (null). */
    private fun makePlan(cur: MediaItem, next: MediaItem): AutomixCore.Plan? {
        if (SleepTimer.endOfTrack || player.repeatMode == Player.REPEAT_MODE_ONE) return null
        // No blend into a song the DJ talks before: the talk-over is the transition there.
        if (djWantsTalk(next.mediaId)) return null
        val ct = Library.get(cur.mediaId)
        val nt = Library.get(next.mediaId)
        val spoken = listOf(ct, nt).any { it != null && (Library.isAudiobook(it) || it.source == Source.PODCAST) }
        val sameAlbum = ct != null && nt != null && ct.albumKey == nt.albumKey
        fun beat(k: String) = Analysis.get(k)?.let { AutomixCore.Beat(it.period, it.phase, it.energy) }
        val o = AutomixCore.Options(
            automix = Settings.beatmatch, beats = Settings.automixBeats, stretch = Settings.automixStretch,
            crossfadeSec = Settings.crossfadeSec, crossfadeSameAlbum = Settings.crossfadeSameAlbum, dj = Dj.active, style = Settings.automixStyle,
        )
        val dur = player.duration.takeIf { it > 0 } ?: ct?.durationMs ?: return null
        return AutomixCore.plan(o, beat(cur.mediaId), beat(next.mediaId), player.currentPosition, dur, sameAlbum, spoken, picker, nt?.durationMs ?: 0L)
    }

    private fun optionsKey() = listOf(Settings.beatmatch, Settings.automixBeats, Settings.automixStretch, Settings.automixStyle, Settings.crossfadeSec,
        Settings.crossfadeSameAlbum, Dj.active, SleepTimer.endOfTrack, Engine.bitPerfect, player.repeatMode).joinToString()

    /** Checks several times a second: radio top-up, the DJ's talk-over, Automix plans, settings changes. */
    private val crossfadeTick = object : Runnable {
        override fun run() {
            main.postDelayed(this, 100)
            if (soundSeen != Eq.version) applySound()
            // The engine's blend, for the player's waveforms sliding into each other.
            val b = Engine.audio?.blend()
            val shown = Automix.now
            if (b == null) { if (shown != null) Automix.now = null }
            else if (shown == null || shown.toKey != b.toKey) {
                Automix.now = Automix.Transition(b.fromKey, b.toKey, android.os.SystemClock.elapsedRealtime() - (b.progress * b.ms).toLong(), b.ms, b.style, b.beatMatched)
            }
            val ok = optionsKey()
            if (ok != lastOptions) { lastOptions = ok; player.refreshNext() }
            if (!player.isPlaying) return
            val cur = player.currentMediaItem ?: return
            val instance = "${player.currentMediaItemIndex}:${cur.mediaId}"
            val dur = player.duration
            if (dur == C.TIME_UNSET || dur <= 0) return
            val pos = player.currentPosition

            // Radio: when the queue is down to its last song or two, add more in the chosen mode.
            val radio = Settings.radioMode
            if (radio != "off" && !Dj.active && player.repeatMode == Player.REPEAT_MODE_OFF && autoplayFor != instance && nearEnd()) {
                autoplayFor = instance
                Library.get(cur.mediaId)?.let { seed ->
                    val items = (0 until player.mediaItemCount).map { player.getMediaItemAt(it) }
                    val original = items.filterNot(Radio::isRadio).mapNotNull { Library.get(it.mediaId) }
                    val found = Radio.more(radio, original, seed, items.map { it.mediaId }.toHashSet())
                    val ordered = if (Settings.beatmatch && Settings.automixPick) {
                        Automix.order(listOf(seed.key) + found.map { it.key }, Automix::bpmOf, seed.key).drop(1).mapNotNull { k -> found.firstOrNull { it.key == k } }
                    } else found
                    val more = ordered.mapNotNull { Library.mediaItemFor(it.key)?.let(Radio::mark) }
                    if (more.isNotEmpty()) player.addMediaItems(more)
                }
            }
            if (SleepTimer.endOfTrack) return
            // The DJ talks like Spotify's: over the last seconds of this song and on into the start of the next.
            if (djTalkOver(instance, cur, pos, dur)) return
            if (player.repeatMode == Player.REPEAT_MODE_ONE || !player.hasNextMediaItem()) return
            if (pos < dur - 45_000) pickNextThatMixes(instance, cur.mediaId)
        }
    }

    // ---------- lyrics in the media controls ----------

    private var lyricKey: String? = null
    private var lyricLines: List<LyricLine> = emptyList()
    private var lyricShown = -2
    private var lyricVersion = 0
    /** The lyric line now, for the system's media controls ("♪ line"), or null. */
    var lyricNow by mutableStateOf<String?>(null)
        private set

    private val lyricTick = object : Runnable {
        override fun run() {
            main.postDelayed(this, 150)
            if (!Settings.lockLyrics) { lyricNow = null; return }
            val item = player.currentMediaItem ?: return
            val key = item.mediaId
            if (Lyrics.updated != lyricVersion) { lyricVersion = Lyrics.updated; lyricKey = null }
            if (key != lyricKey) {
                lyricKey = key
                lyricLines = emptyList()
                lyricShown = -2
                lyricNow = null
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
            lyricNow = lyricLines.getOrNull(idx)?.text?.takeIf { it.isNotBlank() }
            MediaControls.update()
        }
    }

    // ---------- DJ ----------

    @Volatile private var djFilling = false
    private var djPrevKey: String? = null
    private var talkedFor: String? = null
    /** The song the DJ already introduced by talking over the end of the one before (no second line for it). */
    private var talkedInto: String? = null

    private fun djWantsTalk(nextKey: String) = Dj.active && Settings.djVoice && PcVoice.usable() && Dj.intros.containsKey(nextKey)

    /**
     * Spotify's DJ doesn't wait for the next song to start: the song that's ending drops down, the DJ starts
     * talking over its last few seconds, and the next song comes in under the voice and rises when the DJ is
     * done. Returns true from then until the song changes.
     */
    private fun djTalkOver(instance: String, cur: MediaItem, pos: Long, dur: Long): Boolean {
        if (!Dj.active || !Settings.djVoice || !player.hasNextMediaItem() || player.repeatMode == Player.REPEAT_MODE_ONE) return false
        if (talkedFor == instance) return true
        val nextKey = player.getMediaItemAt(player.nextMediaItemIndex).mediaId
        val line = Dj.intros[nextKey] ?: return false
        if (!PcVoice.usable() || !PcVoice.ready(line)) return false
        val speed = player.playbackParameters.speed.coerceAtLeast(0.25f)
        val left = ((dur - pos) / speed).toLong()
        if (left < 25_000 && PcVoice.lengthMs(line) == 0L) PcVoice.prepare(line)
        val len = PcVoice.lengthMs(line).takeIf { it > 0 } ?: 8_000L
        // Fit the line into the end of this song plus the quiet start of the next (from its waveform).
        val intro = Dj.introMs[nextKey] ?: 0L
        val lead = (len - intro * 0.85).toLong().coerceIn(2_500L, 9_000L)
        if (left > lead) return false
        talkedFor = instance
        talkedInto = nextKey
        Dj.intros.remove(nextKey)
        player.refreshNext()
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
        // Keep the PC's voice awake for the whole session.
        DjVoice.warmUp()
        Dj.opener = null
        val line = key?.let { Dj.intros.remove(it) }
        if (Settings.djVoice && key != null) {
            // A line belongs to its song: said as it starts, or a little late if it was still being made, but only
            // while the song is still in its quiet start.
            val window = ((Dj.introMs[key] ?: 0L) - 1_500L).coerceIn(7_000L, 20_000L)
            val wanted = { player.currentMediaItem?.mediaId == key && player.currentPosition < window }
            val first = Dj.firstSongPending
            Dj.firstSongPending = false
            val newSet = first || (djPrevKey != null && Dj.labels[key] != Dj.labels[djPrevKey])
            djPrevKey = key
            val ready = line != null && PcVoice.ready(line)
            val introduced = key == talkedInto
            if (introduced) talkedInto = null
            when {
                introduced -> {}
                ready -> speak(line!!, wanted)
                // Not ready at its moment: an always-ready line now (a greeting, a set change); mid-set comments skip.
                newSet -> {
                    val fb = Dj.fallback(opening = first)
                    if (fb != null) speak(fb) { unduck() } else if (line != null) speak(line, wanted)
                }
                line != null -> speak(line, wanted)
            }
        }
        // Keep the DJ going: add another set when we're close to the end.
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

    // ---------- heart, thumbs down, shuffle, repeat (media keys, MPRIS, Now Playing on the Mac) ----------

    private fun refreshButtons() { MediaControls.update() }

    /** A command from the system's media controls. */
    fun onRemote(command: String) {
        val t = Library.get(player.currentMediaItem?.mediaId)
        when {
            command == "toggle" -> PlayerUi.toggle()
            command == "play" -> if (!player.isPlaying) PlayerUi.toggle()
            command == "pause" -> if (player.isPlaying) PlayerUi.toggle()
            command == "next" -> PlayerUi.next()
            command == "previous" -> PlayerUi.previous()
            command == "stop" -> player.pause()
            command.startsWith("seek:") -> command.removePrefix("seek:").toLongOrNull()?.let { player.seekTo(it) }
            command == "like" -> t?.let { Library.toggleFavorite(it) }
            command == "dislike" -> t?.let {
                if (YourTaste.isDisliked(it)) YourTaste.allow(it)
                else { YourTaste.dislike(it); if (player.hasNextMediaItem()) player.seekToNext() }
            }
            command == "shuffle" -> PlayerUi.toggleShuffle()
            command == "repeat" -> PlayerUi.cycleRepeat()
        }
        MediaControls.update()
    }
}

/** Remembers what was playing so it comes back after a restart. */
object Queue {
    data class Saved(val keys: List<String>, val index: Int, val positionMs: Long)

    fun save(keys: List<String>, index: Int, positionMs: Long) {
        Settings.prefs.edit()
            .putString(Servers.pk("q_keys"), keys.joinToString("\n"))
            .putInt(Servers.pk("q_index"), index)
            .putLong(Servers.pk("q_pos"), positionMs)
            .apply()
    }

    fun load(): Saved {
        val p = Settings.prefs
        val keys = p.getString(Servers.pk("q_keys"), "")!!.split('\n').filter { it.isNotEmpty() }
        return Saved(keys, p.getInt(Servers.pk("q_index"), 0), p.getLong(Servers.pk("q_pos"), 0L))
    }
}

/** Pauses after a set time (with a short fade) or at the end of the current song. */
object SleepTimer {
    var endsAt by mutableLongStateOf(0L)
        private set
    var endOfTrack by mutableStateOf(false)
        private set

    private val h = Handler(Looper.getMainLooper())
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
