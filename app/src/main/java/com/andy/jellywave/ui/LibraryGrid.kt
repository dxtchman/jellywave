package com.andy.jellywave.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

// The phone's side of what the library grids need; the desktop app has its own (core/.../ui/DesktopApp.kt).

/** The smallest a library tile (album, song, artist) gets: three across on a phone. */
@Composable
fun libraryCell(): Dp = 108.dp

/** Right-click opens a menu on a computer; on the phone, long-press and ⋮ do that. */
@Suppress("UNUSED_PARAMETER")
fun Modifier.onRightClick(action: () -> Unit): Modifier = this
