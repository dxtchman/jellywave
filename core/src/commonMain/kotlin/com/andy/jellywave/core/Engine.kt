package com.andy.jellywave.core

/** One song as the audio player needs it. */
data class EngineItem(
    val key: String,
    val url: String,
    val durationMs: Long,
    /** Volume leveling from the server, in dB, or null. */
    val gainDb: Float?,
    val title: String,
    val artist: String,
    val album: String,
    val artUrl: String?,
    /** The stream already starts this far in (a converted stream asked for from a point): don't seek it. */
    val offsetMs: Long = 0,
)

/**
 * The platform's audio player. It plays one song and keeps the next one ready ([setNext]) so songs follow
 * each other without a gap, or crossfade. Calls to it come from the main thread; it calls [Listener] from any.
 */
interface AudioEngine {
    interface Listener {
        /** The player moved on to the song set with [setNext] by itself. */
        fun onAdvanced(key: String)
        /** The song ended and there was nothing next. */
        fun onEnded()
        fun onError(key: String, message: String)
        /** Lock screen, headphones, media keys: "toggle", "play", "pause", "next", "previous" or "seek:<ms>". */
        fun onRemoteCommand(command: String) {}
    }

    val supportsEq: Boolean
    val supportsCrossfade: Boolean

    fun setListener(listener: Listener)
    fun play(item: EngineItem, startMs: Long = 0, autoPlay: Boolean = true)
    fun setNext(item: EngineItem?)
    fun pause()
    fun resume()
    fun seek(ms: Long)
    fun stop()
    fun isPlaying(): Boolean
    fun positionMs(): Long
    /** The song's length as the player knows it, or 0. */
    fun durationMs(): Long
    fun setVolume(volume: Float)
    fun setEq(eq: EqSettings)
    fun setCrossfade(seconds: Int)
}
