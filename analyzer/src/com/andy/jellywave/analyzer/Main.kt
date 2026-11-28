package com.andy.jellywave.analyzer

import com.andy.jellywave.AnalysisCore
import com.andy.jellywave.Feat
import com.andy.jellywave.PcmDecoder
import com.andy.jellywave.Waveform
import java.io.File
import java.security.MessageDigest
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
 * java -jar jellywave-analyzer.jar --songs songs.tsv --cache cache.tsv --out analysis.json [--waves waves.tsv] [--threads N]
 *
 *   songs.tsv      one song per line: id <TAB> durationMs <TAB> version <TAB> path
 *                  (id = the Jellyfin item id; durationMs = 0 if unknown, then it's read from the file;
 *                  version = anything that changes when the file changes)
 *   cache.tsv      results from earlier runs, read and rewritten; unchanged songs aren't measured again
 *   analysis.json  {"version":1,"generated":<unix s>,"songs":{"<id>":[bpm,energy,period,phase],...}}
 *   waves.tsv      optional: also draw each song's waveform (which means decoding all of it), cached here.
 *                  Writes waves-<hash>.bin next to analysis.json: Waveform.BARS bytes per song, and each song's
 *                  entry in analysis.json gets its record number as a 5th value. The JSON names the file in
 *                  "waves", and the name changes whenever the contents do, so a phone with an older
 *                  analysis.json never reads a newer file with the records in different places.
 */

private class Song(val id: String, val durationMs: Long, val version: String, val path: String)
private class Result(val version: String, val feat: Feat)
/** wave = null when the song couldn't be drawn. */
private class WaveResult(val version: String, val wave: ByteArray?)

/** Bumped whenever the waveform math changes, so waveforms are drawn again. */
private const val WAVE_VERSION = 1

fun main(args: Array<String>) {
    val opts = args.toList().chunked(2).filter { it.size == 2 && it[0].startsWith("--") }.associate { it[0].removePrefix("--") to it[1] }
    val songsFile = opts["songs"]?.let(::File)
    val cacheFile = opts["cache"]?.let(::File)
    val outFile = opts["out"]?.let(::File)
    val wavesFile = opts["waves"]?.let(::File)
    if (songsFile == null || cacheFile == null || outFile == null) {
        System.err.println("usage: java -jar jellywave-analyzer.jar --songs songs.tsv --cache cache.tsv --out analysis.json [--threads N] [--ffmpeg PATH] [--ffprobe PATH]")
        exitProcess(2)
    }
    val threads = opts["threads"]?.toIntOrNull() ?: Runtime.getRuntime().availableProcessors().coerceAtMost(8)
    val tools = Ffmpeg(opts["ffmpeg"] ?: "ffmpeg", opts["ffprobe"] ?: "ffprobe")

    // Results from older analysis math count as changed, so they're measured again.
    val songs = readSongs(songsFile).map { Song(it.id, it.durationMs, "${AnalysisCore.VERSION}:${it.version}", it.path) }
    val cache = readCache(cacheFile)
    val waves = if (wavesFile != null) readWaves(wavesFile) else ConcurrentHashMap()
    fun waveVersion(s: Song) = "w$WAVE_VERSION:${s.version}"
    fun needsMeasure(s: Song) = cache[s.id]?.version != s.version
    fun needsWave(s: Song) = wavesFile != null && waves[s.id]?.version != waveVersion(s)
    val todo = songs.filter { needsMeasure(it) || needsWave(it) }
    println("${songs.size} songs, ${todo.size} to measure, $threads at a time")

    val started = System.currentTimeMillis()
    val done = AtomicInteger()
    val pool = Executors.newFixedThreadPool(threads)
    for (s in todo) {
        pool.execute {
            val src = try { tools.source(s.path) } catch (e: Throwable) { null }
            val dur = if (s.durationMs > 0) s.durationMs else src?.durationMs ?: 0L
            if (needsMeasure(s)) {
                val f = try {
                    if (src != null && dur > 0) AnalysisCore.analyze(dur, src.decoder) else null
                } catch (e: Throwable) {
                    null
                }
                cache[s.id] = Result(s.version, f ?: Feat(0, -1f))
            }
            if (needsWave(s)) {
                // Mono at 11 kHz is plenty for 140 bars and much quicker than the full-quality decode.
                val w = try {
                    if (src != null && dur > 0) Waveform.compute(dur, src.lite) else null
                } catch (e: Throwable) {
                    null
                }
                waves[s.id] = WaveResult(waveVersion(s), w?.let(Waveform::toBytes))
            }
            val n = done.incrementAndGet()
            if (n % 250 == 0 || n == todo.size) {
                val secs = (System.currentTimeMillis() - started) / 1000.0
                println(String.format(Locale.ROOT, "  %d/%d measured (%.1f songs/s)", n, todo.size, n / secs.coerceAtLeast(0.001)))
            }
            if (n % 1000 == 0) synchronized(cacheFile) {
                writeCache(cacheFile, songs, cache)
                if (wavesFile != null) writeWaves(wavesFile, songs, waves)
            }
        }
    }
    pool.shutdown()
    pool.awaitTermination(7, TimeUnit.DAYS)

    synchronized(cacheFile) {
        writeCache(cacheFile, songs, cache)
        if (wavesFile != null) writeWaves(wavesFile, songs, waves)
    }
    val ok = writeJson(outFile, songs, cache, if (wavesFile != null) waves else null)
    println("$ok of ${songs.size} songs measured, wrote ${outFile.path}")
}

