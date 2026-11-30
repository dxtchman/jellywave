package com.andy.jellywave.dj

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.Key
import org.json.JSONArray
import org.json.JSONObject

/**
 * Everything a key, an on-screen control or a DJ controller can do, by name ("A.play", "B.hot3", "mix.xfader").
 * Buttons get a press and a release (cue and hot cues play while held); faders and knobs a value 0..1; jog wheels
 * and the browse knob a step (+/-).
 */
object DjControls {
    /** A shift key (keyboard Shift, or the controller's SHIFT): hot cues clear instead of play, and so on. */
    var shift = false

    fun press(id: String, down: Boolean) {
        val deck = deckOf(id)
        val what = id.substringAfter('.')
        if (deck == null) {
            when (id) {
                "browse.load" -> if (down) DjBrowser.loadSelected(null)
                "mix.center" -> if (down) DjEngine.setCrossfader(0f)
                "mix.curve" -> if (down) DjEngine.toggleCurve()
                "mix.quantize" -> if (down) DjEngine.toggleQuantize()
                "shift" -> shift = down
            }
            return
        }
        when {
            what == "play" -> if (down) DjEngine.play(deck)
            what == "cue" -> if (shift && down) DjEngine.seekTo(deck, 0.0) else if (down) DjEngine.cueDown(deck) else DjEngine.cueUp(deck)
            what == "sync" -> if (down) DjEngine.toggleSync(deck)
            what == "keylock" -> if (down) DjEngine.toggleKeylock(deck)
            what == "pfl" -> if (down) DjEngine.togglePfl(deck)
            what == "load" -> if (down) DjBrowser.loadSelected(deck)
            what.startsWith("hot") && what.endsWith(".clear") -> if (down) DjEngine.hotClear(deck, what.removePrefix("hot").substringBefore('.').toInt() - 1)
            what.startsWith("hot") -> {
                val n = what.removePrefix("hot").toInt() - 1
                if (shift) { if (down) DjEngine.hotClear(deck, n) } else if (down) DjEngine.hotDown(deck, n) else DjEngine.hotUp(deck, n)
            }
            what == "loop" -> if (down) DjEngine.autoLoop(deck)
            what.startsWith("loop") && what.removePrefix("loop").toDoubleOrNull() != null -> if (down) {
                val beats = what.removePrefix("loop").toDouble()
                val d = DjEngine.decks[deck]
                if (d.looping && d.loopBeats == beats) DjEngine.autoLoop(deck) else { if (d.looping) DjEngine.autoLoop(deck); DjEngine.autoLoop(deck, beats) }
            }
            what == "loopHalf" -> if (down) DjEngine.loopHalve(deck)
            what == "loopDouble" -> if (down) DjEngine.loopDouble(deck)
            what == "loopIn" -> if (down) DjEngine.loopIn(deck)
            what == "loopOut" -> if (down) DjEngine.loopOut(deck)
            what == "reloop" -> if (down) DjEngine.reloop(deck)
            what == "jumpBack" -> if (down) DjEngine.beatJump(deck, -(if (shift) 16.0 else 4.0))
            what == "jumpFwd" -> if (down) DjEngine.beatJump(deck, if (shift) 16.0 else 4.0)
            what.startsWith("jump") && what.removePrefix("jump").toDoubleOrNull() != null -> if (down) DjEngine.beatJump(deck, what.removePrefix("jump").toDouble())
            what == "nudgeDown" -> DjEngine.nudge(deck, if (down) -1 else 0)
            what == "nudgeUp" -> DjEngine.nudge(deck, if (down) 1 else 0)
            what == "tempoDown" -> if (down) DjEngine.tempoBy(deck, if (shift) -10 else -1)
            what == "tempoUp" -> if (down) DjEngine.tempoBy(deck, if (shift) 10 else 1)
            what == "tempoReset" -> if (down) DjEngine.resetTempo(deck)
            what == "range" -> if (down) DjEngine.cycleRange(deck)
            what == "jogTouch" -> DjEngine.jogTouch(deck, down)
            what == "killLo" -> if (down) DjEngine.killEq(deck, 0)
            what == "killMid" -> if (down) DjEngine.killEq(deck, 1)
            what == "killHi" -> if (down) DjEngine.killEq(deck, 2)
        }
    }

