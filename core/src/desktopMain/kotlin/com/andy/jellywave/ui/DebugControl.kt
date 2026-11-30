package com.andy.jellywave.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import com.andy.jellywave.Engine
import com.andy.jellywave.Library
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.Settings
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File

/**
 * For testing the desktop app without a mouse (developers only, off unless JELLYWAVE_DEBUG is set): commands
 * written one per line to <data folder>/debug.cmd are run, and the player's state is written to debug.out.
 * Commands: shuffle, play, toggle, next, prev, seek:<ms>, dj, player, close, nav:<home|eq|settings|search|stats|taste|import>,
 * tab:<n>, lyrics, disc (record or cover), radio:<search>, queue, automix:<on|off>, status, wheel:<x>:<y>:<notches>:<times>:<ms between>.
 */
object DebugControl {
    private val on = System.getenv("JELLYWAVE_DEBUG") != null
    /** Saves a picture of the window to a file (set by the desktop app). */
    @Volatile var screenshot: ((String) -> Unit)? = null
    /** Turns the mouse wheel over the window at (x, y) by this many notches, without moving the real pointer (set by the desktop app). */
    @Volatile var wheel: ((Int, Int, Int) -> Unit)? = null
    /** Resizes the window (to preview phone-sized layouts), set by the desktop app. */
    @Volatile var resize: ((Int, Int) -> Unit)? = null

    @Composable
    fun Hook(nav: Nav, setPlayer: (Boolean) -> Unit) {
        if (!on) return
        LaunchedEffect(Unit) {
            // Which states keep changing (each change can mean a redraw): counted per 5 seconds into debug.states.
            val counts = java.util.concurrent.ConcurrentHashMap<String, Int>()
            val samples = java.util.concurrent.ConcurrentHashMap<String, String>()
            androidx.compose.runtime.snapshots.Snapshot.registerApplyObserver { changed, _ ->
                for (c in changed) {
                    val k = c.toString().take(90)
                    counts.merge(System.identityHashCode(c).toString(), 1, Int::plus); samples[System.identityHashCode(c).toString()] = k
                }
            }
            launch {
                while (true) {
                    delay(5000)
                    val top = counts.entries.sortedByDescending { it.value }.take(8).joinToString("\n") { "${it.value}\t${samples[it.key]}" }
                    counts.clear()
                    File(Library.app.filesDir, "debug.states").writeText(top + "\n")
                }
            }
            val dir = Library.app.filesDir
            val cmd = File(dir, "debug.cmd")
            val out = File(dir, "debug.out")
            while (true) {
                delay(400)
                if (cmd.exists()) {
                    val lines = cmd.readLines()
                    cmd.delete()
                    for (l in lines.map { it.trim() }.filter { it.isNotEmpty() }) runCatching { run(l, nav, setPlayer) }.onFailure { out.appendText("error in $l: $it\n") }
                }
                val p = Engine.player ?: continue
                out.writeText(buildString {
                    appendLine("key=${p.currentMediaItem?.mediaId} title=${PlayerUi.current?.title} stream=${PlayerUi.streamTitle}")
                    appendLine("playing=${p.isPlaying} state=${p.playbackState} pos=${p.currentPosition} dur=${p.duration} index=${p.currentMediaItemIndex}/${p.mediaItemCount}")
                    appendLine("output=${Engine.audio?.outputInfo()}")
                    appendLine("blend=${Engine.audio?.blend()?.let { "${it.style} ${(it.progress * 100).toInt()}% beat=${it.beatMatched}" }}")
                    appendLine("update=${com.andy.jellywave.Updater.status} ready=${com.andy.jellywave.Updater.ready} progress=${com.andy.jellywave.Updater.progress}")
                    appendLine("automix=${Settings.beatmatch} dj=${com.andy.jellywave.Dj.active} tracks=${Library.visible().size}")
                    for (d in com.andy.jellywave.dj.DjEngine.decks) d.track?.let { t ->
                        appendLine("deck ${d.name}: ${t.track.title} [${t.track.genre}] loaded=${t.loaded}/${t.total} done=${t.done} rate=${t.rate} bpm=${"%.2f".format(d.bpmNow)} pos=${"%.2f".format(d.seconds)}s playing=${d.playing} sync=${d.sync} vu=${"%.2f".format(d.vu)} err=${t.error}")
                        appendLine("  cue=${"%.2f".format(t.sec(d.cue))} hot=${d.hot.map { if (it < 0) "-" else "%.1f".format(t.sec(it)) }} loop=${d.looping} ${"%.2f".format(t.sec(d.loopIn))}-${"%.2f".format(t.sec(d.loopOut))} beats=${d.loopBeats} tempo=${"%.4f".format(d.ratio)} keylock=${d.keylock} pfl=${d.pfl} fader=${d.fader} eq=${d.eqLo}/${d.eqMid}/${d.eqHi} filter=${d.filter} trim=${d.trim} frac=${"%.3f".format(d.beatFrac())} auto=${"%.1f".format(t.autoGainDb)}")
                    }
                    if (com.andy.jellywave.dj.DjEngine.active) appendLine("djout=${com.andy.jellywave.dj.DjEngine.outputLabel} master=${"%.2f".format(com.andy.jellywave.dj.DjEngine.masterVuL)} xf=${com.andy.jellywave.dj.DjEngine.crossfader} sharp=${com.andy.jellywave.dj.DjEngine.sharpCurve} msg=${com.andy.jellywave.dj.DjEngine.message}")
                })
            }
        }
    }

