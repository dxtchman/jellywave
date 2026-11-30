package com.andy.jellywave

import android.content.Context
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import kotlin.math.min

/**
 * Room tuning on the computer: plays the sweep through the speakers and records it with the microphone (Java
 * Sound), the same measurement the phone makes. Blocking (a few seconds): call it off the main thread.
 */
fun RoomTune.record(ctx: Context, progress: (Float) -> Unit): Pair<DoubleArray, DoubleArray> {
    val sr = RoomTune.SR
    val sweep = sweep()
    val pre = sr                      // 1 s of the room's own noise first
    val post = (sr * 1.2).toInt()     // and the room ringing out after
    val total = pre + sweep.size + post
    val fmt = AudioFormat(sr.toFloat(), 16, 1, true, false)
    val mic = runCatching { AudioSystem.getTargetDataLine(fmt).apply { open(fmt, sr) } }.getOrElse {
        throw IllegalStateException("Couldn't open the microphone. Check that one is connected and allowed for Sonicwave.")
    }
    val outFmt = AudioFormat(sr.toFloat(), 16, 1, true, false)
    val spk = runCatching { AudioSystem.getSourceDataLine(outFmt).apply { open(outFmt, sr) } }.getOrElse {
        mic.close(); throw IllegalStateException("Couldn't play the test sound.")
    }
    val pcm = ByteArray(sweep.size * 2)
    for (i in sweep.indices) { val v = (sweep[i] * 32767).toInt(); pcm[i * 2] = v.toByte(); pcm[i * 2 + 1] = (v shr 8).toByte() }
    val got = ShortArray(total)
    var n = 0
    var player: Thread? = null
    try {
        mic.start()
        val block = ByteArray(4096)
        while (n < total) {
            val want = min(block.size, (total - n) * 2)
            val r = mic.read(block, 0, want)
            if (r <= 0) throw IllegalStateException("The microphone stopped. Try again.")
            for (i in 0 until r / 2) got[n + i] = ((block[i * 2].toInt() and 0xFF) or (block[i * 2 + 1].toInt() shl 8)).toShort()
            n += r / 2
            if (player == null && n >= pre) {
                player = Thread { spk.start(); spk.write(pcm, 0, pcm.size); spk.drain() }.apply { isDaemon = true; start() }
            }
            progress(n.toFloat() / total)
        }
    } finally {
        runCatching { mic.stop() }; mic.close()
        runCatching { player?.join(2000) }
        runCatching { spk.stop() }; spk.close()
    }
    return DoubleArray(total) { got[it] / 32768.0 } to DoubleArray(total) { if (it in pre until pre + sweep.size) sweep[it - pre] else 0.0 }
}
