package com.andy.jellywave.ui

import com.andy.jellywave.record
import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import com.andy.jellywave.AutoEq
import com.andy.jellywave.Library
import com.andy.jellywave.OutputRoute
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.RoomTune
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Room tuning: play a sweep through the speaker, listen with the phone, and even out what the room does. */
@Composable
fun RoomTuneScreen() {
    val ctx = LocalContext.current
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableFloatStateOf(0f) }
    var result by remember { mutableStateOf<RoomTune.Result?>(null) }
    var error by remember { mutableStateOf<String?>(null) }

    fun run() {
        busy = true
        error = null
        result = null
        progress = 0f
        // The music stops while the phone listens (it would be measured too), and comes back after.
        val wasPlaying = PlayerUi.isPlaying
        if (wasPlaying) PlayerUi.toggle()
        scope.launch {
            runCatching {
                kotlinx.coroutines.delay(700)
                withContext(Dispatchers.Default) {
                    val (heard, played) = RoomTune.record(ctx) { p -> progress = p }
                    RoomTune.analyze(heard, played, OutputRoute.name)
                }
            }.onSuccess { result = it }.onFailure { error = it.message ?: "Something went wrong. Try again." }
            busy = false
            if (wasPlaying && !PlayerUi.isPlaying) PlayerUi.toggle()
        }
    }

    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { ok ->
        if (ok) run() else error = "Room tuning needs the microphone to hear the test sound. It only listens while you're measuring."
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Tune to your room", "For ${OutputRoute.name}")
        Text(
            "Sonicwave plays a 6-second sweep through your speaker and listens with your phone's microphone, then evens out what your speaker and room do to the sound: boomy bass, harsh or dull spots.",
            color = JW.dim, fontSize = 14.sp, modifier = Modifier.padding(horizontal = 20.dp),
        )
        val r = result
        if (r == null) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("1. Put the phone where you usually sit, at ear height, pointing at the speaker.", fontSize = 15.sp)
                Text("2. Keep the room quiet for a few seconds.", fontSize = 15.sp)
                Text("3. Set the volume to how loud you usually listen.", fontSize = 15.sp)
            }
        }
        if (busy) {
            Text(if (progress < 0.14f) "Listening to the room…" else if (progress < 0.9f) "Playing the sweep…" else "Working it out…",
                fontSize = 16.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
            LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp))
        }
        error?.let { Text(it, color = Color(0xFFFF6B6B), fontSize = 14.sp, modifier = Modifier.padding(20.dp)) }
        if (r != null) {
            Spacer(Modifier.height(8.dp))
            // Dashed: how it measured. Bright: with the correction.
            EqGraph(r.corrected, r.measured, emptyList(), Modifier.padding(horizontal = 16.dp, vertical = 8.dp).fillMaxWidth().height(170.dp))
            Text("Dashed: how your speaker sounds in this room.  Bright: with the correction.", color = JW.faint, fontSize = 11.sp, modifier = Modifier.padding(horizontal = 20.dp))
            Text(r.summary, fontSize = 15.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 10.dp))
            Row(Modifier.padding(horizontal = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = {
                    AutoEq.use(r.profile)
                    Library.toast("Room correction on for ${OutputRoute.name}")
                    nav.pop()
                }) { Text("Use it") }
                OutlinedButton(onClick = { run() }, enabled = !busy) { Text("Measure again") }
            }
        } else {
            Button(
                onClick = {
                    if (ContextCompat.checkSelfPermission(ctx, Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) run()
                    else ask.launch(Manifest.permission.RECORD_AUDIO)
                },
                enabled = !busy,
                shape = RoundedCornerShape(26.dp),
                modifier = Modifier.padding(20.dp).fillMaxWidth().height(52.dp),
            ) { Text(if (error != null) "Try again" else "Start", fontSize = 16.sp, fontWeight = FontWeight.Bold) }
        }
        Text(
            "Saved for this output only (the phone speaker or this Bluetooth speaker). Turn it off any time on the Equalizer screen.",
            color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 12.dp),
        )
    }
}
