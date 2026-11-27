package com.andy.jellywave

import android.content.Context
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.log10
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.sqrt

/** Live spectrum for the visualizer. Fed straight from the player's audio, so it needs no microphone permission. */
object Viz {
    @Volatile var enabled = false
    @Volatile var sampleRate = 22050

    private const val N = 1024
    private val ring = FloatArray(N)
    @Volatile private var pos = 0
    @Volatile private var lastPush = 0L

    private val re = FloatArray(N)
    private val im = FloatArray(N)
    private val cosT = FloatArray(N / 2) { cos(2.0 * PI * it / N).toFloat() }
    private val sinT = FloatArray(N / 2) { sin(2.0 * PI * it / N).toFloat() }
    private val hann = FloatArray(N) { (0.5 - 0.5 * cos(2.0 * PI * it / (N - 1))).toFloat() }

    fun push(x: Float) {
        val p = pos
        ring[p] = x
        pos = (p + 1) and (N - 1)
    }

    fun mark() { lastPush = SystemClock.uptimeMillis() }

    /** Fills [out] with one level (0..1) per band, low to high. */
    fun spectrum(out: FloatArray) {
        if (SystemClock.uptimeMillis() - lastPush > 250) {
            out.fill(0f)
            return
        }
        val p = pos
        for (i in 0 until N) {
            re[i] = ring[(p + i) and (N - 1)] * hann[i]
            im[i] = 0f
        }
        var j = 0
        for (i in 1 until N) {
            var bit = N shr 1
            while ((j and bit) != 0) {
                j = j xor bit
                bit = bit shr 1
            }
            j = j xor bit
            if (i < j) {
                val t = re[i]; re[i] = re[j]; re[j] = t
            }
        }
        var len = 2
        while (len <= N) {
            val half = len / 2
            val step = N / len
            var i = 0
            while (i < N) {
                var k = 0
                for (m in 0 until half) {
                    val wr = cosT[k]
                    val wi = -sinT[k]
                    val a = i + m
                    val b = a + half
                    val xr = re[b] * wr - im[b] * wi
                    val xi = re[b] * wi + im[b] * wr
                    re[b] = re[a] - xr
                    im[b] = im[a] - xi
                    re[a] += xr
                    im[a] += xi
                    k += step
                }
                i += len
            }
            len = len shl 1
        }
        val bands = out.size
        val binHz = sampleRate.toFloat() / N
        val fMin = 45.0
        val fMax = minOf(10000.0, sampleRate / 2.0 * 0.95)
        var lo = (fMin / binHz).toInt().coerceAtLeast(1)
        for (b in 0 until bands) {
            val fHi = fMin * (fMax / fMin).pow((b + 1).toDouble() / bands)
            val hi = (fHi / binHz).toInt().coerceIn(lo + 1, N / 2)
            var peak = 0f
            for (i in lo until hi) {
                val m = re[i] * re[i] + im[i] * im[i]
                if (m > peak) peak = m
            }
            val mag = sqrt(peak) / (N / 4f)
            val db = 20f * log10(mag + 1e-6f)
            out[b] = ((db + 52f) / 46f).coerceIn(0f, 1f)
            lo = hi.coerceAtMost(N / 2 - 1)
        }
    }
}

/** Tracks where sound is coming out (speaker, headphones, a Bluetooth device) so each can have its own EQ. */
object OutputRoute {
    var name by mutableStateOf("Phone speaker")
        private set
    @Volatile var key = "speaker"
        private set

    private var am: AudioManager? = null
    private val callback = object : AudioDeviceCallback() {
        override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) = update()
        override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) = update()
    }

    fun start(ctx: Context) {
        if (am != null) return
        val m = ctx.applicationContext.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am = m
        m.registerAudioDeviceCallback(callback, Handler(Looper.getMainLooper()))
        update()
    }

    fun stop() {
        am?.unregisterAudioDeviceCallback(callback)
        am = null
    }

    private fun update() {
        val devices = try { am?.getDevices(AudioManager.GET_DEVICES_OUTPUTS) } catch (e: Exception) { null } ?: return
        fun find(vararg types: Int) = devices.firstOrNull { it.type in types }
        val bt = find(AudioDeviceInfo.TYPE_BLUETOOTH_A2DP, AudioDeviceInfo.TYPE_BLE_HEADSET, AudioDeviceInfo.TYPE_BLE_SPEAKER, AudioDeviceInfo.TYPE_HEARING_AID)
        val usb = find(AudioDeviceInfo.TYPE_USB_HEADSET, AudioDeviceInfo.TYPE_USB_DEVICE, AudioDeviceInfo.TYPE_USB_ACCESSORY)
        val wired = find(AudioDeviceInfo.TYPE_WIRED_HEADPHONES, AudioDeviceInfo.TYPE_WIRED_HEADSET, AudioDeviceInfo.TYPE_LINE_ANALOG)
        val (k, n) = when {
            bt != null -> (bt.productName?.toString()?.takeIf { it.isNotBlank() } ?: "Bluetooth").let { "bt:$it" to it }
            usb != null -> "usb" to "USB audio"
            wired != null -> "wired" to "Wired headphones"
            else -> "speaker" to "Phone speaker"
        }
        if (k == key) return
        key = k
        name = n
        if (Settings.eqPerDevice && Eq.loadRoute(k)) {
            Library.toast("EQ for $n: " + if (Eq.enabled) Settings.eqPreset else "off")
        }
    }
}
