package com.andy.jellywave.desktop

import androidx.activity.compose.BackDispatcher
import androidx.compose.runtime.remember
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isCtrlPressed
import androidx.compose.ui.input.key.isMetaPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.ui.res.loadImageBitmap
import androidx.compose.ui.res.useResource
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.andy.jellywave.AudioDecode
import com.andy.jellywave.DesktopPlayback
import com.andy.jellywave.MediaControls
import com.andy.jellywave.OutputRoute
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.desktop.audio.FfmpegPcm
import com.andy.jellywave.desktop.audio.Outputs
import com.andy.jellywave.desktop.audio.SystemOutput
import com.andy.jellywave.ui.DesktopWindowContent
import com.andy.jellywave.ui.startDesktop

fun main(args: Array<String>) {
    if ("--check" in args) return check()
    app()
}

/**
 * Startup check for CI and troubleshooting: loads FFmpeg, decodes a moment of generated audio and runs it through
 * the shared sound chain, resampler and tempo stretcher, without a window. Prints "Jellywave check OK" and exits 0
 * when the app can play music on this computer.
 */
private fun check() {
    val p = DesktopPlatform()
    println("Jellywave on ${p.name} (${System.getProperty("os.arch")}), Java ${System.getProperty("java.version")}")
    println("data folder: ${p.dataDir}")
    val g = org.bytedeco.javacv.FFmpegFrameGrabber("sine=frequency=1000:sample_rate=44100:duration=1")
    g.format = "lavfi"
    val ok = runCatching {
        g.sampleMode = org.bytedeco.javacv.FrameGrabber.SampleMode.FLOAT
        g.start()
        val f = g.grabSamples()
        g.stop()
        f != null
    }.getOrElse { println("FFmpeg failed: $it"); false }
    val dsp = runCatching {
        val chain = com.andy.jellywave.SoundChain()
        chain.configure(com.andy.jellywave.SoundSettings(eqOn = true, bands = FloatArray(10) { 3f }), 44_100.0)
        val buf = FloatArray(2048) { kotlin.math.sin(it * 0.1).toFloat() * 0.5f }
        chain.process(buf, 2, 1024, buf)
        val r = com.andy.jellywave.Resampler(2).apply { setRates(44_100.0, 48_000.0) }
        r.push(buf, 1024)
        val s = com.andy.jellywave.TimeStretch(2, 44_100).apply { tempo = 1.05 }
        repeat(20) { s.push(buf, 1024) }
        true
    }.getOrElse { println("sound chain failed: $it"); false }
    val audio = runCatching { javax.sound.sampled.AudioSystem.getMixerInfo().size }.getOrDefault(0)
    println("FFmpeg ${if (ok) "works" else "FAILED"}; sound chain ${if (dsp) "works" else "FAILED"}; sound outputs found: $audio")
    println(if (ok && dsp) "Jellywave check OK" else "Jellywave check FAILED")
    kotlin.system.exitProcess(if (ok && dsp) 0 else 1)
}

private fun app() {
    val platform = DesktopPlatform()
    val engine = DesktopEngine()
    AudioDecode.impl = FfmpegPcm::decode
    OutputRoute.detect = SystemOutput::detect
    MediaControls.impl = SystemMediaControls.create(platform.dataDir)
    startDesktop(platform.dataDir, engine, platform::openUrl)
    // Quitting any way (⌘Q, the menu, logging out) saves the queue and gives the sound card back as it was.
    Runtime.getRuntime().addShutdownHook(Thread {
        runCatching { DesktopPlayback.saveQueue() }
        runCatching { Outputs.shutdown() }
    })

    application {
        val icon = remember { BitmapPainter(useResource("jellywave.png", ::loadImageBitmap)) }
        Window(
            onCloseRequest = {
                DesktopPlayback.shutdown()
                engine.shutdown()
                exitApplication()
            },
            title = "Jellywave",
            icon = icon,
            state = rememberWindowState(width = 1280.dp, height = 840.dp),
            // Keys no text field took: space plays/pauses, Ctrl(⌘)+arrows skip, Escape goes back.
            onKeyEvent = { e ->
                if (e.type != KeyEventType.KeyDown) return@Window false
                val mod = e.isCtrlPressed || e.isMetaPressed
                when {
                    e.key == Key.Spacebar -> { PlayerUi.toggle(); true }
                    e.key == Key.MediaPlayPause -> { PlayerUi.toggle(); true }
                    e.key == Key.MediaNext || (mod && e.key == Key.DirectionRight) -> { PlayerUi.next(); true }
                    e.key == Key.MediaPrevious || (mod && e.key == Key.DirectionLeft) -> { PlayerUi.previous(); true }
                    e.key == Key.Escape -> BackDispatcher.back()
                    else -> false
                }
            },
        ) {
            androidx.compose.runtime.LaunchedEffect(Unit) {
                kotlinx.coroutines.delay(1500)
                com.andy.jellywave.ui.DesktopUi.software = window.renderApi.name.startsWith("SOFTWARE")
            }
            DesktopWindowContent(platform.dataDir)
        }
    }
}
