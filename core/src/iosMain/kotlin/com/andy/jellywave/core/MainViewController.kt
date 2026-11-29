package com.andy.jellywave.core

import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import com.andy.jellywave.core.ui.JellywaveApp
import platform.UIKit.UIViewController

/** The whole app as one screen for the iOS app (iosApp/) to show. */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController = ComposeUIViewController {
    JellywaveApp(remember { IosPlatform() }, remember { IosEngine() })
}
