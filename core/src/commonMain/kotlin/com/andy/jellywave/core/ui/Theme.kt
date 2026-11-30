package com.andy.jellywave.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

/** The same dark look as the Android app. */
object JW {
    val bg = Color(0xFF0E0F14)
    val surface = Color(0xFF171922)
    val surface2 = Color(0xFF20232E)
    val text = Color(0xFFF1F1F5)
    val dim = Color(0xFF9A9DAE)
    val faint = Color(0xFF5F6273)
    /** Tangerine is Sonicwave's own color and the default (the same choices, in the same order, as the Android app). */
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

    /** Which of [accents] is picked (saved by AppState.changeAccent). */
    var accentIndex by androidx.compose.runtime.mutableIntStateOf(0)

    val accent: Color get() = accents.getOrElse(accentIndex) { accents[0] }.second
    val accent2 = Color(0xFF00A4DC)
    val error = Color(0xFFFF6B6B)
}

@Composable
fun JellywaveTheme(content: @Composable () -> Unit) {
    MaterialTheme(
        colorScheme = darkColorScheme(
            primary = JW.accent,
            onPrimary = Color.Black,
            secondary = JW.accent2,
            onSecondary = Color.Black,
            tertiary = JW.accent,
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
            error = JW.error,
        ),
        typography = Typography(),
        content = content,
    )
}