    /** A fader or knob moved to [v] (0..1). */
    fun value(id: String, v: Float, inverted: Boolean = false) {
        val x = if (inverted) 1f - v else v
        val c = x * 2f - 1f
        val deck = deckOf(id)
        if (deck == null) {
            when (id) {
                "mix.xfader" -> DjEngine.setCrossfader(c)
                "mix.master" -> DjEngine.setMaster(x)
                "mix.cueMix" -> DjEngine.setCueMix(x)
                "mix.phones" -> DjEngine.setPhones(x)
            }
            return
        }
        // Knobs have a small dead zone in the middle, so "centre" is easy to find by hand.
        fun centred(v: Float) = if (kotlin.math.abs(v) < 0.04f) 0f else v
        when (id.substringAfter('.')) {
            "tempo" -> DjEngine.setTempo(deck, centred(c))
            "fader" -> DjEngine.setFader(deck, x)
            "trim" -> DjEngine.setTrim(deck, centred(c) * 12f)
            "eqHi" -> DjEngine.setEq(deck, 2, centred(c))
            "eqMid" -> DjEngine.setEq(deck, 1, centred(c))
            "eqLo" -> DjEngine.setEq(deck, 0, centred(c))
            "filter" -> DjEngine.setFilter(deck, centred(c))
        }
    }

    /** A jog wheel or the browse knob turned by [steps] (one revolution = [perRev] steps for jog wheels). */
    fun step(id: String, steps: Int, perRev: Int = 720) {
        val deck = deckOf(id)
        if (deck == null) {
            if (id == "browse") DjBrowser.move(steps)
            return
        }
        when (id.substringAfter('.')) {
            "jog" -> DjEngine.jog(deck, steps.toDouble() / perRev)
            "jogRing" -> DjEngine.jog(deck, steps.toDouble() / perRev).also { }
            "jogSearch" -> DjEngine.jog(deck, steps * 8.0 / perRev)
        }
    }

    fun deckOf(id: String): Int? = when {
        id.startsWith("A.") -> 0
        id.startsWith("B.") -> 1
        else -> null
    }

    /** What a control is called on screen (for the learn mode and the controller monitor). */
    fun label(id: String): String {
        val deck = deckOf(id)
        val what = id.substringAfter('.')
        val name = when {
            what.startsWith("hot") -> "Hot cue " + what.removePrefix("hot").substringBefore('.') + if (what.endsWith(".clear")) " (clear)" else ""
            else -> NAMES[what] ?: NAMES[id] ?: what
        }
        return if (deck != null) "Deck ${DjEngine.decks[deck].name}: $name" else name
    }

    private val NAMES = mapOf(
        "play" to "Play / pause", "cue" to "Cue", "sync" to "Sync", "keylock" to "Key lock", "pfl" to "Headphone cue",
        "load" to "Load", "loop" to "Loop", "loopHalf" to "Loop ½", "loopDouble" to "Loop ×2", "loopIn" to "Loop in",
        "loopOut" to "Loop out", "reloop" to "Reloop / exit", "jumpBack" to "Beat jump back", "jumpFwd" to "Beat jump forward",
        "nudgeDown" to "Nudge slower", "nudgeUp" to "Nudge faster", "tempoDown" to "Tempo down", "tempoUp" to "Tempo up",
        "tempo" to "Tempo fader", "tempoReset" to "Tempo reset", "range" to "Tempo range", "jogTouch" to "Jog wheel touch",
        "jog" to "Jog wheel (scratch)", "jogRing" to "Jog wheel (outer ring)", "jogSearch" to "Jog wheel (fast search)",
        "fader" to "Channel fader", "trim" to "Trim", "eqHi" to "EQ high", "eqMid" to "EQ mid", "eqLo" to "EQ low",
        "filter" to "Filter", "killLo" to "Kill low", "killMid" to "Kill mid", "killHi" to "Kill high",
        "mix.xfader" to "Crossfader", "mix.master" to "Master volume", "mix.cueMix" to "Headphones cue/master",
        "mix.phones" to "Headphones volume", "mix.center" to "Crossfader to the middle", "mix.curve" to "Crossfader curve",
        "mix.quantize" to "Quantize", "browse" to "Browse", "browse.load" to "Load selected song", "shift" to "Shift",
    )
}

