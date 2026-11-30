package com.andy.jellywave

import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInstaller
import android.net.Uri
import android.os.Build
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Updates from inside the app: the newest Sonicwave release on GitHub is checked a few times a day, its APK is
 * downloaded in the background, and one tap installs it over this one (same signing key, so everything is kept).
 * After the app has installed an update once, Android lets it install the next ones without asking again.
 */
object Updater {
    private const val LATEST = "https://api.github.com/repos/dxtchman/jellywave/releases/latest"
    private const val EVERY_MS = 6 * 3600_000L

    /** What the Updates row in Settings says. */
    var status by mutableStateOf("")
        private set
    var checking by mutableStateOf(false)
        private set
    /** Download progress (0..1) while an update downloads. */
    var progress by mutableStateOf<Float?>(null)
        private set
    /** The build number that's downloaded and ready to install, or null. */
    var ready by mutableStateOf<Int?>(null)
        private set
    private var readyFile: File? = null

    /** This build's number (the CI run that made it); 1 for builds made by hand, which never update. */
    fun currentBuild(ctx: Context): Int = runCatching {
        val p = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        if (Build.VERSION.SDK_INT >= 28) p.longVersionCode.toInt() else @Suppress("DEPRECATION") p.versionCode
    }.getOrDefault(1)

    /** Looks for a newer release and downloads it. [manual]: asked for in Settings (always checks, and says so). */
    suspend fun check(ctx: Context, manual: Boolean) {
        if (checking) return
        if (!manual && (!Settings.autoUpdate || System.currentTimeMillis() - Settings.lastUpdateCheck < EVERY_MS)) return
        val cur = currentBuild(ctx)
        if (cur <= 1) { if (manual) status = "This copy was built by hand, so it doesn't update itself"; return }
        checking = true
        if (manual) status = "Checking…"
        try {
            val latest = withContext(Dispatchers.IO) { fetchLatest() }
            Settings.lastUpdateCheck = System.currentTimeMillis()
            if (latest == null) { if (manual) status = "Couldn't reach GitHub to check"; return }
            val (build, url, size) = latest
            if (build <= cur) { status = "Up to date (build $cur)"; return }
            val dir = File(ctx.cacheDir, "updates").apply { mkdirs() }
            dir.listFiles()?.filter { it.name != "Sonicwave-$build.apk" }?.forEach { it.delete() }
            val f = File(dir, "Sonicwave-$build.apk")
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

    /** (build number, APK address, size) of the newest release, or null. */
    private fun fetchLatest(): Triple<Int, String, Long>? {
        val req = Request.Builder().url(LATEST).header("Accept", "application/vnd.github+json").header("User-Agent", "Sonicwave").build()
        Server.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val o = JSONObject(r.body?.string() ?: return null)
            val build = o.optString("tag_name").removePrefix("build-").toIntOrNull() ?: return null
            val assets = o.optJSONArray("assets") ?: return null
            // Releases from before the rename only have Jellywave.apk.
            val all = (0 until assets.length()).map { assets.getJSONObject(it) }
            val a = all.firstOrNull { it.optString("name") == "Sonicwave.apk" } ?: all.firstOrNull { it.optString("name") == "Jellywave.apk" } ?: return null
            return Triple(build, a.optString("browser_download_url"), a.optLong("size"))
        }
    }

    private fun download(url: String, to: File, size: Long) {
        val tmp = File(to.path + ".part")
        Server.http.newCall(Request.Builder().url(url).header("User-Agent", "Sonicwave").build()).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
            val body = r.body ?: throw IllegalStateException("empty download")
            val total = if (size > 0) size else body.contentLength()
            body.byteStream().use { input ->
                tmp.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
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
        if (!tmp.renameTo(to)) throw IllegalStateException("couldn't save the update")
    }

    /** Installs the downloaded update (Android asks to confirm the first time, and to allow installs from Sonicwave). */
    fun install(ctx: Context) {
        val f = readyFile ?: return
        if (Build.VERSION.SDK_INT >= 26 && !ctx.packageManager.canRequestPackageInstalls()) {
            status = "Allow Sonicwave to install updates, then tap Install again"
            runCatching {
                ctx.startActivity(
                    Intent(android.provider.Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:" + ctx.packageName))
                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK),
                )
            }
            return
        }
        try {
            val installer = ctx.packageManager.packageInstaller
            val params = PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL).apply {
                setAppPackageName(ctx.packageName)
                if (Build.VERSION.SDK_INT >= 31) setRequireUserAction(PackageInstaller.SessionParams.USER_ACTION_NOT_REQUIRED)
            }
            val id = installer.createSession(params)
            installer.openSession(id).use { s ->
                s.openWrite("jellywave", 0, f.length()).use { out ->
                    f.inputStream().use { it.copyTo(out) }
                    s.fsync(out)
                }
                val flags = PendingIntent.FLAG_UPDATE_CURRENT or (if (Build.VERSION.SDK_INT >= 31) PendingIntent.FLAG_MUTABLE else 0)
                val pi = PendingIntent.getBroadcast(ctx, 4207, Intent(ctx, UpdateReceiver::class.java).setPackage(ctx.packageName), flags)
                status = "Installing build $ready…"
                s.commit(pi.intentSender)
            }
        } catch (e: Exception) {
            status = "Couldn't install: ${e.message ?: e.javaClass.simpleName}"
        }
    }

    internal fun installFailed(message: String?) { status = "Couldn't install: ${message ?: "unknown reason"}" }
}

/** The package installer's answer: asks to confirm when Android wants that, or reports a failure. */
class UpdateReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        when (intent.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE)) {
            PackageInstaller.STATUS_PENDING_USER_ACTION -> {
                @Suppress("DEPRECATION")
                val confirm = (if (Build.VERSION.SDK_INT >= 33) intent.getParcelableExtra(Intent.EXTRA_INTENT, Intent::class.java)
                    else intent.getParcelableExtra(Intent.EXTRA_INTENT)) ?: return
                runCatching { context.startActivity(confirm.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) }
            }
            PackageInstaller.STATUS_SUCCESS -> {}
            else -> Updater.installFailed(intent.getStringExtra(PackageInstaller.EXTRA_STATUS_MESSAGE))
        }
    }
}
