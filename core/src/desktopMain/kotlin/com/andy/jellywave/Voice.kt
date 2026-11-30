package com.andy.jellywave

import android.os.Handler
import android.os.Looper

/**
 * The DJ's voice: natural Chatterbox voices made on your PC ([PcVoice]). When the PC can't be reached the
 * DJ keeps building sets but doesn't talk.
 */
object DjVoice {
    /** Starts making a line ahead of time, so it plays right away when its song starts. */
    fun prepare(text: String) = PcVoice.prepare(text)

    /**
     * Speaks a line when the PC has made it and calls done() when finished (always, even if the PC didn't
     * answer). The music only turns down ([onStart]) once the line is really about to play. Lines are usually
     * made well ahead; when one isn't ready yet it can still come up to 40 seconds late, if [stillWanted].
     */
    fun speak(text: String, stillWanted: () -> Boolean = { true }, onStart: () -> Unit = {}, done: () -> Unit) {
        if (!PcVoice.usable()) {
            PcVoice.tellUnavailable()
            return done()
        }
        PcVoice.speak(text, 40_000, stillWanted, onStart) { done() }
    }

    /** Wakes the voice up on the PC when the DJ starts. */
    fun warmUp() = PcVoice.warm()

    /** What the settings screen shows for the DJ voice. */
    fun describe(): String =
        (PcVoice.voices.firstOrNull { it.id == Settings.djPcVoice }?.name ?: Settings.djPcVoice.replaceFirstChar { it.uppercase() }) + " (on your PC)"
}

/** Plays the DJ's speech over the music (mixed in by the desktop audio engine), one line at a time. */
object Speaker {
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var token = 0

    fun stop() {
        token++
        Engine.audio?.stopVoice()
    }

    /** The music was paused: the DJ stops mid-sentence and picks up where it left off when the music does. */
    fun pause() { Engine.audio?.pauseVoice() }

    fun resume() { Engine.audio?.resumeVoice() }

    /** Plays mono float samples; done(true/false) runs on the main thread when finished. */
    fun play(samples: FloatArray, sampleRate: Int, done: (Boolean) -> Unit) {
        stop()
        val e = Engine.audio
        if (samples.isEmpty() || e == null) {
            main.post { done(samples.isEmpty()) }
            return
        }
        val my = ++token
        val stereo = FloatArray(samples.size * 2) { samples[it shr 1] }
        e.playVoice(stereo, sampleRate, onStart = {}, onDone = { main.post { done(my == token) } })
    }
}
