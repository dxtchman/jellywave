package com.andy.jellywave

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapShader
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Shader
import android.graphics.drawable.BitmapDrawable
import android.os.SystemClock
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.core.graphics.ColorUtils
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import androidx.palette.graphics.Palette
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Home screen widgets. The bar (the original), plus square, round, large and pill shapes; all share the code below. */
@UnstableApi
open class WidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, appWidgetManager: AppWidgetManager, appWidgetIds: IntArray) {
        Library.init(context)
        Widget.refresh(context)
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        val p = Engine.player
        when (intent.action) {
            Widget.ACTION_TOGGLE -> {
                if (p != null && p.mediaItemCount > 0) {
                    if (p.isPlaying) p.pause() else { if (p.playbackState == androidx.media3.common.Player.STATE_IDLE) p.prepare(); p.play() }
                } else {
                    // Player isn't running: wake it up and resume the last queue.
                    val media = Intent(Intent.ACTION_MEDIA_BUTTON)
                        .setClass(context, MediaButtonReceiver::class.java)
                        .putExtra(Intent.EXTRA_KEY_EVENT, KeyEvent(KeyEvent.ACTION_DOWN, KeyEvent.KEYCODE_MEDIA_PLAY))
                    MediaButtonReceiver().onReceive(context, media)
                }
            }
            Widget.ACTION_NEXT -> p?.seekToNext()
            Widget.ACTION_PREV -> p?.seekToPrevious()
        }
    }
}

@UnstableApi class WidgetSquare : WidgetProvider()
@UnstableApi class WidgetRound : WidgetProvider()
@UnstableApi class WidgetLarge : WidgetProvider()
@UnstableApi class WidgetPill : WidgetProvider()

object Widget {
    const val ACTION_TOGGLE = "com.andy.jellywave.widget.TOGGLE"
    const val ACTION_NEXT = "com.andy.jellywave.widget.NEXT"
    const val ACTION_PREV = "com.andy.jellywave.widget.PREV"

    private enum class Shape(val layout: Int) { BAR(R.layout.widget_player), SQUARE(R.layout.widget_square), ROUND(R.layout.widget_round), LARGE(R.layout.widget_large), PILL(R.layout.widget_pill) }

    /** Colors picked from the cover: [bg] for the widget, [accent] for the play button, [onAccent] for its icon. */
    private class Colors(val bg: Int, val accent: Int, val onAccent: Int, val text: Int, val subtext: Int)

