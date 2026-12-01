package com.andy.jellywave.core

import kotlinx.coroutines.MainScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.pow

/**
 * The browser's player: two <audio> elements, the next song loading in one while the other plays, so they follow
 * on with next to no gap. The browser's media session shows what's playing (lock screen, media keys, the
 * notification on Android) with its buttons. No equalizer or crossfade yet: those need the Web Audio API.
 */
class WebEngine : AudioEngine {
    override val supportsEq = false
    override val supportsCrossfade = false

    private var listener: AudioEngine.Listener? = null
    /** Which of the two elements is playing (0 or 1); the other holds the next song. */
    private var cur = 0
    private var curItem: EngineItem? = null
    private var nextItem: EngineItem? = null
    /** The next song failed to load ahead: it's tried again when its turn comes. */
    private var nextFailed = false
    private var volume = 1f
    private var even = false
    private var speed = 1f

    init {
        jsAudioInit(
            { i -> ended(i) },
            { i, message -> failed(i, message) },
            { command -> listener?.onRemoteCommand(command) },
        )
        MainScope().launch {
            while (true) {
                delay(1000)
                position()
            }
        }
    }

    private fun other() = 1 - cur

    private fun ended(i: Int) {
        if (i != cur) return
        val n = nextItem
        if (n == null) {
            listener?.onEnded()
            return
        }
        cur = other()
        curItem = n
        nextItem = null
        if (nextFailed) jsAudioLoad(cur, n.url, 0.0)
        nextFailed = false
        applyVolume()
        jsAudioRate(cur, speed.toDouble())
        jsAudioPlay(cur)
        meta()
        listener?.onAdvanced(n.key)
    }

    private fun failed(i: Int, message: String) {
        if (i == cur) curItem?.let { listener?.onError(it.key, message) }
        else if (nextItem != null) nextFailed = true
    }

    override fun setListener(listener: AudioEngine.Listener) { this.listener = listener }

    override fun play(item: EngineItem, startMs: Long, autoPlay: Boolean) {
        jsAudioStop(other())
        nextItem = null
        nextFailed = false
        curItem = item
        val start = if (startMs > 0 && item.offsetMs == 0L) startMs / 1000.0 else 0.0
        jsAudioLoad(cur, item.url, start)
        applyVolume()
        jsAudioRate(cur, speed.toDouble())
        if (autoPlay) jsAudioPlay(cur) else jsAudioPause(cur)
        meta()
    }

    override fun setNext(item: EngineItem?, plan: com.andy.jellywave.AutomixCore.Plan?) {
        nextItem = item
        nextFailed = false
        if (item == null) jsAudioStop(other()) else jsAudioLoad(other(), item.url, 0.0)
    }

    override fun pause() { jsAudioPause(cur); position() }
    override fun resume() { jsAudioPlay(cur); position() }

    override fun seek(ms: Long) {
        val offset = curItem?.offsetMs ?: 0
        jsAudioSeek(cur, (ms - offset).coerceAtLeast(0) / 1000.0)
        position()
    }

    override fun stop() {
        jsAudioStop(0)
        jsAudioStop(1)
        curItem = null
        nextItem = null
        jsMediaClear()
    }

    override fun isPlaying(): Boolean = curItem != null && !jsAudioPaused(cur)

    override fun positionMs(): Long {
        if (curItem == null) return 0
        val s = jsAudioTime(cur)
        return (if (s.isNaN() || s < 0) 0L else (s * 1000).toLong()) + (curItem?.offsetMs ?: 0)
    }

    override fun durationMs(): Long {
        val item = curItem ?: return 0
        if (item.offsetMs > 0) return 0
        val s = jsAudioDuration(cur)
        return if (s.isNaN() || s.isInfinite() || s <= 0) 0 else (s * 1000).toLong()
    }

    override fun setVolume(volume: Float) { this.volume = volume.coerceIn(0f, 1f); applyVolume() }

    override fun setEvenLoudness(on: Boolean) { even = on; applyVolume() }

    override fun setSpeed(speed: Float, pitch: Float) {
        this.speed = speed.coerceIn(0.5f, 2f)
        jsAudioRate(0, this.speed.toDouble())
        jsAudioRate(1, this.speed.toDouble())
        position()
    }

    override fun setSound(sound: com.andy.jellywave.SoundSettings) {}

    /** The volume asked for, turned down by the song's gain when "even loudness" is on (never up: 1 is the most). */
    private fun applyVolume() {
        val g = if (even) curItem?.gainDb else null
        val f = if (g == null) 1f else 10f.pow(g.coerceAtMost(0f) / 20f)
        jsAudioVolume(cur, (volume * f).coerceIn(0f, 1f).toDouble())
        jsAudioVolume(other(), volume.toDouble())
    }

