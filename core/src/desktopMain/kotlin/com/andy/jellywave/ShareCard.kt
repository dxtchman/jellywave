package com.andy.jellywave

import android.content.Context
import okhttp3.Request
import org.jetbrains.skia.Bitmap as SkBitmap
import org.jetbrains.skia.Canvas
import org.jetbrains.skia.FilterTileMode
import org.jetbrains.skia.ImageFilter
import org.jetbrains.skia.PaintMode
import org.jetbrains.skia.SamplingMode
import org.jetbrains.skia.Color
import org.jetbrains.skia.EncodedImageFormat
import org.jetbrains.skia.FontMgr
import org.jetbrains.skia.FontStyle
import org.jetbrains.skia.GradientStyle
import org.jetbrains.skia.Image
import org.jetbrains.skia.Paint
import org.jetbrains.skia.RRect
import org.jetbrains.skia.Rect
import org.jetbrains.skia.Shader
import org.jetbrains.skia.Surface
import org.jetbrains.skia.paragraph.FontCollection
import org.jetbrains.skia.paragraph.Paragraph
import org.jetbrains.skia.paragraph.ParagraphBuilder
import org.jetbrains.skia.paragraph.ParagraphStyle
import org.jetbrains.skia.paragraph.TextStyle
import java.awt.Toolkit
import java.awt.datatransfer.DataFlavor
import java.awt.datatransfer.StringSelection
import java.awt.datatransfer.Transferable
import java.io.File
import javax.imageio.ImageIO

/** A picture made for sharing (desktop: drawn with Skia). */
typealias Bitmap = Image

/** Picture cards to share: lyric cards (like Spotify's) and Wrapped story cards. Drawn the same as on the phone. */
object ShareCard {
    private const val W = 1080
    private val fonts = FontCollection().apply { setDefaultFontManager(FontMgr.default) }

