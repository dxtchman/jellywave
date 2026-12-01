package com.andy.jellywave.core

import androidx.compose.runtime.remember
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.andy.jellywave.core.ui.JellywaveApp
import kotlinx.browser.document

/** The web version: the whole app in the page (index.html reads the saved files in first, then loads this). */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    document.getElementById("loading")?.remove()
    ComposeViewport(document.body!!) {
        JellywaveApp(remember { WebPlatform() }, remember { WebEngine() })
    }
}
