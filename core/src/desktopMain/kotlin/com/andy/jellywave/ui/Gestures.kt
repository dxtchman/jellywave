package com.andy.jellywave.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.PlaylistAdd
import androidx.compose.material.icons.automirrored.rounded.QueueMusic
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Shuffle
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.SwipeToDismissBox
import androidx.compose.material3.SwipeToDismissBoxValue
import androidx.compose.material3.Text
import androidx.compose.material3.rememberSwipeToDismissBoxState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Downloads
import com.andy.jellywave.Server
import com.andy.jellywave.Library
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings
import com.andy.jellywave.Source
import com.andy.jellywave.Track

// ---------------- Swipe actions ----------------

data class SwipeAction(val id: String, val label: String, val icon: ImageVector, val color: Color)

val swipeActions = listOf(
    SwipeAction("next", "Play next", Icons.Rounded.SkipNext, Color(0xFF3D8BFF)),
    SwipeAction("queue", "Add to queue", Icons.AutoMirrored.Rounded.QueueMusic, Color(0xFF2BB673)),
    SwipeAction("favorite", "Favorite", Icons.Rounded.Favorite, Color(0xFFE5386B)),
    SwipeAction("playlist", "Add to playlist", Icons.AutoMirrored.Rounded.PlaylistAdd, Color(0xFF9B59F0)),
    SwipeAction("download", "Download", Icons.Rounded.Download, Color(0xFFFF8A1F)),
    SwipeAction("none", "Nothing", Icons.Rounded.Close, Color(0xFF444654)),
)

private fun actionFor(id: String) = swipeActions.firstOrNull { it.id == id } ?: swipeActions.last()

private var lastSwipeAt = 0L

private fun runSwipe(id: String, t: Track) {
    // Guard against the same swipe firing twice.
    val now = System.currentTimeMillis()
    if (now - lastSwipeAt < 500) return
    lastSwipeAt = now
    when (id) {
        "next" -> PlayerUi.playNext(listOf(t))
        "queue" -> PlayerUi.addToQueue(listOf(t))
        "favorite" -> {
            Library.toggleFavorite(t)
            Library.toast(if (Library.isFavorite(t)) "Added to favorites" else "Removed from favorites")
        }
        "playlist" -> UiState.addToPlaylist = listOf(t)
        "download" -> if (Server.owns(t) && Server.signedIn && !Settings.offline) Downloads.enqueue(listOf(t)) else Library.toast("Only songs from your media server can be downloaded")
    }
}

/** Swipe a song right or left to run the actions chosen in Settings. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeActions(t: Track, enabled: Boolean, content: @Composable () -> Unit) {
    val right = Settings.swipeRight
    val left = Settings.swipeLeft
    if (!enabled || (right == "none" && left == "none")) return content()
    val haptic = LocalHapticFeedback.current
    val track by rememberUpdatedState(t)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            when (v) {
                SwipeToDismissBoxValue.StartToEnd -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); runSwipe(Settings.swipeRight, track) }
                SwipeToDismissBoxValue.EndToStart -> { haptic.performHapticFeedback(HapticFeedbackType.LongPress); runSwipe(Settings.swipeLeft, track) }
                else -> {}
            }
            false // always spring back: the song stays in the list
        },
        positionalThreshold = { it * 0.3f },
    )
    SwipeToDismissBox(
        state = state,
        enableDismissFromStartToEnd = right != "none",
        enableDismissFromEndToStart = left != "none",
        backgroundContent = {
            val dir = state.dismissDirection
            val a = actionFor(if (dir == SwipeToDismissBoxValue.EndToStart) left else right)
            val bg by animateColorAsState(if (dir == SwipeToDismissBoxValue.Settled) Color.Transparent else a.color, label = "swipeBg")
            Row(
                Modifier.fillMaxSize().background(bg).padding(horizontal = 24.dp),
                horizontalArrangement = if (dir == SwipeToDismissBoxValue.EndToStart) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dir != SwipeToDismissBoxValue.Settled) {
                    Icon(a.icon, null, tint = Color.White)
                    Spacer(Modifier.width(8.dp))
                    Text(a.label, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                }
            }
        },
    ) {
        Box(Modifier.background(JW.bg)) { content() }
    }
}

/** Swipe either way to remove (used in the queue). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SwipeToRemove(onRemove: () -> Unit, content: @Composable () -> Unit) {
    val remove by rememberUpdatedState(onRemove)
    val state = rememberSwipeToDismissBoxState(
        confirmValueChange = { v ->
            if (v != SwipeToDismissBoxValue.Settled) { remove(); true } else false
        },
        positionalThreshold = { it * 0.35f },
    )
    SwipeToDismissBox(
        state = state,
        backgroundContent = {
            val dir = state.dismissDirection
            Row(
                Modifier.fillMaxSize().background(if (dir == SwipeToDismissBoxValue.Settled) Color.Transparent else Color(0xFFD63A3A)).padding(horizontal = 24.dp),
                horizontalArrangement = if (dir == SwipeToDismissBoxValue.EndToStart) Arrangement.End else Arrangement.Start,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (dir != SwipeToDismissBoxValue.Settled) Icon(Icons.Rounded.Delete, "Remove", tint = Color.White)
            }
        },
    ) {
        // See-through while it rests (so lists keep the page's colors), solid only while it's being swiped over the red.
        Box(Modifier.background(if (state.dismissDirection == SwipeToDismissBoxValue.Settled) Color.Transparent else JW.surface)) { content() }
    }
}

// ---------------- Drag to reorder ----------------

/**
 * Drag-to-reorder for a LazyColumn. [header] is how many list items come before the reorderable rows,
 * [minPos] stops rows from being dragged above a fixed row (like the song that's playing).
 * [onMove] updates the on-screen list while dragging; [onDrop] commits the final move.
 */
