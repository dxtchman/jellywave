package com.andy.jellywave

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Uri
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.mediarouter.media.MediaControlIntent
import androidx.mediarouter.media.MediaRouteSelector
import androidx.mediarouter.media.MediaRouter
import com.google.android.gms.cast.CastMediaControlIntent
import com.google.android.gms.cast.framework.CastOptions
import com.google.android.gms.cast.framework.OptionsProvider
import com.google.android.gms.cast.framework.SessionProvider
import java.io.BufferedReader
import java.io.InputStreamReader
import java.net.Inet4Address
import java.net.ServerSocket
import java.net.Socket
import kotlin.concurrent.thread

/** Tells the Cast library to use Google's standard media receiver (works with any Chromecast or Google TV). */
class CastOptionsProvider : OptionsProvider {
    override fun getCastOptions(context: Context): CastOptions =
        CastOptions.Builder().setReceiverApplicationId(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID).build()

    override fun getAdditionalSessionProviders(context: Context): List<SessionProvider>? = null
}

/** Finds Chromecasts and Google TVs on the network and lets you pick one. */
object CastDevices {
    data class Device(val id: String, val name: String, val description: String, val selected: Boolean)

    var devices by mutableStateOf(listOf<Device>())
        private set
    var castingTo by mutableStateOf<String?>(null)
        private set

    private var router: MediaRouter? = null
    private val selector by lazy {
        MediaRouteSelector.Builder()
            .addControlCategory(CastMediaControlIntent.categoryForCast(CastMediaControlIntent.DEFAULT_MEDIA_RECEIVER_APPLICATION_ID))
            .build()
    }