/**
 * The computer keyboard as a DJ controller, laid out like Mixxx's keyboard mapping (the usual one in DJ software),
 * so keys learned there work here: left hand deck A, right hand deck B, the same key positions mirrored. The keys are
 * printed on the on-screen buttons. Shift gives the second function (clear a hot cue, loop ×2, bigger tempo steps,
 * longer beat jumps).
 */
object DjKeys {
    /** Key → control. */
    val map: Map<Key, String> = linkedMapOf(
        // Deck A
        Key.D to "A.play", Key.F to "A.cue", Key.One to "A.sync",
        Key.Two to "A.loopIn", Key.Three to "A.loopOut", Key.Four to "A.reloop",
        Key.Q to "A.loop", Key.W to "A.loopHalf", Key.E to "A.nudgeDown", Key.R to "A.nudgeUp", Key.T to "A.pfl",
        Key.A to "A.jumpBack", Key.S to "A.jumpFwd", Key.G to "A.keylock",
        Key.Z to "A.hot1", Key.X to "A.hot2", Key.C to "A.hot3", Key.V to "A.hot4",
        Key.F1 to "A.tempoDown", Key.F2 to "A.tempoUp", Key.F3 to "A.tempoReset",
        // Deck B
        Key.L to "B.play", Key.Semicolon to "B.cue", Key.Six to "B.sync",
        Key.Seven to "B.loopIn", Key.Eight to "B.loopOut", Key.Nine to "B.reloop",
        Key.U to "B.loop", Key.I to "B.loopHalf", Key.O to "B.nudgeDown", Key.P to "B.nudgeUp", Key.Y to "B.pfl",
        Key.J to "B.jumpBack", Key.K to "B.jumpFwd", Key.H to "B.keylock",
        Key.M to "B.hot1", Key.Comma to "B.hot2", Key.Period to "B.hot3", Key.Slash to "B.hot4",
        Key.F5 to "B.tempoDown", Key.F6 to "B.tempoUp", Key.F7 to "B.tempoReset",
        // Mixer and songs
        Key.Spacebar to "mix.center", Key.Enter to "browse.load",
    )

    /** Keys that do something else with Shift held. */
    val shifted: Map<Key, String> = mapOf(Key.W to "A.loopDouble", Key.I to "B.loopDouble")

    fun control(k: Key, shift: Boolean): String? = (if (shift) shifted[k] else null) ?: map[k]

    /** What's printed on the button for a control ("D"), or null when no key does it. */
    fun hint(id: String): String? = HINTS[id]

    private val HINTS: Map<String, String> by lazy {
        val names = mapOf(
            Key.One to "1", Key.Two to "2", Key.Three to "3", Key.Four to "4", Key.Six to "6", Key.Seven to "7",
            Key.Eight to "8", Key.Nine to "9", Key.Semicolon to ";", Key.Slash to "/", Key.Period to ".", Key.Comma to ",",
            Key.Spacebar to "Space", Key.Enter to "Enter", Key.F1 to "F1", Key.F2 to "F2", Key.F3 to "F3", Key.F5 to "F5",
            Key.F6 to "F6", Key.F7 to "F7",
            Key.A to "A", Key.C to "C", Key.D to "D", Key.E to "E", Key.F to "F", Key.G to "G", Key.H to "H", Key.I to "I",
            Key.J to "J", Key.K to "K", Key.L to "L", Key.M to "M", Key.O to "O", Key.P to "P", Key.Q to "Q", Key.R to "R",
            Key.S to "S", Key.T to "T", Key.U to "U", Key.V to "V", Key.W to "W", Key.X to "X", Key.Y to "Y", Key.Z to "Z",
        )
        map.entries.mapNotNull { (k, id) -> names[k]?.let { id to it } }.toMap() +
            mapOf(
                "A.loopDouble" to "⇧W", "B.loopDouble" to "⇧I", "mix.xfader" to "← →",
                "A.load" to "⇧←", "B.load" to "⇧→", "browse" to "↑↓",
            )
    }

