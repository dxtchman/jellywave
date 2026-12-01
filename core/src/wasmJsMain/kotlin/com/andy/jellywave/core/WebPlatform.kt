package com.andy.jellywave.core

import com.russhwolf.settings.Settings
import com.russhwolf.settings.StorageSettings
import kotlinx.browser.window
import kotlin.io.encoding.Base64
import kotlin.io.encoding.ExperimentalEncodingApi

/**
 * The browser. Settings go in localStorage, the app's files in IndexedDB (read in before the app starts by
 * index.html), and covers in the browser's own cache.
 */
class WebPlatform : Platform {
    private val agent = jsUserAgent()
    private val safari = "Safari" in agent && "Chrome" !in agent && "Chromium" !in agent && "Android" !in agent

    override val name = "Web"
    override val deviceName: String = "Sonicwave Web (" + when {
        "Edg/" in agent -> "Edge"
        "Firefox/" in agent -> "Firefox"
        "Chrome/" in agent -> "Chrome"
        safari -> "Safari"
        else -> "browser"
    } + ")"
    override val dataDir = "/sonicwave"
    override val settings: Settings = PrefixedSettings(StorageSettings(), "sonicwave.")

    /**
     * Served from a Jellyfin server's web folder (…/web/sonicwave/): that server, and the sign-in Jellyfin's own web
     * page has in this browser if any (to approve a sign-in of our own with, see App.kt).
     */
    override val hostServer: HostServer? = run {
        val path = jsPathName()
        val at = path.indexOf("/web/")
        if (at < 0) null else HostServer(jsOrigin() + path.substring(0, at), jsJellyfinToken())
    }

    /**
     * What browsers play as they are. Every current browser plays MP3, AAC and FLAC; Safari has no Ogg, so the server
     * converts those to MP3 for it.
     */
    override val stream = StreamProfile(
        direct = setOf("mp3", "aac", "m4a", "m4b", "mp4", "flac", "wav") + (if (safari) emptySet() else setOf("ogg", "oga", "opus", "webm")),
        opus = !safari,
    )

    /** A narrow window (a phone's browser) gets the phone layout: one column and the bottom bar. */
    override val isPhone: Boolean = window.innerWidth < 700

    override fun openUrl(url: String) { window.open(url, "_blank") }

    override fun keepScreenOn(on: Boolean) = jsWakeLock(on)

    @OptIn(ExperimentalEncodingApi::class)
    override fun shareImage(png: ByteArray, name: String, text: String): String? {
        jsDownload(name, Base64.encode(png), "image/png")
        return "Saved $name"
    }

    @OptIn(ExperimentalEncodingApi::class)
    override fun shareFile(bytes: ByteArray, name: String): String? {
        jsDownload(name, Base64.encode(bytes), "application/octet-stream")
        return null
    }

    override val fileStore: FileStore = object : FileStore {
        override fun read(name: String): String? = jsFileGet(name)
        override fun write(name: String, text: String) = jsFilePut(name, text)
        override fun delete(name: String) = jsFileDelete(name)
    }

    override val diskImageCache = false

    /** The Jellyfin page we came from (Back keeps its place), or Jellyfin's home when opened some other way. */
    override fun backToHost() {
        val host = hostServer ?: return
        jsBackTo(host.url + "/web/")
    }
}

private fun jsUserAgent(): String = js("navigator.userAgent")

private fun jsPathName(): String = js("location.pathname")

private fun jsBackTo(home: String): Unit = js(
    "{ if (document.referrer && document.referrer.indexOf(home) === 0 && history.length > 1) history.back(); else location.assign(home); }"
)

private fun jsOrigin(): String = js("location.origin")

/** The token Jellyfin's own web page signed in with in this browser (the server it used last), or null. */
private fun jsJellyfinToken(): String? = js(
    """(function () {
    try {
        const c = JSON.parse(localStorage.getItem('jellyfin_credentials') || '{}');
        const s = (c.Servers || []).filter(function (x) { return x.AccessToken; });
        s.sort(function (a, b) { return (b.DateLastAccessed || 0) - (a.DateLastAccessed || 0); });
        return s.length ? s[0].AccessToken : null;
    } catch (e) { return null; }
})()"""
)

private fun jsFileGet(name: String): String? = js("(globalThis.swFiles && globalThis.swFiles.has(name)) ? globalThis.swFiles.get(name) : null")

private fun jsFilePut(name: String, text: String): Unit = js("{ if (globalThis.swPut) globalThis.swPut(name, text); }")

private fun jsFileDelete(name: String): Unit = js("{ if (globalThis.swDelete) globalThis.swDelete(name); }")

/** Saves a file through the browser's download. */
private fun jsDownload(name: String, base64: String, mime: String): Unit = js(
    """{
    const a = document.createElement('a');
    a.href = 'data:' + mime + ';base64,' + base64;
    a.download = name;
    document.body.appendChild(a);
    a.click();
    a.remove();
}"""
)

/** The Screen Wake Lock: held while wanted, taken again when the tab comes back (browsers drop it when hidden). */
private fun jsWakeLock(on: Boolean): Unit = js(
    """{
    globalThis.swWakeWanted = on;
    globalThis.swWakeApply = globalThis.swWakeApply || function () {
        if (globalThis.swWakeWanted && document.visibilityState === 'visible' && navigator.wakeLock && !globalThis.swWake) {
            navigator.wakeLock.request('screen').then(function (s) {
                globalThis.swWake = s;
                s.addEventListener('release', function () { globalThis.swWake = null; });
            }).catch(function () {});
        } else if (!globalThis.swWakeWanted && globalThis.swWake) {
            globalThis.swWake.release();
            globalThis.swWake = null;
        }
    };
    if (!globalThis.swWakeHooked) {
        globalThis.swWakeHooked = true;
        document.addEventListener('visibilitychange', function () { globalThis.swWakeApply(); });
    }
    globalThis.swWakeApply();
}"""
)
