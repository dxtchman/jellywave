package com.andy.jellywave.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.DjVoice
import com.andy.jellywave.Kokoro
import com.andy.jellywave.Settings
import java.util.Locale

@Composable
private fun Chips(options: List<String>, selected: String, onSelect: (String) -> Unit) {
    LazyRow(contentPadding = PaddingValues(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { o ->
            FilterChip(
                selected = o == selected,
                onClick = { onSelect(o) },
                label = { Text(o) },
                colors = FilterChipDefaults.filterChipColors(selectedContainerColor = JW.accent.copy(alpha = 0.22f), selectedLabelColor = JW.text),
            )
        }
    }
}

@Composable
fun VoiceScreen() {
    var gender by remember { mutableStateOf("All") }
    var accent by remember { mutableStateOf("All") }
    var rate by remember { mutableFloatStateOf(Settings.djRate) }
    var testing by remember { mutableStateOf(false) }
    var testLog by remember { mutableStateOf("") }
    LaunchedEffect(Unit) { Kokoro.warmUp() }
    val list = DjVoice.voices.filter { (gender == "All" || it.gender == gender) && (accent == "All" || it.accent == accent) }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TopBar("DJ voice")
            Text(
                "41 natural AI voices built into Jellywave. They run on your phone, so they're free and work offline. Tap a voice to pick it, or ▶ to hear it.",
                color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
            )
            if (Kokoro.status.isNotEmpty()) Text(Kokoro.status, color = JW.accent, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp))
            Kokoro.error?.let { Text(it, color = androidx.compose.ui.graphics.Color(0xFFFF6B6B), fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)) }
            Spacer(Modifier.height(8.dp))
            Chips(listOf("All", "Female", "Male"), gender) { gender = it }
            Spacer(Modifier.height(6.dp))
            Chips(listOf("All") + DjVoice.accents, accent) { accent = it }
            if (accent !in listOf("All", "American", "British")) {
                Text("These voices are made for other languages, so they speak English with an accent. Some sound better than others.", color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp))
            }
            Spacer(Modifier.height(6.dp))
        }
        items(list, key = { it.sid }) { v ->
            val selected = Settings.djAiVoice == v.sid
            Row(
                Modifier.fillMaxWidth().clickable { Settings.djAiVoice = v.sid; DjVoice.preview(v.sid) }
                    .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked, null, tint = if (selected) JW.accent else JW.faint)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    Text(v.name, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
                    Text("${v.gender} • ${v.accent}", color = JW.dim, fontSize = 13.sp)
                }
                IconButton(onClick = { DjVoice.preview(v.sid) }) {
                    if (Kokoro.busySid == v.sid) CircularProgressIndicator(Modifier.size(24.dp), strokeWidth = 2.dp)
                    else Icon(Icons.Rounded.PlayCircle, "Preview", modifier = Modifier.size(30.dp))
                }
            }
        }
        item {
            SectionTitle("Voice check")
            Text("If you can't hear the voice, run this and send me a screenshot of the result.", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp))
            Row(Modifier.padding(horizontal = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton(onClick = {
                    if (!testing) {
                        testing = true
                        testLog = "Running…"
                        val sid = Settings.djAiVoice
                        Thread {
                            val r = Kokoro.diagnose(sid, play = true)
                            android.os.Handler(android.os.Looper.getMainLooper()).post { testLog = r; testing = false }
                        }.start()
                    }
                }) { Text(if (testing) "Testing…" else "Test voice") }
                if (testing) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
            }
            if (testLog.isNotEmpty()) {
                Text(
                    testLog,
                    fontSize = 12.sp,
                    color = if (testLog.contains("RESULT OK")) JW.text else androidx.compose.ui.graphics.Color(0xFFFF8A8A),
                    fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
        }
        item {
            SectionTitle("Speaking speed")
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Slider(rate, { rate = Math.round(it * 20) / 20f }, valueRange = 0.7f..1.4f, onValueChangeFinished = { Settings.djRate = rate }, modifier = Modifier.weight(1f))
                Text("%.2fx".format(Locale.US, rate), color = JW.dim, fontSize = 13.sp, modifier = Modifier.width(52.dp))
            }
            Text("The first line after opening the app takes a second or two while the voice loads.", color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp))
            Spacer(Modifier.height(40.dp))
        }
    }
}
