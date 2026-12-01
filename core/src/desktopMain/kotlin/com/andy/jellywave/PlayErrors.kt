package com.andy.jellywave

import androidx.media3.common.PlaybackException
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * The last songs that couldn't play, with what went wrong (the error and where it came from), kept on the phone so
 * they can be sent from Settings (Updates → Share the error log) when something keeps failing. Nothing personal: the
 * song, the time and the error.
 */
object PlayErrors {
    private fun file() = File(Library.app.filesDir, "play_errors.log")

    /** The error's cause in a few words, for the message on screen ("IllegalStateException: …"). */
    fun short(e: PlaybackException): String {
        var c: Throwable? = e.cause
        while (c?.cause != null && c.cause !== c) c = c.cause
        val root = c ?: return e.errorCodeName
        return (root.javaClass.simpleName + (root.message?.let { ": " + it.take(80) } ?: "")).ifBlank { e.errorCodeName }
    }

    fun record(title: String, key: String?, e: PlaybackException, retried: Boolean) {
        android.util.Log.e("JW-Play", "couldn't play $title ($key), retried=$retried", e)
        runCatching {
            val f = file()
            val time = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date())
            val trace = generateSequence<Throwable>(e) { it.cause.takeIf { c -> c !== it } }.take(5).joinToString("\n") { t ->
                "  ${t.javaClass.name}: ${t.message}\n" + t.stackTrace.take(6).joinToString("\n") { "    at $it" }
            }
            val entry = "$time  $title  [$key]  ${e.errorCodeName}${if (retried) "  (after a retry)" else ""}\n$trace\n"
            // The newest 40 entries.
            val old = if (f.exists()) f.readText().split("\n\n").filter { it.isNotBlank() }.takeLast(39) else emptyList()
            f.writeText((old + entry.trimEnd()).joinToString("\n\n") + "\n")
        }
    }

    fun text(): String = runCatching { file().readText() }.getOrDefault("").ifBlank { "No playback errors recorded." }

    fun clear() { runCatching { file().delete() } }
}