    private fun meta() {
        val e = curItem ?: return
        jsMediaMeta(e.title, e.artist, e.album, e.artUrl ?: "")
        position()
    }

    /** How far in, for the lock screen's progress bar. */
    private fun position() {
        val e = curItem ?: return
        val dur = (durationMs().takeIf { it > 0 } ?: e.durationMs) / 1000.0
        jsMediaState(isPlaying(), dur, positionMs() / 1000.0, speed.toDouble())
    }
}

/** Makes the two players and hooks up the media session's buttons. */
private fun jsAudioInit(onEnded: (Int) -> Unit, onError: (Int, String) -> Unit, onCommand: (String) -> Unit): Unit = js(
    """{
    const players = [new Audio(), new Audio()];
    players.forEach(function (a, i) {
        a.preload = 'auto';
        a.addEventListener('ended', function () { onEnded(i); });
        a.addEventListener('error', function () {
            if (!a.getAttribute('src')) return;
            const e = a.error;
            const why = !e ? 'unknown error' : ({1: 'stopped', 2: 'network error', 3: "couldn't decode it", 4: "this browser can't play this file"}[e.code] || ('error ' + e.code));
            onError(i, why);
        });
    });
    globalThis.swAudio = players;
    if ('mediaSession' in navigator) {
        const ms = navigator.mediaSession;
        const on = function (action, cmd) { try { ms.setActionHandler(action, cmd); } catch (e) {} };
        on('play', function () { onCommand('play'); });
        on('pause', function () { onCommand('pause'); });
        on('nexttrack', function () { onCommand('next'); });
        on('previoustrack', function () { onCommand('previous'); });
        on('seekto', function (d) { if (d && d.seekTime != null) onCommand('seek:' + Math.round(d.seekTime * 1000)); });
    }
}"""
)

/** Loads a song into a player, starting [startSec] in once it knows how long the song is. */
private fun jsAudioLoad(i: Int, url: String, startSec: Double): Unit = js(
    """{
    const a = globalThis.swAudio[i];
    a.src = url;
    if (startSec > 0) a.addEventListener('loadedmetadata', function () { try { a.currentTime = startSec; } catch (e) {} }, { once: true });
    a.load();
}"""
)

private fun jsAudioPlay(i: Int): Unit = js("{ const p = globalThis.swAudio[i].play(); if (p) p.catch(function () {}); }")

private fun jsAudioPause(i: Int): Unit = js("{ globalThis.swAudio[i].pause(); }")

private fun jsAudioStop(i: Int): Unit = js("{ const a = globalThis.swAudio[i]; a.pause(); a.removeAttribute('src'); a.load(); }")

private fun jsAudioSeek(i: Int, sec: Double): Unit = js("{ try { globalThis.swAudio[i].currentTime = sec; } catch (e) {} }")

private fun jsAudioTime(i: Int): Double = js("globalThis.swAudio[i].currentTime")

private fun jsAudioDuration(i: Int): Double = js("globalThis.swAudio[i].duration")

private fun jsAudioPaused(i: Int): Boolean = js("globalThis.swAudio[i].paused")

private fun jsAudioVolume(i: Int, v: Double): Unit = js("{ globalThis.swAudio[i].volume = v; }")

private fun jsAudioRate(i: Int, r: Double): Unit = js("{ const a = globalThis.swAudio[i]; a.playbackRate = r; a.preservesPitch = true; }")

private fun jsMediaMeta(title: String, artist: String, album: String, art: String): Unit = js(
    """{
    if (!('mediaSession' in navigator) || typeof MediaMetadata === 'undefined') return;
    navigator.mediaSession.metadata = new MediaMetadata({ title: title, artist: artist, album: album, artwork: art ? [{ src: art, sizes: '512x512' }] : [] });
}"""
)

private fun jsMediaState(playing: Boolean, duration: Double, position: Double, rate: Double): Unit = js(
    """{
    if (!('mediaSession' in navigator)) return;
    navigator.mediaSession.playbackState = playing ? 'playing' : 'paused';
    try {
        if (duration > 0 && isFinite(duration)) navigator.mediaSession.setPositionState({ duration: duration, position: Math.min(Math.max(position, 0), duration), playbackRate: rate });
    } catch (e) {}
}"""
)

private fun jsMediaClear(): Unit = js("{ if ('mediaSession' in navigator) { navigator.mediaSession.metadata = null; navigator.mediaSession.playbackState = 'none'; } }")
