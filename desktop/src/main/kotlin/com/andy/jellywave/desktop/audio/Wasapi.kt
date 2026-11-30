package com.andy.jellywave.desktop.audio

import com.andy.jellywave.core.OutputDevice
import com.sun.jna.Function
import com.sun.jna.Memory
import com.sun.jna.Native
import com.sun.jna.Pointer
import com.sun.jna.WString
import com.sun.jna.platform.win32.Guid
import com.sun.jna.platform.win32.Ole32
import com.sun.jna.ptr.IntByReference
import com.sun.jna.ptr.LongByReference
import com.sun.jna.ptr.PointerByReference

/**
 * Windows audio through WASAPI, called directly (COM through JNA). Exclusive mode hands the sound card the song's
 * own samples at its own rate and bit depth, with nothing from Windows in between (no mixer, no resampler, no
 * system effects): bit-perfect. Also tells the shared-mode mix rate, so the app does the resampling itself, with its
 * better converter.
 */
object Wasapi {
    private val CLSID_MMDeviceEnumerator = Guid.GUID.fromString("{BCDE0395-E52F-467C-8E3D-C4579291692E}")
    private val IID_IMMDeviceEnumerator = Guid.GUID.fromString("{A95664D2-9614-4F35-A746-DE8DB63617E6}")
    private val IID_IAudioClient = Guid.GUID.fromString("{1CB9AD4C-DBFA-4c32-B178-C2F568A703B2}")
    private val IID_IAudioRenderClient = Guid.GUID.fromString("{F294ACFC-3146-4483-A7BF-ADDCA7C260E2}")
    private val SUBTYPE_PCM = Guid.GUID.fromString("{00000001-0000-0010-8000-00aa00389b71}")
    private val PKEY_FriendlyName = Guid.GUID.fromString("{a45c254e-df1c-4efd-8020-67d146a850e0}")
    private const val CLSCTX_ALL = 0x17
    private const val EXCLUSIVE = 1
    private const val BUFFER_NOT_ALIGNED = 0x88890019.toInt()

    // ---------- COM through vtables ----------

    internal fun call(obj: Pointer, index: Int, vararg args: Any?): Int {
        val vtbl = obj.getPointer(0)
        val fn = Function.getFunction(vtbl.getPointer(index.toLong() * Native.POINTER_SIZE))
        return fn.invokeInt(arrayOf<Any?>(obj, *args))
    }

    internal fun release(p: Pointer?) { if (p != null) runCatching { call(p, 2) } }

    private fun check(hr: Int, what: String) { if (hr < 0) throw IllegalStateException("$what failed (0x${Integer.toHexString(hr)})") }

    private fun initCom() { runCatching { Ole32.INSTANCE.CoInitializeEx(null, Ole32.COINIT_MULTITHREADED) } }

    private fun enumerator(): Pointer {
        val ref = PointerByReference()
        check(Ole32.INSTANCE.CoCreateInstance(CLSID_MMDeviceEnumerator, null, CLSCTX_ALL, IID_IMMDeviceEnumerator, ref).toInt(), "MMDeviceEnumerator")
        return ref.value
    }

    private fun device(en: Pointer, id: String?): Pointer {
        val ref = PointerByReference()
        if (id == null) check(call(en, 4, 0, 1, ref), "GetDefaultAudioEndpoint") // eRender, eMultimedia
        else check(call(en, 5, WString(id), ref), "GetDevice")
        return ref.value
    }

    private fun activate(dev: Pointer): Pointer {
        val ref = PointerByReference()
        check(call(dev, 3, IID_IAudioClient, CLSCTX_ALL, null, ref), "Activate")
        return ref.value
    }

    /** Runs COM work on its own thread (multithreaded apartment), whatever thread asks. */
    private fun <T> onComThread(block: () -> T): T? {
        var out: T? = null
        val t = Thread({ initCom(); out = runCatching(block).getOrNull() }, "jw-wasapi")
        t.start()
        t.join(4000)
        return out
    }

    @Volatile private var mixRateCache: Int? = null
    @Volatile private var mixRateAt = 0L

    /** The rate Windows mixes at in shared mode (what the app resamples to itself), or null off Windows. */
    fun mixRate(): Int? {
        if (!Outputs.isWindows) return null
        val now = System.currentTimeMillis()
        mixRateCache?.let { if (now - mixRateAt < 10_000) return it }
        val r = onComThread {
            val en = enumerator()
            val dev = device(en, null)
            val client = activate(dev)
            try {
                val p = PointerByReference()
                check(call(client, 8, p), "GetMixFormat")
                val rate = p.value.getInt(4)
                Ole32.INSTANCE.CoTaskMemFree(p.value)
                rate
            } finally {
                release(client); release(dev); release(en)
            }
        }
        mixRateCache = r
        mixRateAt = now
        return r
    }

