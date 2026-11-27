package com.andy.jellywave.ui

import android.content.Intent
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Cloud
import androidx.compose.material.icons.rounded.PlayCircle
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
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
private fun VoiceRow(title: String, subtitle: String, selected: Boolean, onSelect: () -> Unit, onPreview: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(onClick = onSelect).padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            if (selected) Icons.Rounded.CheckCircle else Icons.Rounded.RadioButtonUnchecked,
            null,
            tint = if (selected) JW.accent else JW.faint,
        )
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(title, fontSize = 16.sp, fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium)
            Text(subtitle, color = JW.dim, fontSize = 13.sp)
        }
        IconButton(onClick = onPreview) { Icon(Icons.Rounded.PlayCircle, "Preview", tint = JW.text, modifier = Modifier.size(30.dp)) }
    }
}

@Composable
fun VoiceScreen() {
    val ctx = LocalContext.current
    var engine by remember { mutableStateOf(Settings.djEngine) }
    var gender by remember { mutableStateOf("All") }
    var accent by remember { mutableStateOf("All") }
    var phone by remember { mutableStateOf<List<DjVoice.PhoneVoice>?>(null) }
    var rate by remember { mutableFloatStateOf(Settings.djRate) }
    LaunchedEffect(Unit) { DjVoice.phoneVoices(ctx) { phone = it } }
    LaunchedEffect(Unit) { Kokoro.installed }

    LazyColumn(Modifier.fillMaxSize()) {
        item {
            TopBar("DJ voice")
            Chips(listOf("AI voice", "Phone voices"), if (engine == "ai") "AI voice" else "Phone voices") {
                engine = if (it == "AI voice") "ai" else "phone"
                Settings.djEngine = engine
                gender = "All"; accent = "All"
            }
            Spacer(Modifier.height(6.dp))
        }

        if (engine == "ai") {
            item {
                Text(
                    "Natural-sounding neural voices (Kokoro) that run on your phone. Free, private, and they work offline.",
                    color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                )
            }
            if (!Kokoro.installedState) {
                item { AiDownloadCard() }
            } else {
                item {
                    Chips(listOf("All", "Female", "Male"), gender) { gender = it }
                    Spacer(Modifier.height(6.dp))
                    Chips(listOf("All", "American", "British"), accent) { accent = it }
                    Spacer(Modifier.height(6.dp))
                }
                val list = DjVoice.aiVoices.filter { (gender == "All" || it.gender == gender) && (accent == "All" || it.accent == accent) }
                items(list, key = { "ai${it.sid}" }) { v ->
                    VoiceRow(
                        v.name, "${v.gender} • ${v.accent}", Settings.djAiVoice == v.sid,
                        onSelect = { Settings.djAiVoice = v.sid; DjVoice.previewAi(v.sid) },
                        onPreview = { DjVoice.previewAi(v.sid) },
                    )
                }
                item {
                    TextButton(onClick = { Kokoro.delete() }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Remove AI voices from phone") }
                }
            }
        } else {
            val voices = phone
            if (voices == null) {
                item { Text("Loading voices…", color = JW.dim, modifier = Modifier.padding(20.dp)) }
            } else {
                val accents = listOf("All") + voices.map { it.accent }.distinct()
                val hasGender = voices.any { it.gender != null }
                item {
                    Text(
                        "Voices from your phone's text-to-speech engine. More accents, but more robotic than the AI voices.",
                        color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp),
                    )
                    if (hasGender) {
                        Chips(listOf("All", "Female", "Male"), gender) { gender = it }
                        Spacer(Modifier.height(6.dp))
                    }
                    Chips(accents, accent) { accent = it }
                    Spacer(Modifier.height(6.dp))
                }
                val list = voices.filter { (accent == "All" || it.accent == accent) && (gender == "All" || it.gender == gender) }
                val counters = HashMap<String, Int>()
                val named = list.map { v ->
                    val n = (counters[v.accent] ?: 0) + 1
                    counters[v.accent] = n
                    v to "${v.accent} ${v.gender?.lowercase() ?: "voice"} $n"
                }
                items(named, key = { it.first.id }) { (v, label) ->
                    val tags = listOfNotNull(v.gender, if (v.hd) "HD" else null, if (v.online) "needs internet" else "offline")
                    VoiceRow(
                        label.replaceFirstChar { it.uppercase() }, tags.joinToString(" • "),
                        Settings.djPhoneVoice == v.id,
                        onSelect = { Settings.djPhoneVoice = v.id; DjVoice.previewPhone(ctx, v.id) },
                        onPreview = { DjVoice.previewPhone(ctx, v.id) },
                    )
                }
                if (voices.isEmpty()) item { Text("No English voices found. Install some below.", color = JW.dim, modifier = Modifier.padding(20.dp)) }
                item {
                    TextButton(
                        onClick = { runCatching { ctx.startActivity(Intent("com.android.settings.TTS_SETTINGS").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)) } },
                        modifier = Modifier.padding(horizontal = 8.dp),
                    ) { Text("Get more phone voices (text-to-speech settings)") }
                }
            }
        }

        item {
            SectionTitle("Speaking speed")
            Row(Modifier.padding(horizontal = 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Slider(rate, { rate = Math.round(it * 20) / 20f }, valueRange = 0.7f..1.4f, onValueChangeFinished = { Settings.djRate = rate }, modifier = Modifier.weight(1f))
                Text("%.2fx".format(Locale.US, rate), color = JW.dim, fontSize = 13.sp, modifier = Modifier.width(52.dp))
            }
            Spacer(Modifier.height(40.dp))
        }
    }
}

@Composable
private fun AiDownloadCard() {
    Column(
        Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(16.dp)).background(JW.surface2).padding(16.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Rounded.Cloud, null, tint = JW.accent)
            Spacer(Modifier.width(10.dp))
            Text("Download AI voices", fontWeight = FontWeight.Bold, fontSize = 17.sp)
        }
        Spacer(Modifier.height(6.dp))
        Text(
            "One-time download of a few hundred MB (use Wi-Fi). Includes 11 voices: female and male, American and British.",
            color = JW.dim, fontSize = 13.sp,
        )
        Spacer(Modifier.height(12.dp))
        when (Kokoro.state) {
            "downloading" -> {
                LinearProgressIndicator(progress = { Kokoro.progress }, modifier = Modifier.fillMaxWidth())
                Spacer(Modifier.height(6.dp))
                Text(
                    "Downloading… ${(Kokoro.progress * 100).toInt()}%" + if (Kokoro.totalMb > 0) " of %.0f MB".format(Locale.US, Kokoro.totalMb) else "",
                    color = JW.dim, fontSize = 13.sp,
                )
            }
            "installing" -> Text("Setting up…", color = JW.dim, fontSize = 13.sp)
            else -> {
                if (Kokoro.state == "error") Text("Download failed: ${Kokoro.error}", color = androidx.compose.ui.graphics.Color(0xFFFF6B6B), fontSize = 13.sp)
                Button(onClick = { Kokoro.download() }) { Text(if (Kokoro.state == "error") "Try again" else "Download") }
            }
        }
        Box(Modifier.height(2.dp))
    }
}
