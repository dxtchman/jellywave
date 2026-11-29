package com.andy.jellywave.core

import com.russhwolf.settings.NSUserDefaultsSettings
import com.russhwolf.settings.Settings
import platform.Foundation.*
import platform.UIKit.*

/** iPhone and iPad. */
class IosPlatform : Platform {
    override val name = "iOS"
    override val deviceName: String = UIDevice.currentDevice.name
    override val dataDir: String =
        ((NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String) ?: "") + "/Jellywave"
    override val settings: Settings = NSUserDefaultsSettings(NSUserDefaults.standardUserDefaults)

    /** What Apple's player plays as it is; anything else (Ogg, Opus, WMA...) the server converts to MP3. */
    override val stream = StreamProfile(direct = setOf("mp3", "aac", "m4a", "m4b", "mp4", "flac", "alac", "wav", "aiff", "aif", "caf"), opus = false)
    override val isPhone = true

    override fun openUrl(url: String) {
        val u = NSURL(string = url)
        UIApplication.sharedApplication.openURL(u, options = emptyMap<Any?, Any?>(), completionHandler = null)
    }
}
