package com.andy.jellywave

import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.LinearGradient
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.Typeface
import android.graphics.drawable.BitmapDrawable
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import coil.request.SuccessResult
import java.io.File

/** Picture cards to share: lyric cards (like Spotify's) and Wrapped story cards. */
object ShareCard {
    private const val W = 1080

    /** The song's cover as a bitmap, or null. */
    suspend fun cover(ctx: Context, t: Track): Bitmap? {
        val model = Library.artModel(t.art, 600) ?: return null
        val r = ctx.imageLoader.execute(ImageRequest.Builder(ctx).data(model).allowHardware(false).size(600).build())
        return ((r as? SuccessResult)?.drawable as? BitmapDrawable)?.bitmap
    }

    private fun layout(text: String, paint: TextPaint, width: Int, spacing: Float = 1.15f): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width).setAlignment(Layout.Alignment.ALIGN_NORMAL).setLineSpacing(0f, spacing).build()

    private fun luminance(c: Int) = (0.299 * android.graphics.Color.red(c) + 0.587 * android.graphics.Color.green(c) + 0.114 * android.graphics.Color.blue(c)) / 255

    /** A lyric card: the cover's color, the lines in big bold type, the song and artist with a small cover. */
    fun lyrics(lines: List<String>, title: String, artist: String, cover: Bitmap?): Bitmap {
        val palette = cover?.let { Palette.from(it).generate() }
        val bg = palette?.let { it.getDarkVibrantColor(it.getDominantColor(0xFF3B1E6E.toInt())) } ?: 0xFF3B1E6E.toInt()
        val fg = if (luminance(bg) > 0.6) 0xFF111111.toInt() else 0xFFFFFFFF.toInt()
        val pad = 90
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; textSize = if (lines.joinToString("").length > 160) 58f else 72f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val body = layout(lines.joinToString("\n"), textPaint, W - pad * 2)
        val header = 150
        val h = (pad + header + 50 + body.height + 120 + pad).coerceAtLeast(W)
        val bmp = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawColor(bg)
        // A soft glow from the corner so the card isn't flat.
        c.drawRect(0f, 0f, W.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), h.toFloat(), 0x33FFFFFF, 0x00FFFFFF, Shader.TileMode.CLAMP) })
        if (cover != null) {
            val dst = RectF(pad.toFloat(), pad.toFloat(), (pad + header).toFloat(), (pad + header).toFloat())
            c.save()
            c.clipPath(android.graphics.Path().apply { addRoundRect(dst, 18f, 18f, android.graphics.Path.Direction.CW) })
            c.drawBitmap(cover, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            c.restore()
        }
        val tx = (if (cover != null) pad + header + 36 else pad).toFloat()
        val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; textSize = 44f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val subPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; alpha = 190; textSize = 38f }
        val avail = (W - pad - tx).toInt()
        c.drawText(android.text.TextUtils.ellipsize(title, titlePaint, avail.toFloat(), android.text.TextUtils.TruncateAt.END).toString(), tx, pad + 62f, titlePaint)
        c.drawText(android.text.TextUtils.ellipsize(artist, subPaint, avail.toFloat(), android.text.TextUtils.TruncateAt.END).toString(), tx, pad + 116f, subPaint)
        c.save()
        c.translate(pad.toFloat(), (pad + header + 50).toFloat())
        body.draw(c)
        c.restore()
        val mark = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = fg; alpha = 160; textSize = 32f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        c.drawText("Sonicwave", pad.toFloat(), (h - pad + 10).toFloat(), mark)
        return bmp
    }

    /** A Wrapped story card (9:16): a gradient, a small line, a big line and a small line. */
    fun story(top: String, big: String, bottom: String, c1: Int, c2: Int): Bitmap {
        val h = 1920
        val bmp = Bitmap.createBitmap(W, h, Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.drawRect(0f, 0f, W.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, W.toFloat(), h.toFloat(), c1, c2, Shader.TileMode.CLAMP) })
        val pad = 100
        val small = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt(); textSize = 52f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val bigP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = if (big.length > 40) 70f else 110f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val sub = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xD9FFFFFF.toInt(); textSize = 46f }
        val l1 = layout(top, small, W - pad * 2)
        val l2 = layout(big, bigP, W - pad * 2, 1.05f)
        val l3 = layout(bottom, sub, W - pad * 2)
        var y = (h - (l1.height + 40 + l2.height + 40 + l3.height)) / 2f
        for ((l, gap) in listOf(l1 to 40, l2 to 40, l3 to 0)) {
            c.save(); c.translate(pad.toFloat(), y); l.draw(c); c.restore()
            y += l.height + gap
        }
        val mark = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3FFFFFF.toInt(); textSize = 40f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        c.drawText("Sonicwave Wrapped", pad.toFloat(), h - 110f, mark)
        return bmp
    }

    /** Opens the share sheet with the picture (and a line of text for apps that only take text). */
    fun share(ctx: Context, bmp: Bitmap, text: String) {
        val dir = File(ctx.cacheDir, "share").apply { mkdirs() }
        dir.listFiles()?.forEach { if (System.currentTimeMillis() - it.lastModified() > 3600_000) it.delete() }
        val f = File(dir, "sonicwave-${System.currentTimeMillis()}.png")
        f.outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
        val uri = FileProvider.getUriForFile(ctx, ctx.packageName + ".share", f)
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "image/png"
            putExtra(Intent.EXTRA_STREAM, uri)
            putExtra(Intent.EXTRA_TEXT, text)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }

    fun shareText(ctx: Context, text: String) {
        val send = Intent(Intent.ACTION_SEND).apply { type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text) }
        ctx.startActivity(Intent.createChooser(send, "Share").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}
