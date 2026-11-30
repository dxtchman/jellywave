package com.andy.jellywave.desktop

import com.andy.jellywave.MediaControls
import com.andy.jellywave.desktop.audio.Outputs

/** The system's media controls for this computer: MPRIS on Linux, Now Playing on the Mac. */
object SystemMediaControls {
    fun create(dataDir: String): MediaControls.Impl? = runCatching {
        when {
            Outputs.isLinux -> Mpris.start()
            Outputs.isMac -> MacNowPlaying.start(dataDir)
            else -> null
        }
    }.getOrNull()
}
