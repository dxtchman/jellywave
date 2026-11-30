package com.andy.jellywave

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.os.Handler
import android.os.Looper
import java.util.concurrent.Executors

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

/** Plays the DJ's speech through the media speaker path, one line at a time. */
object Speaker {
    private val exec = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    @Volatile private var current: AudioTrack? = null
    @Volatile private var token = 0

    fun stop() {
        token++
        paused = false
        current?.let { t -> runCatching { t.pause(); t.flush() } }
    }

    /** The music was paused: the DJ stops mid-sentence and picks up where it left off when the music does. */
    @Volatile private var paused = false

    fun pause() {
        val t = current ?: return
        paused = true
        runCatching { t.pause() }
    }

    fun resume() {
        val t = current ?: return
        if (!paused) return
        paused = false
        runCatching { t.play() }
    }

    /** Plays mono float samples; done(true/false) runs on the main thread when finished. */
    fun play(samples: FloatArray, sampleRate: Int, done: (Boolean) -> Unit) {
        stop()
        if (samples.isEmpty()) {
            main.post { done(true) }
            return
        }
        val my = ++token
        exec.execute {
            var ok = true
            var track: AudioTrack? = null
            try {
                val min = AudioTrack.getMinBufferSize(sampleRate, AudioFormat.CHANNEL_OUT_MONO, AudioFormat.ENCODING_PCM_FLOAT)
                track = AudioTrack.Builder()
                    .setAudioAttributes(
                        AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_SPEECH).build(),
                    )
                    .setAudioFormat(
                        AudioFormat.Builder()
                            .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                            .setSampleRate(sampleRate)
                            .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                            .build(),
                    )
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(maxOf(min, sampleRate * 2))
                    .build()
                current = track
                track.setVolume(1f)
                track.play()
                var off = 0
                while (off < samples.size && my == token) {
                    val n = track.write(samples, off, minOf(4096, samples.size - off), AudioTrack.WRITE_BLOCKING)
                    if (n <= 0) break
                    off += n
                }
                // Let the last bit of audio finish playing (however long it's paused for).
                var deadline = System.currentTimeMillis() + 2500
                while (my == token && off >= samples.size && track.playbackHeadPosition < samples.size) {
                    if (paused) deadline = System.currentTimeMillis() + 2500 else if (System.currentTimeMillis() > deadline) break
                    Thread.sleep(20)
                }
            } catch (e: Throwable) {
                ok = false
            } finally {
                runCatching { track?.stop() }
                runCatching { track?.release() }
                if (current === track) current = null
            }
            main.post { done(ok) }
        }
    }
}
