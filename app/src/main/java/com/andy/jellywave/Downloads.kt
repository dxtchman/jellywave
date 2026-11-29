package com.andy.jellywave

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.Environment
import androidx.core.content.ContextCompat
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap

/** Saves Jellyfin songs to the phone for offline playback (like Finamp's downloads). */
object Downloads {
    /** A place downloads can live: the phone's own storage, or a removable SD card. */
    class Location(val id: String, val label: String, val dir: File) {
        val free: Long get() = runCatching { dir.usableSpace }.getOrDefault(0L)
    }

    private lateinit var internal: File
    private val files = ConcurrentHashMap<String, File>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Track>(Channel.UNLIMITED)
    private val pending = ConcurrentHashMap.newKeySet<String>()

    /** Failures since the queue last emptied, reported together instead of one message per song. */
    @Volatile private var failedCount = 0
    @Volatile private var lastError = ""

    /** Songs in the current batch (since the queue was last empty), and how many of them are finished. */
    private val total = java.util.concurrent.atomic.AtomicInteger()
    private val finished = java.util.concurrent.atomic.AtomicInteger()
    val batchTotal: Int get() = total.get()
    val batchDone: Int get() = finished.get()

    /** True while downloads are held back until the phone is on Wi-Fi. */
    var waitingForWifi by mutableStateOf(false)
        private set

    /** Ids of downloaded songs. */
    var done by mutableStateOf(setOf<String>())
        private set

    /** id -> progress 0..1 for songs waiting or downloading. */
    var progress by mutableStateOf(mapOf<String, Float>())
        private set

    var totalBytes by mutableStateOf(0L)
        private set

    /** Songs left to move while downloads change places (0 = not moving). */
    var moving by mutableStateOf(0)
        private set

    fun init(ctx: Context) {
        if (::internal.isInitialized) return
        internal = File(ctx.filesDir, "music").apply { mkdirs() }
        for (loc in locations()) {
            loc.dir.listFiles()?.forEach { f ->
                if (f.name.endsWith(".part")) {
                    // Kept so the download can carry on where it stopped, unless it's old.
                    if (System.currentTimeMillis() - f.lastModified() > 7L * 24 * 3600 * 1000) f.delete()
                } else {
                    files[f.name.substringBefore('.')] = f
                }
            }
        }
        refresh()
        // Several workers share the queue; workers above the chosen number sit idle until it's raised.
        repeat(MAX_PARALLEL) { w ->
            scope.launch {
                while (true) {
                    if (w >= Settings.downloadParallel.coerceIn(1, MAX_PARALLEL)) {
                        delay(1_000)
                        continue
                    }
                    download(queue.receive())
                }
            }
        }
    }

    /** The phone's storage, plus any SD card Android offers this app a folder on. No permission needed. */
    fun locations(): List<Location> {
        val out = mutableListOf(Location("phone", "Phone storage", internal))
        val ext = runCatching { Library.app.getExternalFilesDirs(null).toList() }.getOrDefault(emptyList())
        for (d in ext) {
            if (d == null) continue
            val removable = runCatching { Environment.isExternalStorageRemovable(d) }.getOrDefault(false)
            val mounted = runCatching { Environment.getExternalStorageState(d) == Environment.MEDIA_MOUNTED }.getOrDefault(false)
            if (removable && mounted) out += Location("sd", "SD card", File(d, "music"))
        }
        return out
    }

    /** Where new downloads go: the chosen place, or the phone if the SD card isn't there. */
    fun target(): Location {
        val all = locations()
        return all.firstOrNull { it.id == Settings.downloadLocation } ?: all.first()
    }

    private fun refresh() {
        done = files.keys.toSet()
        totalBytes = files.values.sumOf { it.length() }
    }

    fun has(id: String) = files.containsKey(id)

    /** Songs got new ids on the server (see [IdMigration]): renames their downloaded files to match. */
    fun remap(ids: Map<String, String>) {
        for ((o, n) in ids) {
            val f = files[o] ?: continue
            if (files.containsKey(n)) continue
            val dest = File(f.parentFile, n + f.name.removePrefix(o))
            if (f.renameTo(dest)) { files.remove(o); files[n] = dest }
        }
        refresh()
    }
    fun file(id: String): File? = files[id]?.takeIf { it.exists() }