class ReorderState(
    private val listState: LazyListState,
    private val header: Int,
    private val minPos: Int,
    private val count: () -> Int,
    private val onMove: (Int, Int) -> Unit,
    private val onDrop: (Int, Int) -> Unit,
) {
    var draggingIndex by mutableStateOf<Int?>(null)
        private set
    var offset by mutableFloatStateOf(0f)
        private set
    private var startPos = -1

    fun isDragging(lazyIndex: Int) = draggingIndex == lazyIndex

    fun start(lazyIndex: Int) {
        if (lazyIndex - header < minPos) return
        draggingIndex = lazyIndex
        startPos = lazyIndex - header
        offset = 0f
    }

    fun drag(dy: Float) {
        val idx = draggingIndex ?: return
        offset += dy
        val info = listState.layoutInfo
        val items = info.visibleItemsInfo
        val cur = items.firstOrNull { it.index == idx } ?: return
        val top = cur.offset + offset
        val bottom = top + cur.size
        // Scroll when dragging near the edges.
        val edge = 60f
        val down = bottom - (info.viewportEndOffset - edge)
        val up = (info.viewportStartOffset + edge) - top
        if (down > 0) offset += listState.dispatchRawDelta(minOf(down, 25f))
        else if (up > 0) offset += listState.dispatchRawDelta(-minOf(up, 25f))
        val center = cur.offset + offset + cur.size / 2f
        val lo = header + minPos
        val hi = header + count() - 1
        val target = items.firstOrNull { it.index != idx && it.index in lo..hi && center > it.offset && center < it.offset + it.size }
            ?: return
        onMove(idx - header, target.index - header)
        offset += cur.offset - target.offset
        draggingIndex = target.index
    }

    fun end() {
        val idx = draggingIndex
        if (idx != null && startPos >= 0) {
            val endPos = idx - header
            if (endPos != startPos) onDrop(startPos, endPos)
        }
        draggingIndex = null
        offset = 0f
        startPos = -1
    }
}

/** The ≡ handle you hold to drag a row. */
@Composable
fun DragHandle(state: ReorderState, lazyIndex: Int) {
    val idx by rememberUpdatedState(lazyIndex)
    val haptic = LocalHapticFeedback.current
    Box(
        Modifier.size(48.dp).pointerInput(Unit) {
            detectDragGestures(
                onDragStart = { haptic.performHapticFeedback(HapticFeedbackType.LongPress); state.start(idx) },
                onDragEnd = { state.end() },
                onDragCancel = { state.end() },
            ) { change, amount ->
                change.consume()
                state.drag(amount.y)
            }
        },
        contentAlignment = Alignment.Center,
    ) {
        Icon(Icons.Rounded.DragHandle, "Drag to reorder", tint = JW.dim)
    }
}

// ---------------- Multi-select ----------------

/** Long-press songs to select several; this bar shows what you can do with them. */
@Composable
fun SelectionBar() {
    val sel = UiState.selected
    if (sel.isEmpty()) return
    val playlist = UiState.selectionPlaylist
    Column(Modifier.fillMaxWidth().background(JW.surface2)) {
        Row(Modifier.fillMaxWidth().padding(start = 4.dp, end = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = { UiState.clearSelection() }) { Icon(Icons.Rounded.Close, "Cancel") }
            Text("${sel.size} selected", fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
            Text("Long-press to add more", color = JW.faint, fontSize = 12.sp)
        }
        LazyRow(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            item { SelAction(Icons.Rounded.PlayArrow, "Play") { PlayerUi.play(sel); UiState.clearSelection() } }
            item { SelAction(Icons.Rounded.Shuffle, "Shuffle") { PlayerUi.play(sel, shuffled = true); UiState.clearSelection() } }
            item { SelAction(Icons.Rounded.SkipNext, "Play next") { PlayerUi.playNext(sel); UiState.clearSelection() } }
            item { SelAction(Icons.AutoMirrored.Rounded.QueueMusic, "Queue") { PlayerUi.addToQueue(sel); UiState.clearSelection() } }
            item { SelAction(Icons.AutoMirrored.Rounded.PlaylistAdd, "Playlist") { UiState.addToPlaylist = sel; UiState.clearSelection() } }
            item {
                SelAction(Icons.Rounded.Favorite, "Favorite") {
                    sel.filter { !Library.isFavorite(it) }.forEach { Library.toggleFavorite(it) }
                    Library.toast("Added ${sel.size} to favorites")
                    UiState.clearSelection()
                }
            }
            if (sel.any { Server.owns(it) } && Server.signedIn && !Settings.offline) {
                item { SelAction(Icons.Rounded.Download, "Download") { Downloads.enqueue(sel); UiState.clearSelection() } }
            }
            if (playlist != null) {
                item {
                    SelAction(Icons.Rounded.Delete, "Remove") {
                        sel.forEach { Library.removeFromPlaylist(playlist, it.key) }
                        UiState.clearSelection()
                    }
                }
            }
        }
    }
}

@Composable
private fun SelAction(icon: ImageVector, label: String, onClick: () -> Unit) {
    Column(
        Modifier.width(72.dp).padding(vertical = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        IconButton(onClick = onClick) { Icon(icon, label, tint = JW.text) }
        Text(label, fontSize = 11.sp, color = JW.dim)
    }
}
