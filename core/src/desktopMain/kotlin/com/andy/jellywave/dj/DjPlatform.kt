package com.andy.jellywave.dj

import com.andy.jellywave.Downloads
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Server
import com.andy.jellywave.Settings
import com.andy.jellywave.Source
import com.andy.jellywave.Track
import javax.sound.midi.MidiDevice
import javax.sound.midi.MidiMessage
import javax.sound.midi.MidiSystem
import javax.sound.midi.Receiver
import javax.sound.midi.ShortMessage
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.SourceDataLine

/**
 * The computer's side of the DJ Deck (the deck itself is shared/dj): the sound outputs (main and, optionally, a
 * second device for headphones), where songs come from, and DJ controllers over MIDI (USB controllers such as
 * Pioneer's DDJ series show up as MIDI devices on Linux, macOS and Windows without drivers).
 */
object DjPlatform {
    const val isComputer = true

    fun post(block: () -> Unit) = javax.swing.SwingUtilities.invokeLater(block)

    /** The output for the decks: a device name, or null for the system's default. */
    var outputDevice: String?
        get() = Settings.prefs.getString("dj_out", null)
        set(v) { Settings.prefs.edit().putString("dj_out", v).apply() }

    /** A second device for the headphones (cueing), or null for none. */
    var cueDevice: String?
        get() = Settings.prefs.getString("dj_cue", null)
        set(v) { Settings.prefs.edit().putString("dj_cue", v).apply() }

    /** Sound devices that can play: their names. */
    fun outputs(): List<String> = runCatching {
        AudioSystem.getMixerInfo().filter { m ->
            val mx = AudioSystem.getMixer(m)
            mx.sourceLineInfo.any { it.lineClass == SourceDataLine::class.java } && !m.name.startsWith("Port ")
        }.map { it.name }.distinct()
    }.getOrDefault(emptyList())

    fun openOutput(device: String?): DjOutput? {
        for (rate in listOf(44_100, 48_000)) {
            val fmt = AudioFormat(rate.toFloat(), 16, 2, true, false)
            val line = runCatching {
                val info = device?.let { d -> AudioSystem.getMixerInfo().firstOrNull { it.name == d } }
                val l = if (info != null) AudioSystem.getMixer(info).getLine(DataLine.Info(SourceDataLine::class.java, fmt)) as SourceDataLine
                else AudioSystem.getSourceDataLine(fmt)
                // About 45 ms: quick enough to scratch with, enough not to drop out.
                l.open(fmt, (rate / 22) * 4)
                l.start()
                l
            }.getOrNull() ?: continue
            return object : DjOutput {
                override val rate = rate
                override val label = (device ?: "System output") + " • " + (if (rate == 44_100) "44.1" else "48") + " kHz"
                private val bytes = ByteArray(4096 * 4)
                override fun write(buf: FloatArray, frames: Int) {
                    var o = 0
                    for (i in 0 until frames * 2) {
                        val s = (buf[i].coerceIn(-1f, 1f) * 32767f).toInt()
                        bytes[o] = s.toByte(); bytes[o + 1] = (s shr 8).toByte(); o += 2
                    }
                    line.write(bytes, 0, o)
                }
                override fun close() { runCatching { line.stop(); line.close() } }
            }
        }
        return null
    }

    /** Where a song is read from: the downloaded copy, the file, or the original on the server. */
    fun source(t: Track): String? = when (t.source) {
        Source.LOCAL -> t.uri.ifEmpty { null }
        Source.JELLYFIN -> Downloads.file(t.id)?.path ?: if (Server.owns(t)) Server.api.originalUrl(t) else null
        Source.PODCAST -> null
    }

    /**
     * The web version's output: given how to fill the next block, it starts the browser's audio pulling from it and
     * returns the sample rate. Null on the PC (the decks write to a sound device there).
     */
    var pull: ((render: (FloatArray, Int) -> Unit) -> Int)? = null
    var pullStop: (() -> Unit)? = null
    fun startPull(render: (FloatArray, Int) -> Unit): Int? = pull?.invoke(render)
    fun stopPull() { pullStop?.invoke() }

