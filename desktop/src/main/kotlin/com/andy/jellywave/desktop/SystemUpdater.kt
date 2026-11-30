package com.andy.jellywave.desktop

import com.andy.jellywave.Updater
import com.andy.jellywave.desktop.audio.Outputs
import java.io.File
import java.util.concurrent.TimeUnit
import kotlin.system.exitProcess

/**
 * How each desktop system takes an update:
 * - Mac: the new app is copied over this one from the downloaded .dmg, then it reopens.
 * - Windows: the .msi upgrades this install in place (same upgrade code every build), then it reopens.
 * - Linux AppImage: the file replaces itself. .deb / .rpm: the system's installer asks for your password once
 *   (pkexec), then it reopens. Flatpak: installed from a file, so it's updated by installing the new file.
 */
object SystemUpdater : Updater.Installer {
    private val appPath: String? = System.getProperty("jpackage.app-path")

    override val currentBuild: Int? = System.getProperty("jellywave.build")?.toIntOrNull()
        ?: System.getProperty("jpackage.app-version")?.substringAfterLast('.')?.toIntOrNull()?.takeIf { it > 0 }

    private val appImage: String? = System.getenv("APPIMAGE")?.takeIf { File(it).isFile }
    private val flatpak = File("/.flatpak-info").exists()

    private fun run(vararg cmd: String, timeoutS: Long = 10): Int = runCatching {
        val p = ProcessBuilder(*cmd).redirectErrorStream(true).start()
        p.inputStream.readBytes()
        if (!p.waitFor(timeoutS, TimeUnit.SECONDS)) { p.destroy(); -1 } else p.exitValue()
    }.getOrDefault(-1)

    private fun has(cmd: String) = run("sh", "-c", "command -v $cmd") == 0

    /** "deb" or "rpm" for an installed package, or null. */
    private val linuxPackage: String? by lazy {
        val path = appPath ?: return@lazy null
        when {
            has("rpm") && run("rpm", "-qf", path) == 0 -> "rpm"
            has("dpkg") && run("dpkg", "-S", path) == 0 -> "deb"
            else -> null
        }
    }

    override val elsewhere: String?
        get() = if (Outputs.isLinux && flatpak) "Install the new .flatpak from github.com/dxtchman/jellywave/releases to update." else null

    override fun pick(names: List<String>): String? {
        val arm = System.getProperty("os.arch").let { it == "aarch64" || it == "arm64" }
        fun ends(s: String) = names.firstOrNull { it.endsWith(s) }
        return when {
            Outputs.isMac -> ends(if (arm) "-macos-apple-silicon.dmg" else "-macos-intel.dmg")
            Outputs.isWindows -> ends("-windows-setup.msi")
            appImage != null -> ends("-linux-x86_64.AppImage")
            linuxPackage == "rpm" -> ends("-linux-x86_64.rpm")
            linuxPackage == "deb" -> ends("-linux-x86_64.deb")
            else -> null
        }
    }

    /** Starts [script] so it outlives this app, then quits (saving the queue on the way out). */
    private fun handOver(vararg cmd: String): Nothing {
        ProcessBuilder(*cmd).redirectErrorStream(true).redirectOutput(File(System.getProperty("java.io.tmpdir"), "jellywave-update.log")).start()
        Thread.sleep(400)
        exitProcess(0)
    }

    override fun install(file: File, build: Int): String? {
        val pid = ProcessHandle.current().pid()
        when {
            Outputs.isMac -> {
                val bundle = appPath?.let { File(it).parentFile?.parentFile?.parentFile }?.takeIf { it.name.endsWith(".app") }
                    ?: return openFile(file, "Open the downloaded Sonicwave and drag it to Applications")
                if (!bundle.parentFile.canWrite()) return openFile(file, "Drag the new Sonicwave into Applications to replace this one")
                val script = File.createTempFile("jellywave-update", ".sh")
                script.writeText(
                    """
                    #!/bin/sh
                    while kill -0 $pid 2>/dev/null; do sleep 0.3; done
                    MNT=${'$'}(mktemp -d)
                    hdiutil attach -nobrowse -quiet -mountpoint "${'$'}MNT" "${file.path}" || exit 1
                    APP="${bundle.path}"
                    NEW=${'$'}(ls -d "${'$'}MNT"/*.app | head -1)
                    rm -rf "${'$'}APP.old"
                    if mv "${'$'}APP" "${'$'}APP.old" && ditto "${'$'}NEW" "${'$'}APP"; then rm -rf "${'$'}APP.old"; else rm -rf "${'$'}APP"; mv "${'$'}APP.old" "${'$'}APP"; fi
                    hdiutil detach -quiet "${'$'}MNT"
                    xattr -dr com.apple.quarantine "${'$'}APP" 2>/dev/null
                    open "${'$'}APP"
                    """.trimIndent(),
                )
                handOver("/bin/sh", script.path)
            }
            Outputs.isWindows -> {
                val exe = appPath ?: return openFile(file, "Run the downloaded installer to update")
                val script = File.createTempFile("jellywave-update", ".cmd")
                script.writeText(
                    """
                    @echo off
                    :wait
                    tasklist /FI "PID eq $pid" 2>nul | find "$pid" >nul && (timeout /t 1 /nobreak >nul & goto wait)
                    msiexec /i "${file.path}" /passive /norestart
                    start "" "$exe"
                    """.trimIndent().replace("\n", "\r\n"),
                )
                handOver("cmd", "/c", "start", "\"\"", "/min", script.path)
            }
            appImage != null -> {
                val target = File(appImage)
                val fresh = File(target.parentFile, ".${target.name}.new")
                runCatching { file.copyTo(fresh, overwrite = true); fresh.setExecutable(true, false) }.onFailure {
                    return openFile(file, "Replace your AppImage with the downloaded one")
                }
                if (!fresh.renameTo(target)) return openFile(file, "Replace your AppImage with the downloaded one")
                handOver(target.path)
            }
            linuxPackage != null -> {
                if (!has("pkexec")) return openFile(file, "Install the downloaded package, then reopen Sonicwave")
                val cmd = when {
                    linuxPackage == "rpm" && has("dnf") -> arrayOf("pkexec", "dnf", "install", "-y", file.path)
                    linuxPackage == "rpm" && has("zypper") -> arrayOf("pkexec", "zypper", "--non-interactive", "install", "--allow-unsigned-rpm", file.path)
                    linuxPackage == "rpm" -> arrayOf("pkexec", "rpm", "-U", file.path)
                    else -> arrayOf("pkexec", "apt-get", "install", "-y", file.path)
                }
                // pkexec asks for your password; the install itself takes a few seconds.
                if (run(*cmd, timeoutS = 600) != 0) return "The update wasn't installed (the password prompt was closed, or the install failed)"
                handOver(appPath!!)
            }
            else -> return openFile(file, "Install the downloaded file to update")
        }
    }

    private fun openFile(f: File, message: String): String {
        runCatching {
            when {
                Outputs.isMac -> ProcessBuilder("open", f.path).start()
                Outputs.isWindows -> ProcessBuilder("cmd", "/c", "start", "\"\"", f.path).start()
                else -> ProcessBuilder("xdg-open", f.path).start()
            }
        }
        return message
    }
}
