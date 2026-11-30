package com.andy.jellywave.dj

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/**
 * The DJ Deck's icon: a DJ turntable seen from above, with the record on its platter, the tone arm resting on it
 * and the pitch fader in the corner (Material's icons have none). It's drawn in lines like the other icons, and
 * takes the tint it's given.
 */
val DjDeckIcon: ImageVector by lazy {
    val ink = SolidColor(Color.Black)
    fun PathBuilder.circle(cx: Float, cy: Float, r: Float) {
        moveTo(cx - r, cy)
        arcToRelative(r, r, 0f, true, true, 2 * r, 0f)
        arcToRelative(r, r, 0f, true, true, -2 * r, 0f)
        close()
    }
    ImageVector.Builder("DjDeck", 24.dp, 24.dp, 24f, 24f).apply {
        // The deck.
        path(stroke = ink, strokeLineWidth = 1.7f, strokeLineJoin = StrokeJoin.Round) {
            moveTo(4.5f, 4f)
            lineTo(19.5f, 4f)
            arcTo(2.5f, 2.5f, 0f, false, true, 22f, 6.5f)
            lineTo(22f, 17.5f)
            arcTo(2.5f, 2.5f, 0f, false, true, 19.5f, 20f)
            lineTo(4.5f, 20f)
            arcTo(2.5f, 2.5f, 0f, false, true, 2f, 17.5f)
            lineTo(2f, 6.5f)
            arcTo(2.5f, 2.5f, 0f, false, true, 4.5f, 4f)
            close()
        }
        // The record, and its label.
        path(stroke = ink, strokeLineWidth = 1.6f) { circle(10f, 12f, 5.6f) }
        path(fill = ink) { circle(10f, 12f, 1.6f) }
        // The tone arm: its pivot, then down and in onto the record.
        path(stroke = ink, strokeLineWidth = 1.3f) { circle(18.3f, 7.3f, 1.2f) }
        path(stroke = ink, strokeLineWidth = 1.6f, strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round) {
            moveTo(18.3f, 8.5f); lineTo(18.3f, 13.4f); lineTo(14.4f, 15.6f)
        }
        // The pitch fader.
        path(stroke = ink, strokeLineWidth = 1.2f, strokeLineCap = StrokeCap.Round) {
            moveTo(20.2f, 15.4f); lineTo(20.2f, 17.8f)
        }
    }.build()
}
