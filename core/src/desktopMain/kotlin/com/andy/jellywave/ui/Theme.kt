package com.andy.jellywave.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import com.andy.jellywave.Settings

object JW {
    val bg = Color(0xFF0E0F14)
    val surface = Color(0xFF171922)
    val surface2 = Color(0xFF20232E)
    val text = Color(0xFFF1F1F5)
    val dim = Color(0xFF9A9DAE)
    val faint = Color(0xFF5F6273)

    /** Tangerine is Jellywave's own color and the default. (Saved as an index: see Settings.accent.) */
    val accents = listOf(
        "Tangerine" to Color(0xFFFF7A1A),
        "Ultraviolet" to Color(0xFFB66CF0),
        "Ocean" to Color(0xFF00A4DC),
        "Neon pink" to Color(0xFFFF4FA3),
        "Toxic green" to Color(0xFF2BD67B),
        "Blood red" to Color(0xFFE5383B),
        "Gold" to Color(0xFFFFC145),
        "Ice" to Color(0xFF8BE9FD),
    )

    val accent: Color get() = accents.getOrElse(Settings.accent) { accents[0] }.second
}

@Composable
fun JellywaveTheme(content: @Composable () -> Unit) {
    val a = JW.accent
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = a,
            onPrimary = Color.Black,
            secondary = a,
            onSecondary = Color.Black,
            tertiary = a,
            background = JW.bg,
            onBackground = JW.text,
            surface = JW.surface,
            onSurface = JW.text,
            surfaceVariant = JW.surface2,
            onSurfaceVariant = JW.dim,
            surfaceContainer = JW.surface,
            surfaceContainerHigh = JW.surface2,
            surfaceContainerHighest = JW.surface2,
            surfaceContainerLow = JW.surface,
            outline = JW.faint,
        ),
        content = content,
    )
}
