package com.andy.jellywave.core.ui

import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.UIKitView
import platform.AVKit.AVRoutePickerView
import platform.UIKit.UIColor

/** Apple's own AirPlay button: tapping it shows the speakers, TVs and headphones nearby. */
@Composable
actual fun AirPlayButton(modifier: Modifier) {
    UIKitView(
        factory = {
            AVRoutePickerView().apply {
                tintColor = UIColor.lightGrayColor
                activeTintColor = UIColor.orangeColor
                prioritizesVideoDevices = false
                backgroundColor = UIColor.clearColor
            }
        },
        modifier = modifier.size(44.dp),
    )
}
