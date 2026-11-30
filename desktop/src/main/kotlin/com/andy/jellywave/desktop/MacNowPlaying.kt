package com.andy.jellywave.desktop

import com.andy.jellywave.Engine
import com.andy.jellywave.MediaControls
import com.sun.jna.Callback
import com.sun.jna.Function
import com.sun.jna.Library
import com.sun.jna.Native
import com.sun.jna.NativeLibrary
import com.sun.jna.Pointer
import java.io.File
import java.util.concurrent.Executors

/**
 * The Mac's media controls: Now Playing in Control Center and on the lock screen (title, artist, album, time),
 * and the media keys, AirPods and headset buttons, through Apple's MediaPlayer framework (Objective-C, called with
 * JNA). Heart and thumbs-down are Apple's like/dislike commands; shuffle and repeat show their state.
 *
 * Careful by design: everything is guarded, and if starting it ever brought the app down, it stays off from then
 * on (a marker file is written before it starts and removed once it has).
 */
object MacNowPlaying {
    @Suppress("FunctionName")
    private interface ObjC : Library {
        fun objc_getClass(name: String): Pointer?
        fun sel_registerName(name: String): Pointer
        fun objc_allocateClassPair(superclass: Pointer, name: String, extraBytes: Long): Pointer?
        fun objc_registerClassPair(cls: Pointer)
        fun class_addMethod(cls: Pointer, sel: Pointer, imp: Callback, types: String): Boolean
    }

    /** One remote command handler: (self, _cmd, event) -> MPRemoteCommandHandlerStatus. */
    private interface Handler : Callback {
        fun invoke(self: Pointer?, cmd: Pointer?, event: Pointer?): Long
    }

    private lateinit var objc: ObjC
    private lateinit var send: Function
    private lateinit var mp: NativeLibrary
    private val handlers = ArrayList<Handler>() // kept so they're never collected
    private val worker = Executors.newSingleThreadExecutor { Thread(it, "jw-nowplaying").apply { isDaemon = true } }

    private fun cls(n: String) = objc.objc_getClass(n) ?: throw IllegalStateException("no class $n")
    private fun sel(n: String) = objc.sel_registerName(n)
    private fun msg(r: Pointer?, s: String, vararg a: Any?): Pointer? = send.invokePointer(arrayOf(r, sel(s), *a))
    private fun msgL(r: Pointer?, s: String, vararg a: Any?): Long = send.invokeLong(arrayOf(r, sel(s), *a))
    private fun msgD(r: Pointer?, s: String, vararg a: Any?): Double = send.invokeDouble(arrayOf(r, sel(s), *a))
    private fun str(s: String) = msg(cls("NSString"), "stringWithUTF8String:", s)
    private fun key(name: String): Pointer? = runCatching { mp.getGlobalVariableAddress(name).getPointer(0) }.getOrNull()

    fun start(dataDir: String): MediaControls.Impl? {
        val marker = File(dataDir, "mac-nowplaying.starting")
        val off = File(dataDir, "mac-nowplaying.off")
        if (off.exists()) return null
        if (marker.exists()) { off.writeText("Turned off: starting it last time didn't finish."); return null }
        return try {
            marker.writeText("starting")
            objc = Native.load("objc", ObjC::class.java)
            send = NativeLibrary.getInstance("objc").getFunction("objc_msgSend")
            mp = NativeLibrary.getInstance("MediaPlayer")
            registerCommands()
            marker.delete()
            Impl
        } catch (e: Throwable) {
            marker.delete()
            null
        }
    }

    private fun handler(c: String, result: (Pointer?) -> Unit = { Engine.player?.onRemoteCommand(c) }): Handler = object : Handler {
        override fun invoke(self: Pointer?, cmd: Pointer?, event: Pointer?): Long {
            runCatching { result(event) }
            return 0 // MPRemoteCommandHandlerStatusSuccess
        }
    }.also { handlers += it }

