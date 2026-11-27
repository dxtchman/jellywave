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
    private lateinit var dir: File
    private val files = ConcurrentHashMap<String, File>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Track>(Channel.UNLIMITED)
    private val pending = ConcurrentHashMap.newKeySet<String>()

    /** Failures since the queue last emptied, reported together instead of one message per song. */
    @Volatile private var failedCount = 0
    @Volatile private var lastError = ""

    /** Ids of downloaded songs. */
    var done by mutableStateOf(setOf<String>())
        private set

    /** id -> progress 0..1 for songs waiting or downloading. */
    var progress by mutableStateOf(mapOf<String, Float>())
        private set

    var totalBytes by mutableStateOf(0L)
        private set

    fun init(ctx: Context) {
        if (::dir.isInitialized) return
        dir = File(ctx.filesDir, "music").apply { mkdirs() }
        dir.listFiles()?.forEach { f ->
            if (f.name.endsWith(".part")) f.delete() else files[f.name.substringBefore('.')] = f
        }
        refresh()
        scope.launch { for (t in queue) download(t) }
    }

    private fun refresh() {
        done = files.keys.toSet()
        totalBytes = files.values.sumOf { it.length() }
    }

    fun has(id: String) = files.containsKey(id)
    fun file(id: String): File? = files[id]?.takeIf { it.exists() }

    val pendingCount: Int get() = pending.size

    fun enqueue(tracks: List<Track>, quiet: Boolean = false) {
        val todo = tracks.filter { it.source == Source.JELLYFIN && !has(it.id) && pending.add(it.id) }
        if (todo.isEmpty()) return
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

    /** A failure that retrying won't fix (the server said no, or the song is gone). */
    private class PermanentFailure(msg: String) : Exception(msg)

    private suspend fun download(t: Track) {
        val id = t.id
        try {
            // With no connection, every attempt would fail; skip it now. Pinned playlists and
            // favorites are queued again on the next sync.
            if (!Jellyfin.online()) throw PermanentFailure("no connection")
            var attempt = 0
            while (true) {
                try {
                    fetch(t)
                    break
                } catch (e: IOException) {
                    attempt++
                    if (attempt >= RETRIES || !Jellyfin.online()) throw e
                    delay(RETRY_DELAY_MS * attempt)
                }
            }
            withContext(Dispatchers.Main) { refresh() }
            Analysis.start()
        } catch (e: Exception) {
            File(dir, "$id.part").delete()
            failedCount++
            lastError = e.message ?: e.javaClass.simpleName
        } finally {
            pending.remove(id)
            setProgress(id, null)
            if (pending.isEmpty()) reportFailures()
        }
    }

    private suspend fun fetch(t: Track) {
        val id = t.id
        val q = Settings.downloadQuality
        val ext = if (q > 0) Jellyfin.TRANSCODE_EXT else t.container.ifBlank { "audio" }
        val part = File(dir, "$id.part")
        val req = Request.Builder().url(if (q > 0) Jellyfin.transcodeDownloadUrl(id, q) else Jellyfin.downloadUrl(id)).build()
        Jellyfin.http.newCall(req).execute().use { r ->
            if (r.code in 400..499) throw PermanentFailure("HTTP ${r.code}")
            if (!r.isSuccessful) throw IOException("HTTP ${r.code}")
            val body = r.body ?: throw IOException("empty response")
            val total = body.contentLength()
            var read = 0L
            var lastShown = 0f
            body.byteStream().use { input ->
                part.outputStream().use { out ->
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

    private const val RETRIES = 3
    private const val RETRY_DELAY_MS = 3_000L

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
        return Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_notif)
            .setContentTitle("Downloading music")
            .setContentText(if (n == 1) "1 song left" else "$n songs left")
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setProgress(0, 0, true)
            .build()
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
