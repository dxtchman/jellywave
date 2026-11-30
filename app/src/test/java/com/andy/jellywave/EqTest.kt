package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EqTest {
    private val sr = 48_000.0

    @Test fun peakingLiftsItsCentreByItsGain() {
        val k = DoubleArray(5)
        Biquad.peaking(k, 1000.0, 1.41, 6.0, sr)
        assertEquals(6.0, Biquad.magDb(k, 1000.0, sr), 0.01)
        assertEquals(0.0, Biquad.magDb(k, 20.0, sr), 0.1)
        assertEquals(0.0, Biquad.magDb(k, 18_000.0, sr), 0.2)
    }

    @Test fun shelvesReachTheirGain() {
        val lo = DoubleArray(5)
        Biquad.shelf(lo, 105.0, 6.0, sr, high = false)
        assertEquals(6.0, Biquad.magDb(lo, 20.0, sr), 0.3)
        assertEquals(0.0, Biquad.magDb(lo, 5000.0, sr), 0.1)
        val hi = DoubleArray(5)
        Biquad.shelf(hi, 7500.0, -4.0, sr, high = true)
        assertEquals(-4.0, Biquad.magDb(hi, 20_000.0, sr), 0.4)
    }

    @Test fun thirtyTwoBandsWorkAndPresetsStretch() {
        val f32 = Eq.defaultFreqsFor(31)
        assertEquals(31, f32.size)
        assertEquals(20f, f32.first(), 0.5f)
        assertEquals(20_000f, f32.last(), 500f)
        // A 10-band preset read at 32 bands keeps its shape: the same value at a shared frequency.
        val rock = Eq.builtIn.first { it.name == "Rock" }.values
        val r32 = Eq.presetFor(rock, 31)
        val at1k = f32.indexOfFirst { it >= 1000f }
        assertEquals(rock[5], r32[at1k], 0.6f)
        val n = AutoEqFormat.MAX_FILTERS + Eq.MAX_BANDS + 2
        val coef = Array(n) { DoubleArray(5) }
        val act = BooleanArray(n)
        val (b, fq, q) = Triple(Eq.bands, Eq.freqs, Eq.qs)
        try {
            Eq.bands = FloatArray(31) { if (it == at1k) 6f else 0f }; Eq.freqs = f32; Eq.qs = FloatArray(31) { Eq.defaultQ(31) }
            Eq.design(sr, coef, act, on = true, ap = null)
            assertEquals(6.0, Eq.peakDb(coef, act, sr), 0.3)
        } finally { Eq.bands = b; Eq.freqs = fq; Eq.qs = q }
    }

    @Test fun everyPresetIsTenBandsAndSane() {
        for (p in Eq.builtIn) {
            assertEquals(p.name, 10, p.values.size)
            assertTrue(p.name, p.values.all { it in -12f..12f })
        }
        assertEquals(Eq.builtIn.size, Eq.builtIn.map { it.name }.toSet().size)
    }

    @Test fun curveAndGuardFollowTheBands() {
        val n = AutoEqFormat.MAX_FILTERS + Eq.MAX_BANDS + 2
        val coef = Array(n) { DoubleArray(5) }
        val act = BooleanArray(n)
        val saved = Eq.bands
        try {
            Eq.bands = FloatArray(10) { if (it == 5) 6f else 0f } // +6 dB at 1 kHz only
            Eq.design(sr, coef, act, on = true, ap = null)
            assertEquals(6.0, Eq.peakDb(coef, act, sr), 0.15)
            Eq.bands = FloatArray(10) { 6f } // every band +6: neighbours overlap, so the real peak is higher
            Eq.design(sr, coef, act, on = true, ap = null)
            assertTrue(Eq.peakDb(coef, act, sr) > 6.5)
        } finally {
            Eq.bands = saved
        }
    }
}