    /** Every key, for the help card: (keys, what). */
    val help: List<Pair<String, String>> = listOf(
        "D / L" to "Play / pause",
        "F / ;" to "Cue (stopped: sets it and plays while held; playing: back to it)",
        "1 / 6" to "Sync to the other deck",
        "Z X C V / M , . /" to "Hot cues 1–4 (empty: sets one; Shift: clears it)",
        "2 3 4 / 7 8 9" to "Loop in, loop out, reloop / exit",
        "Q / U" to "Loop 4 beats (again to leave it)",
        "W / I" to "Loop half (Shift: double)",
        "E R / O P" to "Nudge slower / faster while held",
        "A S / J K" to "Beat jump back / forward 4 beats (Shift: 16)",
        "F1 F2 / F5 F6" to "Tempo down / up 0.1% (Shift: 1%)",
        "F3 / F7" to "Tempo back to 0%",
        "G / H" to "Key lock",
        "T / Y" to "Headphone cue",
        "← →  ·  Space" to "Crossfader (hold)  ·  to the middle",
        "↑ ↓" to "Choose a song in the list",
        "Shift ← / Shift →" to "Load the chosen song on deck A / B",
        "Enter" to "Load the chosen song on a deck that's free",
        "?" to "This card",
    )
}

/** One message type from a controller: a note (button/pad) or a control change (fader, knob, jog). */
data class MidiKey(val cc: Boolean, val ch: Int, val num: Int) {
    fun code() = (if (cc) "c" else "n") + ":" + ch + ":" + num
    override fun toString() = (if (cc) "CC " else "Note ") + "%02X".format(num) + " ch " + (ch + 1)

    companion object {
        fun parse(s: String): MidiKey? {
            val p = s.split(':')
            if (p.size != 3) return null
            return MidiKey(p[0] == "c", p[1].toIntOrNull() ?: return null, p[2].toIntOrNull() ?: return null)
        }
    }
}

