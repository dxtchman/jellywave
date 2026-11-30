package com.andy.jellywave.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Letters
import kotlin.math.roundToInt

/** Room to leave on the right of a list so the letters don't cover its buttons. */
val ScrubberWidth = 26.dp

/**
 * The A–Z strip down the right side of a long list: touch or slide your finger on it to jump to that letter.
 * [first] maps each letter (and '#') to the position of its first item; letters with no items are dimmed and
 * jump to the nearest letter that has some.
 */
@Composable
fun BoxScope.LetterScrubber(first: Map<Char, Int>, onJump: (Int) -> Unit) {
    if (first.size < 2) return
    val haptic = LocalHapticFeedback.current
    val jump by rememberUpdatedState(onJump)
    val firstNow by rememberUpdatedState(first)
    var active by remember { mutableStateOf<Char?>(null) }
    var fingerY by remember { mutableFloatStateOf(0f) }
    var height by remember { mutableFloatStateOf(1f) }
    val density = LocalDensity.current

    Column(
        Modifier.align(Alignment.CenterEnd).fillMaxHeight().width(ScrubberWidth).padding(vertical = 6.dp)
            .onSizeChanged { height = it.height.toFloat().coerceAtLeast(1f) }
            .pointerInput(Unit) {
                fun pick(y: Float) {
                    fingerY = y.coerceIn(0f, height)
                    val c = Letters.ALL[((fingerY / height) * Letters.ALL.size).toInt().coerceIn(0, Letters.ALL.size - 1)]
                    if (c != active) {
                        active = c
                        Letters.nearest(firstNow, c)?.let { idx ->
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            jump(idx)
                        }
                    }
                }
                awaitEachGesture {
                    val down = awaitFirstDown()
                    down.consume()
                    pick(down.position.y)
                    while (true) {
                        val ev = awaitPointerEvent()
                        val c = ev.changes.firstOrNull { it.id == down.id } ?: break
                        if (!c.pressed) break
                        c.consume()
                        pick(c.position.y)
                    }
                    active = null
                }
            },
    ) {
        Letters.ALL.forEach { c ->
            Text(
                c.toString(),
                fontSize = 11.sp,
                fontWeight = if (c == active) FontWeight.ExtraBold else FontWeight.SemiBold,
                textAlign = TextAlign.Center,
                color = when {
                    c == active -> JW.accent
                    c in first -> JW.dim
                    else -> JW.faint.copy(alpha = 0.5f)
                },
                modifier = Modifier.fillMaxWidth().weight(1f),
            )
        }
    }

    // The big letter bubble beside your finger.
    val a = active
    if (a != null) {
        val bubble = 64.dp
        val y = with(density) { (fingerY + 6.dp.toPx() - bubble.toPx() / 2).roundToInt() }
        Box(
            Modifier.align(Alignment.TopEnd)
                .offset { IntOffset(-with(density) { (ScrubberWidth + 12.dp).roundToPx() }, y.coerceAtLeast(0)) }
                .size(bubble).clip(CircleShape).background(JW.accent),
            contentAlignment = Alignment.Center,
        ) {
            Text(a.toString(), fontSize = 30.sp, fontWeight = FontWeight.Bold, color = JW.bg)
        }
    }
}
