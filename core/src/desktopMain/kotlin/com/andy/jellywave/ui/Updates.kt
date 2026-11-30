package com.andy.jellywave.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.andy.jellywave.Settings
import com.andy.jellywave.Updater

// Also in the other app (Android: app/.../ui/Updates.kt, desktop: core/src/desktopMain/.../ui/Updates.kt).

/** A new version downloaded in the background: offered once (it stays in Settings → Updates after "Later"). */
@Composable
fun UpdatePrompt() {
    val ready = Updater.ready ?: return
    if (ready <= Settings.updateOffered) return
    val ctx = LocalContext.current
    AlertDialog(
        onDismissRequest = { Settings.updateOffered = ready },
        containerColor = JW.surface,
        title = { Text("A new Jellywave is ready") },
        text = { Text("Build $ready has downloaded. Install it now? Jellywave restarts on the new version and keeps everything as it was.") },
        confirmButton = {
            TextButton(onClick = { Settings.updateOffered = ready; Updater.install(ctx) }) { Text("Install now") }
        },
        dismissButton = {
            TextButton(onClick = { Settings.updateOffered = ready }) { Text("Later") }
        },
    )
}
