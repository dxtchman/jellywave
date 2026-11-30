package com.andy.jellywave.core

import com.russhwolf.settings.NSUserDefaultsSettings
import com.russhwolf.settings.Settings
import kotlinx.cinterop.BetaInteropApi
import kotlinx.cinterop.ExperimentalForeignApi
import kotlinx.cinterop.addressOf
import kotlinx.cinterop.usePinned
import kotlinx.coroutines.suspendCancellableCoroutine
import platform.Foundation.*
import platform.UIKit.*
import platform.UniformTypeIdentifiers.UTTypeItem
import platform.darwin.NSObject
import platform.posix.memcpy
import kotlin.coroutines.resume

/** iPhone and iPad. */
class IosPlatform : Platform {
    override val name = "iOS"
    override val deviceName: String = UIDevice.currentDevice.name
    override val dataDir: String =
        ((NSSearchPathForDirectoriesInDomains(NSApplicationSupportDirectory, NSUserDomainMask, true).firstOrNull() as? String) ?: "") + "/Jellywave" // the old name, kept so saved data carries over
    override val settings: Settings = NSUserDefaultsSettings(NSUserDefaults.standardUserDefaults)

    /** What Apple's player plays as it is; anything else (Ogg, Opus, WMA...) the server converts to MP3. */
    override val stream = StreamProfile(direct = setOf("mp3", "aac", "m4a", "m4b", "mp4", "flac", "alac", "wav", "aiff", "aif", "caf"), opus = false)
    override val isPhone = true

    override fun openUrl(url: String) {
        val u = NSURL(string = url)
        UIApplication.sharedApplication.openURL(u, options = emptyMap<Any?, Any?>(), completionHandler = null)
    }

    /** The screen on top, to show pickers and the share sheet from. */
    private fun top(): UIViewController? {
        var vc = UIApplication.sharedApplication.keyWindow?.rootViewController
        while (vc?.presentedViewController != null) vc = vc.presentedViewController
        return vc
    }

    // Kept so the picker's delegate isn't freed while the picker is open.
    private var pickerDelegate: NSObject? = null

    override suspend fun pickFiles(): List<PickedFile> = suspendCancellableCoroutine { cont ->
        val picker = UIDocumentPickerViewController(forOpeningContentTypes = listOf(UTTypeItem), asCopy = true)
        picker.allowsMultipleSelection = true
        val delegate = object : NSObject(), UIDocumentPickerDelegateProtocol {
            override fun documentPicker(controller: UIDocumentPickerViewController, didPickDocumentsAtURLs: List<*>) {
                val files = didPickDocumentsAtURLs.mapNotNull { it as? NSURL }.mapNotNull { url ->
                    val data = NSData.dataWithContentsOfURL(url) ?: return@mapNotNull null
                    PickedFile(url.lastPathComponent ?: "file", data.toByteArray())
                }
                pickerDelegate = null
                if (cont.isActive) cont.resume(files)
            }

            override fun documentPickerWasCancelled(controller: UIDocumentPickerViewController) {
                pickerDelegate = null
                if (cont.isActive) cont.resume(emptyList())
            }
        }
        pickerDelegate = delegate
        picker.delegate = delegate
        val vc = top()
        if (vc == null) cont.resume(emptyList()) else vc.presentViewController(picker, animated = true, completion = null)
    }

    override fun shareImage(png: ByteArray, name: String, text: String): String? {
        val vc = top() ?: return "Couldn't open sharing"
        val image = UIImage(data = png.toNSData())
        val sheet = UIActivityViewController(activityItems = listOf(image, text), applicationActivities = null)
        // iPads show the sheet as a popover, which needs somewhere to point.
        sheet.popoverPresentationController?.sourceView = vc.view
        vc.presentViewController(sheet, animated = true, completion = null)
        return null
    }

    override fun keepScreenOn(on: Boolean) {
        UIApplication.sharedApplication.idleTimerDisabled = on
    }

    override fun shareFile(bytes: ByteArray, name: String): String? {
        val vc = top() ?: return "Couldn't open sharing"
        val path = NSTemporaryDirectory() + name
        if (!bytes.toNSData().writeToFile(path, atomically = true)) return "Couldn't write the file"
        val sheet = UIActivityViewController(activityItems = listOf(NSURL.fileURLWithPath(path)), applicationActivities = null)
        sheet.popoverPresentationController?.sourceView = vc.view
        vc.presentViewController(sheet, animated = true, completion = null)
        return null
    }
}

@OptIn(ExperimentalForeignApi::class)
private fun NSData.toByteArray(): ByteArray {
    val n = length.toInt()
    val out = ByteArray(n)
    if (n > 0) out.usePinned { memcpy(it.addressOf(0), bytes, length) }
    return out
}

@OptIn(ExperimentalForeignApi::class, BetaInteropApi::class)
private fun ByteArray.toNSData(): NSData = usePinned { NSData.create(bytes = it.addressOf(0), length = size.toULong()) }