    private fun run(c: String, nav: Nav, setPlayer: (Boolean) -> Unit) {
        when {
            c == "shuffle" -> PlayerUi.play(Library.visible(), shuffled = true)
            c == "play" -> PlayerUi.play(Library.visible().take(50))
            c == "toggle" -> PlayerUi.toggle()
            c == "next" -> PlayerUi.next()
            c == "prev" -> PlayerUi.previous()
            c.startsWith("seek:") -> PlayerUi.seekTo(c.removePrefix("seek:").toLong())
            c == "seekend" -> PlayerUi.seekTo((PlayerUi.duration() - 15_000).coerceAtLeast(0))
            c == "dj" -> PlayerUi.startDj()
            c == "player" -> setPlayer(true)
            c == "close" -> setPlayer(false)
            c == "lyrics" -> { Settings.lyricsOpen = !Settings.lyricsOpen }
            c == "disc" -> { Settings.discArt = !Settings.discArt }
            c.startsWith("radio:") -> UiState.scope.launch { runCatching { com.andy.jellywave.RadioBrowser.search(c.removePrefix("radio:")).firstOrNull()?.let { com.andy.jellywave.RadioMine.play(it) } } }
            c == "queue" -> { DesktopNp.rightPane = if (DesktopNp.rightPane == "queue") "lyrics" else "queue" }
            c.startsWith("automix:") -> Settings.beatmatch = c.endsWith("on")
            c.startsWith("tab:") -> { Settings.homeTab = c.removePrefix("tab:").toInt(); nav.push(Route.Home) }
            c.startsWith("nav:") -> nav.push(when (c.removePrefix("nav:")) {
                "eq" -> Route.EqR
                "settings" -> Route.SettingsR
                "search" -> Route.Search
                "stats" -> Route.StatsR
                "taste" -> Route.TasteR
                "import" -> Route.ImportR
                "autoeq" -> Route.AutoEqR
                "dj" -> Route.DjR
                else -> Route.Home
            })
            c == "back" -> nav.pop()
            c.startsWith("sheet:") -> DesktopNp.openSheet = c.removePrefix("sheet:")
            c.startsWith("toast:") -> Library.toast(c.removePrefix("toast:"))
            c == "update" -> UiState.scope.launch { com.andy.jellywave.Updater.check(Library.app, manual = true) }
            c.startsWith("shot:") -> screenshot?.invoke(c.removePrefix("shot:"))
            // DJ Deck: djload:<0|1>:<words in the title>, djpress:<control>, djrelease:<control>, djval:<control>:<0..1>
            c.startsWith("djload:") -> {
                val p = c.removePrefix("djload:").split(':', limit = 2)
                val q = p.getOrElse(1) { "" }.lowercase()
                Library.visible().firstOrNull { it.title.lowercase().contains(q) }?.let { com.andy.jellywave.dj.DjEngine.load(p[0].toInt(), it) }
            }
            // djgenre:<0|1>:<genre>[:<bpm>]: a random measured song of that genre (near that BPM), for testing mixes.
            c.startsWith("djgenre:") -> {
                val p = c.removePrefix("djgenre:").split(':')
                val g = p.getOrElse(1) { "house" }.lowercase()
                val bpm = p.getOrNull(2)?.toDoubleOrNull()
                val pool = Library.visible().filter { t ->
                    t.genre.lowercase().contains(g) && t.durationMs in 150_000..480_000 &&
                        (com.andy.jellywave.Analysis.get(t.key)?.bpm ?: 0).let { b -> b > 0 && (bpm == null || kotlin.math.abs(b - bpm) <= 4 || kotlin.math.abs(b * 2 - bpm) <= 4) }
                }
                pool.randomOrNull()?.let { com.andy.jellywave.dj.DjEngine.load(p[0].toInt(), it) }
            }
            c.startsWith("djpress:") -> com.andy.jellywave.dj.DjControls.press(c.removePrefix("djpress:"), true)
            c.startsWith("djrelease:") -> com.andy.jellywave.dj.DjControls.press(c.removePrefix("djrelease:"), false)
            c.startsWith("djval:") -> { val p = c.removePrefix("djval:").split(':'); com.andy.jellywave.dj.DjControls.value(p[0], p[1].toFloat()) }
            c.startsWith("size:") -> { val p = c.removePrefix("size:").split(':'); resize?.invoke(p[0].toInt(), p[1].toInt()) }
            c.startsWith("wheel:") -> {
                val p = c.removePrefix("wheel:").split(':').map { it.toInt() }
                UiState.scope.launch { repeat(p.getOrElse(3) { 1 }) { wheel?.invoke(p[0], p[1], p[2]); delay(p.getOrElse(4) { 16 }.toLong()) } }
            }
        }
    }
}