    private fun registerCommands() {
        val nsObject = cls("NSObject")
        val name = "JWRemoteTarget"
        val target = objc.objc_getClass(name) ?: run {
            val c = objc.objc_allocateClassPair(nsObject, name, 0) ?: throw IllegalStateException("class")
            val methods = linkedMapOf(
                "jwPlay:" to handler("play"),
                "jwPause:" to handler("pause"),
                "jwToggle:" to handler("toggle"),
                "jwNext:" to handler("next"),
                "jwPrevious:" to handler("previous"),
                "jwLike:" to handler("like"),
                "jwDislike:" to handler("dislike"),
                "jwShuffle:" to handler("shuffle"),
                "jwRepeat:" to handler("repeat"),
                "jwSeek:" to handler("seek") { ev ->
                    val t = msgD(ev, "positionTime")
                    if (t.isFinite() && t >= 0) Engine.player?.onRemoteCommand("seek:" + (t * 1000).toLong())
                },
            )
            // "q@:@": returns NSInteger, takes self, _cmd and the event.
            for ((s, h) in methods) objc.class_addMethod(c, sel(s), h, "q@:@")
            objc.objc_registerClassPair(c)
            c
        }
        val instance = msg(msg(target, "alloc"), "init")
        val center = msg(cls("MPRemoteCommandCenter"), "sharedCommandCenter")
        fun wire(command: String, action: String) {
            val cmd = msg(center, command) ?: return
            msg(cmd, "setEnabled:", true)
            msg(cmd, "addTarget:action:", instance, sel(action))
        }
        wire("playCommand", "jwPlay:")
        wire("pauseCommand", "jwPause:")
        wire("togglePlayPauseCommand", "jwToggle:")
        wire("nextTrackCommand", "jwNext:")
        wire("previousTrackCommand", "jwPrevious:")
        wire("changePlaybackPositionCommand", "jwSeek:")
        wire("likeCommand", "jwLike:")
        wire("dislikeCommand", "jwDislike:")
        wire("changeShuffleModeCommand", "jwShuffle:")
        wire("changeRepeatModeCommand", "jwRepeat:")
    }

    private object Impl : MediaControls.Impl {
        private var last: MediaControls.State? = null

        override fun update(s: MediaControls.State) {
            val l = last
            // Only when something worth showing changed (not every position tick).
            if (l != null && l.key == s.key && l.playing == s.playing && l.liked == s.liked && l.disliked == s.disliked &&
                l.shuffle == s.shuffle && l.repeat == s.repeat && kotlin.math.abs(l.positionMs - s.positionMs) < 2000 && l.durationMs == s.durationMs) return
            last = s
            worker.execute { runCatching { push(s) } }
        }

        private fun push(s: MediaControls.State) {
            val pool = msg(msg(cls("NSAutoreleasePool"), "alloc"), "init")
            try {
                val center = msg(cls("MPNowPlayingInfoCenter"), "defaultCenter") ?: return
                if (s.key == null) {
                    msg(center, "setNowPlayingInfo:", null as Pointer?)
                    msg(center, "setPlaybackState:", 3L) // stopped
                    return
                }
                val d = msg(cls("NSMutableDictionary"), "dictionary")
                fun put(k: String, v: Pointer?) { val kk = key(k) ?: return; if (v != null) msg(d, "setObject:forKey:", v, kk) }
                put("MPMediaItemPropertyTitle", str(s.title))
                put("MPMediaItemPropertyArtist", str(s.artist))
                put("MPMediaItemPropertyAlbumTitle", str(s.album))
                put("MPMediaItemPropertyPlaybackDuration", msg(cls("NSNumber"), "numberWithDouble:", s.durationMs / 1000.0))
                put("MPNowPlayingInfoPropertyElapsedPlaybackTime", msg(cls("NSNumber"), "numberWithDouble:", s.positionMs / 1000.0))
                put("MPNowPlayingInfoPropertyPlaybackRate", msg(cls("NSNumber"), "numberWithDouble:", if (s.playing) 1.0 else 0.0))
                msg(center, "setNowPlayingInfo:", d)
                msg(center, "setPlaybackState:", if (s.playing) 1L else 2L)
                val cc = msg(cls("MPRemoteCommandCenter"), "sharedCommandCenter")
                msg(msg(cc, "likeCommand"), "setActive:", s.liked)
                msg(msg(cc, "dislikeCommand"), "setActive:", s.disliked)
                msg(msg(cc, "changeShuffleModeCommand"), "setCurrentShuffleType:", if (s.shuffle) 1L else 0L)
                msg(msg(cc, "changeRepeatModeCommand"), "setCurrentRepeatType:", when (s.repeat) { 1 -> 1L; 2 -> 2L; else -> 0L })
            } finally {
                msg(pool, "drain")
            }
        }
    }
}
