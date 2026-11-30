package com.andy.jellywave.desktop.audio

import com.andy.jellywave.Dither
import com.andy.jellywave.core.OutputDevice
import com.andy.jellywave.core.OutputMode
import javax.sound.sampled.AudioFormat
import javax.sound.sampled.AudioSystem
import javax.sound.sampled.DataLine
import javax.sound.sampled.Mixer
import javax.sound.sampled.SourceDataLine

/** Where the finished sound goes: a sound card, opened at one sample rate and bit depth. Used by the mixer thread only. */
interface AudioOut {
    val rate: Int
    val bits: Int
    val channels: Int
    /** "exclusive", "direct" (Linux hardware device) or "shared". */
    val mode: String
    /** Writes [frames] interleaved float frames (blocks until there's room). [exact]: untouched samples, no dither. */
    fun write(buf: FloatArray, frames: Int, exact: Boolean)
    /** Frames the speakers have actually played since it opened. */
    fun framesPlayed(): Long
    fun start()
    fun stop()
    /** Throws away what's waiting to be played (seek, skip). */
    fun flush()
    /** Waits until everything written has been played (before switching sample rates between songs). */
    fun drain()
    fun close()
}

/** Turns floats into the bytes the card takes: 16- or 24-bit little-endian, or 32-bit. */
internal class Packer(val bits: Int) {
    private val dither = Dither()
    var bytes = ByteArray(0)
        private set

    fun pack(buf: FloatArray, samples: Int, exact: Boolean): Int {
        val bps = bits / 8
        if (bytes.size < samples * bps) bytes = ByteArray(samples * bps)
        val b = bytes
        var o = 0
        when (bits) {
            16 -> for (i in 0 until samples) {
                val s = dither.to16(buf[i], !exact).toInt()
                b[o] = s.toByte(); b[o + 1] = (s shr 8).toByte(); o += 2
            }
            24 -> for (i in 0 until samples) {
                val s = dither.to24(buf[i], !exact)
                b[o] = s.toByte(); b[o + 1] = (s shr 8).toByte(); b[o + 2] = (s shr 16).toByte(); o += 3
            }
            else -> for (i in 0 until samples) {
                // 24 bits of music in a 32-bit word (what exclusive-mode devices take): exact for 16/24-bit sources.
                val s = dither.to24(buf[i], !exact) shl 8
                b[o] = s.toByte(); b[o + 1] = (s shr 8).toByte(); b[o + 2] = (s shr 16).toByte(); b[o + 3] = (s shr 24).toByte(); o += 4
            }
        }
        return o
    }
}

/**
 * Java Sound: WASAPI/DirectSound on Windows (shared), Core Audio on macOS, ALSA on Linux (the "default" device goes
 * through PipeWire or PulseAudio; a hardware device is used directly, bit-perfect, when nothing else holds it).
 */
