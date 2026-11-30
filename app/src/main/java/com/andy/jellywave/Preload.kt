package com.andy.jellywave

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.database.StandaloneDatabaseProvider
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.DefaultDataSource
import androidx.media3.datasource.cache.Cache
import androidx.media3.datasource.cache.CacheDataSource
import androidx.media3.datasource.cache.CacheEvictor
import androidx.media3.datasource.cache.CacheKeyFactory
import androidx.media3.datasource.cache.CacheSpan
import androidx.media3.datasource.cache.CacheWriter
import androidx.media3.datasource.cache.ContentMetadata
import androidx.media3.datasource.cache.SimpleCache
import java.io.File
import java.util.TreeSet
import kotlin.concurrent.thread

/** The cache key for a stream address: the address without the sign-in token, so signing in again keeps the cache. */
object StreamKey {
    private val private = setOf("apikey", "api_key", "deviceid", "userid", "x-plex-token", "x-plex-client-identifier")

    fun of(url: String): String {
        val q = url.indexOf('?')
        if (q < 0) return url
        val kept = url.substring(q + 1).split('&').filter { it.isNotEmpty() && it.substringBefore('=').lowercase() !in private }
        return url.substring(0, q) + if (kept.isEmpty()) "" else "?" + kept.joinToString("&")
    }

    /** Converted streams (anything but the original file) can't safely be resumed from the middle. */
    fun isConverted(url: String) = !url.contains("static=true") && !url.contains("/library/parts/") && !url.contains("format=raw")
}

/**
 * Keeps streamed songs on the phone for a while, and saves the next few songs in the queue ahead of time, so
 * music keeps playing through weak signal, tunnels and dead zones (like Spotify and Finamp). Everything streamed
 * goes through a disk cache; a background worker fills it with whole upcoming songs. The oldest songs are
 * dropped when the cache is full.
 */
@UnstableApi
object Preload {
    private var cache: SimpleCache? = null
    private var upstream: DataSource.Factory? = null
    private val lock = Object()
    private val main = Handler(Looper.getMainLooper())

    /**
     * Server songs saved whole in the cache (played, or saved ahead): with "Keep played music" on they show and
     * play in offline mode, like downloads. Worked out at start, and again for each song as it finishes.
     */
    var kept by mutableStateOf(setOf<String>())
        private set

    /** The address a kept song is saved under (its original file, or the quality it was played at). */
    fun keptUrl(t: Track): String? {
        val c = synchronized(lock) { cache } ?: return null
        return listOf(Server.api.originalUrl(t), Server.api.streamUrl(t)).firstOrNull { complete(c, StreamKey.of(it)) }
    }

    /** Looks through the whole library for kept songs (in the background). */
    fun findKept(ctx: Context) {
        thread(name = "jw-kept", isDaemon = true, priority = Thread.MIN_PRIORITY) {
            val c = runCatching { cache(ctx) }.getOrNull() ?: return@thread
            val out = HashSet<String>()
            for (t in Library.remote.toList()) {
                if (!Server.owns(t)) continue
                val ok = runCatching { listOf(Server.api.originalUrl(t), Server.api.streamUrl(t)).any { complete(c, StreamKey.of(it)) } }.getOrDefault(false)
                if (ok) out += t.key
            }
            main.post { kept = out }
        }
    }

    private fun recheck(key: String) {
        val t = Library.get(key) ?: return
        if (t.source != Source.JELLYFIN || !Server.owns(t)) return
        thread(name = "jw-kept", isDaemon = true) {
            val ok = runCatching { keptUrl(t) != null }.getOrDefault(false)
            main.post { kept = if (ok) kept + key else kept - key }
        }
    }

    /** Keys of upcoming songs that are completely saved, for the UI. */
    var ready by mutableStateOf(setOf<String>())
        private set

    private class Target(val mediaId: String, val url: String) {
        val key = StreamKey.of(url)
    }

    @Volatile private var targets: List<Target> = emptyList()
    /** Songs to have ready although they aren't queued: the first songs of the prepared DJ session. */
    @Volatile private var standby: List<Target> = emptyList()
    @Volatile private var appCtx: Context? = null
    @Volatile private var playingKey: String? = null
    private var lastSong: String? = null
    @Volatile private var writing: Target? = null
    @Volatile private var writer: CacheWriter? = null
    private var worker: Thread? = null

    private val keyFactory = CacheKeyFactory { spec -> spec.key ?: StreamKey.of(spec.uri.toString()) }

