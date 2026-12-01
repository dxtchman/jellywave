package com.andy.jellywave.ui

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.WebHost

/** "‹ Jellyfin", top left in Sonicwave Web when it was opened from Jellyfin (nothing on the PC). */
@Composable
fun BackToJellyfin(modifier: Modifier = Modifier) {
    val back = WebHost.backToJellyfin ?: return
    TextButton(onClick = back, modifier = modifier, contentPadding = PaddingValues(horizontal = 8.dp)) {
        Icon(Icons.AutoMirrored.Rounded.ArrowBack, null, tint = JW.dim, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(4.dp))
        Text("Jellyfin", color = JW.dim, fontSize = 14.sp, maxLines = 1)
    }
}
