package com.andy.jellywave

import android.content.Context
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.util.concurrent.ConcurrentHashMap

/** Saves Jellyfin songs to the phone for offline playback (like Finamp's downloads). */
object Downloads {
    private lateinit var dir: File
    private val files = ConcurrentHashMap<String, File>()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val queue = Channel<Track>(Channel.UNLIMITED)
    private val pending = ConcurrentHashMap.newKeySet<String>()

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

    fun enqueue(tracks: List<Track>) {
        val todo = tracks.filter { it.source == Source.JELLYFIN && !has(it.id) && pending.add(it.id) }
        if (todo.isEmpty()) return
        progress = progress + todo.associate { it.id to 0f }
        todo.forEach { queue.trySend(it) }
        toast(if (todo.size == 1) "Downloading ${todo[0].title}" else "Downloading ${todo.size} songs")
    }

    private suspend fun setProgress(id: String, p: Float?) = withContext(Dispatchers.Main) {
        progress = if (p == null) progress - id else progress + (id to p)
    }

    private suspend fun download(t: Track) {
        val id = t.id
        try {
            val ext = t.container.ifBlank { "audio" }
            val part = File(dir, "$id.part")
            val req = Request.Builder().url(Jellyfin.downloadUrl(id)).build()
            Jellyfin.http.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw Exception("HTTP ${r.code}")
                val body = r.body ?: throw Exception("empty response")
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
            }
            val final = File(dir, "$id.$ext")
            part.renameTo(final)
            files[id] = final
            withContext(Dispatchers.Main) { refresh() }
        } catch (e: Exception) {
            File(dir, "$id.part").delete()
            withContext(Dispatchers.Main) { toast("Download failed: ${t.title} (${e.message})") }
        } finally {
            pending.remove(id)
            setProgress(id, null)
        }
    }

    fun delete(ids: Collection<String>) {
        ids.forEach { id -> files.remove(id)?.delete() }
        refresh()
    }

    fun deleteAll() = delete(files.keys.toList())

    private fun toast(msg: String) {
        scope.launch(Dispatchers.Main) { Toast.makeText(Library.app, msg, Toast.LENGTH_SHORT).show() }
    }
}
