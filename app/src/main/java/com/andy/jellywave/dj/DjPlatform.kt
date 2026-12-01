package com.andy.jellywave.dj

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.media.midi.MidiDeviceInfo
import android.media.midi.MidiInputPort
import android.media.midi.MidiManager
import android.media.midi.MidiReceiver
import android.os.Build
import android.os.Handler
import android.os.Looper
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
import com.andy.jellywave.Downloads
import com.andy.jellywave.Library
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Server
import com.andy.jellywave.Source
import com.andy.jellywave.Track

/**
 * The phone's side of the DJ Deck (the deck itself is shared/dj): the sound output (low-latency), where songs
 * come from, and DJ controllers plugged in over USB (Android's MIDI support).
 */
object DjPlatform {
    const val isComputer = false
    private val main = Handler(Looper.getMainLooper())

    fun post(block: () -> Unit) { main.post(block) }

    var outputDevice: String? = null
    var cueDevice: String? = null

    fun outputs(): List<String> = emptyList()

    fun openOutput(device: String?): DjOutput? {
        val am = Library.app.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        val rate = am.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull() ?: 48_000
        val min = AudioTrack.getMinBufferSize(rate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT)
        if (min <= 0) return null
        val track = runCatching {
            AudioTrack.Builder()
                .setAudioAttributes(AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_MEDIA).setContentType(AudioAttributes.CONTENT_TYPE_MUSIC).build())
                .setAudioFormat(AudioFormat.Builder().setEncoding(AudioFormat.ENCODING_PCM_FLOAT).setSampleRate(rate).setChannelMask(AudioFormat.CHANNEL_OUT_STEREO).build())
                .setBufferSizeInBytes(maxOf(min * 2, 4096 * 8))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .apply { if (Build.VERSION.SDK_INT >= 26) setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY) }
                .build()
        }.getOrNull() ?: return null
        track.play()
        return object : DjOutput {
            override val rate = rate
            override val label = "Phone • ${rate / 1000.0} kHz".replace(".0 ", " ")
            override fun write(buf: FloatArray, frames: Int) { track.write(buf, 0, frames * 2, AudioTrack.WRITE_BLOCKING) }
            override fun close() { runCatching { track.stop(); track.release() } }
        }
    }

    fun source(t: Track): String? = when (t.source) {
        Source.LOCAL -> t.uri.ifEmpty { null }
        Source.JELLYFIN -> Downloads.file(t.id)?.path ?: if (Server.owns(t)) Server.api.originalUrl(t) else null
        Source.PODCAST -> null
    }

    fun onDeckPlay() = post { if (PlayerUi.isPlaying) PlayerUi.toggle() }

    /** The phone writes to its own sound output: there's no pulled output or browser decoder here (see the web version). */
    fun startPull(render: (FloatArray, Int) -> Unit): Int? = null
    fun stopPull() {}
    fun decodeAsync(src: String, chunk: (java.nio.ShortBuffer, Int, Int) -> Boolean, done: (Boolean) -> Unit): Boolean = false

    /** Keeps the decks clear of the camera cutout and a side navigation bar when the phone is sideways. */
    @androidx.compose.runtime.Composable
    fun sideInsets(m: androidx.compose.ui.Modifier): androidx.compose.ui.Modifier = m.windowInsetsPadding(
        WindowInsets.displayCutout.union(WindowInsets.navigationBars).only(WindowInsetsSides.Horizontal),
    )

    // ------------------------------------------------------------------ USB DJ controllers

    private var midi: MidiManager? = null
    private val ports = ArrayList<MidiInputPort>()
    private val opened = ArrayList<android.media.midi.MidiDevice>()
    private var callback: MidiManager.DeviceCallback? = null

    fun startMidi() {
        if (midi != null) return
        DjMidi.init()
        val m = Library.app.getSystemService(Context.MIDI_SERVICE) as? MidiManager ?: return
        midi = m
        @Suppress("DEPRECATION") m.devices.forEach { open(m, it) }
        callback = object : MidiManager.DeviceCallback() {
            override fun onDeviceAdded(device: MidiDeviceInfo) = open(m, device)
            override fun onDeviceRemoved(device: MidiDeviceInfo) {
                DjMidi.disconnected(nameOf(device))
            }
        }.also { m.registerDeviceCallback(it, main) }
    }

    fun stopMidi() {
        callback?.let { midi?.unregisterDeviceCallback(it) }
        callback = null
        opened.forEach { runCatching { it.close() } }
        opened.clear()
        ports.clear()
        midi = null
        DjMidi.devices = emptyList()
    }

    private fun nameOf(d: MidiDeviceInfo) = d.properties.getString(MidiDeviceInfo.PROPERTY_NAME) ?: "MIDI controller"

    private fun open(m: MidiManager, info: MidiDeviceInfo) {
        m.openDevice(info, { dev ->
            if (dev == null) return@openDevice
            opened += dev
            val name = nameOf(info)
            // The device's outputs (what it sends us).
            for (p in info.ports.filter { it.type == MidiDeviceInfo.PortInfo.TYPE_OUTPUT }) {
                dev.openOutputPort(p.portNumber)?.connect(object : MidiReceiver() {
                    override fun onSend(msg: ByteArray, offset: Int, count: Int, timestamp: Long) {
                        var i = offset
                        val end = offset + count
                        while (i + 2 < end + 0) {
                            val s = msg[i].toInt() and 0xFF
                            if (s < 0x80) { i++; continue }
                            val a = msg[i + 1].toInt() and 0x7F
                            val b = msg[i + 2].toInt() and 0x7F
                            post { DjMidi.message(s, a, b) }
                            i += 3
                        }
                    }
                })
            }
            // Its inputs (for lighting its buttons).
            for (p in info.ports.filter { it.type == MidiDeviceInfo.PortInfo.TYPE_INPUT }) dev.openInputPort(p.portNumber)?.let { ports += it }
            DjMidi.connected(name)
        }, main)
    }

    fun midiSend(status: Int, d1: Int, d2: Int) {
        val b = byteArrayOf(status.toByte(), d1.toByte(), d2.toByte())
        for (p in ports) runCatching { p.send(b, 0, 3) }
    }
}
