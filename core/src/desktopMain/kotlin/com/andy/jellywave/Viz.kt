package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** Live spectrum for the visualizer, straight from what the desktop audio engine is playing (no microphone). */
object Viz {
    @Volatile var enabled = false
    @Volatile var sampleRate = 22050

    /** Fills [out] with one level (0..1) per band, low to high. */
    fun spectrum(out: FloatArray) {
        if (Engine.audio?.spectrum(out) != true) out.fill(0f)
    }
}

/**
 * Where sound is coming out (the computer's speakers, headphones, a Bluetooth device, a USB DAC), so each can have
 * its own EQ and headphone correction. The desktop app sets [detect], which asks the system (Core Audio on the Mac,
 * PipeWire/PulseAudio on Linux); it's checked every couple of seconds.
 */
object OutputRoute {
    var name by mutableStateOf("Computer speakers")
        private set
    @Volatile var key = "speaker"
        private set

    /** (key, name) of the output in use now, e.g. ("bt:AirPods Pro", "AirPods Pro"), or null if unknown. */
    @Volatile var detect: (() -> Pair<String, String>?)? = null

    private val timer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor { Thread(it, "jw-route").apply { isDaemon = true } }
    private var started = false

    fun start() {
        if (started) return
        started = true
        timer.scheduleWithFixedDelay({ runCatching { update() } }, 0, 2, java.util.concurrent.TimeUnit.SECONDS)
    }

    private fun update() {
        val (k, n) = detect?.invoke() ?: ("speaker" to "Computer speakers")
        if (k == key) return
        javax.swing.SwingUtilities.invokeLater { changed(k, n) }
    }

    private fun changed(k: String, n: String) {
        if (k == key) return
        key = k
        name = n
        AutoEq.loadRoute(k)
        val corr = AutoEq.profile?.takeIf { AutoEq.enabled }?.let { " • corrected for ${it.name}" }.orEmpty()
        if (Settings.eqPerDevice && Eq.loadRoute(k)) {
            Library.toast("EQ for $n: " + (if (Eq.enabled) Settings.eqPreset else "off") + corr)
        } else if (corr.isNotEmpty()) {
            Library.toast("$n$corr")
        }
    }
}

/** What reaches the sound card: untouched (bit-perfect) or not, shown in the sound settings. */
object BitPerfect {
    val status: String get() = Engine.audio?.outputInfo().orEmpty()
}