    private fun cache(ctx: Context): SimpleCache = synchronized(lock) {
        cache ?: SimpleCache(
            File(ctx.applicationContext.filesDir, "stream-cache"),
            Evictor { Settings.streamCacheMb.coerceAtLeast(64) * 1_048_576L },
            StandaloneDatabaseProvider(ctx.applicationContext),
        ).also { cache = it }
    }

    /**
     * What the player reads through: files and content as usual, streams via the cache. Original files are
     * cached as they play. Converted streams are only read from the cache once they're saved whole (by
     * pre-loading); otherwise they stream as before, because a half-saved conversion can't safely be resumed.
     */
    fun dataSourceFactory(ctx: Context, http: DataSource.Factory): DataSource.Factory {
        upstream = http
        val c = cache(ctx)
        val cached = CacheDataSource.Factory()
            .setCache(c)
            .setUpstreamDataSourceFactory(http)
            .setCacheKeyFactory(keyFactory)
            .setFlags(CacheDataSource.FLAG_IGNORE_CACHE_ON_ERROR)
        val streams = DataSource.Factory {
            PickDataSource(cached.createDataSource(), http.createDataSource()) { uri ->
                val url = uri.toString()
                !StreamKey.isConverted(url) || runCatching { complete(c, StreamKey.of(url)) }.getOrDefault(false)
            }
        }
        return DefaultDataSource.Factory(ctx, streams)
    }

