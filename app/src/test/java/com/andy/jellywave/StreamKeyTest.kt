package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StreamKeyTest {
    @Test fun dropsTheSignInSoKeysSurviveSigningInAgain() {
        val a = "https://jf.example/Audio/abc/universal?UserId=u1&DeviceId=d1&ApiKey=tok1&MaxStreamingBitrate=192000&Container=opus"
        val b = "https://jf.example/Audio/abc/universal?UserId=u1&DeviceId=d2&ApiKey=tok2&MaxStreamingBitrate=192000&Container=opus"
        assertEquals(StreamKey.of(a), StreamKey.of(b))
        assertEquals("https://jf.example/Audio/abc/universal?MaxStreamingBitrate=192000&Container=opus", StreamKey.of(a))
    }

    @Test fun keepsQualityApart() {
        val lo = "https://jf.example/Audio/abc/universal?ApiKey=t&MaxStreamingBitrate=128000"
        val hi = "https://jf.example/Audio/abc/universal?ApiKey=t&MaxStreamingBitrate=320000"
        assertTrue(StreamKey.of(lo) != StreamKey.of(hi))
    }

    @Test fun handlesAddressesWithoutParameters() {
        assertEquals("https://jf.example/x", StreamKey.of("https://jf.example/x"))
        assertEquals("https://jf.example/x", StreamKey.of("https://jf.example/x?ApiKey=t"))
    }

    @Test fun knowsOriginalsFromConversions() {
        assertFalse(StreamKey.isConverted("https://jf.example/Audio/abc/stream?static=true&ApiKey=t"))
        assertTrue(StreamKey.isConverted("https://jf.example/Audio/abc/universal?ApiKey=t"))
    }
}
