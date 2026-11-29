package com.andy.jellywave.desktop

import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FrameGrabber
import java.nio.FloatBuffer

fun main(args: Array<String>) {
    val g = FFmpegFrameGrabber(args[0])
    g.sampleMode = FrameGrabber.SampleMode.FLOAT
    g.sampleRate = 48000
    g.audioChannels = 2
    g.start()
    var samples = 0L
    var planes = 0
    while (true) {
        val f = g.grabSamples() ?: break
        planes = f.samples.size
        samples += (f.samples[0] as FloatBuffer).limit()
    }
    println("decoded ${g.format} len=${g.lengthInTime / 1000}ms planes=$planes samples=$samples (= ${samples / 2 / 48} ms at 48k stereo)")
    g.stop()
    // https: a page that isn't audio fails with "Invalid data" when TLS works, "Protocol not found" when it doesn't.
    val h = FFmpegFrameGrabber("https://lrclib.net/api/get?track_name=x&artist_name=y")
    println("https: " + runCatching { h.start(); "opened" }.getOrElse { it.message })
    runCatching { h.release() }
}
