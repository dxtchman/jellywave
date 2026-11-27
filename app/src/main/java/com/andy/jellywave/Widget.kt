package com.andy.jellywave

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.drawable.BitmapDrawable
import android.view.KeyEvent
import android.widget.RemoteViews
import androidx.media3.common.util.UnstableApi
import androidx.media3.session.MediaButtonReceiver
import coil.imageLoader
import coil.request.ImageRequest
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Home screen widget: cover, song, and previous / play / next. */
@UnstableApi
class WidgetProvider : AppWidgetProvider() {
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

object Widget {
    const val ACTION_TOGGLE = "com.andy.jellywave.widget.TOGGLE"
    const val ACTION_NEXT = "com.andy.jellywave.widget.NEXT"
    const val ACTION_PREV = "com.andy.jellywave.widget.PREV"

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var artKey: String? = null
    private var artBitmap: Bitmap? = null

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun component(ctx: Context) = ComponentName(ctx, WidgetProvider::class.java)

    private fun hasWidgets(ctx: Context): Boolean = try {
        AppWidgetManager.getInstance(ctx).getAppWidgetIds(component(ctx)).isNotEmpty()
    } catch (e: Exception) {
        false
    }

    @androidx.annotation.OptIn(UnstableApi::class)
    private fun action(ctx: Context, action: String, code: Int): PendingIntent =
        PendingIntent.getBroadcast(
            ctx, code,
            Intent(ctx, WidgetProvider::class.java).setAction(action),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

    /** Redraws the widget from the player (or the saved queue if music isn't running). */
    fun refresh(ctx: Context) {
        if (!hasWidgets(ctx)) return
        val p = Engine.player
        val key = p?.currentMediaItem?.mediaId ?: Queue.load().let { it.keys.getOrNull(it.index) }
        val t = Library.get(key)
        val playing = p?.isPlaying == true

        val v = RemoteViews(ctx.packageName, R.layout.widget_player)
        v.setTextViewText(R.id.w_title, t?.title ?: "Jellywave")
        v.setTextViewText(R.id.w_artist, t?.artist ?: "Tap play to start")
        v.setImageViewResource(R.id.w_play, if (playing) R.drawable.ic_w_pause else R.drawable.ic_w_play)
        v.setOnClickPendingIntent(R.id.w_play, action(ctx, ACTION_TOGGLE, 1))
        v.setOnClickPendingIntent(R.id.w_next, action(ctx, ACTION_NEXT, 2))
        v.setOnClickPendingIntent(R.id.w_prev, action(ctx, ACTION_PREV, 3))
        val open = PendingIntent.getActivity(
            ctx, 4, Intent(ctx, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )
        v.setOnClickPendingIntent(R.id.w_art, open)
        v.setOnClickPendingIntent(R.id.w_text, open)

        val bmp = artBitmap
        if (t != null && t.key == artKey && bmp != null) v.setImageViewBitmap(R.id.w_art, bmp)
        else v.setImageViewResource(R.id.w_art, R.drawable.ic_w_note)
        AppWidgetManager.getInstance(ctx).updateAppWidget(component(ctx), v)

        if (t != null && t.key != artKey) loadArt(ctx, t)
    }

    private fun loadArt(ctx: Context, t: Track) {
        val model = Library.artModel(t.art, 300) ?: run {
            artKey = t.key
            artBitmap = null
            return
        }
        scope.launch {
            val req = ImageRequest.Builder(ctx).data(model).size(256).allowHardware(false).build()
            val bmp = (ctx.imageLoader.execute(req).drawable as? BitmapDrawable)?.bitmap
            artKey = t.key
            artBitmap = bmp?.let { if (it.width > 256) Bitmap.createScaledBitmap(it, 256, 256 * it.height / it.width, true) else it }
            refresh(ctx)
        }
    }
}
