package com.andy.jellywave.core.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color

/** The same dark look as the Android app. */
object JW {
    val bg = Color(0xFF0E0F14)
    val surface = Color(0xFF171922)
    val surface2 = Color(0xFF20232E)
    val text = Color(0xFFF1F1F5)
    val dim = Color(0xFF9A9DAE)
    val faint = Color(0xFF5F6273)
    val accent = Color(0xFFB66CF0)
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
