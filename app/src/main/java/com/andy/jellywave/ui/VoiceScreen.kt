package com.andy.jellywave.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.PcVoice
import com.andy.jellywave.Settings

/** Pick the DJ's voice from the ones on your PC. */
@Composable
fun VoiceScreen() {
    LaunchedEffect(Unit) { PcVoice.refresh() }
    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TopBar("DJ voice")
            Text(
                "Voices that sound like a real person, made by Chatterbox on your PC's graphics card and sent through your Jellyfin server. " +
                    "Your PC needs to be on for the DJ to talk. Tap a voice to pick it and hear it.",
                color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            if (PcVoice.status.isNotEmpty()) {
                Text(PcVoice.status, color = JW.accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            if (PcVoice.voices.isEmpty() && PcVoice.status.startsWith("Can't")) {
                TextButton(onClick = { PcVoice.refresh() }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Try again") }
            }
            Spacer(Modifier.height(4.dp))
        }
        items(PcVoice.voices, key = { it.id }) { v ->
            val selected = Settings.djPcVoice == v.id
            Row(
                Modifier.fillMaxWidth().clickable { Settings.djPcVoice = v.id; PcVoice.preview(v) }
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (selected) JW.accent else JW.faint)
                Spacer(Modifier.width(14.dp))
                Text(v.name, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium, modifier = Modifier.weight(1f))
                IconButton(onClick = { PcVoice.preview(v) }) {
                    if (PcVoice.busyId == v.id) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.PlayCircle, "Preview", modifier = Modifier.size(30.dp))
                }
            }
        }
        item {
            SectionTitle("Add your own voice")
            Text(
                "Put a 5–20 second clip of one person talking (WAV, MP3 or FLAC) in ~/.local/share/jellywave-voice/voices on your PC. " +
                    "The file name becomes the voice's name, and it shows up here the next time you open this screen.",
                color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp),
            )
            Spacer(Modifier.height(40.dp))
        }
    }
}