@androidx.media3.common.util.UnstableApi
class EqProcessorTest {
    private fun run(seconds: Double, freq: Double, amp: Double): ShortArray {
        val p = EqProcessor(false)
        p.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(44_100, 2, androidx.media3.common.C.ENCODING_PCM_16BIT))
        p.flush()
        val n = (44_100 * seconds).toInt()
        val inBuf = java.nio.ByteBuffer.allocateDirect(n * 4).order(java.nio.ByteOrder.nativeOrder())
        for (i in 0 until n) {
            val v = (amp * 32767 * kotlin.math.sin(2 * Math.PI * freq * i / 44_100)).toInt().toShort()
            inBuf.putShort(v); inBuf.putShort(v)
        }
        inBuf.flip()
        p.queueInput(inBuf)
        val out = p.output
        return ShortArray(out.remaining() / 2) { out.short }
    }

    private fun rms(a: ShortArray, from: Int = 0, to: Int = a.size): Double =
        kotlin.math.sqrt((from until to).sumOf { (a[it] / 32768.0).let { v -> v * v } } / (to - from))

    @Test fun bassSwapRemovesTheBass() {
        TestPrefs.install()
        val p = EqProcessor(false)
        p.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(44_100, 2, androidx.media3.common.C.ENCODING_PCM_16BIT))
        p.flush()
        fun tone(): java.nio.ByteBuffer {
            val n = 44_100
            val b = java.nio.ByteBuffer.allocateDirect(n * 4).order(java.nio.ByteOrder.nativeOrder())
            for (i in 0 until n) { val v = (0.5 * 32767 * kotlin.math.sin(2 * Math.PI * 50 * i / 44_100)).toInt().toShort(); b.putShort(v); b.putShort(v) }
            b.flip(); return b
        }
        p.queueInput(tone()); val plain = p.output.let { o -> ShortArray(o.remaining() / 2) { o.short } }
        p.fxLowCut = 1f
        p.queueInput(tone()); val cut = p.output.let { o -> ShortArray(o.remaining() / 2) { o.short } }
        p.resetFx()
        // 50 Hz under a -30 dB low shelf at 180 Hz: at least 20 dB quieter.
        assertTrue("bass only ${20 * kotlin.math.log10(rms(cut, 20_000) / rms(plain, 20_000))} dB down", rms(cut, 20_000) < rms(plain, 20_000) / 10)
    }

    @Test fun echoKeepsRingingAfterTheSoundStops() {
        TestPrefs.install()
        val p = EqProcessor(false)
        p.configure(androidx.media3.common.audio.AudioProcessor.AudioFormat(44_100, 2, androidx.media3.common.C.ENCODING_PCM_16BIT))
        p.flush()
        p.fxEchoMs = 250f
        p.fxEchoSend = 1f
        val n = 44_100
        val b = java.nio.ByteBuffer.allocateDirect(n * 4).order(java.nio.ByteOrder.nativeOrder())
        for (i in 0 until n) { val v = if (i < 4410) (0.4 * 32767 * kotlin.math.sin(2 * Math.PI * 1000 * i / 44_100)).toInt().toShort() else 0; b.putShort(v); b.putShort(v) }
        b.flip()
        p.queueInput(b)
        val out = p.output.let { o -> ShortArray(o.remaining() / 2) { o.short } }
        p.resetFx()
        // The input is silent after 0.1 s; at 0.5–0.6 s (two echoes later) there must still be sound.
        assertTrue(rms(out, 2 * 22_050, 2 * 26_460) > 0.01)
    }

    @Test fun boostedFullScaleNeverClips() {
        TestPrefs.install()
        val saved = Eq.bands
        val wasOn = Eq.enabled
        try {
            Eq.enabled = true
            Eq.bands = FloatArray(10) { 12f }
            Eq.version++
            val out = run(1.0, 100.0, 1.0)
            val peak = out.maxOf { kotlin.math.abs(it.toInt()) }
            assertTrue("peak $peak should stay under -0.3 dBFS", peak <= (32767 * 0.967).toInt())
            // With the guard the level is turned down, not wiped out.
            assertTrue("peak $peak is far too quiet", peak > 32767 * 0.3)
        } finally {
            Eq.bands = saved; Eq.enabled = wasOn; Eq.version++
        }
    }
}

/** Settings kept in memory, for tests of code that reads the app's settings. */
object TestPrefs : android.content.SharedPreferences {
    private val m = HashMap<String, Any?>()
    fun install() {
        val f = Settings::class.java.getDeclaredField("prefs")
        f.isAccessible = true
        f.set(null, this)
    }
    override fun getAll(): MutableMap<String, *> = m
    override fun getString(k: String?, d: String?) = m[k] as? String ?: d
    override fun getStringSet(k: String?, d: MutableSet<String>?) = d
    override fun getInt(k: String?, d: Int) = m[k] as? Int ?: d
    override fun getLong(k: String?, d: Long) = m[k] as? Long ?: d
    override fun getFloat(k: String?, d: Float) = m[k] as? Float ?: d
    override fun getBoolean(k: String?, d: Boolean) = m[k] as? Boolean ?: d
    override fun contains(k: String?) = m.containsKey(k)
    override fun registerOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun unregisterOnSharedPreferenceChangeListener(l: android.content.SharedPreferences.OnSharedPreferenceChangeListener?) {}
    override fun edit(): android.content.SharedPreferences.Editor = object : android.content.SharedPreferences.Editor {
        override fun putString(k: String?, v: String?) = apply { m[k!!] = v }
        override fun putStringSet(k: String?, v: MutableSet<String>?) = apply { m[k!!] = v }
        override fun putInt(k: String?, v: Int) = apply { m[k!!] = v }
        override fun putLong(k: String?, v: Long) = apply { m[k!!] = v }
        override fun putFloat(k: String?, v: Float) = apply { m[k!!] = v }
        override fun putBoolean(k: String?, v: Boolean) = apply { m[k!!] = v }
        override fun remove(k: String?) = apply { m.remove(k) }
        override fun clear() = apply { m.clear() }
        override fun commit() = true
        override fun apply() {}
    }
}