    private val defaultColors = Colors(0xFF1E1F2A.toInt(), 0xFFB66CF0.toInt(), 0xFF0E0F14.toInt(), 0xFFFFFFFF.toInt(), 0xB3FFFFFF.toInt())

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var artKey: String? = null
    private var art: Bitmap? = null      // square, rounded corners
    private var artRound: Bitmap? = null // circle
    private var artFull: Bitmap? = null  // square, corners matching the widget (for the square widget)
    private var colors = defaultColors

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun providers(ctx: Context) = listOf(
        ComponentName(ctx, WidgetProvider::class.java) to Shape.BAR,
        ComponentName(ctx, WidgetSquare::class.java) to Shape.SQUARE,
        ComponentName(ctx, WidgetRound::class.java) to Shape.ROUND,
        ComponentName(ctx, WidgetLarge::class.java) to Shape.LARGE,
        ComponentName(ctx, WidgetPill::class.java) to Shape.PILL,
    )

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun action(ctx: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, code,
            Intent(ctx, WidgetProvider::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Redraws every widget from the player (or the saved queue if music isn't running). */
    fun refresh(ctx: Context) {
        val mgr = try { AppWidgetManager.getInstance(ctx) } catch (e: Exception) { return }
        val placed = providers(ctx).filter { (c, _) -> runCatching { mgr.getAppWidgetIds(c).isNotEmpty() }.getOrDefault(false) }
        if (placed.isEmpty()) return
        val p = Engine.player
        val key = p?.currentMediaItem?.mediaId ?: Queue.load().let { it.keys.getOrNull(it.index) }
        val t = Library.get(key)
        val playing = p?.isPlaying == true
        val posMs = p?.currentPosition ?: 0L
        val haveArt = t != null && t.key == artKey && art != null

        for ((component, shape) in placed) {
            val v = RemoteViews(ctx.packageName, shape.layout)
            build(ctx, v, shape, t, playing, posMs, haveArt)
            runCatching { mgr.updateAppWidget(component, v) }
        }
        if (t != null && t.key != artKey) loadArt(ctx, t)
    }

    private fun build(ctx: Context, v: RemoteViews, shape: Shape, t: Track?, playing: Boolean, posMs: Long, haveArt: Boolean) {
        val c = if (haveArt) colors else defaultColors
        // (The round widget has no text: setting a view a layout doesn't have makes the whole widget fail to load.)
        if (shape != Shape.ROUND) {
            v.setTextViewText(R.id.w_title, t?.title ?: "Jellywave")
            v.setTextViewText(R.id.w_artist, t?.artist ?: "Tap play to start")
        } else {
            v.setContentDescription(R.id.w_art, t?.let { "${it.title}, ${it.artist}" } ?: "Jellywave")
        }
        v.setImageViewResource(R.id.w_play, if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
        v.setInt(R.id.w_play, "setColorFilter", c.onAccent)
        v.setInt(R.id.w_play_bg, "setColorFilter", c.accent)
        v.setOnClickPendingIntent(R.id.w_play, action(ctx, ACTION_TOGGLE, 1))
        val open = PendingIntent.getActivity(
            ctx, 4, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.w_art, open)
        if (shape != Shape.ROUND) v.setOnClickPendingIntent(R.id.w_text, open)

        when (shape) {
            Shape.SQUARE -> {
                // The cover fills the square; the bottom fades into the cover's own dark color behind the text.
                v.setInt(R.id.w_bg, "setColorFilter", c.bg)
                v.setInt(R.id.w_scrim, "setColorFilter", c.bg)
                v.setTextColor(R.id.w_title, c.text)
                v.setTextColor(R.id.w_artist, c.subtext)
            }
            Shape.ROUND -> {
                // A ring in the cover's accent color around the disc.
                v.setInt(R.id.w_bg, "setColorFilter", c.accent)
                v.setInt(R.id.w_play_bg, "setColorFilter", c.bg)
                v.setInt(R.id.w_play, "setColorFilter", c.text)
            }
            else -> {
                v.setInt(R.id.w_bg, "setColorFilter", c.bg)
                v.setTextColor(R.id.w_title, c.text)
                v.setTextColor(R.id.w_artist, c.subtext)
            }
        }
        if (shape == Shape.BAR || shape == Shape.LARGE) {
            v.setInt(R.id.w_prev, "setColorFilter", c.text)
            v.setInt(R.id.w_next, "setColorFilter", c.text)
            v.setOnClickPendingIntent(R.id.w_next, action(ctx, ACTION_NEXT, 2))
            v.setOnClickPendingIntent(R.id.w_prev, action(ctx, ACTION_PREV, 3))
        }
        if (shape == Shape.LARGE) {
            v.setTextViewText(R.id.w_album, t?.album ?: "")
            v.setTextColor(R.id.w_album, c.subtext)
            v.setTextColor(R.id.w_time, c.subtext)
            // A Chronometer counts up on its own, so the time stays right without redrawing the widget every second.
            v.setChronometer(R.id.w_time, SystemClock.elapsedRealtime() - posMs, null, playing)
        }

        val bmp = when (shape) {
            Shape.ROUND, Shape.PILL -> artRound
            Shape.SQUARE -> artFull
            else -> art
        }
        if (haveArt && bmp != null) {
            v.setImageViewBitmap(R.id.w_art, bmp)
            v.setInt(R.id.w_art, "setColorFilter", 0) // clear the placeholder's tint (a transparent tint changes nothing)
        } else {
            v.setImageViewResource(R.id.w_art, R.drawable.ic_w_note)
            v.setInt(R.id.w_art, "setColorFilter", c.subtext)
        }
    }

    private fun loadArt(ctx: Context, t: Track) {
        val model = Library.artModel(t.art, 400) ?: com.andy.jellywave.ArtLookup.urlFor(t) ?: run {
            artKey = t.key
            art = null; artRound = null; artFull = null
            colors = defaultColors
            return
        }
        scope.launch {
            val req = ImageRequest.Builder(ctx).data(model).size(320).allowHardware(false).build()
            val src = (ctx.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
            withContext(Dispatchers.Default) {
                if (src == null) {
                    art = null; artRound = null; artFull = null; colors = defaultColors
                } else {
                    val sq = squareCrop(src, 300)
                    art = rounded(sq, sq.width * 0.12f)
                    artFull = rounded(sq, sq.width * 0.16f)
                    artRound = rounded(sq, sq.width / 2f)
                    colors = pick(sq)
                }
            }
            artKey = t.key
            refresh(ctx)
        }
    }

    private fun squareCrop(b: Bitmap, size: Int): Bitmap {
        val s = minOf(b.width, b.height)
        val crop = Bitmap.createBitmap(b, (b.width - s) / 2, (b.height - s) / 2, s, s)
        return Bitmap.createScaledBitmap(crop, size, size, true)
    }

    private fun rounded(b: Bitmap, radius: Float): Bitmap {
        val out = Bitmap.createBitmap(b.width, b.height, Bitmap.Config.ARGB_8888)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { shader = BitmapShader(b, Shader.TileMode.CLAMP, Shader.TileMode.CLAMP) }
        Canvas(out).drawRoundRect(RectF(0f, 0f, b.width.toFloat(), b.height.toFloat()), radius, radius, paint)
        return out
    }

    /** A deep background color and a bright accent from the cover, with readable text on both. */
    private fun pick(b: Bitmap): Colors {
        val p = Palette.from(b).maximumColorCount(16).generate()
        val base = (p.darkVibrantSwatch ?: p.vibrantSwatch ?: p.dominantSwatch ?: p.darkMutedSwatch ?: p.mutedSwatch)?.rgb
            ?: return defaultColors
        // Background: the cover's color, darkened until white text reads well on it.
        var bg = base
        while (ColorUtils.calculateLuminance(bg) > 0.12) bg = ColorUtils.blendARGB(bg, 0xFF000000.toInt(), 0.15f)
        bg = ColorUtils.setAlphaComponent(bg, 0xF2)
        // Accent: the brightest lively color, lightened if it's too close to the background.
        var accent = (p.lightVibrantSwatch ?: p.vibrantSwatch ?: p.lightMutedSwatch ?: p.dominantSwatch)?.rgb ?: 0xFFF1F1F5.toInt()
        var tries = 0
        while (ColorUtils.calculateContrast(accent, ColorUtils.setAlphaComponent(bg, 0xFF)) < 2.5 && tries++ < 8) {
            accent = ColorUtils.blendARGB(accent, 0xFFFFFFFF.toInt(), 0.2f)
        }
        val onAccent = if (ColorUtils.calculateLuminance(accent) > 0.45) 0xFF101114.toInt() else 0xFFFFFFFF.toInt()
        return Colors(bg, accent, onAccent, 0xFFFFFFFF.toInt(), 0xB8FFFFFF.toInt())
    }
}
