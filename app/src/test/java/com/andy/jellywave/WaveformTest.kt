package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.nio.ShortBuffer
import kotlin.math.PI
import kotlin.math.sin

class WaveformTest {
    /** A tone that is quiet for the first half of the song and loud for the second half, in [chunk]-frame pieces. */
    private fun quietThenLoud(durationMs: Long, sr: Int, ch: Int, chunk: Int): PcmDecoder = { _, _, onChunk ->
        val total = durationMs * sr / 1000
        var frame = 0L
        while (frame < total) {
            val n = minOf(chunk.toLong(), total - frame).toInt()
            val buf = ShortArray(n * ch)
            for (i in 0 until n) {
                val f = frame + i
                val amp = if (f < total / 2) 0.1 else 0.8
                val v = (amp * sin(2 * PI * 440 * f / sr) * 32767).toInt().toShort()
                for (c in 0 until ch) buf[i * ch + c] = v
            }
            onChunk(ShortBuffer.wrap(buf), ch, sr, frame * 1_000_000L / sr)
            frame += n
        }
        true
    }

    private fun check(w: FloatArray?) {
        assertNotNull(w)
        w!!
        assertEquals(Waveform.BARS, w.size)
        // Bars 0..68 are quiet and 71..139 loud; the two around the middle may straddle the change.
        for (i in 0 until 69) assertTrue("bar $i = ${w[i]}", w[i] < 0.25f)
        for (i in 71 until Waveform.BARS) assertTrue("bar $i = ${w[i]}", w[i] > 0.95f)
    }

    // Big chunks span several bars (like ffmpeg's), so samples must be split between bars inside a chunk.
    @Test fun splitsBigChunksIntoBars() = check(Waveform.compute(140_000, quietThenLoud(140_000, 11025, 1, 32768)))

    @Test fun handlesSmallStereoChunks() = check(Waveform.compute(140_000, quietThenLoud(140_000, 44100, 2, 1152)))

    @Test fun bytesRoundTrip() {
        val w = Waveform.compute(60_000, quietThenLoud(60_000, 11025, 1, 4096))!!
        val back = Waveform.fromBytes(Waveform.toBytes(w))
        for (i in w.indices) assertEquals(w[i], back[i], 1f / 255f)
    }

    @Test fun failsCleanly() {
        assertNull(Waveform.compute(60_000) { _, _, _ -> false })
        assertNull(Waveform.compute(0, quietThenLoud(1000, 11025, 1, 4096)))
    }
}
