@file:Suppress("FunctionName")

package com.andy.jellywave.desktop

import com.andy.jellywave.Engine
import com.andy.jellywave.MediaControls
import org.freedesktop.dbus.DBusPath
import org.freedesktop.dbus.annotations.DBusInterfaceName
import org.freedesktop.dbus.connections.impl.DBusConnection
import org.freedesktop.dbus.connections.impl.DBusConnectionBuilder
import org.freedesktop.dbus.interfaces.DBusInterface
import org.freedesktop.dbus.interfaces.Properties
import org.freedesktop.dbus.types.Variant
import java.io.File
import java.net.URI
import java.util.concurrent.Executors

@DBusInterfaceName("org.mpris.MediaPlayer2")
interface MediaPlayer2 : DBusInterface {
    fun Raise()
    fun Quit()
}

@DBusInterfaceName("org.mpris.MediaPlayer2.Player")
interface MediaPlayer2Player : DBusInterface {
    fun Next()
    fun Previous()
    fun Pause()
    fun PlayPause()
    fun Stop()
    fun Play()
    fun Seek(offset: Long)
    fun SetPosition(trackId: DBusPath, position: Long)
    fun OpenUri(uri: String)
}

/**
 * Linux media controls: Sonicwave as an MPRIS player on the session bus, so the desktop's media widget (KDE,
 * GNOME, the lock screen), media keys and headset buttons show the song and control it, shuffle and repeat
 * included. (MPRIS has no heart or thumbs-down; those stay in the app.)
 */
object Mpris {
    private const val PATH = "/org/mpris/MediaPlayer2"
    private const val ROOT = "org.mpris.MediaPlayer2"
    private const val PLAYER = "org.mpris.MediaPlayer2.Player"

    fun start(): MediaControls.Impl? {
        val conn = DBusConnectionBuilder.forSessionBus().build()
        val obj = Obj(conn)
        conn.exportObject(PATH, obj)
        conn.requestBusName("org.mpris.MediaPlayer2.jellywave")
        Runtime.getRuntime().addShutdownHook(Thread { runCatching { conn.close() } })
        return obj
    }

    private class Obj(private val conn: DBusConnection) : MediaPlayer2, MediaPlayer2Player, Properties, MediaControls.Impl {
        @Volatile private var state: MediaControls.State? = null
        private var sent: Map<String, Variant<*>> = emptyMap()
        private val worker = Executors.newSingleThreadExecutor { Thread(it, "jw-mpris").apply { isDaemon = true } }
        private var artFor: String? = null
        @Volatile private var artFile: String? = null

        override fun getObjectPath() = PATH
        override fun isRemote() = false

        private fun cmd(c: String) { Engine.player?.onRemoteCommand(c) }

        override fun Raise() { java.awt.EventQueue.invokeLater { java.awt.Frame.getFrames().forEach { it.isVisible = true; it.toFront(); it.requestFocus() } } }
        override fun Quit() {}
        override fun Next() = cmd("next")
        override fun Previous() = cmd("previous")
        override fun Pause() = cmd("pause")
        override fun PlayPause() = cmd("toggle")
        override fun Stop() = cmd("stop")
        override fun Play() = cmd("play")
        override fun Seek(offset: Long) { val s = state ?: return; cmd("seek:" + (s.positionMs + offset / 1000).coerceAtLeast(0)) }
        override fun SetPosition(trackId: DBusPath, position: Long) = cmd("seek:" + (position / 1000).coerceAtLeast(0))
        override fun OpenUri(uri: String) {}

        private fun trackPath(key: String?) = DBusPath("/org/jellywave/track/" + (key ?: "none").replace(Regex("[^A-Za-z0-9_]"), "_"))

