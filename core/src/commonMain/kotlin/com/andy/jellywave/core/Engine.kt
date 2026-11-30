package com.andy.jellywave.core

import com.andy.jellywave.AutomixCore
import com.andy.jellywave.SoundSettings

/** One song as the audio player needs it. */
data class EngineItem(
    val key: String,
    val url: String,
    val durationMs: Long,
    /** Volume leveling from the server, in dB (preamp and target level included), or null. */
    val gainDb: Float?,
    val title: String,
    val artist: String,
    val album: String,
    val artUrl: String?,
    /** The stream already starts this far in (a converted stream asked for from a point): don't seek it. */
    val offsetMs: Long = 0,
    /** When [gainDb] is null and leveling is on: use the file's own ReplayGain tag plus this, in dB. */
    val tagGainOffsetDb: Float? = null,
    /** Extra request headers (the PC's karaoke stems need the sign-in). */
    val headers: Map<String, String> = emptyMap(),
    /** 4-channel AI karaoke stems (instrumental L/R, vocals L/R). */
    val stems: Boolean = false,
    /** Runs on the loading thread right before the stream is opened (Plex wants to be asked first). */
    val prepare: (() -> Unit)? = null,
)

/** A blend in progress, for the player screen's waveforms sliding into each other. */
class BlendState(val fromKey: String, val toKey: String, val progress: Float, val style: String, val beatMatched: Boolean, val ms: Long)

/** A sound output the user can pick (desktop). */
data class OutputDevice(val id: String, val name: String)

/** How sound leaves the computer, as the settings choose it. */
data class OutputMode(
    /** Device id from [AudioEngine.outputs], or "" for the system's default. */
    val device: String = "",
    /** Exclusive / bit-perfect: WASAPI exclusive on Windows, hog mode on macOS, the hardware device on Linux. */
    val exclusive: Boolean = false,
    /** Open the output at each song's own sample rate (no resampling) when the device allows it. */
    val matchRate: Boolean = true,
)

/**
 * The platform's audio player. It plays one song and keeps the next one ready ([setNext]) so songs follow each
 * other without a gap, or blend (Automix) the way the plan says. Calls to it come from the main thread; it calls
 * [Listener] from any thread.
 */
interface AudioEngine {
    interface Listener {
        /** The player moved on to the song set with [setNext] by itself (at the start of a blend, for blends). */
        fun onAdvanced(key: String)
        /** The song ended and there was nothing next. */
        fun onEnded()
        fun onError(key: String, message: String)
        /** Lock screen, headphones, media keys: "toggle", "play", "pause", "next", "previous", "seek:<ms>", "like", "dislike", "shuffle", "repeat". */
        fun onRemoteCommand(command: String) {}
    }

    val supportsEq: Boolean
    val supportsCrossfade: Boolean
    /** Tempo changes without pitch changes (Automix beat-matching, Speed). */
    val supportsTempo: Boolean get() = supportsCrossfade
    /** Can pick an output and use it exclusively (desktop). */
    val supportsOutputs: Boolean get() = false

    fun setListener(listener: Listener)
    fun play(item: EngineItem, startMs: Long = 0, autoPlay: Boolean = true)
    /** The song after this one, and how to move into it: null = straight on, gapless. */
    fun setNext(item: EngineItem?, plan: AutomixCore.Plan? = null)
    fun pause()
    fun resume()
    fun seek(ms: Long)
    fun stop()
    fun isPlaying(): Boolean
    fun positionMs(): Long
    /** The song's length as the player knows it, or 0. */
    fun durationMs(): Long
    fun setVolume(volume: Float)
    /** EQ, headphone correction, clipping guard, width, crossfeed, mono, balance, karaoke vocals, bit-perfect. */
    fun setSound(sound: SoundSettings)
    /** Playback speed and pitch (1 = normal). */
    fun setSpeed(speed: Float, pitch: Float) {}
    /** Music level under the DJ's voice (1 = full); glides there. */
    fun setDuck(level: Float) {}
    /** Turns loud songs down to about the same loudness (from each song's ReplayGain / normalization gain). */
    fun setEvenLoudness(on: Boolean) {}
    /**
     * Plays the DJ's voice over the music: [stereo] interleaved samples at [rate]. [onStart] when it's heard,
     * [onDone] when it ended or was stopped.
     */
    fun playVoice(stereo: FloatArray, rate: Int, onStart: () -> Unit, onDone: () -> Unit) { onDone() }
    fun stopVoice() {}
    fun pauseVoice() {}
    fun resumeVoice() {}
    /** The blend happening right now, or null. */
    fun blend(): BlendState? = null
    /** Ends a blend at once (you skipped in the middle of one): the new song plays on its own. */
    fun endBlend() {}
    /** Fills [out] with the music's spectrum (0..1 per band, low to high); false if there's none. */
    fun spectrum(out: FloatArray): Boolean = false
    /** What reaches the speakers now, e.g. "FLAC 44.1 kHz → 44.1 kHz 24-bit, exclusive". */
    fun outputInfo(): String = ""
    fun outputs(): List<OutputDevice> = emptyList()
    fun setOutput(mode: OutputMode) {}
    /** Lets the system's media controls (lock screen, taskbar, MPRIS) show what's playing and the buttons' state. */
    fun setMediaState(liked: Boolean, disliked: Boolean, shuffle: Boolean, repeat: Int) {}
}
