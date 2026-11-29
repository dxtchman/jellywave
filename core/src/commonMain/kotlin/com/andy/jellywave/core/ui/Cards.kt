package com.andy.jellywave.core.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.requiredSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import com.andy.jellywave.core.AppState
import kotlinx.coroutines.launch

/** PNG bytes of a picture (Skia on desktop and iPhone). */
expect fun ImageBitmap.toPng(): ByteArray

/**
 * Shows a card to share and shares it: the card is drawn at full size ([widthPx] x [heightPx] pixels), shown
 * scaled down, and turned into a picture when you tap Share. [content] gets the card's width to size things by.
 */
@Composable
fun ShareCardDialog(app: AppState, widthPx: Int, heightPx: Int, fileName: String, text: String, onDismiss: () -> Unit, content: @Composable (Dp) -> Unit) {
    val layer = rememberGraphicsLayer()
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    val density = LocalDensity.current
    val w = with(density) { widthPx.toDp() }
    val h = with(density) { heightPx.toDp() }
    val shownW = 300.dp
    val scale = shownW / w
    Dialog(onDismissRequest = onDismiss) {
        Column(Modifier.clip(RoundedCornerShape(20.dp)).background(JW.surface).padding(16.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.size(shownW, h * scale), contentAlignment = Alignment.Center) {
                Box(
                    Modifier.requiredSize(w, h)
                        .graphicsLayer { scaleX = scale; scaleY = scale }
                        .drawWithContent {
                            layer.record { this@drawWithContent.drawContent() }
                            drawLayer(layer)
                        },
                ) { content(w) }
            }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = onDismiss) { Text("Cancel", color = JW.dim) }
                Button(onClick = {
                    busy = true
                    scope.launch {
                        val png = runCatching { layer.toImageBitmap().toPng() }.getOrNull()
                        if (png == null || png.isEmpty()) app.toast("Couldn't make the picture") else app.platform.shareImage(png, fileName, text)?.let { app.toast(it) }
                        busy = false
                        onDismiss()
                    }
                }, enabled = !busy) { Text(if (app.platform.isPhone) "Share" else "Save and copy") }
            }
        }
    }
}

/** A lyric card: cover, song and artist on top, the lines in big bold type, on the accent color. */
@Composable
fun LyricCard(app: AppState, art: String?, title: String, artist: String, lines: List<String>, width: Dp) {
    val u = width / 100 // one hundredth of the card's width
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(0xFF3B1E6E), JW.accent.copy(alpha = 0.85f), Color(0xFF00A4DC))))) {
        Column(Modifier.fillMaxSize().padding(u * 8)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Cover(app, art, u * 14, corner = u * 2, px = 400)
                Spacer(Modifier.width(u * 3.5f))
                Column {
                    Text(title, color = Color.White, fontSize = (u.value * 4.2f).sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(artist, color = Color.White.copy(alpha = 0.8f), fontSize = (u.value * 3.6f).sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
            Spacer(Modifier.height(u * 6))
            val long = lines.joinToString("").length > 160
            Text(
                lines.joinToString("\n"), color = Color.White, fontWeight = FontWeight.ExtraBold,
                fontSize = (u.value * if (long) 5.4f else 6.8f).sp, lineHeight = (u.value * if (long) 6.6f else 8.2f).sp,
                modifier = Modifier.weight(1f),
            )
            Text("Jellywave", color = Color.White.copy(alpha = 0.7f), fontSize = (u.value * 3f).sp, fontWeight = FontWeight.Bold)
        }
    }
}

/** A Wrapped story card (9:16). */
@Composable
fun StoryCard(top: String, big: String, bottom: String, c1: Color, c2: Color, width: Dp) {
    val u = width / 100
    Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(c1, c2))), contentAlignment = Alignment.Center) {
        Column(Modifier.fillMaxWidth().padding(u * 9)) {
            Text(top, color = Color.White.copy(alpha = 0.9f), fontSize = (u.value * 4.8f).sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(u * 3))
            Text(big, color = Color.White, fontSize = (u.value * if (big.length > 40) 6.5f else 10f).sp, lineHeight = (u.value * if (big.length > 40) 7.8f else 11f).sp, fontWeight = FontWeight.ExtraBold)
            Spacer(Modifier.height(u * 3))
            Text(bottom, color = Color.White.copy(alpha = 0.85f), fontSize = (u.value * 4.2f).sp)
        }
        Text("Jellywave Wrapped", color = Color.White.copy(alpha = 0.7f), fontSize = (u.value * 3.6f).sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.BottomStart).padding(u * 9))
    }
}

