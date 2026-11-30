package com.andy.jellywave.core.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/** The AirPlay button (pick speakers, a TV or headphones to play on). Only on the iPhone and iPad. */
@Composable
expect fun AirPlayButton(modifier: Modifier = Modifier)
