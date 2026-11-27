package com.andy.jellywave

import android.util.Log
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

/** Runs the DJ voice end to end on an emulator: loads the model and generates speech. */
@RunWith(AndroidJUnit4::class)
class VoiceTest {
    @Test
    fun djVoiceSpeaks() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        Library.init(ctx)
        for (sid in listOf(3, 26, 31)) {
            val report = Kokoro.diagnose(sid, play = false)
            report.lines().forEach { Log.i("JWTEST", "[voice $sid] $it") }
            assertTrue("Voice $sid failed:\n$report", report.contains("RESULT OK"))
        }
    }
}