class JavaSoundOut private constructor(
    private val line: SourceDataLine,
    override val rate: Int,
    override val bits: Int,
    override val mode: String,
) : AudioOut {
    override val channels = 2
    private val packer = Packer(bits)

    private var fed = 0L
    private var lastWrite = 0L

    override fun write(buf: FloatArray, frames: Int, exact: Boolean) {
        val n = packer.pack(buf, frames * channels, exact)
        // A dropout: the line had (nearly) run dry before this block came. Not counted for the first second after a
        // start, pause or seek, when it starts empty.
        if (fed > rate && line.isRunning && line.available() >= line.bufferSize - n) {
            Outputs.dropouts++
            if (Outputs.logDropouts) System.err.println("[audio] dropout ${Outputs.dropouts}: ${System.currentTimeMillis() - lastWrite} ms since the last block")
        }
        line.write(packer.bytes, 0, n)
        fed += frames
        lastWrite = System.currentTimeMillis()
    }

    override fun framesPlayed(): Long = line.longFramePosition
    override fun start() = line.start()
    override fun stop() { line.stop(); fed = 0 }
    override fun flush() { line.flush(); fed = 0 }
    override fun drain() { runCatching { line.drain() } }
    override fun close() { runCatching { line.stop(); line.close() } }

    companion object {
        private fun mixer(id: String): Mixer.Info? = if (id.isEmpty()) null else AudioSystem.getMixerInfo().firstOrNull { "js:" + it.name == id }

        fun open(mode: OutputMode, rate: Int, preferBits: List<Int>): JavaSoundOut? {
            val info = mixer(mode.device)
            val direct = info != null && System.getProperty("os.name").lowercase().contains("linux") && info.description.contains("Direct Audio Device") && info.name.contains("hw:")
            for (bits in preferBits) {
                val fmt = AudioFormat(rate.toFloat(), bits, 2, true, false)
                val line = runCatching {
                    val l = if (info != null) AudioSystem.getMixer(info).getLine(DataLine.Info(SourceDataLine::class.java, fmt)) as SourceDataLine
                    else AudioSystem.getSourceDataLine(fmt)
                    // About a fifth of a second: quick to react to pause and skip, and no dropouts.
                    l.open(fmt, (rate / 5) * 2 * (bits / 8))
                    l
                }.getOrNull() ?: continue
                return JavaSoundOut(line, rate, bits, if (direct) "direct" else "shared")
            }
            return null
        }

        /** Output devices for playback. On Linux the hardware ones (hw:) can be used bit-perfect. */
        fun devices(): List<OutputDevice> = runCatching {
            AudioSystem.getMixerInfo().filter { m ->
                val mx = AudioSystem.getMixer(m)
                mx.sourceLineInfo.any { it.lineClass == SourceDataLine::class.java } && !m.name.startsWith("Port ")
            }.map { OutputDevice("js:" + it.name, it.name.removePrefix("Primary Sound Driver").ifBlank { "System default" }) }
        }.getOrDefault(emptyList())
    }
}

/** Opens the best output for a song at [rate]: exclusive where asked and possible, else shared. */
object Outputs {
    /** How many times the sound ran dry (logged when JELLYWAVE_DEBUG is set). */
    @Volatile var dropouts = 0
    val logDropouts = System.getenv("JELLYWAVE_DEBUG") != null

    private val os = System.getProperty("os.name").lowercase()
    val isWindows = os.contains("win")
    val isMac = os.contains("mac")
    val isLinux = !isWindows && !isMac

    fun devices(): List<OutputDevice> {
        val out = ArrayList<OutputDevice>()
        if (isWindows) out += Wasapi.devices()
        out += JavaSoundOut.devices().filter { d -> out.none { it.name == d.name } }
        return out
    }

    /**
     * The rate to open the output at for a song at [songRate]: the song's own rate when matching is on (switching
     * the Mac's device rate to it), otherwise the device's (Windows mix format, Mac nominal rate) or 48 kHz.
     */
    fun rateFor(mode: OutputMode, songRate: Int): Int {
        if (isMac) {
            if (mode.matchRate || mode.exclusive) MacAudio.matchRate(songRate)?.let { return it }
            return MacAudio.deviceRate() ?: songRate
        }
        if (isWindows && !mode.exclusive) return Wasapi.mixRate() ?: 48_000
        return if (mode.matchRate || mode.exclusive) songRate else 48_000
    }

    fun open(mode: OutputMode, rate: Int): AudioOut? {
        if (isWindows && mode.exclusive) {
            runCatching { Wasapi.openExclusive(mode.device.removePrefix("wasapi:").takeIf { mode.device.startsWith("wasapi:") }, rate) }.getOrNull()?.let { return it }
        }
        if (isMac) MacAudio.hog(mode.exclusive)
        val jsMode = if (mode.device.startsWith("wasapi:")) mode.copy(device = "") else mode
        return JavaSoundOut.open(jsMode, rate, listOf(24, 16))
            ?: JavaSoundOut.open(jsMode.copy(device = ""), rate, listOf(24, 16))
            ?: if (rate != 48_000) JavaSoundOut.open(jsMode.copy(device = ""), 48_000, listOf(24, 16)) else null
    }

    fun shutdown() {
        if (isMac) { MacAudio.hog(false); MacAudio.restore() }
    }
}
