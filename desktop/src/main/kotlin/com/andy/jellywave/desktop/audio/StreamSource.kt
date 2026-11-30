package com.andy.jellywave.desktop.audio

import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.util.TreeMap
import java.util.concurrent.TimeUnit

/**
 * A song on the server, read through a file on this computer. The app downloads it itself (kept-open connections,
 * the system's TLS) and FFmpeg reads it from here as a seekable stream:
 * - the whole song is downloaded from start to end in the background (a few seconds), so once it's here every jump
 *   is instant;
 * - a read past what's downloaded yet (a jump, or FFmpeg looking for the spot) is fetched at once on a second
 *   connection, in small pieces, without stopping the background download.
 * FFmpeg never opens the network itself: its own HTTPS reconnects took seconds for every jump, and could crash.
 *
 * [fillAll]: download the whole song (playback). Otherwise only the parts that are read (measuring a song).
 */
class StreamSource private constructor(
    private val url: String,
    private val headers: Map<String, String>,
    /** The file's size in bytes. */
    val length: Long,
    private val fillAll: Boolean,
    first: Response,
) : InputStream() {
    private val file = File.createTempFile("song", ".part", dir).apply { deleteOnExit() }
    private val raf = RandomAccessFile(file, "rw")
    private val ch: FileChannel = raf.channel
    private val lock = Object()
    /** What's downloaded: start -> end (exclusive), merged. */
    private val have = TreeMap<Long, Long>()
    /** Where the reader is (InputStream position). */
    private var pos = 0L
    /** A place the reader needs that nothing is fetching: the jump fetcher goes there next. */
    private var want: Long? = null
    /** Where each download is writing now and where its request ends; -1 when idle. */
    private var fillPos = 0L
    private var fillEnd = length
    private var jumpPos = -1L
    private var jumpEnd = -1L
    private val responses = HashSet<Response>()
    @Volatile private var closed = false
    @Volatile private var failed: String? = null
    /** The server sends parts of the file (range requests); when it doesn't, it can only be read from the start. */
    @Volatile private var ranges = true
    private val started = System.nanoTime()

    init {
        Thread({ fill(first) }, "jw-fetch").apply { isDaemon = true; start() }
        Thread({ jumps() }, "jw-fetch-jump").apply { isDaemon = true; start() }
    }

    // ------------------------------------------------------------------ downloading

    /** The background download: the song from start to end, around whatever is already here. */
    private fun fill(first: Response) {
        var next: Response? = first
        var errors = 0
        while (!closed) {
            var from = 0L
            val r = next ?: run {
                val (start, end) = synchronized(lock) {
                    val gap = firstGap() ?: run { fillPos = -1; return }
                    val s = if (ranges) gap else 0L
                    val e = if (ranges) have.higherKey(s) ?: length else length
                    fillPos = s; fillEnd = e
                    s to e
                }
                from = start
                try {
                    client.newCall(request(start, end - 1)).execute()
                } catch (e: IOException) {
                    if (closed) return
                    if (++errors > 8) { fail(e); return }
                    Thread.sleep(300L * errors)
                    null
                }
            } ?: continue
            next = null
            if (!r.isSuccessful) {
                r.close()
                if (++errors > 8) { fail(IOException("HTTP ${r.code}")); return }
                Thread.sleep(300L * errors)
                continue
            }
            // The server ignored the range and sent the whole file: from now on it's read from the start, in order.
            if (from > 0 && r.code != 206) { ranges = false; from = 0; synchronized(lock) { fillEnd = length } }
            val done = copy(r, from, isFill = true)
            if (done) errors = 0 else if (!closed) {
                if (++errors > 8) { fail(IOException("download failed")); return }
                Thread.sleep(300L * errors)
            }
            // Measuring only: stop once the reader has gone somewhere else.
            if (!fillAll && ranges && synchronized(lock) { want != null || jumpPos >= 0 }) { synchronized(lock) { fillPos = -1 }; return }
            if (LOG && synchronized(lock) { firstGap() == null }) {
                System.err.println("[fetch] whole song here: ${length / 1024} KB in ${(System.nanoTime() - started) / 1_000_000} ms")
            }
        }
    }

    /** Fetches what the reader needs right now, in pieces that grow while it reads on in order. */
    private fun jumps() {
        var lastEnd = -1L
        var piece = FIRST_PIECE
        var errors = 0
        while (!closed) {
            val (start, end) = synchronized(lock) {
                var w: Long? = null
                while (!closed) {
                    w = want?.takeIf { ranges }
                    if (w != null) break
                    lock.wait(200)
                }
                val w0 = w ?: return
                want = null
                if (covered(w0)) return@synchronized null
                val onward = w0 == lastEnd
                piece = if (onward) minOf(piece * 4, MAX_PIECE) else FIRST_PIECE
                // A new spot: start a little before it too (FFmpeg looking for its place reads around it).
                val s = if (onward) w0 else maxOf(w0 - BEFORE, have.floorEntry(w0)?.value ?: 0L, 0L)
                val e = minOf(w0 + piece, have.higherKey(w0) ?: length, length)
                jumpPos = s; jumpEnd = e
                s to e
            } ?: continue
            val t0 = System.nanoTime()
            val r = try {
                client.newCall(request(start, end - 1)).execute()
            } catch (e: IOException) {
                if (closed) return
                synchronized(lock) { jumpPos = -1; if (want == null) want = start }
                if (++errors > 8) { fail(e); return }
                Thread.sleep(200L * errors)
                continue
            }
            if (LOG && piece == FIRST_PIECE) System.err.println("[fetch] jump to ${start / 1024} KB: answered in ${(System.nanoTime() - t0) / 1_000_000} ms")
            if (!r.isSuccessful || r.code != 206) {
                r.close()
                synchronized(lock) { jumpPos = -1 }
                // A server that ignores ranges: everything comes from the background download instead.
                if (r.isSuccessful) { ranges = false; synchronized(lock) { lock.notifyAll() }; continue }
                if (++errors > 8) { fail(IOException("HTTP ${r.code}")); return }
                synchronized(lock) { if (want == null) want = start }
                Thread.sleep(200L * errors)
                continue
            }
            if (copy(r, start, isFill = false)) { errors = 0; lastEnd = end } else lastEnd = -1
            synchronized(lock) { jumpPos = -1; lock.notifyAll() }
        }
    }

    /** Writes a response's body into the file from [from]. True when it was read to the end (its connection is kept). */
    private fun copy(r: Response, from: Long, isFill: Boolean): Boolean {
        synchronized(lock) { responses += r }
        var p = from
        try {
            val src = r.body!!.source()
            val buf = ByteArray(64 * 1024)
            while (!closed) {
                val n = src.read(buf)
                if (n < 0) return true
                val bb = ByteBuffer.wrap(buf, 0, n)
                var at = p
                while (bb.hasRemaining()) at += ch.write(bb, at)
                val stop = synchronized(lock) {
                    add(p, p + n)
                    p += n
                    if (isFill) fillPos = p else jumpPos = p
                    lock.notifyAll()
                    // The background download ran into a part that's already here: go round it. (Measuring a song:
                    // it stops once the reader has jumped elsewhere.)
                    isFill && ranges && (p < fillEnd && covered(p) || !fillAll && (want != null || jumpPos >= 0))
                }
                if (stop) return false
            }
            return false
        } catch (e: IOException) {
            return false
        } finally {
            runCatching { r.close() }
            synchronized(lock) { responses -= r }
        }
    }

    private fun firstGap(): Long? {
        var p = 0L
        for ((s, e) in have) {
            if (s > p) return p
            p = maxOf(p, e)
        }
        return if (p < length) p else null
    }

    private fun covered(p: Long): Boolean = coveredEnd(p) > p

    /** The end of the downloaded part [p] is in, or -1. */
    private fun coveredEnd(p: Long): Long {
        val e = have.floorEntry(p) ?: return -1
        return if (e.value > p) e.value else -1
    }

    private fun add(s: Long, e: Long) {
        var start = s
        var end = e
        have.floorEntry(start)?.let { if (it.value >= start) { start = it.key; end = maxOf(end, it.value) } }
        while (true) {
            val nx = have.ceilingEntry(start) ?: break
            if (nx.key > end) break
            end = maxOf(end, nx.value)
            have.remove(nx.key)
        }
        have[start] = end
    }

    /** A download is about to write [p]. */
    private fun coming(p: Long): Boolean =
        (fillPos >= 0 && (!ranges || p >= fillPos && p < minOf(fillEnd, fillPos + AHEAD))) ||
            (jumpPos >= 0 && p >= jumpPos && p < jumpEnd)

    private fun fail(e: Exception) {
        synchronized(lock) { failed = e.message ?: e.toString(); lock.notifyAll() }
    }

    // ------------------------------------------------------------------ reading (FFmpeg)

    override fun read(): Int {
        val b = ByteArray(1)
        return if (read(b, 0, 1) == 1) b[0].toInt() and 0xFF else -1
    }

    override fun read(b: ByteArray, off: Int, len: Int): Int {
        if (len == 0) return 0
        val start: Long
        val n: Int
        synchronized(lock) {
            if (pos >= length) return -1
            while (true) {
                if (closed) return -1
                val end = coveredEnd(pos)
                if (end > pos) { n = minOf(len.toLong(), end - pos).toInt(); break }
                failed?.let { throw IOException(it) }
                // Not here yet: wait if a download is about to reach it, otherwise fetch it now.
                if (!coming(pos) && want != pos) {
                    want = pos
                    // Without range requests, the background download has to start over to get it.
                    lock.notifyAll()
                }
                lock.wait(20)
            }
            start = pos
            pos += n
        }
        val bb = ByteBuffer.wrap(b, off, n)
        var p = start
        while (bb.hasRemaining()) {
            val r = ch.read(bb, p)
            if (r < 0) break
            p += r
        }
        return n
    }

    override fun skip(n: Long): Long = synchronized(lock) {
        val s = minOf(n, length - pos).coerceAtLeast(0)
        pos += s
        s
    }

    override fun available(): Int = synchronized(lock) { (coveredEnd(pos) - pos).coerceIn(0, Int.MAX_VALUE.toLong()).toInt() }

    // FFmpeg's seeking (through JavaCV) goes back to the mark at the start and skips forward.
    override fun markSupported() = true
    override fun mark(readlimit: Int) {}
    override fun reset() { synchronized(lock) { pos = 0 } }

    /** Whether every byte of the song is here. */
    val complete: Boolean get() = length > 0 && synchronized(lock) { firstGap() == null }

    /** Moves the whole song to [dest] (instead of deleting it on close). False when it isn't all here. */
    fun keepTo(dest: File): Boolean {
        if (!complete) return false
        runCatching { ch.force(false) }
        val tmp = File(dest.path + ".tmp")
        val ok = runCatching { file.copyTo(tmp, overwrite = true); tmp.renameTo(dest) }.getOrDefault(false)
        if (!ok) tmp.delete()
        return ok
    }

    override fun close() {
        if (closed) return
        closed = true
        synchronized(lock) {
            responses.forEach { runCatching { it.close() } }
            lock.notifyAll()
        }
        runCatching { raf.close() }
        file.delete()
    }

    override fun toString() = "jellywave-stream"

    private fun request(from: Long, to: Long?): Request = request(url, headers, from, to)

    companion object {
        private val LOG = System.getenv("JELLYWAVE_DEBUG") != null
        /** How far ahead of the background download a read may be and still just wait for it. */
        private const val AHEAD = 512 * 1024L
        /** A jump's first piece (enough for FFmpeg to find its place), growing while it's read on in order. */
        private const val FIRST_PIECE = 192 * 1024L
        private const val BEFORE = 64 * 1024L
        private const val MAX_PIECE = 4L * 1024 * 1024

        private val client = OkHttpClient.Builder()
            // One connection per download: over HTTP/2 a jump's small answer queued behind megabytes of the
            // background download on the same connection (seconds late).
            .protocols(listOf(okhttp3.Protocol.HTTP_1_1))
            .connectTimeout(15, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .build()

        private val dir: File by lazy {
            File(System.getProperty("java.io.tmpdir"), "jellywave-stream-" + System.getProperty("user.name")).apply {
                mkdirs()
                // Left over from a run that didn't close cleanly.
                listFiles()?.filter { System.currentTimeMillis() - it.lastModified() > 6 * 3600_000L }?.forEach { it.delete() }
            }
        }

        private fun request(url: String, headers: Map<String, String>, from: Long, to: Long?): Request =
            Request.Builder().url(url).apply {
                for ((k, v) in headers) header(k, v)
                header("User-Agent", "Sonicwave/0.3")
                header("Accept-Encoding", "identity")
                header("Range", "bytes=$from-" + (to?.toString() ?: ""))
            }.build()

        /**
         * Opens [url] this way, or returns null when it can't be (not http, no known size: a live transcode), and
         * FFmpeg should read it directly as before.
         */
        fun open(url: String, headers: Map<String, String>, fillAll: Boolean): StreamSource? {
            if (!url.startsWith("http://") && !url.startsWith("https://")) return null
            val r = runCatching { client.newCall(request(url, headers, 0, null)).execute() }.getOrNull() ?: return null
            val total = when {
                !r.isSuccessful -> null
                r.code == 206 -> r.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull()
                else -> r.body?.contentLength()?.takeIf { it > 0 }
            }
            if (total == null || total <= 0) { r.close(); return null }
            return runCatching { StreamSource(url, headers, total, fillAll, r) }.getOrElse { r.close(); null }
        }
    }
}