private fun readWaves(f: File): ConcurrentHashMap<String, WaveResult> {
    val m = ConcurrentHashMap<String, WaveResult>()
    if (!f.exists()) return m
    f.forEachLine { line ->
        val p = line.split('\t')
        if (p.size >= 3) {
            val hex = p[2]
            val w = if (hex.length == Waveform.BARS * 2) ByteArray(Waveform.BARS) { hex.substring(it * 2, it * 2 + 2).toInt(16).toByte() } else null
            m[p[0]] = WaveResult(p[1], w)
        }
    }
    return m
}

private fun writeWaves(f: File, songs: List<Song>, waves: Map<String, WaveResult>) {
    val tmp = File(f.path + ".tmp")
    tmp.bufferedWriter().use { w ->
        for (s in songs) {
            val r = waves[s.id] ?: continue
            w.write(s.id); w.write('\t'.code); w.write(r.version); w.write('\t'.code)
            if (r.wave == null) w.write("-") else for (b in r.wave) w.write(String.format(Locale.ROOT, "%02x", b.toInt() and 0xff))
            w.write('\n'.code)
        }
    }
    if (!tmp.renameTo(f)) throw IllegalStateException("couldn't write ${f.path}")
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
private fun writeJson(f: File, songs: List<Song>, cache: Map<String, Result>, waves: Map<String, WaveResult>?): Int {
    var ok = 0
    val records = java.io.ByteArrayOutputStream()
    var nWaves = 0
    val entries = StringBuilder()
    for (s in songs.sortedBy { it.id }) {
        val x = cache[s.id]?.feat ?: continue
        if (x.energy < 0f) continue
        if (ok > 0) entries.append(',')
        entries.append(String.format(Locale.ROOT, "\"%s\":[%d,%.4f,%.3f,%.1f", s.id, x.bpm, x.energy, x.period, x.phase))
        val w = waves?.get(s.id)?.wave
        if (w != null) {
            records.write(w)
            entries.append(',').append(nWaves++)
        }
        entries.append(']')
        ok++
    }
    val sb = StringBuilder()
    sb.append("{\"version\":1,\"algorithm\":").append(AnalysisCore.VERSION)
        .append(",\"generated\":").append(System.currentTimeMillis() / 1000)
    if (waves != null && nWaves > 0) {
        val bytes = records.toByteArray()
        val hash = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { String.format(Locale.ROOT, "%02x", it.toInt() and 0xff) }.take(16)
        val name = "waves-$hash.bin"
        val wf = File(f.absoluteFile.parentFile, name)
        if (!wf.exists()) {
            val tmp = File(wf.path + ".tmp")
            tmp.writeBytes(bytes)
            if (!tmp.renameTo(wf)) throw IllegalStateException("couldn't write ${wf.path}")
        }
        // Old waves files are left for the caller to tidy up.
        sb.append(",\"waves\":\"").append(name).append("\",\"bars\":").append(Waveform.BARS)
        println("$nWaves waveforms, wrote ${wf.path}")
    }
    sb.append(",\"songs\":{").append(entries).append("}}\n")
    val tmp = File(f.path + ".tmp")
    tmp.writeText(sb.toString())
    if (!tmp.renameTo(f)) throw IllegalStateException("couldn't write ${f.path}")
    return ok
}

/** Decodes with ffmpeg, the way the phone decodes with MediaCodec: native sample rate and channels, 16-bit. */
private class Ffmpeg(private val ffmpeg: String, private val ffprobe: String) {
    /** decoder = the file's own sample rate and channels, like the phone; lite = mono 11 kHz, for waveforms. */
    class Source(val durationMs: Long, val decoder: PcmDecoder, val lite: PcmDecoder)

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
        return Source(
            dur,
            { startUs, maxUs, onChunk -> if (sr <= 0 || ch <= 0) false else decode(path, sr, ch, startUs, maxUs, onChunk) },
            { startUs, maxUs, onChunk -> if (sr <= 0 || ch <= 0) false else decode(path, 11025, 1, startUs, maxUs, onChunk) },
        )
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