    private val callback = object : MediaRouter.Callback() {
        override fun onRouteAdded(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteRemoved(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteChanged(router: MediaRouter, route: MediaRouter.RouteInfo) = refresh()
        override fun onRouteSelected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
        override fun onRouteUnselected(router: MediaRouter, route: MediaRouter.RouteInfo, reason: Int) = refresh()
    }

    fun startScan(ctx: Context) {
        try {
            val r = router ?: MediaRouter.getInstance(ctx.applicationContext).also { router = it }
            r.addCallback(selector, callback, MediaRouter.CALLBACK_FLAG_REQUEST_DISCOVERY)
            refresh()
        } catch (e: Exception) {
            Library.toast("Casting isn't available on this phone: ${e.message}")
        }
    }

    fun stopScan() {
        try { router?.removeCallback(callback) } catch (e: Exception) {}
        router?.let { r -> r.addCallback(selector, callback, 0) }
    }

    private fun refresh() {
        val r = router ?: return
        val sel = r.selectedRoute
        devices = r.routes.filter { !it.isDefault && it.matchesSelector(selector) && it.isEnabled }
            .map { Device(it.id, it.name, it.description ?: "", it.id == sel.id) }
        castingTo = if (!sel.isDefault && sel.matchesSelector(selector)) sel.name else null
    }

    fun select(id: String) {
        val r = router ?: return
        r.routes.firstOrNull { it.id == id }?.select()
    }

    fun disconnect() {
        val r = router ?: return
        r.unselect(MediaRouter.UNSELECT_REASON_STOPPED)
    }
}

/**
 * A tiny web server so a Chromecast can play songs stored on this phone.
 * It only serves songs from your library, and only while casting.
 */
object LocalServer {
    @Volatile private var server: ServerSocket? = null
    @Volatile var port = 0
        private set

    fun ensure() {
        if (server != null) return
        val s = ServerSocket(0)
        server = s
        port = s.localPort
        thread(name = "jw-cast-server", isDaemon = true) {
            while (!s.isClosed) {
                val c = try { s.accept() } catch (e: Exception) { break }
                thread(isDaemon = true) { runCatching { handle(c) }; runCatching { c.close() } }
            }
        }
    }

    fun stop() {
        runCatching { server?.close() }
        server = null
    }

    /** The phone's address on the Wi-Fi network. */
    fun lanIp(): String? = try {
        val cm = Library.app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val lp: LinkProperties? = cm.getLinkProperties(cm.activeNetwork)
        lp?.linkAddresses?.map { it.address }?.firstOrNull { it is Inet4Address && !it.isLoopbackAddress }?.hostAddress
    } catch (e: Exception) {
        null
    }

    fun urlFor(t: Track): String? {
        ensure()
        val ip = lanIp() ?: return null
        return "http://$ip:$port/song/${Uri.encode(t.key)}"
    }

    private fun handle(c: Socket) {
        c.soTimeout = 30_000
        val reader = BufferedReader(InputStreamReader(c.getInputStream()))
        val first = reader.readLine() ?: return
        var range: String? = null
        while (true) {
            val l = reader.readLine() ?: break
            if (l.isEmpty()) break
            if (l.startsWith("Range:", true)) range = l.substringAfter(':').trim()
        }
        val parts = first.split(' ')
        val method = parts.getOrNull(0) ?: "GET"
        val path = parts.getOrNull(1) ?: "/"
        val out = c.getOutputStream()
        val key = Uri.decode(path.removePrefix("/song/"))
        val t = Library.get(key)
        val uri = when {
            t == null -> null
            t.source == Source.LOCAL -> Uri.parse(t.uri)
            t.source == Source.JELLYFIN -> Downloads.file(t.id)?.let { Uri.fromFile(it) }
            else -> null
        }
        if (uri == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray())
            return
        }
        val cr = Library.app.contentResolver
        val size = cr.openAssetFileDescriptor(uri, "r")?.use { it.length } ?: -1L
        var start = 0L
        var end = if (size > 0) size - 1 else -1L
        val partial = range != null && range.startsWith("bytes=") && size > 0
        if (partial) {
            val r = range!!.removePrefix("bytes=").split('-')
            start = r.getOrNull(0)?.toLongOrNull() ?: 0L
            end = r.getOrNull(1)?.toLongOrNull()?.coerceAtMost(size - 1) ?: (size - 1)
        }
        val len = if (size > 0) end - start + 1 else -1L
        val mime = mimeFor(t!!)
        val head = StringBuilder()
        head.append(if (partial) "HTTP/1.1 206 Partial Content\r\n" else "HTTP/1.1 200 OK\r\n")
        head.append("Content-Type: $mime\r\nAccept-Ranges: bytes\r\nAccess-Control-Allow-Origin: *\r\nConnection: close\r\n")
        if (len >= 0) head.append("Content-Length: $len\r\n")
        if (partial) head.append("Content-Range: bytes $start-$end/$size\r\n")
        head.append("\r\n")
        out.write(head.toString().toByteArray())
        if (method == "HEAD") return
        cr.openInputStream(uri)?.use { input ->
            var skip = start
            while (skip > 0) { val s = input.skip(skip); if (s <= 0) break; skip -= s }
            val buf = ByteArray(64 * 1024)
            var left = if (len >= 0) len else Long.MAX_VALUE
            while (left > 0) {
                val n = input.read(buf, 0, minOf(buf.size.toLong(), left).toInt())
                if (n < 0) break
                out.write(buf, 0, n)
                left -= n
            }
        }
        out.flush()
    }

    /** [ext] is the file's own extension when it differs from the original (a converted download). */
    fun mimeFor(t: Track, ext: String? = null): String = when ((ext ?: t.container).lowercase()) {
        "mp3" -> MimeTypes.AUDIO_MPEG
        "flac" -> MimeTypes.AUDIO_FLAC
        "m4a", "mp4", "aac", "alac" -> MimeTypes.AUDIO_MP4
        "ogg", "oga" -> MimeTypes.AUDIO_OGG
        "opus" -> MimeTypes.AUDIO_OPUS
        "wav" -> MimeTypes.AUDIO_WAV
        else -> MimeTypes.AUDIO_MPEG
    }
}

/** Builds the version of a song a Chromecast can play: a Jellyfin MP3 stream, or the phone's file through [LocalServer]. */
object CastItems {
    fun item(key: String): MediaItem? {
        val t = Library.get(key) ?: return null
        val (url, mime) = when (t.source) {
            Source.JELLYFIN -> if (!Downloads.has(t.id) && Server.signedIn && Server.owns(t)) Server.api.castUrl(t).also { u -> Thread { PlexApi.prepareTranscode(u) }.start() } to MimeTypes.AUDIO_MPEG
                else (LocalServer.urlFor(t) ?: return null) to LocalServer.mimeFor(t, Downloads.file(t.id)?.extension)
            Source.LOCAL -> (LocalServer.urlFor(t) ?: return null) to LocalServer.mimeFor(t)
            Source.PODCAST -> t.uri to MimeTypes.AUDIO_MPEG
        }
        val md = Library.metadata(t).buildUpon()
        if (t.source == Source.LOCAL) md.setArtworkUri(ArtLookup.urlFor(t)?.let { Uri.parse(it) })
        return MediaItem.Builder().setMediaId(key).setUri(url).setMimeType(mime).setMediaMetadata(md.build()).build()
    }
}

@Suppress("unused")
private val keepIntent = MediaControlIntent.CATEGORY_REMOTE_PLAYBACK
