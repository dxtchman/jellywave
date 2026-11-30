package com.andy.jellywave.desktop

import com.andy.jellywave.desktop.audio.StreamSource
import org.bytedeco.javacv.FFmpegFrameGrabber
import org.bytedeco.javacv.FrameGrabber

/**
 * Developer check: how long jumps in a song take, read through the app's own download
 * (gradle :desktop:seekCheck with JW_URL=<stream address> and -PcheckArgs="<seconds> <seconds> ...").
 */
fun seekCheck(args: Array<String>) {
    val url = System.getenv("JW_URL") ?: error("set JW_URL")
    val fast = System.getenv("JW_FASTSEEK") != null
    val t0 = System.nanoTime()
    fun ms() = (System.nanoTime() - t0) / 1_000_000
    val s = StreamSource.open(url, emptyMap(), fillAll = true) ?: error("couldn't open")
    println("${ms()} ms: opened, ${s.length / 1024} KB")
    val g = FFmpegFrameGrabber(s, Int.MAX_VALUE)
    g.sampleMode = FrameGrabber.SampleMode.FLOAT
    if (fast) g.setOption("fflags", "fastseek")
    g.start()
    println("${ms()} ms: started ${g.format} ${g.sampleRate} Hz, ${g.lengthInTime / 1_000_000} s")
    for (a in args.filter { it.isNotBlank() }) {
        val sec = a.toLong()
        val t = System.nanoTime()
        g.timestamp = sec * 1_000_000
        val f = g.grabSamples()
        println("seek to ${sec}s: ${(System.nanoTime() - t) / 1_000_000} ms, landed at ${(f?.timestamp ?: -1) / 1000} ms")
    }
    g.release()
    s.close()
}

object SeekCheck {
    @JvmStatic fun main(args: Array<String>) = seekCheck(args)
}
