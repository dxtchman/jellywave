package com.andy.sonica.desktop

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
import com.andy.sonica.AudioDecode
import com.andy.sonica.DesktopPlayback
import com.andy.sonica.MediaControls
import com.andy.sonica.OutputRoute
import com.andy.sonica.PlayerUi
import com.andy.sonica.desktop.audio.FfmpegPcm
import com.andy.sonica.desktop.audio.Outputs
import com.andy.sonica.desktop.audio.SystemOutput
import com.andy.sonica.ui.DesktopWindowContent
import com.andy.sonica.ui.startDesktop

fun main(args: Array<String>) {
    if ("--check" in args) return check()
    if (System.getProperty("sonica.glcheck") != null) return glCheck()
    app()
}

/**
 * Startup check for CI and troubleshooting: loads FFmpeg, decodes a moment of generated audio and runs it through
 * the shared sound chain, resampler and tempo stretcher, without a window. Prints "Sonica check OK" and exits 0
 * when the app can play music on this computer.
 */
private fun check() {
    val p = DesktopPlatform()
    println("Sonica on ${p.name} (${System.getProperty("os.arch")}), Java ${System.getProperty("java.version")}")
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
        val chain = com.andy.sonica.SoundChain()
        chain.configure(com.andy.sonica.SoundSettings(eqOn = true, bands = FloatArray(10) { 3f }), 44_100.0)
        val buf = FloatArray(2048) { kotlin.math.sin(it * 0.1).toFloat() * 0.5f }
        chain.process(buf, 2, 1024, buf)
        val r = com.andy.sonica.Resampler(2).apply { setRates(44_100.0, 48_000.0) }
        r.push(buf, 1024)
        val s = com.andy.sonica.TimeStretch(2, 44_100).apply { tempo = 1.05 }
        repeat(20) { s.push(buf, 1024) }
        true
    }.getOrElse { println("sound chain failed: $it"); false }
    val audio = runCatching { javax.sound.sampled.AudioSystem.getMixerInfo().size }.getOrDefault(0)
    println("FFmpeg ${if (ok) "works" else "FAILED"}; sound chain ${if (dsp) "works" else "FAILED"}; sound outputs found: $audio")
    println(if (ok && dsp) "Sonica check OK" else "Sonica check FAILED")
    kotlin.system.exitProcess(if (ok && dsp) 0 else 1)
}

private fun app() {
    // Linux: FFmpeg's package carries its own, older libdrm. If it's loaded first, Mesa's GPU driver can't start
    // (it needs the system's newer one), Skia gets no OpenGL and the whole window is drawn by the CPU. So the
    // system's libdrm is loaded before anything else; FFmpeg then uses it too.
    if (Outputs.isLinux) {
        // Loaded for good (System.load never unloads it), from wherever this distribution keeps it.
        val dirs = listOf("/usr/lib64", "/usr/lib/x86_64-linux-gnu", "/lib64", "/lib/x86_64-linux-gnu", "/usr/lib", "/usr/lib/aarch64-linux-gnu")
        dirs.map { java.io.File(it, "libdrm.so.2") }.firstOrNull { it.exists() }?.let { f -> runCatching { System.load(f.path) } }
        runCatching { org.jetbrains.skiko.Library.load() }
    }
    val platform = DesktopPlatform()
    // The first start brings everything over from the app under its old name, which mustn't be running meanwhile.
    if (platform.oldDataWaiting() && platform.oldAppRunning()) {
        javax.swing.JOptionPane.showMessageDialog(
            null,
            "Sonicwave is still open.\nClose it, then open Sonica again: the first time, Sonica brings over your library, downloads and settings from it.",
            "Sonica",
            javax.swing.JOptionPane.INFORMATION_MESSAGE,
        )
        return
    }
    platform.carryOverOldData()
    val engine = DesktopEngine()
    AudioDecode.impl = FfmpegPcm::decode
    OutputRoute.detect = SystemOutput::detect
    MediaControls.impl = SystemMediaControls.create(platform.dataDir)
    // Music files on this computer that the tag reader can't open (Opus, WavPack…): FFmpeg reads them.
    com.andy.sonica.LocalFolders.probe = { f ->
        runCatching {
            val g = org.bytedeco.javacv.FFmpegFrameGrabber(f.absolutePath)
            try {
                g.start()
                (g.lengthInTime / 1000) to (g.metadata ?: emptyMap()) + (g.audioMetadata ?: emptyMap())
            } finally {
                runCatching { g.release() }
            }
        }.getOrNull()
    }
    com.andy.sonica.Updater.installer = SystemUpdater
    startDesktop(platform.dataDir, engine, platform::openUrl)
    // Quitting any way (⌘Q, the menu, logging out) saves the queue and gives the sound card back as it was.
    Runtime.getRuntime().addShutdownHook(Thread {
        runCatching { DesktopPlayback.saveQueue() }
        runCatching { Outputs.shutdown() }
    })

    application {
        val icon = remember { BitmapPainter(useResource("sonica.png", ::loadImageBitmap)) }
        Window(
            onCloseRequest = {
                DesktopPlayback.shutdown()
                engine.shutdown()
                exitApplication()
            },
            title = "Sonica",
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
                com.andy.sonica.ui.DebugControl.screenshot = { path ->
                    fun find(c: java.awt.Component): org.jetbrains.skiko.SkiaLayer? = (c as? org.jetbrains.skiko.SkiaLayer)
                        ?: (c as? java.awt.Container)?.components?.firstNotNullOfOrNull { find(it) }
                    find(window)?.screenshot()?.let { bmp ->
                        org.jetbrains.skia.Image.makeFromBitmap(bmp).encodeToData(org.jetbrains.skia.EncodedImageFormat.PNG)?.bytes?.let { java.io.File(path).writeBytes(it) }
                    }
                }
                com.andy.sonica.ui.DebugControl.resize = { w, h ->
                    javax.swing.SwingUtilities.invokeLater {
                        window.extendedState = java.awt.Frame.NORMAL
                        window.setSize(w, h)
                    }
                }
                com.andy.sonica.ui.DebugControl.wheel = { x, y, notches ->
                    javax.swing.SwingUtilities.invokeLater {
                        val root = window.contentPane
                        val target = javax.swing.SwingUtilities.getDeepestComponentAt(root, x, y) ?: root
                        val pt = javax.swing.SwingUtilities.convertPoint(root, x, y, target)
                        val now = System.currentTimeMillis()
                        target.dispatchEvent(
                            java.awt.event.MouseWheelEvent(
                                target, java.awt.event.MouseEvent.MOUSE_WHEEL, now, 0, pt.x, pt.y, x, y, 0, false,
                                java.awt.event.MouseWheelEvent.WHEEL_UNIT_SCROLL, 3, notches, notches.toDouble(),
                            ),
                        )
                    }
                }
                kotlinx.coroutines.delay(1500)
                com.andy.sonica.ui.DesktopUi.software = window.renderApi.name.startsWith("SOFTWARE")
            }
            DesktopWindowContent(platform.dataDir)
        }
    }
}

