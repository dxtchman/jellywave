package com.andy.jellywave

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import java.io.File
import java.security.MessageDigest

/**
 * Songs kept from playing them (Settings → Keep played music): once a server song has streamed whole at its
 * original quality, the file is kept here instead of thrown away, up to the space set for streamed songs (the
 * least recently played go first). Kept songs play from here: at once, and without internet (offline mode shows
 * them, like downloads).
 */
object PlayedCache {
    private fun dir() = File(Library.app.filesDir, "played").apply { mkdirs() }
    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }
    private fun fileFor(key: String) = File(dir(), md5(key).take(24) + ".song")

    /** Keys of the songs kept. */
    var kept by mutableStateOf(setOf<String>())
        private set

    /** A kept song's file (marked as just played, so it's kept longest), or null. */
    fun file(key: String): File? {
        if (!Settings.keepPlayed) return null
        val f = fileFor(key).takeIf { it.isFile && it.length() > 0 } ?: return null
        runCatching { f.setLastModified(System.currentTimeMillis()) }
        return f
    }

    /** Looks through the library for kept songs (call off the main thread). */
    fun refresh() {
        val names = dir().list()?.toHashSet() ?: return
        val out = Library.remote.filter { md5(it.key).take(24) + ".song" in names }.map { it.key }.toSet()
        javax.swing.SwingUtilities.invokeLater { kept = out }
    }

    /** Only originals are kept (a converted stream is lower quality than the song). */
    private fun isOriginal(url: String) = url.contains("static=true") || url.contains("/library/parts/") || url.contains("format=raw")

    /**
     * A song finished streaming: [keep] moves its whole file to where it's given, when it has it all. Called by
     * the player when it lets go of a stream.
     */
    fun offer(key: String, url: String, keep: (File) -> Boolean) {
        if (!Settings.keepPlayed || !url.startsWith("http") || !isOriginal(url)) return
        val t = Library.get(key) ?: return
        if (t.source != Source.JELLYFIN || Downloads.file(t.id) != null) return
        val dest = fileFor(key)
        if (dest.exists()) return
        if (!runCatching { keep(dest) }.getOrDefault(false)) return
        javax.swing.SwingUtilities.invokeLater { kept = kept + key }
        trim()
    }

    /** Keeps within the space for streamed songs, letting the least recently played go. */
    private fun trim() {
        val limit = Settings.streamCacheMb.coerceAtLeast(64) * 1_048_576L
        val files = dir().listFiles()?.filter { it.isFile }?.sortedBy { it.lastModified() } ?: return
        var total = files.sumOf { it.length() }
        val gone = HashSet<String>()
        for (f in files) {
            if (total <= limit) break
            total -= f.length()
            gone += f.name
            f.delete()
        }
        if (gone.isNotEmpty()) javax.swing.SwingUtilities.invokeLater { kept = kept.filter { md5(it).take(24) + ".song" !in gone }.toSet() }
    }

    /** Empties it (with the stream cache, from Settings). */
    fun clear() {
        dir().listFiles()?.forEach { it.delete() }
        javax.swing.SwingUtilities.invokeLater { kept = emptySet() }
    }
}
