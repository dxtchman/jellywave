package com.andy.jellywave

import android.content.Context
import okhttp3.Request
import org.jetbrains.skia.Bitmap as SkBitmap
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
