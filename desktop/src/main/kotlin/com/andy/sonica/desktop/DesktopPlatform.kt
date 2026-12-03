package com.andy.sonica.desktop

import com.andy.sonica.core.PickedFile
import com.andy.sonica.core.Platform
import java.awt.FileDialog
import java.awt.Frame
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.Transferable
import java.util.zip.ZipInputStream
import javax.imageio.ImageIO
import com.andy.sonica.core.StreamProfile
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

    private val home = System.getProperty("user.home")

    private fun folder(n: String) = when (name) {
        "Windows" -> File(System.getenv("APPDATA") ?: "$home/AppData/Roaming", n)
        "macOS" -> File(home, "Library/Application Support/$n")
        else -> File(System.getenv("XDG_DATA_HOME")?.takeIf { it.isNotBlank() } ?: "$home/.local/share", n.lowercase())
    }

    override val dataDir: String = folder("Sonica").apply { mkdirs() }.absolutePath

    override val settings: Settings = PreferencesSettings(Preferences.userRoot().node("com/andy/sonica"))

    /**
     * Until the app became Sonica (December 2026) everything was kept under its first name, Jellywave: moved over once
     * (settings, sign-ins, downloads and history, and the Java preferences), when the app's window starts and Sonica's
     * folder has nothing in it yet. Not on the startup check: the old app may still be running then.
     */
    fun carryOverOldData() {
        val dir = File(dataDir)
        val old = folder("Jellywave")
        if (oldDataWaiting()) {
            dir.delete()
            if (!old.renameTo(dir)) dir.mkdirs()
        }
        runCatching {
            val root = Preferences.userRoot()
            val node = root.node("com/andy/sonica")
            if (node.keys().isEmpty() && root.nodeExists("com/andy/jellywave")) {
                val prev = root.node("com/andy/jellywave")
                for (k in prev.keys()) prev.get(k, null)?.let { node.put(k, it) }
                node.flush()
            }
        }
    }

    /** Whether the old app's data is still to come over (see [carryOverOldData]). */
    fun oldDataWaiting(): Boolean = folder("Jellywave").isDirectory && File(dataDir).list().isNullOrEmpty()

    /** Whether the app under its old name (Sonicwave, or Jellywave before that) is running on this computer. */
    fun oldAppRunning(): Boolean = runCatching {
        val me = ProcessHandle.current().pid()
        ProcessHandle.allProcesses().anyMatch { p ->
            val cmd = p.info().command().orElse("")
            p.pid() != me && (cmd.contains("Sonicwave") || cmd.contains("Jellywave"))
        }
    }.getOrDefault(false)

    /** FFmpeg plays everything, and Opus is the best converted format. */
    override val stream = StreamProfile(direct = null, opus = true)
    override val isPhone = false

    override suspend fun pickFiles(): List<PickedFile> {
        val dialog = FileDialog(null as Frame?, "Choose files to import", FileDialog.LOAD).apply { isMultipleMode = true }
        dialog.isVisible = true
        return dialog.files.orEmpty().filter { it.isFile }.map { PickedFile(it.name, it.readBytes()) }
    }

    override fun unzip(bytes: ByteArray): List<PickedFile> {
        val out = ArrayList<PickedFile>()
        ZipInputStream(bytes.inputStream()).use { z ->
            while (true) {
                val e = z.nextEntry ?: break
                if (!e.isDirectory) out += PickedFile(e.name, z.readBytes())
            }
        }
        return out
    }

    /** Saves the picture to Pictures/Sonica and puts it on the clipboard, ready to paste anywhere. */
    override fun shareImage(png: ByteArray, name: String, text: String): String {
        val dir = File(System.getProperty("user.home"), "Pictures/Sonica").apply { mkdirs() }
        val f = File(dir, name.replace(Regex("[^A-Za-z0-9 ._-]"), "").ifBlank { "sonica" } + ".png")
        f.writeBytes(png)
        val copied = runCatching {
            val img = ImageIO.read(png.inputStream())
            Toolkit.getDefaultToolkit().systemClipboard.setContents(object : Transferable {
                override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
                override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
                override fun getTransferData(flavor: DataFlavor): Any = img
            }, null)
        }.isSuccess
        return "Saved to ${f.absolutePath}" + if (copied) " and copied" else ""
    }

    override fun openUrl(url: String) {
        runCatching {
            if (Desktop.isDesktopSupported() && Desktop.getDesktop().isSupported(Desktop.Action.BROWSE)) Desktop.getDesktop().browse(URI(url))
            else ProcessBuilder(if (name == "macOS") "open" else "xdg-open", url).start()
        }
    }
}
