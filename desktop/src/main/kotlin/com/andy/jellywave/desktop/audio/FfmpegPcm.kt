package com.andy.jellywave.desktop.audio

import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FrameGrabber
import java.nio.ShortBuffer

/**
 * Decoding for measuring songs (tempo, energy, waveform): 16-bit chunks from [startUs] for about [maxUs]
 * (0 = to the end), the same contract the phone's MediaCodec decoder has, so the shared analysis runs unchanged.
 */
object FfmpegPcm {
    fun decode(src: String, startUs: Long, maxUs: Long, onChunk: (ShortBuffer, Int, Int, Long) -> Boolean): Boolean {
        // Read through the app's own download (only the parts measured), not FFmpeg's networking.
        val stream = StreamSource.open(src, emptyMap(), fillAll = false)
        val g = if (stream != null) FFmpegFrameGrabber(stream, Int.MAX_VALUE) else FFmpegFrameGrabber(src)
        return try {
            g.sampleMode = FrameGrabber.SampleMode.SHORT
            g.setOption("user_agent", "Jellywave/0.3")
            g.setOption("rw_timeout", "20000000")
            g.start()
            if (startUs > 0) runCatching { g.timestamp = startUs }
            val ch = g.audioChannels.coerceAtLeast(1)
            val rate = g.sampleRate.coerceAtLeast(8000)
            val end = if (maxUs > 0) startUs + maxUs else Long.MAX_VALUE
            while (true) {
                val f = g.grabSamples() ?: break
                val t = f.timestamp
                if (t > end) break
                val samples = f.samples ?: continue
                val buf: ShortBuffer = if (samples.size == 1) {
                    (samples[0] as? ShortBuffer ?: continue).duplicate().also { it.position(0) }
                } else {
                    // Planar: interleave it.
                    val planes = samples.map { it as? ShortBuffer ?: return@map null }
                    if (planes.any { it == null }) continue
                    val n = planes.minOf { it!!.limit() }
                    val out = ShortArray(n * planes.size)
                    for (c in planes.indices) { val p = planes[c]!!; for (i in 0 until n) out[i * planes.size + c] = p.get(i) }
                    ShortBuffer.wrap(out)
                }
                if (!onChunk(buf, if (samples.size == 1) ch else samples.size, rate, t)) break
            }
            true
        } catch (e: Throwable) {
            false
        } finally {
            runCatching { g.stop() }
            runCatching { g.release() }
            stream?.close()
        }
    }
}