    /** Opens each stream through [cached] or straight from [plain], decided per stream by [useCache]. */
    private class PickDataSource(
        private val cached: DataSource,
        private val plain: DataSource,
        private val useCache: (Uri) -> Boolean,
    ) : DataSource {
        private var current: DataSource? = null

        override fun addTransferListener(transferListener: androidx.media3.datasource.TransferListener) {
            cached.addTransferListener(transferListener)
            plain.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            val d = if (useCache(dataSpec.uri)) cached else plain
            current = d
            return d.open(dataSpec)
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int = current!!.read(buffer, offset, length)
        override fun getUri(): Uri? = current?.uri
        override fun getResponseHeaders(): Map<String, List<String>> = current?.responseHeaders ?: emptyMap()
        override fun close() {
            try {
                current?.close()
            } finally {
                current = null
            }
        }
    }

    /** Bytes the stream cache uses right now. */
    fun usedBytes(): Long = synchronized(lock) { cache?.cacheSpace ?: 0L }

    /** Empties the stream cache (the songs stream again next time). */
    fun clear() {
        cancelWriter()
        val c = synchronized(lock) { cache } ?: return
        thread(name = "jw-cache-clear", isDaemon = true) {
            runCatching { c.keys.toList().forEach { c.removeResource(it) } }
            main.post { ready = emptySet() }
        }
    }

    private fun complete(c: Cache, key: String): Boolean {
        val len = ContentMetadata.getContentLength(c.getContentMetadata(key))
        return len != C.LENGTH_UNSET.toLong() && c.isCached(key, 0, len)
    }

    /**
     * Call on the main thread whenever the queue or the current song changes: works out the next songs
     * to save and hands them to the worker.
     */
    /**
     * Pre-loads songs that aren't in the queue yet (the prepared DJ session's first songs), after the queue's own.
     * Works once the player has started at least once this run (it sets up the cache).
     */
    fun standby(tracks: List<Track>) {
        val list = tracks.mapNotNull { t -> Library.mediaItemFor(t.key)?.localConfiguration?.uri?.toString()?.takeIf { it.startsWith("http") }?.let { Target(t.key, it) } }
        standby = list
        val ctx = appCtx ?: return
        if (list.isNotEmpty() && !Settings.offline && (Settings.preloadOnMobile || !Server.onMeteredNetwork())) start(ctx)
    }

    fun update(ctx: Context, player: Player) {
        player.currentMediaItem?.mediaId?.let { now ->
            val before = lastSong
            lastSong = now
            if (before != null && before != now) recheck(before)
        }
        appCtx = ctx.applicationContext
        val count = Settings.preloadCount
        val allowed = count > 0 && !Settings.offline && !Engine.casting &&
            (Settings.preloadOnMobile || !Server.onMeteredNetwork())
        val cur = player.currentMediaItemIndex
        playingKey = player.currentMediaItem?.localConfiguration?.uri?.toString()?.let(StreamKey::of)
        val next = ArrayList<Target>()
        if (allowed && cur != C.INDEX_UNSET) {
            val tl = player.currentTimeline
            val repeat = if (player.repeatMode == Player.REPEAT_MODE_ONE) Player.REPEAT_MODE_OFF else player.repeatMode
            var i = cur
            val seen = HashSet<Int>()
            while (next.size < count && !tl.isEmpty) {
                i = tl.getNextWindowIndex(i, repeat, player.shuffleModeEnabled)
                if (i == C.INDEX_UNSET || i == cur || !seen.add(i)) break
                val item = player.getMediaItemAt(i)
                val url = item.localConfiguration?.uri?.toString() ?: continue
                if (url.startsWith("http")) next += Target(item.mediaId, url)
            }
        }
        targets = next
        // Stop saving a song that left the list, or that is now playing (the player reads it itself).
        val w = writing
        if (w != null && (w.key == playingKey || (next.none { it.key == w.key } && standby.none { it.key == w.key }))) cancelWriter()
        if (next.isNotEmpty()) start(ctx)
        refreshReady()
    }

    private fun cancelWriter() {
        writer?.cancel()
    }

    private fun refreshReady() {
        val c = synchronized(lock) { cache } ?: return
        val now = targets.filter { runCatching { complete(c, it.key) }.getOrDefault(false) }.map { it.mediaId }.toSet()
        if (now != ready) main.post { ready = now }
    }

    private fun start(ctx: Context) = synchronized(lock) {
        if (worker?.isAlive == true) {
            lock.notifyAll()
            return
        }
        val c = cache(ctx)
        worker = thread(name = "jw-preload", isDaemon = true, priority = Thread.MIN_PRIORITY) { work(c) }
    }

    private fun work(c: Cache) {
        val up = upstream ?: return
        val source = CacheDataSource.Factory()
            .setCache(c)
            .setUpstreamDataSourceFactory(up)
            .setCacheKeyFactory(keyFactory)
            .createDataSource()
        var idleRounds = 0
        while (idleRounds < 2) {
            val t = (targets + standby).firstOrNull { it.key != playingKey && !runCatching { complete(c, it.key) }.getOrDefault(true) }
            if (t == null) {
                refreshReady()
                // Nothing to do: wait a while for more songs, then let the thread end.
                synchronized(lock) { lock.wait(60_000) }
                idleRounds++
                continue
            }
            idleRounds = 0
            if (!Server.online()) {
                synchronized(lock) { lock.wait(15_000) }
                continue
            }
            val w = CacheWriter(source, DataSpec.Builder().setUri(Uri.parse(t.url)).setKey(t.key).build(), null, null)
            writing = t
            writer = w
            val ok = try {
                w.cache()
                true
            } catch (e: Exception) {
                false
            } finally {
                writer = null
                writing = null
            }
            // A converted stream stopped halfway can't be picked up from the middle later, so start it over.
            if (!ok && StreamKey.isConverted(t.url)) runCatching { c.removeResource(t.key) }
            refreshReady()
            if (!ok && (targets + standby).any { it.key == t.key } && t.key != playingKey) {
                // Network trouble: wait before trying again.
                synchronized(lock) { lock.wait(10_000) }
            }
        }
        synchronized(lock) { if (worker == Thread.currentThread()) worker = null }
    }

    /** Least-recently-used, with the size read from settings each time so changing it works right away. */
    private class Evictor(private val maxBytes: () -> Long) : CacheEvictor {
        private val spans = TreeSet<CacheSpan> { a, b ->
            if (a.lastTouchTimestamp != b.lastTouchTimestamp) a.lastTouchTimestamp.compareTo(b.lastTouchTimestamp) else a.compareTo(b)
        }
        private var size = 0L

        override fun requiresCacheSpanTouches() = true
        override fun onCacheInitialized() {}
        override fun onStartFile(cache: Cache, key: String, position: Long, length: Long) {
            if (length != C.LENGTH_UNSET.toLong()) trim(cache, length)
        }
        override fun onSpanAdded(cache: Cache, span: CacheSpan) {
            spans.add(span)
            size += span.length
            trim(cache, 0)
        }
        override fun onSpanRemoved(cache: Cache, span: CacheSpan) {
            spans.remove(span)
            size -= span.length
        }
        override fun onSpanTouched(cache: Cache, oldSpan: CacheSpan, newSpan: CacheSpan) {
            onSpanRemoved(cache, oldSpan)
            onSpanAdded(cache, newSpan)
        }
        private fun trim(cache: Cache, needed: Long) {
            while (size + needed > maxBytes() && spans.isNotEmpty()) cache.removeSpan(spans.first())
        }
    }
}
