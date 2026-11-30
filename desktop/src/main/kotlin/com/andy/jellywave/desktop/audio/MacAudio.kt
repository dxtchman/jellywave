package com.andy.jellywave.desktop.audio

import com.sun.jna.Library
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.ptr.IntByReference

/**
 * The Mac's output device through Core Audio (via JNA): its sample rate is switched to each song's own rate, so
 * nothing gets resampled (what Audirvana and Apple Music's lossless mode do), and in exclusive mode the app takes
 * the device for itself (hog mode) so no other sound is mixed in. The original rate is put back on quit.
 */
object MacAudio {
    @Suppress("FunctionName")
    private interface CoreAudio : Library {
        fun AudioObjectGetPropertyData(obj: Int, addr: Pointer, qualSize: Int, qual: Pointer?, ioSize: IntByReference, out: Pointer): Int
        fun AudioObjectSetPropertyData(obj: Int, addr: Pointer, qualSize: Int, qual: Pointer?, size: Int, data: Pointer): Int
        fun AudioObjectGetPropertyDataSize(obj: Int, addr: Pointer, qualSize: Int, qual: Pointer?, outSize: IntByReference): Int
    }

    @Suppress("FunctionName")
    private interface CoreFoundation : Library {
        fun CFStringGetCString(s: Pointer, buf: ByteArray, size: Long, encoding: Int): Boolean
        fun CFRelease(p: Pointer)
    }

    private val cf: CoreFoundation? by lazy { if (!Outputs.isMac) null else runCatching { Native.load("CoreFoundation", CoreFoundation::class.java) }.getOrNull() }

    private val ca: CoreAudio? by lazy { if (!Outputs.isMac) null else runCatching { Native.load("CoreAudio", CoreAudio::class.java) }.getOrNull() }

    private fun cc(s: String): Int = (s[0].code shl 24) or (s[1].code shl 16) or (s[2].code shl 8) or s[3].code
    private const val SYSTEM_OBJECT = 1

    private fun addr(selector: String, scope: String = "glob"): Memory = Memory(12).apply {
        setInt(0, cc(selector)); setInt(4, cc(scope)); setInt(8, 0)
    }

    private var originalRate: Double? = null
    private var originalDevice = 0
    private var hogging = false

    private fun device(): Int? {
        val c = ca ?: return null
        val out = Memory(4)
        val size = IntByReference(4)
        if (c.AudioObjectGetPropertyData(SYSTEM_OBJECT, addr("dOut"), 0, null, size, out) != 0) return null
        return out.getInt(0).takeIf { it != 0 }
    }

    private fun rateOf(dev: Int): Double? {
        val c = ca ?: return null
        val out = Memory(8)
        val size = IntByReference(8)
        if (c.AudioObjectGetPropertyData(dev, addr("nsrt"), 0, null, size, out) != 0) return null
        return out.getDouble(0)
    }

    private fun ratesOf(dev: Int): List<ClosedFloatingPointRange<Double>> {
        val c = ca ?: return emptyList()
        val a = addr("nsr#")
        val size = IntByReference()
        if (c.AudioObjectGetPropertyDataSize(dev, a, 0, null, size) != 0 || size.value < 16) return emptyList()
        val out = Memory(size.value.toLong())
        if (c.AudioObjectGetPropertyData(dev, a, 0, null, size, out) != 0) return emptyList()
        return (0 until size.value / 16).map { i -> out.getDouble(i * 16L)..out.getDouble(i * 16L + 8) }
    }

    private fun u32(dev: Int, selector: String, scope: String = "glob"): Int? {
        val c = ca ?: return null
        val out = Memory(4)
        val size = IntByReference(4)
        if (c.AudioObjectGetPropertyData(dev, addr(selector, scope), 0, null, size, out) != 0) return null
        return out.getInt(0)
    }

    private fun name(dev: Int): String? {
        val c = ca ?: return null
        val f = cf ?: return null
        val out = Memory(8)
        val size = IntByReference(8)
        if (c.AudioObjectGetPropertyData(dev, addr("lnam"), 0, null, size, out) != 0) return null
        val str = out.getPointer(0) ?: return null
        val buf = ByteArray(512)
        val ok = f.CFStringGetCString(str, buf, buf.size.toLong(), 0x08000100)
        f.CFRelease(str)
        return if (ok) String(buf, 0, buf.indexOf(0).let { if (it < 0) buf.size else it }, Charsets.UTF_8) else null
    }

    /**
     * The output in use, for per-device EQ and headphone correction: ("bt:AirPods Pro", "AirPods Pro"),
     * ("wired", "Headphones") when headphones are in the Mac's jack, ("usb:…", name), or ("speaker", "MacBook Pro Speakers").
     */
    fun route(): Pair<String, String>? {
        val dev = device() ?: return null
        val n = name(dev) ?: "Mac speakers"
        val transport = u32(dev, "tran")
        return when (transport) {
            cc("blue"), cc("blea") -> "bt:$n" to n
            cc("usb ") -> "usb:$n" to n
            cc("airp") -> "airplay:$n" to n
            cc("hdmi"), cc("dprt") -> "hdmi:$n" to n
            else -> if (u32(dev, "ssrc", "outp") == cc("hdpn")) "wired" to "Headphones" else "speaker" to n
        }
    }

    /** The device's current rate. */
    fun deviceRate(): Int? = device()?.let { rateOf(it) }?.toInt()

    /**
     * Switches the device to [rate] if it can play it. Returns the rate the device is at afterwards (the song's, or
     * its own when it can't, and the app resamples), or null when Core Audio can't be reached.
     */
    @Synchronized
    fun matchRate(rate: Int): Int? {
        val c = ca ?: return null
        val dev = device() ?: return null
        val now = rateOf(dev) ?: return null
        if (now.toInt() == rate) return rate
        if (ratesOf(dev).none { rate.toDouble() in it }) return now.toInt()
        if (originalRate == null || originalDevice != dev) { originalRate = now; originalDevice = dev }
        val v = Memory(8).apply { setDouble(0, rate.toDouble()) }
        if (c.AudioObjectSetPropertyData(dev, addr("nsrt"), 0, null, 8, v) != 0) return now.toInt()
        // The switch takes a moment; wait for it so the first notes aren't lost.
        repeat(50) {
            if (rateOf(dev)?.toInt() == rate) return rate
            Thread.sleep(10)
        }
        return rateOf(dev)?.toInt() ?: now.toInt()
    }

    /** Takes the device for this app alone (exclusive), or gives it back. */
    @Synchronized
    fun hog(on: Boolean) {
        val c = ca ?: return
        if (on == hogging) return
        val dev = device() ?: return
        val pid = if (on) ProcessHandle.current().pid().toInt() else -1
        val v = Memory(4).apply { setInt(0, pid) }
        if (c.AudioObjectSetPropertyData(dev, addr("oink"), 0, null, 4, v) == 0) hogging = on
    }

    /** Puts the device back to the rate it had before the app changed it. */
    @Synchronized
    fun restore() {
        val c = ca ?: return
        val r = originalRate ?: return
        val v = Memory(8).apply { setDouble(0, r) }
        runCatching { c.AudioObjectSetPropertyData(originalDevice, addr("nsrt"), 0, null, 8, v) }
        originalRate = null
    }
}