/** How a controller's messages map to controls. [inverted]: controls whose value runs the other way (Pioneer tempo faders). */
class DjMidiMap(
    val name: String,
    val bindings: Map<MidiKey, String>,
    val inverted: Set<String> = emptySet(),
    val jogPerRev: Int = 720,
) {
    fun toJson(): JSONObject = JSONObject().put("name", name).put("jog", jogPerRev)
        .put("inv", JSONArray(inverted.toList()))
        .put("b", JSONObject().apply { bindings.forEach { (k, v) -> put(k.code(), v) } })

    companion object {
        fun fromJson(o: JSONObject): DjMidiMap {
            val b = o.optJSONObject("b") ?: JSONObject()
            val map = LinkedHashMap<MidiKey, String>()
            for (k in b.keys()) MidiKey.parse(k)?.let { map[it] = b.getString(k) }
            val inv = o.optJSONArray("inv")?.let { a -> (0 until a.length()).map { a.getString(it) }.toSet() } ?: emptySet()
            return DjMidiMap(o.optString("name", "Custom"), map, inv, o.optInt("jog", 720))
        }

        /**
         * Pioneer DDJ-400 and DDJ-FLX4 (they send the same messages): decks on channels 1 and 2, their pads on 8
         * and 10, the mixer section (crossfader, filters, browse, load) on 7. Anything that doesn't match a given
         * unit can be fixed with Learn.
         */
        val pioneer400: DjMidiMap by lazy {
            val m = LinkedHashMap<MidiKey, String>()
            for ((deck, ch, pads) in listOf(Triple("A", 0, 7), Triple("B", 1, 9))) {
                fun n(num: Int, id: String) { m[MidiKey(false, ch, num)] = "$deck.$id" }
                fun c(num: Int, id: String) { m[MidiKey(true, ch, num)] = "$deck.$id" }
                n(0x0B, "play"); n(0x0C, "cue"); n(0x58, "sync"); n(0x54, "pfl"); n(0x36, "jogTouch")
                n(0x10, "loopIn"); n(0x11, "loopOut"); n(0x4D, "loop"); n(0x51, "loopHalf"); n(0x53, "loopDouble")
                n(0x4C, "loopHalf"); n(0x4E, "loopDouble"); n(0x5C, "keylock"); n(0x60, "tempoReset")
                c(0x00, "tempo"); c(0x13, "fader"); c(0x04, "trim"); c(0x07, "eqHi"); c(0x0B, "eqMid"); c(0x0F, "eqLo")
                c(0x22, "jog"); c(0x21, "jogRing"); c(0x23, "jogRing"); c(0x29, "jogSearch")
                // Performance pads: hot cues (Shift: clear), beat loops, beat jumps.
                for (k in 0..7) {
                    m[MidiKey(false, pads, k)] = "$deck.hot${k + 1}"
                    m[MidiKey(false, pads, 0x08 + k)] = "$deck.hot${k + 1}.clear"
                    m[MidiKey(false, pads, 0x60 + k)] = "$deck.loop" + listOf("0.25", "0.5", "1", "2", "4", "8", "16", "32")[k]
                    m[MidiKey(false, pads, 0x20 + k)] = "$deck.jump" + listOf("-1", "1", "-2", "2", "-4", "4", "-8", "8")[k]
                }
            }
            m[MidiKey(true, 6, 0x1F)] = "mix.xfader"
            m[MidiKey(true, 6, 0x17)] = "A.filter"
            m[MidiKey(true, 6, 0x18)] = "B.filter"
            m[MidiKey(true, 6, 0x40)] = "browse"
            m[MidiKey(false, 6, 0x46)] = "A.load"
            m[MidiKey(false, 6, 0x47)] = "B.load"
            m[MidiKey(false, 6, 0x41)] = "browse.load"
            m[MidiKey(false, 6, 0x3F)] = "shift"
            DjMidiMap("Pioneer DDJ-400 / DDJ-FLX4", m, setOf("A.tempo", "B.tempo"), 720)
        }

        /** Picks a built-in mapping for a controller by its name. */
        fun forDevice(name: String): DjMidiMap? {
            val n = name.uppercase()
            return when {
                "DDJ-400" in n || "DDJ400" in n || "FLX4" in n || "FLX-4" in n -> pioneer400
                else -> null
            }
        }
    }
}

/**
 * DJ controllers: turns their messages into controls (with the 14-bit faders Pioneer uses), lights their buttons,
 * and learns new mappings (press Learn, click a control on screen, then move the controller's button or knob).
 * The connection itself is the app's ([DjPlatform]): the computer's MIDI devices.
 */
object DjMidi {
    /** The connected controllers' names. */
    var devices by mutableStateOf<List<String>>(emptyList())
    var map by mutableStateOf(DjMidiMap("None", emptyMap()))
        private set
    /** Learn mode: clicking a control picks it; the next controller message is bound to it. */
    var learning by mutableStateOf(false)
    var learnTarget by mutableStateOf<String?>(null)
    /** The last messages, for the monitor ("CC 13 ch 1 = 64 → Deck A: Channel fader"). */
    val monitor = mutableStateListOf<String>()

    private val msb = HashMap<Int, Int>()
    private var custom = false

    private const val PREF = "dj_midi_map"

    fun init() {
        val s = com.andy.jellywave.Settings.prefs.getString(PREF, null)
        if (s != null) runCatching { map = DjMidiMap.fromJson(JSONObject(s)); custom = true }
    }

    /** A controller was connected: use its built-in mapping unless one was learned. */
    fun connected(name: String) {
        if (name !in devices) devices = devices + name
        if (!custom || map.bindings.isEmpty()) DjMidiMap.forDevice(name)?.let { map = it }
        DjPlatform.post { lights() }
    }

    fun disconnected(name: String) { devices = devices - name }