    val pendingCount: Int get() = pending.size

    fun enqueue(tracks: List<Track>, quiet: Boolean = false) {
        val todo = tracks.filter { Server.owns(it) && !has(it.id) && pending.add(it.id) }
        if (todo.isEmpty()) return
        total.addAndGet(todo.size)
        progress = progress + todo.associate { it.id to 0f }
        todo.forEach { queue.trySend(it) }
        if (!quiet) toast(if (todo.size == 1) "Downloading ${todo[0].title}" else "Downloading ${todo.size} songs")
        // A foreground service keeps downloads going after the app is closed.
        try {
            ContextCompat.startForegroundService(Library.app, Intent(Library.app, DownloadService::class.java))
        } catch (e: Exception) {
        }
    }

    private suspend fun setProgress(id: String, p: Float?) = withContext(Dispatchers.Main) {
        progress = if (p == null) progress - id else progress + (id to p)
    }

    /** A failure that retrying won't fix (the server said no, the song is gone, or storage is full). */
    private class PermanentFailure(msg: String) : Exception(msg)

    /** Holds downloads back while "Wi-Fi only" is on and the phone is on mobile data. */
    private suspend fun waitForWifi() {
        while (Settings.downloadWifiOnly && Server.onMeteredNetwork()) {
            withContext(Dispatchers.Main) { waitingForWifi = true }
            delay(10_000)
        }
        if (waitingForWifi) withContext(Dispatchers.Main) { waitingForWifi = false }
    }

    private suspend fun download(t: Track) {
        val id = t.id
        try {
            waitForWifi()
            // With no connection, every attempt would fail; skip it now. Pinned playlists and
            // favorites are queued again on the next sync.
            if (!Server.online()) throw PermanentFailure("no connection")
            if (has(id)) return
            var attempt = 0
            while (true) {
                try {
                    fetch(t)
                    break
                } catch (e: IOException) {
                    attempt++
                    if (attempt >= RETRIES || !Server.online()) throw e
                    delay(RETRY_DELAY_MS * attempt)
                    waitForWifi()
                }
            }
            withContext(Dispatchers.Main) { refresh() }
            Analysis.start()
        } catch (e: Exception) {
            // An original file stopped partway is kept, so trying again later carries on from there.
            if (e is PermanentFailure || Settings.downloadQuality > 0) locations().forEach { File(it.dir, "$id.part").delete() }
            failedCount++
            lastError = e.message ?: e.javaClass.simpleName
        } finally {
            pending.remove(id)
            finished.incrementAndGet()
            setProgress(id, null)
            if (pending.isEmpty()) {
                total.set(0)
                finished.set(0)
                reportFailures()
            }
        }
    }

