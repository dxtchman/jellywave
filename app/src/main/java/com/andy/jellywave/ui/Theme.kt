package com.andy.jellywave.ui

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.foundation.layout.size
import androidx.compose.ui.unit.dp
import androidx.compose.ui.Modifier
import com.andy.jellywave.Settings

/** The app's base colors, dark or light (Settings → Look). The full-screen player always uses the dark ones. */
data class JwColors(val bg: Color, val surface: Color, val surface2: Color, val text: Color, val dim: Color, val faint: Color, val dark: Boolean)

val DarkColors = JwColors(Color(0xFF0E0F14), Color(0xFF171922), Color(0xFF20232E), Color(0xFFF1F1F5), Color(0xFF9A9DAE), Color(0xFF5F6273), true)
val LightColors = JwColors(Color(0xFFF6F6F9), Color(0xFFFFFFFF), Color(0xFFE9E9F0), Color(0xFF15161C), Color(0xFF5D6072), Color(0xFF9497A8), false)

val LocalJwColors = androidx.compose.runtime.staticCompositionLocalOf { DarkColors }

object JW {
    val bg: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalJwColors.current.bg
    val surface: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalJwColors.current.surface
    val surface2: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalJwColors.current.surface2
    val text: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalJwColors.current.text
    val dim: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalJwColors.current.dim
    val faint: Color @Composable @androidx.compose.runtime.ReadOnlyComposable get() = LocalJwColors.current.faint

    /** Tangerine is Sonicwave's own color and the default. (Saved as an index: see Settings.accent.) */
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

/** The app's colors: dark by default, light with Settings → Look → Light. [dark] forces them (the player is always dark). */
@Composable
fun JellywaveTheme(dark: Boolean = !Settings.lightMode, content: @Composable () -> Unit) {
    val c = if (dark) DarkColors else LightColors
    val a = JW.accent
    val base = if (dark) androidx.compose.material3.darkColorScheme() else androidx.compose.material3.lightColorScheme()
    androidx.compose.runtime.CompositionLocalProvider(LocalJwColors provides c) {
        MaterialTheme(
            colorScheme = base.copy(
                primary = a,
                onPrimary = Color.Black,
                secondary = a,
                onSecondary = Color.Black,
                tertiary = a,
                background = c.bg,
                onBackground = c.text,
                surface = c.surface,
                onSurface = c.text,
                surfaceVariant = c.surface2,
                onSurfaceVariant = c.dim,
                surfaceContainer = c.surface,
                surfaceContainerHigh = c.surface2,
                surfaceContainerHighest = c.surface2,
                surfaceContainerLow = c.surface,
                surfaceContainerLowest = c.bg,
                outline = c.faint,
                outlineVariant = c.surface2,
            ),
            content = content,
        )
    }
}

/** Dark or light, as two buttons (Settings → Look, and the welcome screen). */
@Composable
fun ThemeToggle(modifier: Modifier = Modifier) {
    androidx.compose.foundation.layout.Row(modifier, horizontalArrangement = androidx.compose.foundation.layout.Arrangement.spacedBy(8.dp)) {
        listOf(false to "Dark", true to "Light").forEach { (light, label) ->
            val on = Settings.lightMode == light
            androidx.compose.material3.FilterChip(
                selected = on,
                onClick = { Settings.lightMode = light },
                label = { androidx.compose.material3.Text(label) },
                leadingIcon = {
                    androidx.compose.material3.Icon(
                        if (light) androidx.compose.material.icons.Icons.Rounded.LightMode else androidx.compose.material.icons.Icons.Rounded.DarkMode,
                        null, modifier = Modifier.size(18.dp),
                    )
                },
            )
        }
    }
}
