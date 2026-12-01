package com.andy.jellywave.core

import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.window.ComposeViewport
import com.andy.jellywave.ui.DesktopWindowContent
import com.andy.jellywave.ui.startDesktop
import kotlinx.browser.document
import kotlinx.browser.window

/** Where the app keeps its files in the browser (IndexedDB, through the java.io.File stand-in). */
private const val DATA_DIR = "/sonicwave"

/**
 * The web version: the PC app itself (its code compiled for the browser, see jvm/), with the browser's audio player.
 * index.html reads the saved files in first, then loads this. A narrow window gets the phone layout, a wide one the
 * PC's, exactly as the PC app does.
 */
@OptIn(ExperimentalComposeUiApi::class)
fun main() {
    document.getElementById("loading")?.remove()
    startDesktop(DATA_DIR, WebEngine()) { url -> window.open(url, "_blank") }
    ComposeViewport(document.body!!) {
        DesktopWindowContent(DATA_DIR)
    }
}
