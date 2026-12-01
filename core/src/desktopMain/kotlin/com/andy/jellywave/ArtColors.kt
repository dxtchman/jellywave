package com.andy.jellywave

import androidx.compose.ui.graphics.toComposeImageBitmap
import okhttp3.Request
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.Color
import org.jetbrains.skia.Image
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Surface

/**
 * A cover's vivid color (what Android's Palette picks: its vibrant swatch), for the player's background, and its
 * other strong colors (for the waveform's second color).
 */
object ArtColors {
    private val cache = HashMap<String, Pair<Int, List<Int>>>()
    /** Each cover's song colors (SongGradient), worked out with its others and kept under the same lock. */
    private val songCache = HashMap<String, IntArray>()

    /** The song's three colors from its cover, for the waveform, the cover's ring and the play button. */
    suspend fun song(url: String): IntArray? {
        synchronized(cache) { songCache[url]?.let { return it } }
        colors(url)
        return synchronized(cache) { songCache[url] }
    }

    suspend fun vibrant(url: String): Int? = colors(url)?.first

    /** The cover's vivid color, and its other strong colors, most striking first. */
    suspend fun colors(url: String): Pair<Int, List<Int>>? {
        synchronized(cache) { cache[url]?.let { return it } }
        // Several parts of the window ask for the same cover at once: one of them works it out, the rest wait for it.
        val lock = synchronized(working) { working.getOrPut(url) { kotlinx.coroutines.sync.Mutex() } }
        lock.lock()
        try {
            synchronized(cache) { cache[url]?.let { return it } }
            return load(url)
        } finally {
            lock.unlock()
            synchronized(working) { working.remove(url) }
        }
    }

    private val working = HashMap<String, kotlinx.coroutines.sync.Mutex>()

    /** The cover picture (the request doesn't make the web version's page wait). */
    private suspend fun image(url: String): Image? = runCatching {
        Server.http.newCall(Request.Builder().url(url).build()).await().use { r -> r.body?.bytes()?.let { Image.makeFromEncoded(it) } }
    }.getOrNull()

    private suspend fun load(url: String): Pair<Int, List<Int>>? {
        val img = image(url) ?: return null
        // The song's colors are wanted even for a cover with no colors of its own (black and white).
        val song = runCatching { SongGradient.of(pixels(img, 48)) }.getOrNull()
        val c = ranked(img)
        synchronized(cache) {
            if (cache.size > 300 || songCache.size > 300) { cache.clear(); songCache.clear() }
            if (c != null) cache[url] = c
            if (song != null) songCache[url] = song
        }
        return c
    }

    private val blurCache = HashMap<String, androidx.compose.ui.graphics.ImageBitmap>()

    /** The cover blurred heavily (once, small), for the player's background. */
    suspend fun blurred(url: String): androidx.compose.ui.graphics.ImageBitmap? {
        synchronized(blurCache) { blurCache[url]?.let { return it } }
        val img = image(url) ?: return null
        val n = 96
        val surf = Surface.makeRasterN32Premul(n, n)
        val paint = org.jetbrains.skia.Paint().apply { imageFilter = org.jetbrains.skia.ImageFilter.makeBlur(7f, 7f, org.jetbrains.skia.FilterTileMode.CLAMP) }
        // Drawn a little larger than the picture so the blur doesn't fade at the edges.
        surf.canvas.drawImageRect(img, Rect.makeXYWH(-10f, -10f, n + 20f, n + 20f), paint)
        val out = surf.makeImageSnapshot().toComposeImageBitmap()
        synchronized(blurCache) { if (blurCache.size > 40) blurCache.clear(); blurCache[url] = out }
        return out
    }

    /** The picture shrunk to [n]×[n], as 0xAARRGGBB pixels. */
    private fun pixels(img: Image, n: Int): IntArray {
        val surf = Surface.makeRasterN32Premul(n, n)
        surf.canvas.drawImageRect(img, Rect.makeWH(n.toFloat(), n.toFloat()))
        val bmp = Bitmap().apply { allocN32Pixels(n, n) }
        surf.readPixels(bmp, 0, 0)
        return IntArray(n * n) { bmp.getColor(it % n, it / n) }
    }

    /** The most vivid mid-bright color in the picture, or its average when it has none. */
    fun of(img: Image): Int? = ranked(img)?.first

    /** The most vivid mid-bright color in the picture (or its average when it has none), and the next most vivid. */
    private fun ranked(img: Image): Pair<Int, List<Int>>? = runCatching {
        val n = 32
        val surf = Surface.makeRasterN32Premul(n, n)
        surf.canvas.drawImageRect(img, Rect.makeWH(n.toFloat(), n.toFloat()))
        val bmp = Bitmap().apply { allocN32Pixels(n, n) }
        surf.readPixels(bmp, 0, 0)
        // Bucket colors (4 bits a channel) and score each bucket by how vivid and how common it is.
        val counts = HashMap<Int, IntArray>()
        var r = 0L; var g = 0L; var b = 0L
        for (y in 0 until n) for (x in 0 until n) {
            val c = bmp.getColor(x, y)
            val cr = Color.getR(c); val cg = Color.getG(c); val cb = Color.getB(c)
            r += cr; g += cg; b += cb
            val k = ((cr shr 4) shl 8) or ((cg shr 4) shl 4) or (cb shr 4)
            val e = counts.getOrPut(k) { IntArray(4) }
            e[0]++; e[1] += cr; e[2] += cg; e[3] += cb
        }
        val scored = ArrayList<Pair<Double, Int>>()
        for (e in counts.values) {
            val cr = e[1] / e[0]; val cg = e[2] / e[0]; val cb = e[3] / e[0]
            val max = maxOf(cr, cg, cb); val min = minOf(cr, cg, cb)
            val sat = if (max == 0) 0.0 else (max - min).toDouble() / max
            val lum = (0.299 * cr + 0.587 * cg + 0.114 * cb) / 255
            if (sat < 0.3 || lum < 0.18 || lum > 0.9) continue
            val score = sat * (1 - kotlin.math.abs(lum - 0.55)) * kotlin.math.sqrt(e[0].toDouble())
            scored += score to Color.makeRGB(cr, cg, cb)
        }
        scored.sortByDescending { it.first }
        val best = scored.firstOrNull()?.second ?: Color.makeRGB((r / (n * n)).toInt(), (g / (n * n)).toInt(), (b / (n * n)).toInt())
        // Runners-up worth using: at least a sixth as striking as the best.
        val top = scored.firstOrNull()?.first ?: 0.0
        best to scored.drop(1).filter { it.first >= top / 6 }.take(12).map { it.second }
    }.getOrNull()
}
