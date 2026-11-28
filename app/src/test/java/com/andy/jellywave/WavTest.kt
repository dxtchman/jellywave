package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Test
import java.nio.ByteBuffer
import java.nio.ByteOrder

class WavTest {
    private fun wav(rate: Int, channels: Int, samples: ShortArray, extraChunk: Boolean = false): ByteArray {
        val extra = if (extraChunk) 8 + 4 else 0
        val b = ByteBuffer.allocate(44 + extra + samples.size * 2).order(ByteOrder.LITTLE_ENDIAN)
        b.put("RIFF".toByteArray()).putInt(36 + extra + samples.size * 2).put("WAVE".toByteArray())
        b.put("fmt ".toByteArray()).putInt(16).putShort(1).putShort(channels.toShort()).putInt(rate)
            .putInt(rate * channels * 2).putShort((channels * 2).toShort()).putShort(16)
        if (extraChunk) b.put("LIST".toByteArray()).putInt(4).put("INFO".toByteArray())
        b.put("data".toByteArray()).putInt(samples.size * 2)
        samples.forEach { b.putShort(it) }
        return b.array()
    }

    @Test fun readsMono() {
        val p = Wav.parse(wav(24000, 1, shortArrayOf(0, 16384, -32768)))
        assertEquals(24000, p.sampleRate)
        assertEquals(3, p.samples.size)
        assertEquals(0.5f, p.samples[1], 1e-4f)
        assertEquals(-1f, p.samples[2], 1e-4f)
    }

    @Test fun mixesStereoAndSkipsOtherChunks() {
        val p = Wav.parse(wav(44100, 2, shortArrayOf(16384, 0, -16384, -16384), extraChunk = true))
        assertEquals(2, p.samples.size)
        assertEquals(0.25f, p.samples[0], 1e-4f)
        assertEquals(-0.5f, p.samples[1], 1e-4f)
    }
}
