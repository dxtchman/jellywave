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

/** A player that only pretends, so screens can be drawn without sound. */
private class FakeEngine : AudioEngine {
    override val supportsEq = true
    override val supportsCrossfade = true
    private var startedAt = 0L
    private var base = 0L
    private var playing = false
    private var item: EngineItem? = null
    override fun setListener(listener: AudioEngine.Listener) {}
    override fun play(item: EngineItem, startMs: Long, autoPlay: Boolean) { this.item = item; base = startMs; startedAt = System.currentTimeMillis(); playing = autoPlay }
    override fun setNext(item: EngineItem?) {}
    override fun pause() { base = positionMs(); playing = false }
    override fun resume() { startedAt = System.currentTimeMillis(); playing = true }
    override fun seek(ms: Long) { base = ms; startedAt = System.currentTimeMillis() }
    override fun stop() { playing = false; item = null }
    override fun isPlaying() = playing
    override fun positionMs() = if (playing) base + System.currentTimeMillis() - startedAt else base
    override fun durationMs() = item?.durationMs ?: 0
    override fun setVolume(volume: Float) {}
    override fun setEq(eq: EqSettings) {}
    override fun setCrossfade(seconds: Int) {}
}

private class ShotPlatform(override val dataDir: String, override val settings: PreferencesSettings, override val isPhone: Boolean) : Platform {
    override val name = if (isPhone) "iOS" else "Linux"
    override val deviceName = "shots"
    override val stream = StreamProfile(null, true)
    override fun openUrl(url: String) {}
}

/** Draws the app's screens to PNGs (args: server user password outDir). */
fun main(args: Array<String>) {
    val out = File(args[3]).apply { mkdirs() }
    val client = Client("shots-device", "shots", "Linux")
    val acct: ServerAccount = runBlocking { JellyfinClient.login(ServerKind.JELLYFIN, client, args[0], args[1], args[2]) }

    fun prefs(node: String, signedIn: Boolean) = PreferencesSettings(Preferences.userRoot().node("com/andy/jellywave-shots/$node")).apply {
        clear()
        putString("device_id", "shots-device")
        if (signedIn) {
            putString("servers", json.encodeToString(ListSerializer(ServerAccount.serializer()), listOf(acct)))
            putString("active", acct.id)
            putBoolean("setup_done", true)
            putString("eq_bands", "4,3,1,0,-1,0,1,2,3,4")
            putBoolean("eq_on", true)
        }
    }

    fun run(name: String, w: Int, h: Int, density: Float, phone: Boolean, signedIn: Boolean, steps: (AppState, Nav, (String) -> Unit) -> Unit) {
        val dir = File(System.getProperty("java.io.tmpdir"), "jw-shots-$name").apply { deleteRecursively(); mkdirs() }
        var app: AppState? = null
        var nav: Nav? = null
        val scene = ImageComposeScene(w, h, Density(density)) {
            JellywaveApp(ShotPlatform(dir.absolutePath, prefs(name, signedIn), phone), FakeEngine()) { a, n -> app = a; nav = n }
        }
        fun pump(ms: Long) {
            val end = System.currentTimeMillis() + ms
            while (System.currentTimeMillis() < end) { scene.render(System.nanoTime()); Thread.sleep(30) }
        }
        fun shot(label: String) {
            pump(2500)
            val img = scene.render(System.nanoTime())
            File(out, "$name-$label.png").writeBytes(img.encodeToData(EncodedImageFormat.PNG)!!.bytes)
            println("wrote $name-$label.png")
        }
        pump(500)
        val deadline = System.currentTimeMillis() + 20_000
        while (signedIn && (app?.tracks?.size ?: 0) < 3 && System.currentTimeMillis() < deadline) pump(200)
        steps(app!!, nav!!, ::shot)
        scene.close()
    }

    run("desktop", 1280, 800, 1f, phone = false, signedIn = true) { app, nav, shot ->
        shot("home")
        nav.root(Screen.Albums); shot("albums")
        val album = app.tracks.first().albumKey
        nav.go(Screen.AlbumDetail(album)); shot("album")
        app.player.play(app.tracks.filter { it.albumKey == album }.sortedBy { it.trackNo })
        nav.nowPlaying = true
        Thread.sleep(1500)
        shot("nowplaying")
        nav.nowPlaying = false
        nav.root(Screen.Settings); shot("settings")
        nav.go(Screen.Equalizer); shot("equalizer")
        nav.root(Screen.Search); shot("search")
    }
    run("phone", 390, 844, 1f, phone = true, signedIn = true) { app, nav, shot ->
        shot("home")
        app.player.play(app.tracks.sortedBy { it.title })
        nav.nowPlaying = true
        shot("nowplaying")
    }
    run("setup", 1000, 700, 1f, phone = false, signedIn = false) { _, _, shot -> shot("first-run") }
}
