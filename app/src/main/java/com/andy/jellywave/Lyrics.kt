package com.andy.jellywave

import android.os.Environment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

object Lyrics {
    private val cache = HashMap<String, List<LyricLine>>()
    private val tag = Regex("""\[(\d{1,3}):(\d{1,2})(?:[.:](\d{1,3}))?]""")
    private val meta = Regex("""^\[[a-zA-Z]+:.*]$""")

    fun canReadLrcFiles(): Boolean = Environment.isExternalStorageManager()

    suspend fun load(t: Track): List<LyricLine> = withContext(Dispatchers.IO) {
        cache[t.key]?.let { return@withContext it }
        val raw = when (t.source) {
            Source.LOCAL -> localLrc(t.path)
            Source.JELLYFIN -> try {
                Jellyfin.lyrics(t.id)
            } catch (e: Exception) {
                null
            }
        }
        val lines = raw?.let { parse(it) } ?: emptyList()
        if (lines.isNotEmpty() || t.source == Source.LOCAL) cache[t.key] = lines
        lines
    }

    private fun localLrc(path: String): String? {
        if (path.isEmpty() || !canReadLrcFiles()) return null
        return try {
            val f = File(path)
            val lrc = File(f.parentFile, f.nameWithoutExtension + ".lrc")
            val txt = File(f.parentFile, f.nameWithoutExtension + ".txt")
            when {
                lrc.exists() -> lrc.readText()
                txt.exists() -> txt.readText()
                else -> null
            }
        } catch (e: Exception) {
            null
        }
    }

    /** Synced lines have timeMs >= 0. Plain (unsynced) lyrics come back with timeMs = -1. */
    fun parse(text: String): List<LyricLine> {
        val synced = ArrayList<LyricLine>()
        val plain = ArrayList<LyricLine>()
        text.lines().forEach { rawLine ->
            val line = rawLine.trim()
            val tags = tag.findAll(line).toList()
            if (tags.isNotEmpty()) {
                val words = line.replace(tag, "").trim()
                tags.forEach { m ->
                    val min = m.groupValues[1].toLong()
                    val sec = m.groupValues[2].toLong()
                    val fracStr = m.groupValues[3]
                    val frac = when (fracStr.length) {
                        0 -> 0L
                        1 -> fracStr.toLong() * 100
                        2 -> fracStr.toLong() * 10
                        else -> fracStr.take(3).toLong()
                    }
                    synced += LyricLine(min * 60_000 + sec * 1000 + frac, words)
                }
            } else if (!meta.matches(line)) {
                plain += LyricLine(-1, line)
            }
        }
        return if (synced.isNotEmpty()) synced.sortedBy { it.timeMs } else plain.dropWhile { it.text.isBlank() }.dropLastWhile { it.text.isBlank() }
    }
}
