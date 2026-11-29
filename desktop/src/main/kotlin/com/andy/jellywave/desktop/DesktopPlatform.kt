package com.andy.jellywave.desktop

import com.andy.jellywave.core.Platform
import com.andy.jellywave.core.StreamProfile
import com.russhwolf.settings.PreferencesSettings
import com.russhwolf.settings.Settings
import java.awt.Desktop
import java.io.File
import java.net.URI
import java.util.prefs.Preferences

/** Windows, macOS and Linux: where things are kept, and opening links. */
class DesktopPlatform : Platform {
    private val os = System.getProperty("os.name").lowercase()

    override val name: String = when {
        os.contains("win") -> "Windows"
        os.contains("mac") -> "macOS"
        else -> "Linux"
    }

    override val deviceName: String =
        (System.getenv("COMPUTERNAME") ?: System.getenv("HOSTNAME") ?: runCatching { java.net.InetAddress.getLocalHost().hostName }.getOrNull())
            ?.takeIf { it.isNotBlank() } ?: "$name computer"

    override val dataDir: String = run {
        val home = System.getProperty("user.home")
        val dir = when (name) {
            "Windows" -> File(System.getenv("APPDATA") ?: "$home/AppData/Roaming", "Jellywave")
            "macOS" -> File(home, "Library/Application Support/Jellywave")
            else -> File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share", "jellywave")
        }
        dir.mkdirs()
        dir.absolutePath
    }

    override val settings: Settings = PreferencesSettings(Preferences.userRoot().node("com/andy/jellywave"))

    /** FFmpeg plays everything, and Opus is the best converted format. */
    override val stream = StreamProfile(direct = null, opus = true)
    override val isPhone = false

    override fun openUrl(url: String) {
        runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) Desktop.getDesktop().browse(URI(url))
            else ProcessBuilder(if (name == "macOS") "open" else "xdg-open", url).start()
        }
    }
}
