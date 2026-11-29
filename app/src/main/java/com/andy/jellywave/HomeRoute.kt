package com.andy.jellywave

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import okhttp3.Request
import org.json.JSONObject
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/**
 * Streams straight from the server when it's on the same Wi-Fi.
 *
 * At home, songs otherwise go out to the internet address and back (for Andyfin: phone -> va-server -> SSH
 * tunnel -> the PC in the next room), which makes starts, seeks and pre-loading slower than they need to be.
 * Jellyfin says its home address (System/Info/Public "LocalAddress"); when that answers quickly with the same
 * server id, stream requests are sent there instead. The swap happens as each request opens
 * ([rewrite], used by the player's data source), so queued songs, the song cache and everything else keep the
 * normal address, and leaving Wi-Fi falls back on the next request. Only songs and pre-loads use it: the PC
 * companion (DJ voice, sound map, credits) lives behind the internet address.
 */
object HomeRoute {
    /** The home address in use right now, or null to use the normal one. */
    @Volatile var base: String? = null
        private set
    private val exec = Executors.newSingleThreadExecutor { Thread(it, "jw-home").apply { isDaemon = true } }
    private val quick by lazy { Server.http.newBuilder().callTimeout(1500, TimeUnit.MILLISECONDS).build() }
    @Volatile private var started = false

    fun start(ctx: Context) {
        if (started) return
        started = true
        val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        runCatching {
            cm.registerDefaultNetworkCallback(object : ConnectivityManager.NetworkCallback() {
                override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
                    if (!caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && !caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)) base = null
                    check()
                }
                override fun onLost(network: Network) { base = null }
            })
        }
        // Re-check now and then: the server may have moved, or the PC may have been asleep.
        exec.execute {
            while (true) {
                check(now = true)
                Thread.sleep(120_000)
            }
        }
    }

    fun check(now: Boolean = false) {
        val work = Runnable {
            runCatching {
                if (!Server.signedIn || Settings.offline || Server.kind == ServerKind.PLEX || Server.onMeteredNetwork()) { base = null; return@Runnable }
                val public = Settings.server.trimEnd('/')
                val info = get("$public/System/Info/Public") ?: return@Runnable
                val local = info.optString("LocalAddress").trimEnd('/')
                val id = info.optString("Id")
                if (local.isEmpty() || local.equals(public, true) || !local.startsWith("http")) { base = null; return@Runnable }
                val there = get("$local/System/Info/Public")
                base = if (there != null && there.optString("Id") == id) local else null
            }
        }
        if (now) work.run() else exec.execute(work)
    }

    private fun get(url: String): JSONObject? = runCatching {
        quick.newCall(Request.Builder().url(url).build()).execute().use { r -> if (r.isSuccessful) JSONObject(r.body!!.string()) else null }
    }.getOrNull()

    /** A stream address sent home when that's possible; anything else unchanged. */
    fun rewrite(url: String): String {
        val b = base ?: return url
        val public = Settings.server.trimEnd('/')
        if (!url.startsWith(public, ignoreCase = true)) return url
        val path = url.substring(public.length)
        // Only the server's own audio (not the PC companion under /jellywave/).
        if (!(path.startsWith("/Audio/") || path.startsWith("/emby/Audio/") || path.startsWith("/Items/"))) return url
        return b + path
    }
}
