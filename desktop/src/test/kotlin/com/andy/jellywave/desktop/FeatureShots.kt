package com.andy.jellywave.desktop

import androidx.compose.ui.ImageComposeScene
import androidx.compose.ui.unit.Density
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.AudioEngine
import com.andy.jellywave.core.Client
import com.andy.jellywave.core.EngineItem
import com.andy.jellywave.core.EqSettings
import com.andy.jellywave.core.JellyfinClient
import com.andy.jellywave.core.Platform
import com.andy.jellywave.core.ServerAccount
import com.andy.jellywave.core.ServerKind
import com.andy.jellywave.core.StreamProfile
import com.andy.jellywave.core.json
import com.andy.jellywave.core.ui.JellywaveApp
import com.andy.jellywave.core.ui.Nav
import com.andy.jellywave.core.ui.Screen
import com.russhwolf.settings.PreferencesSettings
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.builtins.ListSerializer
import org.jetbrains.skia.EncodedImageFormat
import java.io.File
import java.util.prefs.Preferences

private class SilentEngine : AudioEngine {
    override val supportsEq = true
    override val supportsCrossfade = true
    private var item: EngineItem? = null
    private var playing = false
    override fun setListener(listener: AudioEngine.Listener) {}
    override fun play(item: EngineItem, startMs: Long, autoPlay: Boolean) { this.item = item; playing = autoPlay }
    override fun setNext(item: EngineItem?) {}
    override fun pause() { playing = false }
    override fun resume() { playing = true }
    override fun seek(ms: Long) {}
    override fun stop() { item = null; playing = false }
    override fun isPlaying() = playing
    override fun positionMs() = 0L
    override fun durationMs() = item?.durationMs ?: 0
    override fun setVolume(volume: Float) {}
    override fun setEq(eq: EqSettings) {}
    override fun setCrossfade(seconds: Int) {}
}

/** Draws the daylist and "make a playlist" screens to PNGs (args: server user password outDir). */
fun main(args: Array<String>) {
    val out = File(args[3]).apply { mkdirs() }
    val acct: ServerAccount = runBlocking { JellyfinClient.login(ServerKind.JELLYFIN, Client("feature-shots", "shots", "Linux"), args[0], args[1], args[2]) }
    val prefs = PreferencesSettings(Preferences.userRoot().node("com/andy/jellywave-feature-shots")).apply {
        clear()
        putString("device_id", "feature-shots")
        putString("servers", json.encodeToString(ListSerializer(ServerAccount.serializer()), listOf(acct)))
        putString("active", acct.id)
        putBoolean("setup_done", true)
    }
    val dir = File(System.getProperty("java.io.tmpdir"), "jw-feature-shots").apply { deleteRecursively(); mkdirs() }
    val platform = object : Platform {
        override val name = "Linux"
        override val deviceName = "shots"
        override val dataDir = dir.absolutePath
        override val settings = prefs
        override val stream = StreamProfile(null, true)
        override val isPhone = false
        override fun openUrl(url: String) {}
    }
    var app: AppState? = null
    var nav: Nav? = null
    val scene = ImageComposeScene(1280, 860, Density(1f)) { JellywaveApp(platform, SilentEngine()) { a, n -> app = a; nav = n } }
    fun pump(ms: Long) { val end = System.currentTimeMillis() + ms; while (System.currentTimeMillis() < end) { scene.render(System.nanoTime()); Thread.sleep(30) } }
    fun shot(label: String) {
        pump(3000)
        File(out, "$label.png").writeBytes(scene.render(System.nanoTime()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("wrote $label.png")
    }
    pump(500)
    val deadline = System.currentTimeMillis() + 20_000
    while ((app?.tracks?.size ?: 0) < 3 && System.currentTimeMillis() < deadline) pump(200)
    shot("home")
    nav!!.go(Screen.Daylist); shot("daylist")
    nav!!.go(Screen.Prompt("chill songs from 2001, no metal")); shot("prompt")
    scene.close()
    kotlin.system.exitProcess(0)
}
