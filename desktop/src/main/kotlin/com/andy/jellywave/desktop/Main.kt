package com.andy.jellywave.desktop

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
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.ui.JellywaveApp
import com.andy.jellywave.core.ui.Nav

fun main(args: Array<String>) {
    if ("--check" in args) return check()
    app()
}

/**
 * Startup check for CI and troubleshooting: loads FFmpeg and decodes a moment of generated audio, without a
 * window. Prints "Jellywave check OK" and exits 0 when the app can play music on this computer.
 */
private fun check() {
    val p = DesktopPlatform()
    println("Jellywave on ${p.name} (${System.getProperty("os.arch")}), Java ${System.getProperty("java.version")}")
    println("data folder: ${p.dataDir}")
    val g = org.bytedeco.javacv.FFmpegFrameGrabber("anullsrc=r=44100:cl=stereo")
    g.format = "lavfi"
    val ok = runCatching {
        g.sampleMode = org.bytedeco.javacv.FrameGrabber.SampleMode.FLOAT
        g.sampleRate = 48000
        g.audioChannels = 2
        g.start()
        val f = g.grabSamples()
        g.stop()
        f != null
    }.getOrElse { println("FFmpeg failed: $it"); false }
    val audio = runCatching { javax.sound.sampled.AudioSystem.getMixerInfo().size }.getOrDefault(0)
    println("FFmpeg ${if (ok) "works" else "FAILED"}; sound outputs found: $audio")
    println(if (ok) "Jellywave check OK" else "Jellywave check FAILED")
    kotlin.system.exitProcess(if (ok) 0 else 1)
}

private fun app() = application {
    val engine = remember { DesktopEngine() }
    val platform = remember { DesktopPlatform() }
    val icon = remember { BitmapPainter(useResource("jellywave.png", ::loadImageBitmap)) }
    val holder = remember { arrayOfNulls<Any>(2) }
    Window(
        onCloseRequest = { engine.shutdown(); exitApplication() },
        title = "Jellywave",
        icon = icon,
        state = rememberWindowState(width = 1200.dp, height = 800.dp),
        // Keys no text field took: space plays/pauses, Ctrl(⌘)+arrows skip, Escape goes back.
        onKeyEvent = { e ->
            val app = holder[0] as? AppState
            val nav = holder[1] as? Nav
            if (e.type != KeyEventType.KeyDown || app == null || nav == null) return@Window false
            val mod = e.isCtrlPressed || e.isMetaPressed
            when {
                e.key == Key.Spacebar -> { app.player.toggle(); true }
                e.key == Key.MediaPlayPause -> { app.player.toggle(); true }
                e.key == Key.MediaNext || (mod && e.key == Key.DirectionRight) -> { app.player.next(); true }
                e.key == Key.MediaPrevious || (mod && e.key == Key.DirectionLeft) -> { app.player.previous(); true }
                e.key == Key.Escape -> nav.back()
                else -> false
            }
        },
    ) {
        JellywaveApp(platform, engine) { app, nav -> holder[0] = app; holder[1] = nav }
    }
}
