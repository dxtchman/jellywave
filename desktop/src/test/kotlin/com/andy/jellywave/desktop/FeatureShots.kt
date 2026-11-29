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
import com.andy.jellywave.core.ui.toPng
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.size
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.unit.dp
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
    // Some imported history: a year of Spotify evenings, some YouTube Music, and songs not in the library.
    val songs = runBlocking { JellyfinClient(acct, Client("feature-shots", "shots", "Linux")).fetchTracks(HashSet()) }.sortedBy { it.title }
    val base = System.currentTimeMillis() / 1000 - 29 * 86400L
    val imported = (0 until 300).map { i ->
        val t = songs[i % songs.size]
        val src = if (i % 4 == 0) "youtube" else "spotify"
        com.andy.jellywave.mix.Listen(base + i * 8_000L, t.durationMs, t.artist, t.title, t.album, t.genre, t.key, src)
    } + (0 until 40).map { i -> com.andy.jellywave.mix.Listen(base + i * 60_000L, 200_000, "Other Artist", "Song They Don't Own", source = "spotify") }
    File(dir, "imported_listens.tsv").writeText(com.andy.jellywave.mix.ListenFile.write(imported))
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
    nav!!.root(Screen.Stats); shot("stats")
    nav!!.go(Screen.Import); shot("import")
    // The cards, at their real size, and the capture used for sharing (layer -> PNG).
    val a = app!!
    val t = a.tracks.first()
    fun card(name: String, w: Int, h: Int, content: @androidx.compose.runtime.Composable () -> Unit) {
        val s = ImageComposeScene(w, h, Density(1f)) { com.andy.jellywave.core.ui.JellywaveTheme { content() } }
        repeat(60) { s.render(System.nanoTime()); Thread.sleep(30) }
        File(out, "$name.png").writeBytes(s.render(System.nanoTime()).encodeToData(EncodedImageFormat.PNG)!!.bytes)
        println("wrote $name.png")
        s.close()
    }
    card("card-lyrics", 1080, 1350) {
        androidx.compose.foundation.layout.BoxWithConstraints { com.andy.jellywave.core.ui.LyricCard(a, t.art, t.title, t.artist, listOf("First line", "Second line of the song"), maxWidth) }
    }
    card("card-wrapped", 1080, 1920) {
        androidx.compose.foundation.layout.BoxWithConstraints {
            com.andy.jellywave.core.ui.StoryCard("Your top artist", "Test Band", "220 plays • 900 minutes", androidx.compose.ui.graphics.Color(0xFF11998E), androidx.compose.ui.graphics.Color(0xFF38EF7D), maxWidth)
        }
    }
    var captured: ByteArray? = null
    val cap = ImageComposeScene(400, 300, Density(1f)) {
        val layer = androidx.compose.ui.graphics.rememberGraphicsLayer()
        androidx.compose.foundation.layout.Box(
            androidx.compose.ui.Modifier.size(400.dp, 300.dp).drawWithContent { layer.record { this@drawWithContent.drawContent() }; drawLayer(layer) }
                .background(androidx.compose.ui.graphics.Color.Magenta),
        )
        androidx.compose.runtime.LaunchedEffect(Unit) {
            kotlinx.coroutines.delay(300)
            captured = layer.toImageBitmap().toPng()
        }
    }
    repeat(40) { cap.render(System.nanoTime()); Thread.sleep(30) }
    println("capture: ${captured?.size ?: 0} bytes PNG")
    captured?.let { File(out, "capture.png").writeBytes(it) }
    cap.close()
    scene.close()
    kotlin.system.exitProcess(0)
}
