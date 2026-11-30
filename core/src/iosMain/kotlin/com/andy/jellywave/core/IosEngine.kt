package com.andy.jellywave.core

import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import platform.AVFAudio.*
import platform.AVFoundation.*
import platform.CoreMedia.*
import platform.Foundation.*
import platform.MediaPlayer.*
import kotlin.math.pow

/**
 * The iPhone player: Apple's AVQueuePlayer, with the next song queued behind the current one so they follow on
 * without a gap. Plays in the background, and shows on the lock screen with its controls. (No equalizer or
 * crossfade yet: those need AVAudioEngine.)
 */
@OptIn(ExperimentalForeignApi::class)
class IosEngine : AudioEngine {
    override val supportsEq = false
    override val supportsCrossfade = false

    private val player = AVQueuePlayer()
    private var listener: AudioEngine.Listener? = null
    private var cur: AVPlayerItem? = null
    private var curItem: EngineItem? = null
    private var next: AVPlayerItem? = null
    private var nextEngineItem: EngineItem? = null
    private var errorReported: AVPlayerItem? = null
    /** Playback speed (1 = normal). The pitch stays put (each item stretches time without changing it). */
    private var speed = 1f
    /** The volume the app asked for, and whether loud songs are turned down to match ([applyVolume]). */
    private var volume = 1f
    private var even = false

    init {
        val session = AVAudioSession.sharedInstance()
        session.setCategory(AVAudioSessionCategoryPlayback, error = null)
        session.setActive(true, error = null)
        remoteControls()
        MainScope().launch {
            var n = 0
            while (true) {
                delay(250)
                poll()
                if (++n % 4 == 0) nowPlaying()
            }
        }
    }

    private fun poll() {
        val c = cur ?: return
        val now = player.currentItem
        if (now !== c) {
            val n = next
            if (now != null && now === n) {
                cur = n
                curItem = nextEngineItem
                next = null
                nextEngineItem = null
                curItem?.let { listener?.onAdvanced(it.key) }
                applyVolume()
                nowPlaying()
            } else if (now == null) {
                cur = null
                listener?.onEnded()
            }
        }
        val i = cur ?: return
        if (i.status == AVPlayerItemStatusFailed && errorReported !== i) {
            errorReported = i
            listener?.onError(curItem?.key.orEmpty(), i.error?.localizedDescription ?: "can't play this file")
        }
    }

    private fun itemFor(e: EngineItem) = AVPlayerItem(uRL = NSURL(string = e.url)).apply {
        audioTimePitchAlgorithm = AVAudioTimePitchAlgorithmSpectral
    }

    /** Starts (or carries on) playing at the chosen speed. */
    private fun go() {
        player.play()
        if (speed != 1f) player.rate = speed
    }

    override fun setListener(listener: AudioEngine.Listener) { this.listener = listener }

    override fun play(item: EngineItem, startMs: Long, autoPlay: Boolean) {
        player.removeAllItems()
        val i = itemFor(item)
        player.insertItem(i, afterItem = null)
        cur = i
        curItem = item
        next = null
        nextEngineItem = null
        if (startMs > 0 && item.offsetMs == 0L) player.seekToTime(CMTimeMakeWithSeconds(startMs / 1000.0, 1000))
        applyVolume()
        if (autoPlay) go() else player.pause()
        nowPlaying()
    }

    override fun setNext(item: EngineItem?, plan: com.andy.jellywave.AutomixCore.Plan?) {
        next?.let { player.removeItem(it) }
        next = null
        nextEngineItem = null
        if (item == null) return
        val i = itemFor(item)
        if (player.canInsertItem(i, afterItem = cur)) {
            player.insertItem(i, afterItem = cur)
            next = i
            nextEngineItem = item
        }
    }

    override fun pause() { player.pause(); nowPlaying() }
    override fun resume() { go(); nowPlaying() }

