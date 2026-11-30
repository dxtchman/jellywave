package com.andy.jellywave

import android.content.Context
import android.net.Uri
import androidx.media3.common.MediaItem

// Phone-only parts of the Android app that have no desktop counterpart (yet): home screen widgets, Chromecast,
// the stream cache and the phone's own music files. Kept as no-ops so the shared code runs unchanged.

object Widget { fun refresh(ctx: Context) {} }

object CastItems { fun item(key: String): MediaItem? = null }

/** Music files on this computer: the folders picked in Settings → Library (see [LocalFolders]). */
object LocalSource { fun scan(ctx: Context, minMs: Long): List<Track> = LocalFolders.scan(minMs) }

/** The desktop's stream cache is the songs kept from playing them ([PlayedCache]). */
object Preload {
    fun standby() {}
    fun usedBytes(): Long = java.io.File(Library.app.filesDir, "played").listFiles()?.sumOf { it.length() } ?: 0L
    fun clear() = PlayedCache.clear()
}

/** Art inside a song file on the phone (not used on the desktop). */
class AudioArt(val uri: Uri)

/** No Chromecast on the desktop yet: the devices list is empty. */
object CastDevices {
    class Device(val id: String, val name: String, val description: String, val selected: Boolean)
    val castingTo: String? get() = null
    val devices: List<Device> get() = emptyList()
    fun startScan(ctx: Context) {}
    fun stopScan() {}
    fun select(id: String) {}
    fun disconnect() {}
}

object BuildConfigInfo {
    fun version(ctx: Context): String = System.getProperty("jellywave.version") ?: (BuildConfigInfo::class.java.`package`?.implementationVersion ?: "1.0")
}

/** The app's pictures (the server logos), as the screens ask for them. */
object R {
    object drawable {
        const val ic_logo_jellyfin = "drawable/ic_logo_jellyfin.xml"
        const val ic_logo_emby = "drawable/ic_logo_emby.xml"
        const val ic_logo_plex = "drawable/ic_logo_plex.xml"
        const val ic_logo_subsonic = "drawable/ic_logo_subsonic.xml"
        const val ic_launcher_foreground = "drawable/ic_launcher_foreground.xml"
        const val ic_notif = "drawable/ic_launcher_foreground.xml"
    }
}
