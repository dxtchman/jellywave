package com.andy.jellywave.analyzer

import com.andy.jellywave.AnalysisCore
import com.andy.jellywave.Feat
import com.andy.jellywave.PcmDecoder
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.system.exitProcess

/*
 * Measures songs on the computer that has the files, with the same math as the app (shared/), so phones
 * don't have to stream songs to measure them. See analyzer/README.md.
 *
 * java -jar jellywave-analyzer.jar --songs songs.tsv --cache cache.tsv --out analysis.json [--threads N]
 *
 *   songs.tsv      one song per line: id <TAB> durationMs <TAB> version <TAB> path
 *                  (id = the Jellyfin item id; durationMs = 0 if unknown, then it's read from the file;
 *                  version = anything that changes when the file changes)
 *   cache.tsv      results from earlier runs, read and rewritten; unchanged songs aren't measured again
 *   analysis.json  {"version":1,"generated":<unix s>,"songs":{"<id>":[bpm,energy,period,phase],...}}
 */

private class Song(val id: String, val durationMs: Long, val version: String, val path: String)
private class Result(val version: String, val feat: Feat)

fun main(args: Array<String>) {
    val opts = args.toList().chunked(2).filter { it.size == 2 && it[0].startsWith("--") }.associate { it[0].removePrefix("--") to it[1] }
    val songsFile = opts["songs"]?.let(::File)
    val cacheFile = opts["cache"]?.let(::File)
    val outFile = opts["out"]?.let(::File)
    if (songsFile == null || cacheFile == null || outFile == null) {
        System.err.println("usage: java -jar jellywave-analyzer.jar --songs songs.tsv --cache cache.tsv --out analysis.json [--threads N] [--ffmpeg PATH] [--ffprobe PATH]")
        exitProcess(2)
    }
    val threads = opts["threads"]?.toIntOrNull() ?: Runtime.getRuntime().availableProcessors().coerceAtMost(8)
    val tools = Ffmpeg(opts["ffmpeg"] ?: "ffmpeg", opts["ffprobe"] ?: "ffprobe")

    // Results from older analysis math count as changed, so they're measured again.
    val songs = readSongs(songsFile).map { Song(it.id, it.durationMs, "${AnalysisCore.VERSION}:${it.version}", it.path) }
    val cache = readCache(cacheFile)
    val todo = songs.filter { cache[it.id]?.version != it.version }
    println("${songs.size} songs, ${todo.size} to measure, $threads at a time")

    val started = System.currentTimeMillis()
    val done = AtomicInteger()
    val pool = Executors.newFixedThreadPool(threads)
    for (s in todo) {
        pool.execute {
            val f = try {
                val src = tools.source(s.path)
                val dur = if (s.durationMs > 0) s.durationMs else src.durationMs
                if (dur > 0) AnalysisCore.analyze(dur, src.decoder) else null
            } catch (e: Throwable) {
                null
            }
            cache[s.id] = Result(s.version, f ?: Feat(0, -1f))
            val n = done.incrementAndGet()
            if (n % 250 == 0 || n == todo.size) {
                val secs = (System.currentTimeMillis() - started) / 1000.0
                println(String.format(Locale.ROOT, "  %d/%d measured (%.1f songs/s)", n, todo.size, n / secs.coerceAtLeast(0.001)))
            }
            if (n % 1000 == 0) synchronized(cacheFile) { writeCache(cacheFile, songs, cache) }
        }
    }
    pool.shutdown()
    pool.awaitTermination(7, TimeUnit.DAYS)

    synchronized(cacheFile) { writeCache(cacheFile, songs, cache) }
    val ok = writeJson(outFile, songs, cache)
    println("$ok of ${songs.size} songs measured, wrote ${outFile.path}")
}

private fun readSongs(f: File): List<Song> = f.readLines().mapNotNull { line ->
    val p = line.split('\t', limit = 4)
    if (p.size < 4) return@mapNotNull null
    val dur = p[1].toLongOrNull() ?: return@mapNotNull null
    Song(p[0].trim().lowercase(), dur, p[2], p[3])
}.distinctBy { it.id }

private fun readCache(f: File): ConcurrentHashMap<String, Result> {
    val m = ConcurrentHashMap<String, Result>()
    if (!f.exists()) return m
    f.forEachLine { line ->
        val p = line.split('\t')
        if (p.size >= 6) {
            val feat = Feat(p[2].toIntOrNull() ?: 0, p[3].toFloatOrNull() ?: -1f, p[4].toFloatOrNull() ?: 0f, p[5].toFloatOrNull() ?: 0f)
            m[p[0]] = Result(p[1], feat)
        }
    }
    return m
}