    fun usePreset(m: DjMidiMap) {
        map = m
        custom = false
        com.andy.jellywave.Settings.prefs.edit().remove(PREF).apply()
        lights()
    }

    fun clearLearned() = usePreset(devices.firstNotNullOfOrNull { DjMidiMap.forDevice(it) } ?: DjMidiMap("None", emptyMap()))

    /** A message from a controller (called on the main thread). */
    fun message(status: Int, d1: Int, d2: Int) {
        val type = status and 0xF0
        val ch = status and 0x0F
        if (type != 0x90 && type != 0x80 && type != 0xB0) return
        val cc = type == 0xB0
        val key = MidiKey(cc, ch, d1)
        val target = learnTarget
        if (learning && target != null && (cc || (type == 0x90 && d2 > 0))) {
            bind(key, target)
            learnTarget = null
            log("$key → ${DjControls.label(target)} (learned)")
            return
        }
        var id = map.bindings[key]
        var value = d2 / 127f
        if (cc && id == null && d1 in 0x20..0x3F) {
            // The fine half of a 14-bit fader: combined with the coarse half sent just before.
            val coarse = MidiKey(true, ch, d1 - 0x20)
            id = map.bindings[coarse] ?: run { log("$key = $d2"); return }
            val hi = msb[coarse.hashCode()] ?: return
            value = (hi * 128 + d2) / 16383f
            if (isStepper(id)) return
        } else if (cc && id != null && !isStepper(id)) {
            msb[key.hashCode()] = d2
        }
        if (id == null) { log("$key = $d2"); return }
        if (monitor.size < 1 || !monitor.last().startsWith(key.toString())) log("$key = $d2 → ${DjControls.label(id)}")
        when {
            isStepper(id) -> {
                // Relative: 64 = still; above turns forward, below backward (Pioneer jog wheels and browse knob).
                val steps = if (id == "browse") (if (d2 in 1..63) d2 else if (d2 > 64) d2 - 128 else 0) else d2 - 64
                if (steps != 0) DjControls.step(id, steps, map.jogPerRev)
            }
            cc -> DjControls.value(id, value, id in map.inverted)
            else -> DjControls.press(id, type == 0x90 && d2 > 0)
        }
        lights()
    }

    private fun isStepper(id: String) = id == "browse" || id.endsWith(".jog") || id.endsWith(".jogRing") || id.endsWith(".jogSearch")

    private fun bind(key: MidiKey, id: String) {
        val m = LinkedHashMap(map.bindings)
        m[key] = id
        map = DjMidiMap(if (map.name.endsWith("(edited)") || map.bindings.isEmpty()) map.name.ifBlank { "Custom" } else map.name + " (edited)", m, map.inverted, map.jogPerRev)
        custom = true
        com.andy.jellywave.Settings.prefs.edit().putString(PREF, map.toJson().toString()).apply()
    }

    private fun log(s: String) {
        monitor.add(s)
        while (monitor.size > 30) monitor.removeAt(0)
    }

    private val lit = HashMap<MidiKey, Boolean>()

    /** Lights the controller's buttons to match the decks (play, cue, sync, headphone cue, loops, hot cue pads). */
    fun lights() {
        if (devices.isEmpty()) return
        for ((k, id) in map.bindings) {
            if (k.cc) continue
            val deck = DjControls.deckOf(id) ?: continue
            val d = DjEngine.decks[deck]
            val what = id.substringAfter('.')
            val on = when {
                what == "play" -> d.playing
                what == "cue" -> d.track != null && !d.playing
                what == "sync" -> d.sync
                what == "pfl" -> d.pfl
                what == "keylock" -> d.keylock
                what == "loop" || what == "reloop" || what == "loopIn" || what == "loopOut" -> d.looping
                what.startsWith("hot") && !what.endsWith(".clear") -> what.removePrefix("hot").toIntOrNull()?.let { d.hot[it - 1] >= 0 } ?: false
                else -> continue
            }
            if (lit[k] != on) {
                lit[k] = on
                DjPlatform.midiSend(0x90 or k.ch, k.num, if (on) 0x7F else 0x00)
            }
        }
    }
}