    /** The web version's decoder (the browser's): songs arrive in chunks and then done(ok). Null on the PC. */
    var decoder: ((src: String, chunk: (java.nio.ShortBuffer, Int, Int) -> Boolean, done: (Boolean) -> Unit) -> Unit)? = null
    fun decodeAsync(src: String, chunk: (java.nio.ShortBuffer, Int, Int) -> Boolean, done: (Boolean) -> Unit): Boolean {
        val d = decoder ?: return false
        d(src, chunk, done)
        return true
    }

    /** A deck started: the normal player pauses, so they don't play over each other. */
    fun onDeckPlay() = post { if (PlayerUi.isPlaying) PlayerUi.toggle() }

    @androidx.compose.runtime.Composable
    fun sideInsets(m: androidx.compose.ui.Modifier): androidx.compose.ui.Modifier = m

    // ------------------------------------------------------------------ MIDI controllers

    private val inputs = HashMap<String, MidiDevice>()
    private val outputsMidi = HashMap<String, Receiver>()
    @Volatile private var scanning = false

    /** Starts looking for controllers (and keeps looking, so one plugged in later is picked up). */
    fun startMidi() {
        if (scanning) return
        scanning = true
        DjMidi.init()
        // A browser can't wait by sleeping: one look, when the deck opens.
        if (com.andy.jellywave.WebHost.isWeb) { runCatching { scan() }; return }
        Thread({
            while (scanning) {
                runCatching { scan() }
                Thread.sleep(2500)
            }
        }, "jw-dj-midi").apply { isDaemon = true; start() }
    }

    fun stopMidi() {
        scanning = false
        synchronized(inputs) {
            inputs.values.forEach { runCatching { it.close() } }
            inputs.clear()
            outputsMidi.values.forEach { runCatching { it.close() } }
            outputsMidi.clear()
        }
        post { DjMidi.devices = emptyList() }
    }

    private fun clean(name: String) = name.substringBefore(" [").trim()

    private fun scan() {
        val infos = MidiSystem.getMidiDeviceInfo().filter { i ->
            val n = i.name
            !n.contains("Real Time Sequencer") && !n.contains("Gervill") && !n.contains("Midi Through", ignoreCase = true)
        }
        val seen = HashSet<String>()
        synchronized(inputs) {
            for (info in infos) {
                val dev = runCatching { MidiSystem.getMidiDevice(info) }.getOrNull() ?: continue
                val name = clean(info.name)
                val id = info.name + "|" + info.description
                if (dev.maxTransmitters != 0) {
                    seen += id
                    if (id !in inputs) runCatching {
                        dev.open()
                        dev.transmitter.receiver = object : Receiver {
                            override fun send(message: MidiMessage, timeStamp: Long) {
                                val m = message as? ShortMessage ?: return
                                val s = m.status
                                val a = m.data1
                                val b = m.data2
                                post { DjMidi.message(s, a, b) }
                            }
                            override fun close() {}
                        }
                        inputs[id] = dev
                        post { DjMidi.connected(name) }
                    }
                } else if (dev.maxReceivers != 0) {
                    seen += id
                    if (id !in outputsMidi) runCatching {
                        dev.open()
                        outputsMidi[id] = dev.receiver
                        post { DjMidi.lights() }
                    }
                }
            }
            // Unplugged: forget it.
            for (id in inputs.keys.filter { it !in seen }) {
                runCatching { inputs[id]?.close() }
                inputs.remove(id)
                val name = clean(id.substringBefore('|'))
                post { DjMidi.disconnected(name) }
            }
            for (id in outputsMidi.keys.filter { it !in seen }) {
                runCatching { outputsMidi[id]?.close() }
                outputsMidi.remove(id)
            }
        }
    }

    /** Sends a message to the controllers (to light their buttons). */
    fun midiSend(status: Int, d1: Int, d2: Int) {
        val outs = synchronized(inputs) { outputsMidi.values.toList() }
        if (outs.isEmpty()) return
        val m = runCatching { ShortMessage(status, d1, d2) }.getOrNull() ?: return
        for (r in outs) runCatching { r.send(m, -1) }
    }
}
