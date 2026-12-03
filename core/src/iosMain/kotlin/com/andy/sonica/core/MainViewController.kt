package com.andy.sonica.core

import androidx.compose.runtime.remember
import androidx.compose.ui.window.ComposeUIViewController
import com.andy.sonica.core.ui.SonicaApp
import platform.UIKit.UIViewController

/** The whole app as one screen for the iOS app (iosApp/) to show. */
@Suppress("FunctionName", "unused")
fun MainViewController(): UIViewController = ComposeUIViewController {
    SonicaApp(remember { IosPlatform() }, remember { IosEngine() })
}