    /** The song's cover as a picture, or null. */
    suspend fun cover(ctx: Context, t: Track): Bitmap? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        val url = Library.artModel(t.art, 600)?.toString() ?: return@withContext null
        runCatching {
            Server.http.newCall(Request.Builder().url(url).build()).execute().use { r -> r.body?.bytes()?.let { Image.makeFromEncoded(it) } }
        }.getOrNull()
    }

    private fun para(text: String, size: Float, color: Int, bold: Boolean, width: Int): Paragraph {
        val ts = TextStyle().setFontSize(size).setColor(color).setFontFamilies(arrayOf("Inter", "Roboto", "Helvetica Neue", "Segoe UI", "DejaVu Sans", "sans-serif"))
        if (bold) ts.fontStyle = FontStyle.BOLD
        val style = ParagraphStyle().apply { textStyle = ts }
        return ParagraphBuilder(style, fonts).pushStyle(ts).addText(text).popStyle().build().apply { layout(width.toFloat()) }
    }

    private fun line(text: String, size: Float, color: Int, bold: Boolean, width: Int): Paragraph {
        val ts = TextStyle().setFontSize(size).setColor(color).setFontFamilies(arrayOf("Inter", "Roboto", "Helvetica Neue", "Segoe UI", "DejaVu Sans", "sans-serif"))
        if (bold) ts.fontStyle = FontStyle.BOLD
        val style = ParagraphStyle().apply { textStyle = ts; maxLinesCount = 1; ellipsis = "…" }
        return ParagraphBuilder(style, fonts).pushStyle(ts).addText(text).popStyle().build().apply { layout(width.toFloat()) }
    }

    /** A dark, vivid color from the cover (what Android's Palette gives), for the card's background. */
    private fun coverColor(cover: Image): Int {
        val bmp = SkBitmap()
        bmp.allocN32Pixels(24, 24)
        val surf = Surface.makeRasterN32Premul(24, 24)
        surf.canvas.drawImageRect(cover, Rect.makeWH(24f, 24f))
        surf.readPixels(bmp, 0, 0)
        var best = 0
        var bestScore = -1.0
        var r = 0L; var g = 0L; var b = 0L
        for (y in 0 until 24) for (x in 0 until 24) {
            val c = bmp.getColor(x, y)
            val cr = Color.getR(c); val cg = Color.getG(c); val cb = Color.getB(c)
            r += cr; g += cg; b += cb
            val max = maxOf(cr, cg, cb); val min = minOf(cr, cg, cb)
            val sat = if (max == 0) 0.0 else (max - min).toDouble() / max
            val lum = (0.299 * cr + 0.587 * cg + 0.114 * cb) / 255
            val score = sat * (1 - kotlin.math.abs(lum - 0.35))
            if (score > bestScore) { bestScore = score; best = c }
        }
        val base = if (bestScore > 0.25) best else Color.makeRGB((r / 576).toInt(), (g / 576).toInt(), (b / 576).toInt())
        // Darken it so white text reads on it.
        val k = 0.55
        return Color.makeRGB((Color.getR(base) * k).toInt(), (Color.getG(base) * k).toInt(), (Color.getB(base) * k).toInt())
    }

    private fun luminance(c: Int) = (0.299 * Color.getR(c) + 0.587 * Color.getG(c) + 0.114 * Color.getB(c)) / 255

    /** A lyric card: the cover's color, the lines in big bold type, the song and artist with a small cover. */
    fun lyrics(lines: List<String>, title: String, artist: String, cover: Bitmap?): Bitmap {
        val bg = cover?.let { coverColor(it) } ?: 0xFF3B1E6E.toInt()
        val fg = if (luminance(bg) > 0.6) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
        val pad = 90
        val body = para(lines.joinToString("\n"), if (lines.joinToString("").length > 160) 58f else 72f, fg, true, W - pad * 2)
        val header = 150
        val h = (pad + header + 50 + body.height.toInt() + 120 + pad).coerceAtLeast(W)
        val surf = Surface.makeRasterN32Premul(W, h)
        val c = surf.canvas
        c.clear(bg)
        // A soft glow from the corner so the card isn't flat.
        c.drawRect(Rect.makeWH(W.toFloat(), h.toFloat()), Paint().apply {
            shader = Shader.makeLinearGradient(0f, 0f, W.toFloat(), h.toFloat(), intArrayOf(0x33FFFFFF, 0x00FFFFFF), null, GradientStyle.DEFAULT)
        })
        if (cover != null) {
            val dst = Rect.makeXYWH(pad.toFloat(), pad.toFloat(), header.toFloat(), header.toFloat())
            c.save()
            c.clipRRect(RRect.makeXYWH(dst.left, dst.top, dst.width, dst.height, 18f), true)
            c.drawImageRect(cover, dst)
            c.restore()
        }
        val tx = (if (cover != null) pad + header + 36 else pad).toFloat()
        val avail = (W - pad - tx).toInt()
        line(title, 44f, fg, true, avail).paint(c, tx, pad + 18f)
        line(artist, 38f, (fg and 0x00FFFFFF) or (190 shl 24), false, avail).paint(c, tx, pad + 76f)
        body.paint(c, pad.toFloat(), (pad + header + 50).toFloat())
        line("Sonicwave", 32f, (fg and 0x00FFFFFF) or (160 shl 24), true, 600).paint(c, pad.toFloat(), (h - pad - 26).toFloat())
        return surf.makeImageSnapshot()
    }

    /** The looks a song card can be shared in (Share in the player lets you pick). */
    data class SongStyle(val id: String, val name: String, val height: Int)

    val songStyles = listOf(
        SongStyle("record", "Record", 1350),
        SongStyle("square", "Square", 1350),
        SongStyle("story", "Story", 1920),
        SongStyle("frosted", "Frosted", 1350),
    )

    /**
     * A song card to share what's playing, in one of [songStyles]: "square" (the cover big on its own colors),
     * "record" (the cover printed on a vinyl record), "frosted" (the cover blurred behind a frosted panel) or "story"
     * (frosted, tall). The same cards as the phone's, drawn with Skia. [scale] draws it smaller (for the previews).
     */
    fun song(title: String, artist: String, album: String, cover: Bitmap?, style: String = "square", scale: Float = 1f): Bitmap {
        val h = songStyles.firstOrNull { it.id == style }?.height ?: 1350
        val surf = Surface.makeRasterN32Premul((W * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1))
        val c = surf.canvas
        c.scale(scale, scale)
        when (style) {
            "record" -> drawRecord(c, h, title, artist, album, cover)
            "frosted" -> drawGlass(c, h, title, artist, album, cover, tall = false)
            "story" -> drawGlass(c, h, title, artist, album, cover, tall = true)
            else -> drawSquare(c, h, title, artist, album, cover)
        }
        return surf.makeImageSnapshot()
    }

    /** The cover's vivid color and a deep one, for backgrounds (what the phone gets from Android's Palette). */
    private fun coverColors(cover: Image?): Pair<Int, Int> {
        if (cover == null) return 0xFF6A3093.toInt() to 0xFF141E30.toInt()
        val n = 24
        val bmp = SkBitmap()
        bmp.allocN32Pixels(n, n)
        val surf = Surface.makeRasterN32Premul(n, n)
        surf.canvas.drawImageRect(cover, Rect.makeWH(n.toFloat(), n.toFloat()))
        surf.readPixels(bmp, 0, 0)
        var vivid = 0
        var vividScore = -1.0
        var r = 0L; var g = 0L; var b = 0L
        for (y in 0 until n) for (x in 0 until n) {
            val col = bmp.getColor(x, y)
            val cr = Color.getR(col); val cg = Color.getG(col); val cb = Color.getB(col)
            r += cr; g += cg; b += cb
            val max = maxOf(cr, cg, cb); val min = minOf(cr, cg, cb)
            val sat = if (max == 0) 0.0 else (max - min).toDouble() / max
            val lum = (0.299 * cr + 0.587 * cg + 0.114 * cb) / 255
            val score = sat * (1 - kotlin.math.abs(lum - 0.5))
            if (score > vividScore) { vividScore = score; vivid = col }
        }
        val count = n * n
        val avg = Color.makeRGB((r / count).toInt(), (g / count).toInt(), (b / count).toInt())
        val top = if (vividScore > 0.2) vivid else avg
        val k = 0.28
        val deep = Color.makeRGB((Color.getR(avg) * k).toInt(), (Color.getG(avg) * k).toInt(), (Color.getB(avg) * k).toInt())
        return (top or 0xFF000000.toInt()) to (deep or 0xFF000000.toInt())
    }

    private fun fill(color: Int) = Paint().apply { this.color = color; isAntiAlias = true }
    private fun stroke(color: Int, width: Float) = Paint().apply { this.color = color; isAntiAlias = true; mode = PaintMode.STROKE; strokeWidth = width }

    private fun gradientBackground(c: Canvas, h: Int, cover: Image?) {
        val (top, bottom) = coverColors(cover)
        c.drawRect(Rect.makeWH(W.toFloat(), h.toFloat()), Paint().apply { shader = Shader.makeLinearGradient(0f, 0f, 0f, h.toFloat(), intArrayOf(top, bottom), null, GradientStyle.DEFAULT) })
        // Darker toward the bottom so the words always read.
        c.drawRect(Rect.makeLTRB(0f, h * 0.45f, W.toFloat(), h.toFloat()), Paint().apply {
            shader = Shader.makeLinearGradient(0f, h * 0.45f, 0f, h.toFloat(), intArrayOf(0x00000000, 0x99000000.toInt()), null, GradientStyle.DEFAULT)
        })
    }

    /** The cover heavily blurred and filling the card. */
    private fun blurredBackground(c: Canvas, h: Int, cover: Image?) {
        if (cover == null) { gradientBackground(c, h, null); return }
        val side = maxOf(W, h).toFloat()
        val left = (W - side) / 2f
        val top = (h - side) / 2f
        c.save()
        c.clipRect(Rect.makeWH(W.toFloat(), h.toFloat()))
        c.drawImageRect(cover, Rect.makeWH(cover.width.toFloat(), cover.height.toFloat()), Rect.makeXYWH(left, top, side, side),
            SamplingMode.LINEAR, Paint().apply { imageFilter = ImageFilter.makeBlur(70f, 70f, FilterTileMode.CLAMP) }, true)
        c.restore()
        c.drawRect(Rect.makeWH(W.toFloat(), h.toFloat()), Paint().apply { color = 0x59000000 })
    }

    private fun roundedCover(c: Canvas, cover: Image?, dst: Rect, radius: Float) {
        c.drawRRect(RRect.makeLTRB(dst.left + 6, dst.top + 18, dst.right + 6, dst.bottom + 18, radius), fill(0x55000000))
        if (cover != null) {
            c.save()
            c.clipRRect(RRect.makeLTRB(dst.left, dst.top, dst.right, dst.bottom, radius), true)
            c.drawImageRect(cover, Rect.makeWH(cover.width.toFloat(), cover.height.toFloat()), dst, SamplingMode.LINEAR, null, true)
            c.restore()
        } else {
            c.drawRRect(RRect.makeLTRB(dst.left, dst.top, dst.right, dst.bottom, radius), fill(0x33FFFFFF))
        }
    }

    /** One line centered across the card, its baseline at [baseline] (like the phone's drawText). */
    private fun centered(c: Canvas, text: String, size: Float, color: Int, bold: Boolean, baseline: Float, spacing: Float = 0f) {
        val ts = TextStyle().setFontSize(size).setColor(color).setFontFamilies(arrayOf("Inter", "Roboto", "Helvetica Neue", "Segoe UI", "DejaVu Sans", "sans-serif"))
        if (bold) ts.fontStyle = FontStyle.BOLD
        if (spacing != 0f) ts.letterSpacing = spacing
        val style = ParagraphStyle().apply { textStyle = ts; maxLinesCount = 1; ellipsis = "…"; alignment = org.jetbrains.skia.paragraph.Alignment.CENTER }
        val p = ParagraphBuilder(style, fonts).pushStyle(ts).addText(text).popStyle().build().apply { layout(W - 180f) }
        p.paint(c, 90f, baseline - p.alphabeticBaseline)
    }

    /** Title, artist and album centered from [y] down, and the Sonicwave mark at the bottom. */
    private fun songText(c: Canvas, h: Int, y: Float, title: String, artist: String, album: String, big: Boolean = false) {
        val k = if (big) 1.15f else 1f
        centered(c, title, 64f * k, 0xFFFFFFFF.toInt(), true, y)
        centered(c, artist, 46f * k, 0xE6FFFFFF.toInt(), false, y + 66f * k)
        if (album.isNotBlank()) centered(c, album, 38f * k, 0x99FFFFFF.toInt(), false, y + 120f * k)
        centered(c, "Sonicwave", 34f, 0xB3FFFFFF.toInt(), true, h - 60f)
    }

    private fun drawSquare(c: Canvas, h: Int, title: String, artist: String, album: String, cover: Image?) {
        gradientBackground(c, h, cover)
        val side = 760f
        val left = (W - side) / 2f
        val top = 120f
        roundedCover(c, cover, Rect.makeXYWH(left, top, side, side), 36f)
        songText(c, h, top + side + 120f, title, artist, album)
    }

    /** The cover printed on a vinyl record: grooves, a dark rim, the label ring and the spindle hole. */
    private fun drawRecord(c: Canvas, h: Int, title: String, artist: String, album: String, cover: Image?) {
        gradientBackground(c, h, cover)
        val r = 390f
        val cx = W / 2f
        val cy = 110f + r
        c.drawCircle(cx + 8, cy + 22, r, fill(0x66000000))
        c.drawCircle(cx, cy, r, fill(0xFF111114.toInt()))
        if (cover != null) {
            c.save()
            c.clipRRect(RRect.makeXYWH(cx - r + 6, cy - r + 6, (r - 6) * 2, (r - 6) * 2, r - 6), true)
            c.drawImageRect(cover, Rect.makeWH(cover.width.toFloat(), cover.height.toFloat()), Rect.makeLTRB(cx - r, cy - r, cx + r, cy + r), SamplingMode.LINEAR, null, true)
            c.restore()
        }
        var gr = r - 10f
        var k = 0
        while (gr > r * 0.32f) {
            c.drawCircle(cx, cy, gr, stroke(if (k % 11 == 0) 0x33000000 else 0x14000000, 1.6f))
            gr -= 9f
            k++
        }
        // A sheen across the vinyl, the rim, the label ring and the hole.
        c.drawCircle(cx, cy, r - 6, Paint().apply {
            isAntiAlias = true
            shader = Shader.makeSweepGradient(cx, cy, intArrayOf(0x00FFFFFF, 0x22FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x22FFFFFF, 0x00FFFFFF))
        })
        c.drawCircle(cx, cy, r - 3, stroke(0x99000000.toInt(), 8f))
        c.drawCircle(cx, cy, r * 0.30f, stroke(0x44000000, 3f))
        c.drawCircle(cx, cy, 16f, fill(0xFF0B0B0D.toInt()))
        songText(c, h, cy + r + 110f, title, artist, album)
    }

    /** The cover blurred behind a frosted-glass panel holding the cover and the words. */
    private fun drawGlass(c: Canvas, h: Int, title: String, artist: String, album: String, cover: Image?, tall: Boolean) {
        blurredBackground(c, h, cover)
        val panelTop = if (tall) 300f else 100f
        val panelBottom = if (tall) h - 330f else h - 150f
        val panel = RRect.makeLTRB(80f, panelTop, W - 80f, panelBottom, 48f)
        c.drawRRect(panel, fill(0x24FFFFFF))
        c.drawRRect(panel, stroke(0x40FFFFFF, 2.5f))
        val side = if (tall) 760f else 700f
        val left = (W - side) / 2f
        val top = panelTop + 60f
        roundedCover(c, cover, Rect.makeXYWH(left, top, side, side), 30f)
        if (tall) centered(c, "NOW PLAYING", 40f, 0xCCFFFFFF.toInt(), true, panelTop - 70f, spacing = 4.8f)
        songText(c, h, top + side + (if (tall) 140f else 110f), title, artist, album, big = tall)
    }

    /** A Wrapped story card (9:16): a gradient, a small line, a big line and a small line. */
    fun story(top: String, big: String, bottom: String, c1: Int, c2: Int): Bitmap {
        val h = 1920
        val surf = Surface.makeRasterN32Premul(W, h)
        val c = surf.canvas
        c.drawRect(Rect.makeWH(W.toFloat(), h.toFloat()), Paint().apply {
            shader = Shader.makeLinearGradient(0f, 0f, W.toFloat(), h.toFloat(), intArrayOf(c1, c2), null, GradientStyle.DEFAULT)
        })
        val pad = 100
        val l1 = para(top, 52f, 0xE6FFFFFF.toInt(), true, W - pad * 2)
        val l2 = para(big, if (big.length > 40) 70f else 110f, 0xFFFFFFFF.toInt(), true, W - pad * 2)
        val l3 = para(bottom, 46f, 0xD9FFFFFF.toInt(), false, W - pad * 2)
        var y = (h - (l1.height + 40 + l2.height + 40 + l3.height)) / 2f
        for ((l, gap) in listOf(l1 to 40, l2 to 40, l3 to 0)) {
            l.paint(c, pad.toFloat(), y)
            y += l.height + gap
        }
        line("Sonicwave Wrapped", 40f, 0xB3FFFFFF.toInt(), true, 800).paint(c, pad.toFloat(), h - 150f)
        return surf.makeImageSnapshot()
    }

    /** Desktop sharing: saves the picture to Pictures/Sonicwave and puts it on the clipboard, ready to paste anywhere. */
    fun share(ctx: Context, bmp: Bitmap, text: String) {
        val png = bmp.encodeToData(EncodedImageFormat.PNG)?.bytes ?: return Library.toast("Couldn't make the picture")
        // The web version: the phone's share menu, or a download.
        WebHost.sharePicture?.let { it(png, "sonicwave-${System.currentTimeMillis()}.png", text); return }
        val dir = File(System.getProperty("user.home"), "Pictures/Sonicwave").apply { mkdirs() }
        val f = File(dir, "sonicwave-${System.currentTimeMillis()}.png")
        f.writeBytes(png)
        val copied = runCatching {
            val img = ImageIO.read(png.inputStream())
            Toolkit.getDefaultToolkit().systemClipboard.setContents(object : Transferable {
                override fun getTransferDataFlavors() = arrayOf(DataFlavor.imageFlavor)
                override fun isDataFlavorSupported(flavor: DataFlavor) = flavor == DataFlavor.imageFlavor
                override fun getTransferData(flavor: DataFlavor): Any = img
            }, null)
        }.isSuccess
        Library.toast("Saved to ${f.absolutePath}" + if (copied) " and copied" else "")
    }

    fun shareText(ctx: Context, text: String) {
        runCatching { Toolkit.getDefaultToolkit().systemClipboard.setContents(StringSelection(text), null) }
        Library.toast("Copied")
    }
}