        private fun playerProps(): Map<String, Variant<*>> {
            val s = state
            val md = HashMap<String, Variant<*>>()
            md["mpris:trackid"] = Variant(trackPath(s?.key))
            if (s != null && s.key != null) {
                md["xesam:title"] = Variant(s.title)
                md["xesam:artist"] = Variant(listOf(s.artist), "as")
                md["xesam:album"] = Variant(s.album)
                if (s.durationMs > 0) md["mpris:length"] = Variant(s.durationMs * 1000)
                artFile?.let { md["mpris:artUrl"] = Variant(it) }
                s.lyric?.let { md["xesam:comment"] = Variant(listOf(it), "as") }
            }
            return linkedMapOf(
                "PlaybackStatus" to Variant(if (s == null || s.key == null) "Stopped" else if (s.playing) "Playing" else "Paused"),
                "LoopStatus" to Variant(when (s?.repeat) { 1 -> "Track"; 2 -> "Playlist"; else -> "None" }),
                "Rate" to Variant(1.0),
                "Shuffle" to Variant(s?.shuffle ?: false),
                "Metadata" to Variant(md, "a{sv}"),
                "Volume" to Variant(1.0),
                "Position" to Variant((s?.positionMs ?: 0) * 1000),
                "MinimumRate" to Variant(1.0),
                "MaximumRate" to Variant(1.0),
                "CanGoNext" to Variant(true),
                "CanGoPrevious" to Variant(true),
                "CanPlay" to Variant(true),
                "CanPause" to Variant(true),
                "CanSeek" to Variant(true),
                "CanControl" to Variant(true),
            )
        }

        private fun rootProps(): Map<String, Variant<*>> = linkedMapOf(
            "CanQuit" to Variant(false),
            "CanRaise" to Variant(true),
            "HasTrackList" to Variant(false),
            "Identity" to Variant("Sonicwave"),
            "DesktopEntry" to Variant("jellywave"),
            "SupportedUriSchemes" to Variant(emptyList<String>(), "as"),
            "SupportedMimeTypes" to Variant(emptyList<String>(), "as"),
        )

        @Suppress("UNCHECKED_CAST")
        override fun <A : Any?> Get(iface: String, prop: String): A = (if (iface == ROOT) rootProps() else playerProps())[prop] as A

        override fun GetAll(iface: String): Map<String, Variant<*>> = if (iface == ROOT) rootProps() else playerProps()

        override fun <A : Any?> Set(iface: String, prop: String, value: A) {
            val v = (value as? Variant<*>)?.value ?: value
            val s = state ?: return
            when (prop) {
                "Shuffle" -> if ((v as? Boolean) != s.shuffle) cmd("shuffle")
                "LoopStatus" -> {
                    val want = when (v) { "Track" -> 1; "Playlist" -> 2; else -> 0 }
                    // The app cycles off → all → one; press until it's where MPRIS asked.
                    val order = listOf(0, 2, 1)
                    val steps = (order.indexOf(want) - order.indexOf(s.repeat) + 3) % 3
                    repeat(steps) { cmd("repeat") }
                }
            }
        }

        override fun update(s: MediaControls.State) {
            state = s
            if (s.key != artFor) {
                artFor = s.key
                artFile = null
                val url = s.artUrl
                if (url != null) worker.execute { fetchArt(s.key, url) }
            }
            worker.execute { signal() }
        }

        private fun fetchArt(key: String?, url: String) {
            val f = runCatching {
                val dir = File(System.getProperty("java.io.tmpdir"), "jellywave-mpris").apply { mkdirs() }
                dir.listFiles()?.forEach { it.delete() }
                val out = File(dir, "art-${System.currentTimeMillis()}.jpg")
                URI(url).toURL().openStream().use { input -> out.outputStream().use { input.copyTo(it) } }
                "file://" + out.absolutePath
            }.getOrNull()
            if (artFor == key) { artFile = f; signal() }
        }

        private fun signal() {
            val now = playerProps() - "Position"
            val changed = now.filter { (k, v) -> sent[k]?.value != v.value }
            sent = now
            if (changed.isEmpty()) return
            runCatching { conn.sendMessage(Properties.PropertiesChanged(PATH, PLAYER, changed, emptyList())) }
        }
    }
}