/** Keeps only songs that still exist, so the cache doesn't grow forever. */
private fun writeCache(f: File, songs: List<Song>, cache: Map<String, Result>) {
    val tmp = File(f.path + ".tmp")
    tmp.bufferedWriter().use { w ->
        for (s in songs) {
            val r = cache[s.id] ?: continue
            val x = r.feat
            w.write(String.format(Locale.ROOT, "%s\t%s\t%d\t%.4f\t%.3f\t%.1f\n", s.id, r.version, x.bpm, x.energy, x.period, x.phase))
        }
    }
    if (!tmp.renameTo(f)) throw IllegalStateException("couldn't write ${f.path}")
}

/** Returns how many songs were measured successfully. */
private fun writeJson(f: File, songs: List<Song>, cache: Map<String, Result>): Int {
    var ok = 0
    val sb = StringBuilder()
    sb.append("{\"version\":1,\"algorithm\":").append(AnalysisCore.VERSION)
        .append(",\"generated\":").append(System.currentTimeMillis() / 1000).append(",\"songs\":{")
    for (s in songs.sortedBy { it.id }) {
        val x = cache[s.id]?.feat ?: continue
        if (x.energy < 0f) continue
        if (ok > 0) sb.append(',')
        sb.append(String.format(Locale.ROOT, "\"%s\":[%d,%.4f,%.3f,%.1f]", s.id, x.bpm, x.energy, x.period, x.phase))
        ok++
    }
    sb.append("}}\n")
    val tmp = File(f.path + ".tmp")
    tmp.writeText(sb.toString())
    if (!tmp.renameTo(f)) throw IllegalStateException("couldn't write ${f.path}")
    return ok
}

/** Decodes with ffmpeg, the way the phone decodes with MediaCodec: native sample rate and channels, 16-bit. */
private class Ffmpeg(private val ffmpeg: String, private val ffprobe: String) {
    class Source(val durationMs: Long, val decoder: PcmDecoder)

    /** Reads the file's format and length once, and returns a decoder for it. */
    fun source(path: String): Source {
        val p = ProcessBuilder(
            ffprobe, "-v", "error", "-select_streams", "a:0",
            "-show_entries", "stream=sample_rate,channels:format=duration", "-of", "default=nw=1", path,
        ).redirectErrorStream(true).start()
        val out = p.inputStream.bufferedReader().readText()
        p.waitFor()
        val kv = out.lines().mapNotNull { l -> l.split('=', limit = 2).takeIf { it.size == 2 } }.associate { it[0].trim() to it[1].trim() }
        val sr = kv["sample_rate"]?.toIntOrNull() ?: 0
        val ch = kv["channels"]?.toIntOrNull() ?: 0
        val dur = ((kv["duration"]?.toDoubleOrNull() ?: 0.0) * 1000).toLong()
        return Source(dur) { startUs, maxUs, onChunk ->
            if (sr <= 0 || ch <= 0) false else decode(path, sr, ch, startUs, maxUs, onChunk)
        }
    }

    private fun decode(path: String, sr: Int, ch: Int, startUs: Long, maxUs: Long, onChunk: (java.nio.ShortBuffer, Int, Int, Long) -> Boolean): Boolean {
        val cmd = mutableListOf(ffmpeg, "-nostdin", "-v", "error")
        if (startUs > 0) cmd += listOf("-ss", secs(startUs))
        if (maxUs > 0) cmd += listOf("-t", secs(maxUs + 1_000_000L))
        cmd += listOf("-i", path, "-map", "0:a:0", "-vn", "-f", "s16le", "-acodec", "pcm_s16le", "-ar", sr.toString(), "-ac", ch.toString(), "-")
        val p = ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.DISCARD).start()
        val frameBytes = 2 * ch
        val buf = ByteArray(64 * 1024 - (64 * 1024) % frameBytes)
        var have = 0
        var frames = 0L
        try {
            p.inputStream.use { input ->
                while (true) {
                    val n = input.read(buf, have, buf.size - have)
                    if (n < 0) break
                    have += n
                    val usable = have - have % frameBytes
                    if (usable == 0) continue
                    val pts = startUs + frames * 1_000_000L / sr
                    val sb = ByteBuffer.wrap(buf, 0, usable).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                    frames += usable / frameBytes
                    val go = onChunk(sb, ch, sr, pts)
                    // Keep any partial frame for the next read.
                    System.arraycopy(buf, usable, buf, 0, have - usable)
                    have -= usable
                    if (!go) break
                }
            }
        } finally {
            p.destroy()
            p.waitFor(5, TimeUnit.SECONDS)
        }
        return frames > 0
    }

    private fun secs(us: Long) = String.format(Locale.ROOT, "%.3f", us / 1_000_000.0)
}
