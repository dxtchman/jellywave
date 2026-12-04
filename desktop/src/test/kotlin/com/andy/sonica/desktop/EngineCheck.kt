package com.andy.sonica.desktop

import com.andy.sonica.core.AudioEngine
import com.andy.sonica.core.Client
import com.andy.sonica.core.EngineItem
import com.andy.sonica.core.JellyfinClient
import com.andy.sonica.core.ServerKind
import com.andy.sonica.core.StreamProfile
import kotlinx.coroutines.runBlocking

/**
 * Developer check against a test server: plays two songs back to back through the real desktop player, muted,
 * and prints where it is every second. Args: server user password crossfadeSeconds kbps.
 */
fun main(args: Array<String>) = runBlocking {
    val client = Client("engine-check", "check", "Linux")
    val acct = JellyfinClient.login(ServerKind.JELLYFIN, client, args[0], args[1], args[2])
    val s = JellyfinClient(acct, client)
    val tracks = s.fetchTracks(HashSet()).sortedBy { it.title }
    val cf = args.getOrNull(3)?.toInt() ?: 0
    val kbps = args.getOrNull(4)?.toInt() ?: 0
    fun item(i: Int) = tracks[i].let { EngineItem(it.key, s.streamUrl(it, kbps, StreamProfile(null, true)), it.durationMs, it.gainDb, it.title, it.artist, it.album, null) }
    val e = DesktopEngine()
    e.setVolume(0f)
    // A crossfade of [cf] seconds is a plain blend that long, starting that long before the end.
    fun plan(i: Int) = if (cf <= 0) null else com.andy.sonica.AutomixCore.Plan(item(i).durationMs - cf * 1000L, cf * 1000L, 1f, 0L, 0f, "blend", automix = false)
    val t0 = System.currentTimeMillis()
    e.setListener(object : AudioEngine.Listener {
        override fun onAdvanced(key: String) = println("  ${System.currentTimeMillis() - t0} ms: advanced to ${tracks.first { it.key == key }.title}")
        override fun onEnded() = println("  ${System.currentTimeMillis() - t0} ms: ended")
        override fun onError(key: String, message: String) = println("  error: $message")
    })
    println("playing ${tracks[0].title} then ${tracks[1].title}, crossfade ${cf}s, ${if (kbps == 0) "original" else "$kbps kbps"}")
    e.play(item(0))
    e.setNext(item(1), plan(0))
    var lastKey = ""
    repeat(48) {
        Thread.sleep(1000)
        if (it == 4) {
            val u = s.streamUrl(tracks[0], kbps, StreamProfile(null, true))
            if (s.seekable(u)) e.seek(12_000)
            else e.play(item(0).copy(url = s.streamUrl(tracks[0], kbps, StreamProfile(null, true), 12_000), offsetMs = 12_000), 12_000)
            e.setNext(item(1), plan(0))
            println("  seek to 12 s (${if (s.seekable(u)) "in the file" else "new stream from there"})")
        }
        print("${e.positionMs() / 1000}s/${e.durationMs() / 1000}s${if (e.isPlaying()) "" else " (stopped)"}  ")
        if (!e.isPlaying()) return@repeat
    }
    println()
    e.shutdown()
}
