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
     * "record" (the cover printed on a vinyl record, like the player's record view), "frosted" (the cover blurred
     * behind a frosted panel) or "story" (frosted, tall, for Instagram and Snapchat stories). (The player's other looks
     * are shared as a picture of the player itself; see the share sheet.) [scale] draws it smaller (for the
     * previews); the full size is 1080 wide.
     */
    fun song(title: String, artist: String, album: String, cover: Bitmap?, style: String = "square", scale: Float = 1f): Bitmap {
        val h = songStyles.firstOrNull { it.id == style }?.height ?: 1350
        val bmp = Bitmap.createBitmap((W * scale).toInt().coerceAtLeast(1), (h * scale).toInt().coerceAtLeast(1), Bitmap.Config.ARGB_8888)
        val c = Canvas(bmp)
        c.scale(scale, scale)
        when (style) {
            "record" -> drawRecord(c, h, title, artist, album, cover)
            "frosted" -> drawGlass(c, h, title, artist, album, cover, tall = false)
            "story" -> drawGlass(c, h, title, artist, album, cover, tall = true)
            else -> drawSquare(c, h, title, artist, album, cover)
        }
        return bmp
    }

    /** The cover's vivid color and a deep one, for backgrounds. */
    private fun coverColors(cover: Bitmap?): Pair<Int, Int> {
        val palette = cover?.let { Palette.from(it).generate() }
        val top = palette?.let { it.getVibrantColor(it.getDominantColor(0xFF6A3093.toInt())) } ?: 0xFF6A3093.toInt()
        val bottom = palette?.let { it.getDarkMutedColor(it.getDarkVibrantColor(0xFF141E30.toInt())) } ?: 0xFF141E30.toInt()
        return top to bottom
    }

    private fun gradientBackground(c: Canvas, h: Int, cover: Bitmap?) {
        val (top, bottom) = coverColors(cover)
        c.drawRect(0f, 0f, W.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, 0f, 0f, h.toFloat(), top, bottom, Shader.TileMode.CLAMP) })
        // Darker toward the bottom so the words always read.
        c.drawRect(0f, h * 0.45f, W.toFloat(), h.toFloat(), Paint().apply { shader = LinearGradient(0f, h * 0.45f, 0f, h.toFloat(), 0x00000000, 0x99000000.toInt(), Shader.TileMode.CLAMP) })
    }

    /** The cover heavily blurred and filling the card (shrunk to a few pixels, then stretched back smoothly). */
    private fun blurredBackground(c: Canvas, h: Int, cover: Bitmap?) {
        if (cover == null) { gradientBackground(c, h, null); return }
        val tiny = Bitmap.createScaledBitmap(Bitmap.createScaledBitmap(cover, 48, 48, true), 10, 10, true)
        val side = maxOf(W, h).toFloat()
        val left = (W - side) / 2f
        val top = (h - side) / 2f
        c.drawBitmap(tiny, null, RectF(left, top, left + side, top + side), Paint(Paint.FILTER_BITMAP_FLAG))
        c.drawRect(0f, 0f, W.toFloat(), h.toFloat(), Paint().apply { color = 0x59000000 })
    }

    private fun roundedCover(c: Canvas, cover: Bitmap?, dst: RectF, radius: Float) {
        c.drawRoundRect(RectF(dst.left + 6, dst.top + 18, dst.right + 6, dst.bottom + 18), radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x55000000 })
        if (cover != null) {
            c.save()
            c.clipPath(android.graphics.Path().apply { addRoundRect(dst, radius, radius, android.graphics.Path.Direction.CW) })
            c.drawBitmap(cover, null, dst, Paint(Paint.FILTER_BITMAP_FLAG))
            c.restore()
        } else {
            c.drawRoundRect(dst, radius, radius, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x33FFFFFF })
        }
    }

    /** Title, artist and album centered from [y] down, and the Sonicwave mark at the bottom. */
    private fun songText(c: Canvas, h: Int, y: Float, title: String, artist: String, album: String, big: Boolean = false) {
        val avail = W - 180f
        fun centered(text: String, paint: TextPaint, at: Float) {
            val t = android.text.TextUtils.ellipsize(text, paint, avail, android.text.TextUtils.TruncateAt.END).toString()
            c.drawText(t, (W - paint.measureText(t)) / 2f, at, paint)
        }
        val k = if (big) 1.15f else 1f
        val titleP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFFFFFFFF.toInt(); textSize = 64f * k; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        val artistP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xE6FFFFFF.toInt(); textSize = 46f * k }
        val albumP = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x99FFFFFF.toInt(); textSize = 38f * k }
        centered(title, titleP, y)
        centered(artist, artistP, y + 66f * k)
        if (album.isNotBlank()) centered(album, albumP, y + 120f * k)
        val mark = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xB3FFFFFF.toInt(); textSize = 34f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD) }
        centered("Sonicwave", mark, h - 60f)
    }

    private fun drawSquare(c: Canvas, h: Int, title: String, artist: String, album: String, cover: Bitmap?) {
        gradientBackground(c, h, cover)
        val side = 760f
        val left = (W - side) / 2f
        val top = 120f
        roundedCover(c, cover, RectF(left, top, left + side, top + side), 36f)
        songText(c, h, top + side + 120f, title, artist, album)
    }

    /** The cover printed on a vinyl record: grooves, a dark rim, the label ring and the spindle hole. */
    private fun drawRecord(c: Canvas, h: Int, title: String, artist: String, album: String, cover: Bitmap?) {
        gradientBackground(c, h, cover)
        val r = 390f
        val cx = W / 2f
        val cy = 110f + r
        c.drawCircle(cx + 8, cy + 22, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x66000000 })
        c.drawCircle(cx, cy, r, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF111114.toInt() })
        if (cover != null) {
            c.save()
            c.clipPath(android.graphics.Path().apply { addCircle(cx, cy, r - 6, android.graphics.Path.Direction.CW) })
            c.drawBitmap(cover, null, RectF(cx - r, cy - r, cx + r, cy + r), Paint(Paint.FILTER_BITMAP_FLAG))
            c.restore()
        }
        val groove = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 1.6f }
        var gr = r - 10f
        var k = 0
        while (gr > r * 0.32f) {
            groove.color = if (k % 11 == 0) 0x33000000 else 0x14000000
            c.drawCircle(cx, cy, gr, groove)
            gr -= 9f
            k++
        }
        // A sheen across the vinyl, the rim, the label ring and the hole.
        c.drawCircle(cx, cy, r - 6, Paint(Paint.ANTI_ALIAS_FLAG).apply {
            shader = android.graphics.SweepGradient(cx, cy, intArrayOf(0x00FFFFFF, 0x22FFFFFF, 0x00FFFFFF, 0x00FFFFFF, 0x22FFFFFF, 0x00FFFFFF), null)
        })
        c.drawCircle(cx, cy, r - 3, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 8f; color = 0x99000000.toInt() })
        c.drawCircle(cx, cy, r * 0.30f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 3f; color = 0x44000000 })
        c.drawCircle(cx, cy, 16f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xFF0B0B0D.toInt() })
        songText(c, h, cy + r + 110f, title, artist, album)
    }

    /** The cover blurred behind a frosted-glass panel holding the cover and the words. */
    private fun drawGlass(c: Canvas, h: Int, title: String, artist: String, album: String, cover: Bitmap?, tall: Boolean) {
        blurredBackground(c, h, cover)
        val panelTop = if (tall) 300f else 100f
        val panelBottom = if (tall) h - 330f else h - 150f
        val panel = RectF(80f, panelTop, W - 80f, panelBottom)
        c.drawRoundRect(panel, 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0x24FFFFFF })
        c.drawRoundRect(panel, 48f, 48f, Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.STROKE; strokeWidth = 2.5f; color = 0x40FFFFFF })
        val side = if (tall) 760f else 700f
        val left = (W - side) / 2f
        val top = panelTop + 60f
        roundedCover(c, cover, RectF(left, top, left + side, top + side), 30f)
        if (tall) {
            val label = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xCCFFFFFF.toInt(); textSize = 40f; typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD); letterSpacing = 0.12f }
            val t = "NOW PLAYING"
            c.drawText(t, (W - label.measureText(t)) / 2f, panelTop - 70f, label)
        }
        songText(c, h, top + side + (if (tall) 140f else 110f), title, artist, album, big = tall)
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
