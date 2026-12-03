package com.andy.sonica.ui

import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.platform.LocalContext
import com.andy.sonica.Settings
import com.andy.sonica.Updater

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
        title = { Text("A new Sonica is ready") },
        text = { Text("Build $ready has downloaded. Install it now? Sonica restarts on the new version and keeps everything as it was.") },
        confirmButton = {
            TextButton(onClick = { Settings.updateOffered = ready; Updater.install(ctx) }) { Text("Install now") }
        },
        dismissButton = {
            TextButton(onClick = { Settings.updateOffered = ready }) { Text("Later") }
        },
    )
}
