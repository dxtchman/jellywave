package com.andy.jellywave.desktop.audio

import java.util.concurrent.TimeUnit

/**
 * Which output the computer's sound goes to right now, so each (speakers, headphones, each Bluetooth device, a USB
 * DAC) gets its own EQ and headphone correction: PipeWire/PulseAudio on Linux, Core Audio on the Mac.
 */
object SystemOutput {
    fun detect(): Pair<String, String>? = when {
        Outputs.isLinux -> linux()
        Outputs.isMac -> MacAudio.route()
        else -> null
    }

    private fun run(vararg cmd: String): String? = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        if (!p.waitFor(1500, TimeUnit.MILLISECONDS)) { p.destroy(); return null }
        if (p.exitValue() != 0) null else p.inputStream.bufferedReader().readText()
    }.getOrNull()

    private var lastSink = ""
    private var lastResult: Pair<String, String>? = null

    private fun linux(): Pair<String, String>? {
        val sink = run("pactl", "get-default-sink")?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        if (sink == lastSink && lastResult != null) return lastResult
        val list = run("pactl", "list", "sinks") ?: return null
        // The block for our sink: "Name: <sink>" ... "Description: <name>" ... "Active Port: <port>".
        val block = list.split(Regex("\n(?=Sink #)")).firstOrNull { it.contains("Name: $sink") } ?: ""
        val desc = Regex("""Description: (.+)""").find(block)?.groupValues?.get(1)?.trim() ?: sink
        val port = Regex("""Active Port: (.+)""").find(block)?.groupValues?.get(1)?.trim().orEmpty()
        val r = when {
            sink.startsWith("bluez") -> "bt:$desc" to desc
            sink.contains("usb", ignoreCase = true) -> "usb:$desc" to desc
            port.contains("headphone", ignoreCase = true) -> "wired" to "Headphones"
            else -> "speaker" to desc
        }
        lastSink = sink
        lastResult = r
        return r
    }
}