    /** The playback devices, by WASAPI id and name. */
    fun devices(): List<OutputDevice> = onComThread {
        val out = ArrayList<OutputDevice>()
        val en = enumerator()
        val col = PointerByReference()
        check(call(en, 3, 0, 1, col), "EnumAudioEndpoints") // eRender, DEVICE_STATE_ACTIVE
        val n = IntByReference()
        call(col.value, 3, n)
        for (i in 0 until n.value) {
            val dev = PointerByReference()
            if (call(col.value, 4, i, dev) < 0) continue
            runCatching {
                val idRef = PointerByReference()
                call(dev.value, 5, idRef)
                val id = idRef.value.getWideString(0)
                Ole32.INSTANCE.CoTaskMemFree(idRef.value)
                var name = id
                val store = PointerByReference()
                if (call(dev.value, 4, 0, store) >= 0) {
                    val key = Memory(20)
                    writeGuid(key, 0, PKEY_FriendlyName)
                    key.setInt(16, 14)
                    val pv = Memory(24)
                    pv.clear()
                    if (call(store.value, 5, key, pv) >= 0 && pv.getShort(0).toInt() == 31) { // VT_LPWSTR
                        pv.getPointer(8)?.let { name = it.getWideString(0) }
                    }
                    runCatching { com.sun.jna.NativeLibrary.getInstance("ole32").getFunction("PropVariantClear").invokeInt(arrayOf<Any?>(pv)) }
                    release(store.value)
                }
                out += OutputDevice("wasapi:$id", "$name (exclusive capable)")
            }
            release(dev.value)
        }
        release(col.value)
        release(en)
        out
    }.orEmpty()

    private fun writeGuid(m: Memory, at: Long, g: Guid.GUID) {
        m.setInt(at, g.Data1)
        m.setShort(at + 4, g.Data2)
        m.setShort(at + 6, g.Data3)
        for (i in 0 until 8) m.setByte(at + 8 + i, g.Data4[i])
    }

    private fun format(rate: Int, container: Int, valid: Int): Memory {
        val m = Memory(40)
        m.clear()
        val block = 2 * container / 8
        m.setShort(0, 0xFFFE.toShort())          // WAVE_FORMAT_EXTENSIBLE
        m.setShort(2, 2)
        m.setInt(4, rate)
        m.setInt(8, rate * block)
        m.setShort(12, block.toShort())
        m.setShort(14, container.toShort())
        m.setShort(16, 22)
        m.setShort(18, valid.toShort())
        m.setInt(20, 3)                           // front left | front right
        writeGuid(m, 24, SUBTYPE_PCM)
        return m
    }

    /** Opens [deviceId] (null = default) exclusively at [rate]: 24 bits in 32, packed 24, or 16. Null if it can't. */
    fun openExclusive(deviceId: String?, rate: Int): AudioOut? {
        if (!Outputs.isWindows) return null
        initCom()
        val en = enumerator()
        val dev = try { device(en, deviceId) } catch (e: Exception) { release(en); throw e }
        var client: Pointer? = null
        try {
            for ((container, valid) in listOf(32 to 24, 24 to 24, 16 to 16)) {
                client?.let { release(it) }
                client = activate(dev)
                val fmt = format(rate, container, valid)
                if (call(client, 7, EXCLUSIVE, fmt, null) != 0) continue
                val def = LongByReference()
                val min = LongByReference()
                call(client, 9, def, min)
                val period = def.value.coerceAtLeast(min.value)
                var hns = 2_000_000L // 200 ms of buffer
                var hr = call(client, 3, EXCLUSIVE, 0, hns, period, fmt, null)
                if (hr == BUFFER_NOT_ALIGNED) {
                    val frames = IntByReference()
                    call(client, 4, frames)
                    hns = (10_000_000.0 * frames.value / rate + 0.5).toLong()
                    release(client)
                    client = activate(dev)
                    hr = call(client, 3, EXCLUSIVE, 0, hns, hns, fmt, null)
                }
                if (hr < 0) continue
                val size = IntByReference()
                check(call(client, 4, size), "GetBufferSize")
                val rc = PointerByReference()
                check(call(client, 14, IID_IAudioRenderClient, rc), "GetService")
                val out = WasapiOut(client, rc.value, rate, container, valid, size.value)
                client = null
                return out
            }
            return null
        } finally {
            client?.let { release(it) }
            release(dev)
            release(en)
        }
    }
}

/** An exclusive WASAPI stream, filled by polling (the mixer thread writes; nothing else touches it). */
class WasapiOut internal constructor(
    private val client: Pointer,
    private val render: Pointer,
    override val rate: Int,
    private val container: Int,
    validBits: Int,
    private val bufferFrames: Int,
) : AudioOut {
    override val channels = 2
    override val bits = validBits
    override val mode = "exclusive"
    private val packer = Packer(container)
    private var written = 0L
    private var running = false
    private val pad = IntByReference()
    private val bufRef = PointerByReference()

    private fun padding(): Int { Wasapi.call(client, 6, pad); return pad.value }

    override fun write(buf: FloatArray, frames: Int, exact: Boolean) {
        val bytes = packer.pack(buf, frames * channels, exact)
        val frameBytes = channels * container / 8
        var done = 0
        while (done < frames) {
            val free = bufferFrames - padding()
            if (free <= 0) {
                if (!running) start()
                Thread.sleep(2)
                continue
            }
            val n = minOf(free, frames - done)
            if (Wasapi.call(render, 3, n, bufRef) < 0) { Thread.sleep(5); continue }
            bufRef.value.write(0, packer.bytes, done * frameBytes, n * frameBytes)
            Wasapi.call(render, 4, n, 0)
            done += n
            written += n
        }
        if (bytes > 0 && !running && padding() >= bufferFrames / 2) start()
    }

    override fun framesPlayed(): Long = (written - padding()).coerceAtLeast(0)
    override fun start() { if (!running) { Wasapi.call(client, 10); running = true } }
    override fun stop() { if (running) { Wasapi.call(client, 11); running = false } }
    override fun flush() {
        val was = running
        stop()
        val before = padding()
        Wasapi.call(client, 12)
        written -= before
        if (was) start()
    }
    override fun drain() {
        start()
        var guard = 0
        while (padding() > 0 && guard++ < 400) Thread.sleep(5)
    }
    override fun close() {
        runCatching { stop() }
        Wasapi.release(render)
        Wasapi.release(client)
    }
}
