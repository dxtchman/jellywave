package com.andy.jellywave

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Updates from inside the desktop app, the same way as on the phone: the newest release on GitHub is checked a few
 * times a day, this computer's installer is downloaded in the background, and one tap installs it and restarts on the
 * new version. How it's installed depends on the system ([Installer], set by the desktop app).
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/dxtchman/jellywave/releases/latest"
    private const val EVERY_MS = 6 * 3600_000L

    /** What the desktop app does for its system: which file it needs and how to put it in place. */
    interface Installer {
        /** This build's number, or null when running from source (which never updates). */
        val currentBuild: Int?
        /** Picks this computer's file from a release's file names, or null when it updates some other way. */
        fun pick(names: List<String>): String?
        /** Installs [file] and restarts. Returns a message to show when it can't do it all by itself. */
        fun install(file: File, build: Int): String?
        /** When this install updates some other way (Flatpak): what to tell the user. */
        val elsewhere: String? get() = null
    }

    @Volatile var installer: Installer? = null

    var status by mutableStateOf("")
        private set
    var checking by mutableStateOf(false)
        private set
    var progress by mutableStateOf<Float?>(null)
        private set
    var ready by mutableStateOf<Int?>(null)
        private set
    private var readyFile: File? = null

    fun currentBuild(ctx: Context): Int = installer?.currentBuild ?: 0

    suspend fun check(ctx: Context, manual: Boolean) {
        // The web version is always the newest (the browser loads it from the server each time).
        if (checking || WebHost.isWeb) return
        if (!manual && (!Settings.autoUpdate || System.currentTimeMillis() - Settings.lastUpdateCheck < EVERY_MS)) return
        val inst = installer
        val cur = inst?.currentBuild
        if (inst == null || cur == null) { if (manual) status = "This copy runs from source, so it doesn't update itself"; return }
        checking = true
        if (manual) status = "Checking…"
        try {
            val latest = withContext(Dispatchers.IO) { fetchLatest() }
            Settings.lastUpdateCheck = System.currentTimeMillis()
            if (latest == null) { if (manual) status = "Couldn't reach GitHub to check"; return }
            val (build, assets) = latest
            if (build <= cur) { status = "Up to date (build $cur)"; return }
            inst.elsewhere?.let { status = "Build $build is out. $it"; return }
            val name = inst.pick(assets.keys.toList()) ?: run { status = "Build $build is out, but there's no download for this computer"; return }
            val (url, size) = assets.getValue(name)
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.filter { it.name != name }?.forEach { it.deleteRecursively() }
            val f = File(dir, name)
            if (!(f.exists() && (size <= 0 || f.length() == size))) {
                status = "Downloading build $build…"
                withContext(Dispatchers.IO) { download(url, f, size) }
            }
            readyFile = f
            ready = build
            status = "Build $build is ready to install"
        } catch (e: Exception) {
            status = "Update failed: ${e.message ?: e.javaClass.simpleName}"
        } finally {
            checking = false
            progress = null
        }
    }

    /** The newest release's build number and its files (name → address, size). */
    private fun fetchLatest(): Pair<Int, Map<String, Pair<String, Long>>>? {
        val req = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").header("User-Agent", "Sonicwave").build()
        Server.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val o = JSONObject(r.body?.string() ?: return null)
            val build = o.optString("tag_name").removePrefix("build-").toIntOrNull() ?: return null
            val arr = o.optJSONArray("assets") ?: return null
            val out = LinkedHashMap<String, Pair<String, Long>>()
            for (i in 0 until arr.length()) {
                val a = arr.getJSONObject(i)
                out[a.optString("name")] = a.optString("browser_download_url") to a.optLong("size")
            }
            return build to out
        }
    }

    private fun download(url: String, to: File, size: Long) {
        val tmp = File(to.path + ".part")
        Server.http.newBuilder().readTimeout(120, java.util.concurrent.TimeUnit.SECONDS).build()
            .newCall(Request.Builder().url(url).header("User-Agent", "Sonicwave").build()).execute().use { r ->
                if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
                val body = r.body ?: throw IllegalStateException("empty download")
                val total = if (size > 0) size else body.contentLength()
                body.byteStream().use { input ->
                    tmp.outputStream().use { out ->
                        val buf = ByteArray(256 * 1024)
                        var done = 0L
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            out.write(buf, 0, n)
                            done += n
                            if (total > 0) progress = (done.toFloat() / total).coerceIn(0f, 1f)
                        }
                    }
                }
            }
        if (size > 0 && tmp.length() != size) { tmp.delete(); throw IllegalStateException("download was incomplete") }
        to.delete()
        if (!tmp.renameTo(to)) throw IllegalStateException("couldn't save the update")
    }

    fun install(ctx: Context) {
        val f = readyFile ?: return
        val b = ready ?: return
        val inst = installer ?: return
        status = "Installing build $b…"
        // Off the window's thread: some systems ask for a password first.
        Thread({
            val msg = runCatching { inst.install(f, b) }.getOrElse { "Couldn't install: ${it.message}" }
            if (msg != null) javax.swing.SwingUtilities.invokeLater { status = msg; Library.toast(msg) }
        }, "jw-update").apply { isDaemon = true; start() }
    }
}
