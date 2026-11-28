package com.andy.jellywave.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Dj
import com.andy.jellywave.Mix
import com.andy.jellywave.Mixes
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings

private val personalKinds = setOf("onrepeat", "picks", "daily", "genre", "rediscover", "fresh", "favorites")

@Composable
fun ForYouTab() {
    val nav = LocalNav.current
    val mixes by remember { derivedStateOf { Mixes.build() } }
    val personal = mixes.filter { it.kind in personalKinds }
    val moods = mixes.filter { it.kind == "mood" }
    val decades = mixes.filter { it.kind == "decade" }

    LazyVerticalGrid(
        columns = GridCells.Adaptive(160.dp),
        contentPadding = PaddingValues(horizontal = 8.dp, vertical = 4.dp),
        modifier = Modifier.fillMaxSize(),
    ) {
        item(span = { GridItemSpan(maxLineSpan) }) { DjCard() }
        section("Made for you", personal) { nav.push(Route.MixR(it.id)) }
        section("Moods", moods) { nav.push(Route.MixR(it.id)) }
        section("Decades", decades) { nav.push(Route.MixR(it.id)) }
        if (moods.isEmpty()) {
            item(span = { GridItemSpan(maxLineSpan) }) {
                Text(
                    "Mood mixes are built from genre tags. Songs without a genre won't show up in moods yet.",
                    color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(12.dp),
                )
            }
        }
        item(span = { GridItemSpan(maxLineSpan) }) { Spacer(Modifier.height(24.dp)) }
    }
}

private fun LazyGridScope.section(title: String, list: List<Mix>, onOpen: (Mix) -> Unit) {
    if (list.isEmpty()) return
    item(span = { GridItemSpan(maxLineSpan) }) {
        Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, modifier = Modifier.padding(start = 8.dp, top = 18.dp, bottom = 4.dp))
    }
    items(list, key = { it.id }) { m -> MixCard(m) { onOpen(m) } }
}

@Composable
private fun DjCard() {
    val brush = Brush.linearGradient(listOf(JW.accent, Color(0xFF3B1E6E), Color(0xFF0E0F14)))
    Box(
        Modifier.fillMaxWidth().padding(8.dp).clip(RoundedCornerShape(22.dp)).background(brush).padding(18.dp),
    ) {
        Column {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Rounded.GraphicEq, null, tint = Color.White, modifier = Modifier.size(30.dp))
                Spacer(Modifier.width(8.dp))
                Text("DJ", fontSize = 30.sp, fontWeight = FontWeight.ExtraBold, color = Color.White, modifier = Modifier.weight(1f))
                IconButton(onClick = { Settings.djVoice = !Settings.djVoice }) {
                    Icon(
                        if (Settings.djVoice) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                        if (Settings.djVoice) "Voice on" else "Voice off",
                        tint = Color.White,
                    )
                }
            }
            Text(
                if (Dj.active) "Now playing: ${Dj.setLabel.ifBlank { "your mix" }}"
                else "An endless mix of your music with a voice host. It moves through what you've had on repeat, your daily mixes, moods and throwbacks.",
                color = Color.White.copy(alpha = 0.85f), fontSize = 13.sp,
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                if (Dj.active) {
                    Button(
                        onClick = { Dj.stop() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White.copy(alpha = 0.2f), contentColor = Color.White),
                    ) { Icon(Icons.Rounded.Stop, null); Spacer(Modifier.width(6.dp)); Text("Stop DJ") }
                    Button(
                        onClick = { PlayerUi.startDj() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    ) { Text("Start over") }
                } else {
                    Button(
                        onClick = { PlayerUi.startDj() },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = Color.Black),
                    ) { Icon(Icons.Rounded.PlayArrow, null); Spacer(Modifier.width(6.dp)); Text("Start DJ") }
                }
            }
        }
    }
}

@Composable
private fun MixCard(m: Mix, onClick: () -> Unit) {
    Column(Modifier.clickable(onClick = onClick).padding(8.dp)) {
        Box(Modifier.fillMaxWidth().aspectRatio(1f).clip(RoundedCornerShape(14.dp))) {
            Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(m.c1), Color(m.c2)))))
            Art(
                m.tracks.firstNotNullOfOrNull { it.art },
                Modifier.align(Alignment.BottomEnd).fillMaxSize(0.62f).padding(0.dp),
                corner = 0.dp,
                size = 300,
            )
            Box(
                Modifier.fillMaxSize().background(
                    Brush.verticalGradient(listOf(Color(m.c1).copy(alpha = 0.9f), Color(m.c1).copy(alpha = 0.35f), Color.Transparent)),
                ),
            )
            Text(
                m.title,
                color = Color.White,
                fontWeight = FontWeight.ExtraBold,
                fontSize = 19.sp,
                lineHeight = 22.sp,
                modifier = Modifier.padding(12.dp),
            )
        }
        Spacer(Modifier.height(6.dp))
        Text(m.subtitle, color = JW.dim, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
fun MixScreen(id: String) {
    val mix by remember(id) { derivedStateOf { Mixes.byId(id) } }
    val m = mix
    if (m == null) {
        Column { TopBar("Mix"); EmptyState("Mix not available", "Mixes refresh daily as your library and listening change.") }
        return
    }
    TrackListScreen(m.title, "${m.subtitle} • ${m.tracks.size} songs", m.tracks)
}