    private suspend fun fetch(t: Track) {
        val id = t.id
        val q = Settings.downloadQuality
        val ext = if (q > 0) Server.api.transcodeExt else t.container.ifBlank { "audio" }
        val dir = target().dir.apply { mkdirs() }
        // Keep some room free so the phone doesn't fill up completely.
        val expected = if (q > 0) t.durationMs / 1000 * q * 125 else t.durationMs / 1000 * 140_000
        if (dir.usableSpace < MIN_FREE_BYTES + expected) throw PermanentFailure(if (dir == internal) "phone storage is full" else "SD card is full")
        val part = File(dir, "$id.part")
        // Originals can carry on from where a broken download stopped; converted ones start over.
        var have = if (q == 0 && part.exists()) part.length() else 0L
        if (have == 0L) part.delete()
        val url = if (q > 0) Server.api.transcodeDownloadUrl(t, q) else Server.api.downloadUrl(t)
        PlexApi.prepareTranscode(url)
        val req = Request.Builder()
            .url(url)
            .apply { if (have > 0) header("Range", "bytes=$have-") }
            .build()
        Server.http.newCall(req).execute().use { r ->
            if (r.code == 416 && have > 0) {
                // The saved part is already the whole file.
                return@use
            }
            if (r.code in 400..499) throw PermanentFailure("HTTP ${r.code}")
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            if (have > 0 && r.code != 206) have = 0L // the server sent the whole file again
            val body = r.body ?: throw IOException("empty response")
            val total = body.contentLength().let { if (it > 0) it + have else -1L }
            var read = have
            var lastShown = 0f
            body.byteStream().use { input ->
                java.io.FileOutputStream(part, have > 0).use { out ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        read += n
                        if (total > 0) {
                            val p = read.toFloat() / total
                            if (p - lastShown > 0.05f) {
                                lastShown = p
                                setProgress(id, p)
                            }
                        }
                    }
                }
            }
            if (total > 0 && read < total) throw IOException("connection dropped")
        }
        val final = File(dir, "$id.$ext")
        if (!part.renameTo(final)) throw IOException("couldn't save the file")
        files[id] = final
    }

    private suspend fun reportFailures() {
        val n = failedCount
        if (n == 0) return
        failedCount = 0
        val why = lastError
        withContext(Dispatchers.Main) {
            toast(if (n == 1) "1 download failed ($why)" else "$n downloads failed ($why)")
        }
    }

    /** Moves every download to [to] (phone or SD card) in the background. Songs keep playing meanwhile. */
    fun moveAll(to: Location) {
        if (moving > 0) return
        val todo = files.entries.filter { it.value.parentFile != to.dir }.map { it.key to it.value }
        if (todo.isEmpty()) return
        moving = todo.size
        scope.launch {
            var failed = 0
            to.dir.mkdirs()
            for ((id, f) in todo) {
                try {
                    if (to.dir.usableSpace < MIN_FREE_BYTES + f.length()) throw IOException("full")
                    val dest = File(to.dir, f.name)
                    val tmp = File(to.dir, f.name + ".moving")
                    f.copyTo(tmp, overwrite = true)
                    if (!tmp.renameTo(dest)) throw IOException("rename")
                    files[id] = dest
                    f.delete()
                } catch (e: Exception) {
                    failed++
                }
                withContext(Dispatchers.Main) { moving = (moving - 1).coerceAtLeast(0) }
            }
            withContext(Dispatchers.Main) {
                moving = 0
                refresh()
                toast(if (failed == 0) "Downloads moved to ${to.label.lowercase()}" else "$failed songs couldn't be moved (not enough space?)")
            }
        }
    }

    private const val RETRIES = 4
    private const val RETRY_DELAY_MS = 3_000L
    private const val MAX_PARALLEL = 5
    private const val MIN_FREE_BYTES = 300L * 1024 * 1024

    fun delete(ids: Collection<String>) {
        ids.forEach { id -> files.remove(id)?.delete() }
        refresh()
    }

    fun deleteAll() = delete(files.keys.toList())

    private fun toast(msg: String) {
        scope.launch(Dispatchers.Main) { Toast.makeText(Library.app, msg, Toast.LENGTH_SHORT).show() }
    }
}

/** Keeps the app alive while songs download, with a progress notification. Stops itself when the queue is empty. */
class DownloadService : Service() {
    private val h = Handler(Looper.getMainLooper())
    private val tick = object : Runnable {
        override fun run() {
            if (Downloads.pendingCount == 0) {
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            } else {
                getSystemService(NotificationManager::class.java).notify(ID, build())
                h.postDelayed(this, 1500)
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        Library.init(this)
        getSystemService(NotificationManager::class.java)
            .createNotificationChannel(NotificationChannel(CHANNEL, "Downloads", NotificationManager.IMPORTANCE_LOW))
        try {
            startForeground(ID, build(), ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC)
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        h.removeCallbacks(tick)
        h.postDelayed(tick, 1500)
        return START_NOT_STICKY
    }

    private fun build(): Notification {
        val n = Downloads.pendingCount
        val total = Downloads.batchTotal
        val finished = Downloads.batchDone.coerceAtMost(total)
        val b = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
        if (Downloads.waitingForWifi) {
            b.setContentTitle("Waiting for Wi-Fi").setContentText(if (n == 1) "1 song to download" else "$n songs to download").setProgress(0, 0, true)
        } else {
            b.setContentTitle("Downloading music")
                .setContentText(if (total > 0) "$finished of $total songs" else if (n == 1) "1 song left" else "$n songs left")
            if (total > 0) b.setProgress(total, finished, false) else b.setProgress(0, 0, true)
        }
        return b.build()
    }

    override fun onTimeout(startId: Int, fgsType: Int) {
        stopSelf()
    }

    override fun onDestroy() {
        h.removeCallbacks(tick)
        super.onDestroy()
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val ID = 4201
    }
}
