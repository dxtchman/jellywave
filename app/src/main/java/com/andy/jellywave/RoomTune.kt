package com.andy.jellywave

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import kotlin.math.max
import kotlin.math.min

// The room tuning maths is shared with the other apps (shared/common/.../RoomTune.kt); this is the phone's recording.

private const val SR = RoomTune.SR

// ------------------------------------------------------------------ measuring

/** Plays the sweep and records it. Blocking (a few seconds): call it off the main thread. */
fun RoomTune.record(ctx: Context, progress: (Float) -> Unit): Pair<DoubleArray, DoubleArray> {
    val sweep = sweep()
    val pre = SR                      // 1 s of the room's own noise first
    val post = (SR * 1.2).toInt()     // and the room ringing out after
    val total = pre + sweep.size + post
    val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
    val source = if (am.getProperty(AudioManager.PROPERTY_SUPPORT_AUDIO_SOURCE_UNPROCESSED) == "true") MediaRecorder.AudioSource.UNPROCESSED
        else MediaRecorder.AudioSource.VOICE_RECOGNITION
    val minBuf = AudioRecord.getMinBufferSize(SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT)
    @Suppress("MissingPermission")
    val rec = AudioRecord(source, SR, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT, max(minBuf * 4, SR))
    if (rec.state != AudioRecord.STATE_INITIALIZED) { rec.release(); throw IllegalStateException("The microphone is busy. Close other apps using it and try again.") }
    val pcm = ShortArray(sweep.size) { (sweep[it] * 32767).toInt().toShort() }
    val track = AudioTrack.Builder()
        .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
        .setAudioFormat(AudioFormat.Builder().setSampleRate(SR).setChannelMask(AudioFormat.CHANNEL_OUT_MONO).setEncoding(AudioFormat.ENCODING_PCM_16BIT).build())
        .setTransferMode(AudioTrack.MODE_STATIC)
        .setBufferSizeInBytes(pcm.size * 2)
        .build()
    track.write(pcm, 0, pcm.size)
    val got = ShortArray(total)
    var n = 0
    var started = false
    try {
        rec.startRecording()
        val block = ShortArray(2048)
        while (n < total) {
            val r = rec.read(block, 0, min(block.size, total - n))
            if (r <= 0) throw IllegalStateException("The microphone stopped (${r}). Try again.")
            System.arraycopy(block, 0, got, n, r)
            n += r
            if (!started && n >= pre) { track.play(); started = true }
            progress(n.toFloat() / total)
        }
    } finally {
        runCatching { rec.stop() }; rec.release()
        runCatching { track.stop() }; track.release()
    }
    return DoubleArray(total) { got[it] / 32768.0 } to DoubleArray(total) { if (it in pre until pre + sweep.size) sweep[it - pre] else 0.0 }
}