    override fun setSpeed(speed: Float, pitch: Float) {
        this.speed = speed.coerceIn(0.5f, 2f)
        if (isPlaying()) player.rate = this.speed
        nowPlaying()
    }
    override fun seek(ms: Long) { player.seekToTime(CMTimeMakeWithSeconds(ms / 1000.0, 1000)); nowPlaying() }

    override fun stop() {
        player.pause()
        player.removeAllItems()
        cur = null
        curItem = null
        next = null
        nextEngineItem = null
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = null
    }

    override fun isPlaying(): Boolean = cur != null && player.rate > 0f

    override fun positionMs(): Long {
        if (cur == null) return 0
        val s = CMTimeGetSeconds(player.currentTime())
        val ms = if (s.isNaN() || s < 0) 0L else (s * 1000).toLong()
        return ms + (curItem?.offsetMs ?: 0)
    }

    override fun durationMs(): Long {
        val i = cur ?: return 0
        if ((curItem?.offsetMs ?: 0) > 0) return 0
        val s = CMTimeGetSeconds(i.duration)
        return if (s.isNaN() || s.isInfinite() || s <= 0) 0 else (s * 1000).toLong()
    }

    override fun setVolume(volume: Float) { this.volume = volume.coerceIn(0f, 1f); applyVolume() }

    override fun setEvenLoudness(on: Boolean) { even = on; applyVolume() }

    /**
     * The volume asked for, with the playing song's gain when "even loudness" is on. Only ever down: a song quieter
     * than the target plays as it is (the player can't go above full volume).
     */
    private fun applyVolume() {
        val g = if (even) curItem?.gainDb else null
        val f = if (g == null) 1f else 10f.pow(g.coerceAtMost(0f) / 20f)
        player.volume = (volume * f).coerceIn(0f, 1f)
    }
    override fun setSound(sound: com.andy.jellywave.SoundSettings) {}

    /** The lock screen and Control Center: what's playing, and how far in. */
    private fun nowPlaying() {
        val e = curItem ?: return
        val dur = durationMs().takeIf { it > 0 } ?: e.durationMs
        MPNowPlayingInfoCenter.defaultCenter().nowPlayingInfo = mapOf<Any?, Any?>(
            MPMediaItemPropertyTitle to e.title,
            MPMediaItemPropertyArtist to e.artist,
            MPMediaItemPropertyAlbumTitle to e.album,
            MPMediaItemPropertyPlaybackDuration to dur / 1000.0,
            MPNowPlayingInfoPropertyElapsedPlaybackTime to positionMs() / 1000.0,
            MPNowPlayingInfoPropertyPlaybackRate to (if (isPlaying()) speed.toDouble() else 0.0),
        )
    }

    private fun remoteControls() {
        val c = MPRemoteCommandCenter.sharedCommandCenter()
        c.playCommand.addTargetWithHandler { _ -> listener?.onRemoteCommand("play"); MPRemoteCommandHandlerStatusSuccess }
        c.pauseCommand.addTargetWithHandler { _ -> listener?.onRemoteCommand("pause"); MPRemoteCommandHandlerStatusSuccess }
        c.togglePlayPauseCommand.addTargetWithHandler { _ -> listener?.onRemoteCommand("toggle"); MPRemoteCommandHandlerStatusSuccess }
        c.nextTrackCommand.addTargetWithHandler { _ -> listener?.onRemoteCommand("next"); MPRemoteCommandHandlerStatusSuccess }
        c.previousTrackCommand.addTargetWithHandler { _ -> listener?.onRemoteCommand("previous"); MPRemoteCommandHandlerStatusSuccess }
        c.changePlaybackPositionCommand.addTargetWithHandler { ev ->
            val pos = (ev as? MPChangePlaybackPositionCommandEvent)?.positionTime ?: 0.0
            listener?.onRemoteCommand("seek:${(pos * 1000).toLong()}")
            MPRemoteCommandHandlerStatusSuccess
        }
    }
}