/** Developer check: does Skia's own OpenGL context creation work on this display, and which GPU does it get? */
private fun glCheck() {
    org.jetbrains.skiko.Library.load()
    val x = com.sun.jna.NativeLibrary.getInstance("X11")
    val gl = com.sun.jna.NativeLibrary.getInstance("GL")
    val d = x.getFunction("XOpenDisplay").invokePointer(arrayOf<Any?>(null))
    println("display: $d")
    val cls = Class.forName("org.jetbrains.skiko.redrawer.LinuxOpenGLRedrawerKt")
    val m = cls.declaredMethods.first { it.name == "createContext" && it.parameterCount == 2 && it.parameterTypes[0] == Long::class.javaPrimitiveType }
    m.isAccessible = true
    val ctxPtr = m.invoke(null, com.sun.jna.Pointer.nativeValue(d), false) as Long
    println("skiko createContext: $ctxPtr")
    if (ctxPtr != 0L) {
        val ctx = com.sun.jna.Pointer(ctxPtr).getPointer(0)
        println("GLXContext: $ctx")
        val root = x.getFunction("XDefaultRootWindow").invokeLong(arrayOf<Any?>(d))
        println("make current: " + gl.getFunction("glXMakeCurrent").invokeInt(arrayOf<Any?>(d, root, ctx)))
        println("renderer: " + gl.getFunction("glGetString").invokeString(arrayOf<Any?>(0x1F01), false))
    }
    // And through AWT, the way Compose's window does it.
    var layer: org.jetbrains.skiko.SkiaLayer? = null
    javax.swing.SwingUtilities.invokeAndWait {
        val f = javax.swing.JFrame("gl")
        val l = org.jetbrains.skiko.SkiaLayer()
        layer = l
        f.contentPane.add(l)
        f.setSize(300, 200)
        f.isVisible = true
    }
    Thread.sleep(3000)
    javax.swing.SwingUtilities.invokeAndWait { println("plain SkiaLayer: ${layer?.renderApi} transparency=${layer?.transparency}") }
    javax.swing.SwingUtilities.invokeAndWait {
        val w = androidx.compose.ui.awt.ComposeWindow()
        w.setSize(300, 200)
        w.isVisible = true
        println("ComposeWindow created")
    }
    Thread.sleep(3000)
    javax.swing.SwingUtilities.invokeAndWait {
        java.awt.Window.getWindows().filterIsInstance<androidx.compose.ui.awt.ComposeWindow>().forEach { println("ComposeWindow: ${it.renderApi}") }
    }
    kotlin.system.exitProcess(0)
}
