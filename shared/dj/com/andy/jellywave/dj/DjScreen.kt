package com.andy.jellywave.dj

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.FastForward
import androidx.compose.material.icons.rounded.FastRewind
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.SettingsInputComponent
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.isShiftPressed
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.Library
import com.andy.jellywave.Track
import com.andy.jellywave.formatTime
import com.andy.jellywave.ui.Art
import com.andy.jellywave.ui.JW
import com.andy.jellywave.ui.LocalNav
import kotlinx.coroutines.delay
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.floor
import kotlin.math.sin

/** Deck colours: A cool blue, B warm amber (as on most DJ software, so it's always clear which side is which). */
val DeckA = Color(0xFF3FB6F2)
val DeckB = Color(0xFFFF9F43)
fun deckColor(i: Int) = if (i == 0) DeckA else DeckB
private val HotColors = listOf(
    Color(0xFFE5484D), Color(0xFFF76B15), Color(0xFFFFC53D), Color(0xFF46A758),
    Color(0xFF12A594), Color(0xFF3E63DD), Color(0xFF8E4EC6), Color(0xFFD6409F),
)

/** The song list at the bottom of the DJ Deck: the songs sent to the DJ Deck, and the whole library with search. */
object DjBrowser {
    val queue = mutableStateListOf<Track>()
    /** 0 sets, 1 the DJ list, 2 all songs. */
    var tab by mutableIntStateOf(0)
    /** The style shown under Sets, and which of its sets (another number, another set). */
    var style by mutableStateOf<String?>(null)
    var seed by mutableIntStateOf((System.currentTimeMillis() / 86_400_000L).toInt())
    var query by mutableStateOf("")
    var selected by mutableIntStateOf(0)
    /** What the list shows now (set by the screen), for the keyboard and the controller's browse knob. */
    var items: List<Track> = emptyList()

    /** "Send to DJ Deck": into its list, and straight onto a deck that has nothing on it. */
    fun add(t: Track) {
        if (queue.none { it.key == t.key }) queue.add(t)
        tab = 1
        val empty = DjEngine.decks.firstOrNull { it.track == null }
        if (empty != null) DjEngine.load(empty.index, t)
    }

    fun move(steps: Int) {
        if (items.isEmpty()) return
        selected = (selected + steps).coerceIn(0, items.size - 1)
    }

    /** Loads the chosen song: on [deck], or (null) on a deck that's empty or stopped. */
    fun loadSelected(deck: Int?) {
        val t = items.getOrNull(selected) ?: return
        val d = deck ?: DjEngine.decks.firstOrNull { it.track == null }?.index ?: DjEngine.decks.firstOrNull { !it.playing }?.index ?: return
        DjEngine.load(d, t)
    }
}

/** A clock that ticks every frame while the DJ Deck is open; drawings read it so they move with the music. */
private val LocalTick = androidx.compose.runtime.staticCompositionLocalOf<State<Long>> { mutableLongStateOf(0L) }

@Composable
fun DjDeckScreen() {
    val nav = LocalNav.current
    val tick = remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) withFrameNanos { tick.longValue = it } }
    DisposableEffect(Unit) {
        DjEngine.start()
        DjPlatform.startMidi()
        onDispose { if (!DjEngine.anyPlaying) DjEngine.stop() }
    }
    DjEngine.message?.let { m ->
        LaunchedEffect(m) { delay(4000); if (DjEngine.message == m) DjEngine.message = null }
    }
    var help by remember { mutableStateOf(false) }
    var settings by remember { mutableStateOf(false) }
    // Back (the arrow, the phone's back gesture): the decks stop and the DJ Deck closes.
    val leave = { DjEngine.leave(); nav.pop() }
    androidx.activity.compose.BackHandler { leave() }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    val held = remember { HashSet<Key>() }
    androidx.compose.runtime.CompositionLocalProvider(LocalTick provides tick) {
        BoxWithConstraints(
            Modifier.fillMaxSize().background(Color(0xFF0B0C10))
                .focusRequester(focus).focusable()
                .onPreviewKeyEvent { e ->
                    // The keyboard plays the decks (keys are printed on the buttons). Typing in the search box is left alone.
                    if (DjUi.typing) return@onPreviewKeyEvent false
                    val down = e.type == KeyEventType.KeyDown
                    if (e.type != KeyEventType.KeyDown && e.type != KeyEventType.KeyUp) return@onPreviewKeyEvent false
                    DjControls.shift = e.isShiftPressed
                    when (e.key) {
                        Key.DirectionLeft, Key.DirectionRight -> {
                            val dir = if (e.key == Key.DirectionLeft) -1 else 1
                            if (down) {
                                if (e.isShiftPressed) DjBrowser.loadSelected(if (dir < 0) 0 else 1)
                                else DjUi.xfadeKey = dir
                            } else if (DjUi.xfadeKey == dir) DjUi.xfadeKey = 0
                            return@onPreviewKeyEvent true
                        }
                        Key.DirectionUp -> { if (down) DjBrowser.move(-1); return@onPreviewKeyEvent true }
                        Key.DirectionDown -> { if (down) DjBrowser.move(1); return@onPreviewKeyEvent true }
                        Key.Slash -> if (e.isShiftPressed) { if (down) help = !help; return@onPreviewKeyEvent true }
                        Key.Escape -> { if (down && help) { help = false; return@onPreviewKeyEvent true } }
                        else -> {}
                    }
                    val id = DjKeys.control(e.key, e.isShiftPressed) ?: return@onPreviewKeyEvent false
                    if (down) { if (!held.add(e.key)) return@onPreviewKeyEvent true } else held.remove(e.key)
                    // Shift is the second function for most keys (handled by the control), not a different control.
                    DjControls.press(id, down)
                    true
                },
        ) {
            // Big window: the full layout. Sideways phone (or a short window): decks either side of the mixer.
            // Upright phone: decks side by side above the mixer and the songs.
            val wide = maxWidth >= 900.dp && maxHeight >= 560.dp
            val sideways = !wide && maxWidth > maxHeight
            val compact = maxWidth < 600.dp
            var songs by remember { mutableStateOf(false) }
            androidx.activity.compose.BackHandler(enabled = songs) { songs = false }
            // The crossfader glides while an arrow key is held.
            LaunchedEffect(DjUi.xfadeKey) {
                val dir = DjUi.xfadeKey
                while (dir != 0) {
                    DjEngine.setCrossfader(DjEngine.crossfader + dir * 0.035f)
                    delay(16)
                }
            }
            Column(DjPlatform.sideInsets(Modifier.fillMaxSize())) {
                TopRow(wide, compact = compact, onBack = leave, onHelp = { help = true }, onSettings = { settings = true },
                    onSongs = if (!wide) ({ songs = true }) else null)
                when {
                    wide -> WideLayout()
                    sideways -> SidewaysLayout()
                    else -> PhoneLayout()
                }
            }
            if (songs) {
                // Sideways: the song list over the decks (tap a deck letter to load, or close it).
                Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)).clickable(
                    interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                ) { songs = false }) {
                    Column(DjPlatform.sideInsets(Modifier.fillMaxSize()).padding(horizontal = 24.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text("Songs", color = JW.text, fontWeight = FontWeight.Bold, fontSize = 16.sp, modifier = Modifier.weight(1f))
                            IconButton(onClick = { songs = false }) { Icon(Icons.Rounded.Close, "Close", tint = JW.text) }
                        }
                        Browser(Modifier.fillMaxWidth().weight(1f).clickable(
                            interactionSource = remember { androidx.compose.foundation.interaction.MutableInteractionSource() }, indication = null,
                        ) {})
                    }
                }
            }
            DjEngine.message?.let { m ->
                Text(
                    m, color = Color.White, fontSize = 14.sp,
                    modifier = Modifier.align(Alignment.TopCenter).padding(top = 56.dp).clip(RoundedCornerShape(10.dp))
                        .background(Color(0xEE2A2D36)).padding(horizontal = 16.dp, vertical = 10.dp),
                )
            }
        }
    }
    if (help) KeysCard { help = false }
    if (settings) SettingsCard { settings = false }
}

/** Small bits of screen state shared by the DJ Deck's pieces. */
object DjUi {
    var typing by mutableStateOf(false)
    var xfadeKey by mutableIntStateOf(0)
}

@Composable
private fun TopRow(wide: Boolean, compact: Boolean, onBack: () -> Unit, onHelp: () -> Unit, onSettings: () -> Unit, onSongs: (() -> Unit)?) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    Row(Modifier.fillMaxWidth().height(if (compact || onSongs != null) 44.dp else 48.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Rounded.ArrowBack, "Back", tint = JW.text) }
        Text("DJ Deck", fontWeight = FontWeight.Bold, fontSize = if (compact) 16.sp else 18.sp, color = JW.text, maxLines = 1)
        if (wide) {
            Spacer(Modifier.width(14.dp))
            Text(DjEngine.outputLabel, color = JW.dim, fontSize = 12.sp, maxLines = 1)
        }
        Spacer(Modifier.weight(1f))
        if (onSongs != null) Chip("Songs", true, null, onSongs)
        Chip("Quantize", DjEngine.quantize, "mix.quantize") { DjEngine.toggleQuantize() }
        // On a phone the crossfader curve sits by the crossfader, and the controller is in settings.
        if (!compact) {
            Chip(if (DjEngine.sharpCurve) "Sharp fade" else "Smooth fade", DjEngine.sharpCurve, "mix.curve") { DjEngine.toggleCurve() }
        }
        val ctl = DjMidi.devices.firstOrNull()
        if (!compact || ctl != null || DjMidi.learning) {
            Chip(if (DjMidi.learning) "Learning…" else if (compact) (ctl ?: "").take(10) else ctl ?: "No controller", DjMidi.learning || ctl != null, null) {
                DjMidi.learning = !DjMidi.learning
                DjMidi.learnTarget = null
            }
        }
        if (DjPlatform.isComputer && !compact) IconButton(onClick = onHelp) { Icon(Icons.Rounded.Keyboard, "Keyboard keys", tint = JW.dim) }
        IconButton(onClick = onSettings) { Icon(Icons.Rounded.Settings, "DJ Deck settings", tint = JW.dim) }
    }
    if (DjMidi.learning) {
        val t = DjMidi.learnTarget
        Text(
            if (t == null) "Learn: click a button, knob or fader on screen, then move the one on your controller."
            else "Now move the control on your controller for: ${DjControls.label(t)}",
            color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
            modifier = Modifier.fillMaxWidth().background(Color(0xFFFFC53D)).padding(horizontal = 16.dp, vertical = 6.dp),
        )
    }
}

@Composable
private fun Chip(text: String, on: Boolean, cid: String?, onClick: () -> Unit) {
    Text(
        text, fontSize = 12.sp, color = if (on) Color.Black else JW.dim, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.padding(horizontal = 3.dp).clip(RoundedCornerShape(50))
            .background(if (on) JW.accent else Color(0xFF1C1F27))
            .learnable(cid)
            .clickable { if (!learnClick(cid)) onClick() }
            .padding(horizontal = 12.dp, vertical = 6.dp),
    )
}

// ---------------------------------------------------------------------- layouts

@Composable
private fun WideLayout() {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 10.dp)) {
        // Everything sized from the window: taller waveforms and bigger platters on a big screen, all of it
        // still fitting (with room for the song list) on a laptop.
        val waveH = (maxHeight * 0.10f).coerceIn(52.dp, 120.dp)
        val mixerW = (maxWidth * 0.2f).coerceIn(256.dp, 340.dp)
        val deckW = (maxWidth - mixerW - 16.dp) / 2
        // The deck's buttons need about 330 dp; the platter gets what's left (none in a small window: the
        // waveform above can be dragged instead).
        val platter = minOf(deckW - 62.dp - 330.dp, maxHeight * 0.34f, 300.dp).let { if (it < 100.dp) 0.dp else it }
        val deckH = maxOf(platter + 70.dp, 300.dp)
        Column(Modifier.fillMaxSize()) {
            ZoomWave(0, Modifier.fillMaxWidth().height(waveH))
            Spacer(Modifier.height(4.dp))
            ZoomWave(1, Modifier.fillMaxWidth().height(waveH))
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().height(deckH)) {
                DeckPanel(0, platter, Modifier.weight(1f).fillMaxHeight())
                Mixer(Modifier.width(mixerW).fillMaxHeight().padding(horizontal = 8.dp))
                DeckPanel(1, platter, Modifier.weight(1f).fillMaxHeight())
            }
            Spacer(Modifier.height(8.dp))
            Browser(Modifier.fillMaxWidth().weight(1f))
            Spacer(Modifier.height(8.dp))
        }
    }
}

@Composable
private fun PhoneLayout() {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        // Sized from the screen so the decks and the mixer fill it without scrolling (the songs open from "Songs").
        val waveH = (maxHeight * 0.07f).coerceIn(38.dp, 64.dp)
        val platter = minOf((maxWidth - 24.dp) / 2 - 24.dp, maxHeight * 0.2f).coerceIn(80.dp, 180.dp)
        Column(Modifier.fillMaxSize().padding(bottom = 8.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                ZoomWave(0, Modifier.fillMaxWidth().height(waveH))
                Spacer(Modifier.height(3.dp))
                ZoomWave(1, Modifier.fillMaxWidth().height(waveH))
            }
            Row(Modifier.fillMaxWidth()) {
                CompactDeck(0, platter, Modifier.weight(1f))
                Spacer(Modifier.width(6.dp))
                CompactDeck(1, platter, Modifier.weight(1f))
            }
            CompactMixer()
        }
    }
}

/** Sideways phone: each deck on its own side of the mixer, the waveforms across the top. */
@Composable
private fun SidewaysLayout() {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 8.dp)) {
        val waveH = (maxHeight * 0.12f).coerceIn(30.dp, 52.dp)
        val mixerW = (maxWidth * 0.24f).coerceIn(170.dp, 230.dp)
        val rowH = maxHeight - waveH * 2 - 14.dp
        val deckW = (maxWidth - mixerW - 12.dp) / 2
        val platter = minOf(rowH - 16.dp, deckW * 0.42f).coerceIn(70.dp, 200.dp)
        Column(Modifier.fillMaxSize()) {
            ZoomWave(0, Modifier.fillMaxWidth().height(waveH))
            Spacer(Modifier.height(3.dp))
            ZoomWave(1, Modifier.fillMaxWidth().height(waveH))
            Spacer(Modifier.height(6.dp))
            Row(Modifier.fillMaxWidth().weight(1f).padding(bottom = 6.dp)) {
                SideDeck(0, platter, Modifier.weight(1f).fillMaxHeight())
                SideMixer(Modifier.width(mixerW).fillMaxHeight().padding(horizontal = 6.dp))
                SideDeck(1, platter, Modifier.weight(1f).fillMaxHeight())
            }
        }
    }
}

@Composable
private fun SideDeck(i: Int, platter: Dp, modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val d = DjEngine.decks[i]
    val color = deckColor(i)
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF14161C)).border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(12.dp)).padding(8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val side: @Composable () -> Unit = {
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                if (i == 1) TempoFader(i, Modifier.width(40.dp).fillMaxHeight(), small = true)
                Platter(i, platter)
                if (i == 0) TempoFader(i, Modifier.width(40.dp).fillMaxHeight(), small = true)
            }
        }
        if (i == 0) { side(); Spacer(Modifier.width(6.dp)) }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                DeckHeader(i, compact = true)
                Spacer(Modifier.height(3.dp))
                Overview(i, Modifier.fillMaxWidth().height(20.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                DjButton("CUE", "${d.name}.cue", d.cueHeld || d.hotHeld >= 0, Color(0xFFFFC53D), Modifier.weight(1f).height(36.dp))
                DjButton("", "${d.name}.play", d.playing, Color(0xFF46A758), Modifier.weight(1f).height(36.dp), icon = if (d.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                DjButton("SYNC", "${d.name}.sync", d.sync, color, Modifier.weight(1f).height(30.dp))
                DjButton("LOOP ${fmtBeats(d.loopBeats)}", "${d.name}.loop", d.looping, color, Modifier.weight(1.2f).height(30.dp))
                DjButton("KEY", "${d.name}.keylock", d.keylock, color, Modifier.weight(0.8f).height(30.dp))
            }
            HotCues(i, rows = 1)
        }
        if (i == 1) { Spacer(Modifier.width(6.dp)); side() }
    }
}

@Composable
private fun SideMixer(modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF14161C)).padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().weight(1f)) {
            for (i in 0..1) {
                val d = DjEngine.decks[i]
                val n = d.name
                BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                val oneRow = maxWidth >= 96.dp
                val k = if (oneRow) 20.dp else 24.dp
                Column(Modifier.fillMaxSize(), horizontalAlignment = Alignment.CenterHorizontally) {
                    val hi: @Composable () -> Unit = { Knob((d.eqHi + 1f) / 2f, true, "HI", "$n.eqHi", k, color = deckColor(i), onReset = { DjEngine.setEq(i, 2, 0f) }) { DjEngine.setEq(i, 2, it * 2f - 1f) } }
                    val md: @Composable () -> Unit = { Knob((d.eqMid + 1f) / 2f, true, "MID", "$n.eqMid", k, color = deckColor(i), onReset = { DjEngine.setEq(i, 1, 0f) }) { DjEngine.setEq(i, 1, it * 2f - 1f) } }
                    val lo: @Composable () -> Unit = { Knob((d.eqLo + 1f) / 2f, true, "LOW", "$n.eqLo", k, color = deckColor(i), onReset = { DjEngine.setEq(i, 0, 0f) }) { DjEngine.setEq(i, 0, it * 2f - 1f) } }
                    val fl: @Composable () -> Unit = { Knob((d.filter + 1f) / 2f, true, "FLT", "$n.filter", k, color = deckColor(i), onReset = { DjEngine.setFilter(i, 0f) }) { DjEngine.setFilter(i, it * 2f - 1f) } }
                    // Room for all four in a row (taller faders), or two rows of two.
                    if (oneRow) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) { hi(); md(); lo(); fl() }
                    else { Row { hi(); md() }; Row { lo(); fl() } }
                    Row(Modifier.weight(1f).padding(top = 4.dp)) {
                        Meter(i, Modifier.width(5.dp).fillMaxHeight())
                        Spacer(Modifier.width(3.dp))
                        VSlider(d.fader, "$n.fader", deckColor(i), modifier = Modifier.width(28.dp).fillMaxHeight(), onReset = { DjEngine.setFader(i, 1f) }) { DjEngine.setFader(i, it) }
                    }
                }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        HSlider(
            value = (DjEngine.crossfader + 1f) / 2f, cid = "mix.xfader", color = JW.text, center = true,
            modifier = Modifier.fillMaxWidth().height(28.dp), onReset = { DjEngine.setCrossfader(0f) },
        ) { DjEngine.setCrossfader(it * 2f - 1f) }
        CurveToggle()
    }
}

/** The crossfader curve, under the crossfader on small screens. */
@Composable
private fun CurveToggle() {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    Text(
        if (DjEngine.sharpCurve) "Sharp fade" else "Smooth fade", color = JW.dim, fontSize = 10.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.clip(RoundedCornerShape(50)).clickable { if (!learnClick("mix.curve")) DjEngine.toggleCurve() }.padding(horizontal = 8.dp, vertical = 2.dp),
    )
}

// ---------------------------------------------------------------------- waveforms

/**
 * The scrolling waveform: the song passing a fixed playhead, coloured by sound (bass blue, mids amber, highs
 * white), with the beat grid, cue points and the loop on it. Drag it to move through the song (scratch while playing).
 */
@Composable
private fun ZoomWave(i: Int, modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val tick = LocalTick.current
    val d = DjEngine.decks[i]
    val color = deckColor(i)
    Box(modifier.clip(RoundedCornerShape(8.dp)).background(Color(0xFF12141A))
        .pointerInput(i) {
            awaitEachGesture {
                val down = awaitFirstDown()
                if (d.track == null) return@awaitEachGesture
                DjEngine.jogTouch(i, true)
                var last = down.position.x
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull() ?: break
                    if (!c.pressed) break
                    val dx = c.position.x - last
                    last = c.position.x
                    // Dragging left moves the song forward under the playhead, like pushing a record.
                    val secondsPerPx = 12.0 / size.width
                    DjEngine.jog(i, -dx * secondsPerPx / 1.8)
                    c.consume()
                }
                DjEngine.jogTouch(i, false)
            }
        },
    ) {
        val paths = remember { List(3) { androidx.compose.ui.graphics.Path() } }
        var env by remember { mutableStateOf(FloatArray(0)) }
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE") val now = tick.value
            val t = d.track ?: return@Canvas
            val w = size.width
            val h = size.height
            val mid = h / 2
            val window = 12.0 * t.rate // seconds across the view
            val perPx = window / w
            val center = w / 2
            val start = d.pos - center * perPx
            // Loop region.
            if (d.looping || d.loopIn >= 0 && d.loopOut > d.loopIn) {
                val x0 = ((d.loopIn - start) / perPx).toFloat()
                val x1 = ((d.loopOut - start) / perPx).toFloat()
                drawRect(color.copy(alpha = if (d.looping) 0.22f else 0.08f), Offset(x0, 0f), Size(x1 - x0, h))
            }
            // Waveform: three filled outlines (bass, mids, highs), two pixels a point, the loudest steps under each.
            val steps = t.waveSteps
            val wave = t.wave
            val stepPx = 2f
            val n = (w / stepPx).toInt() + 2
            if (env.size < n * 3) env = FloatArray(n * 3 + 64)
            for (c in 0 until n) {
                val x0 = c * stepPx
                val s0 = ((start + x0 * perPx) / t.waveStep).toInt()
                val s1 = maxOf(s0 + 1, ((start + (x0 + stepPx) * perPx) / t.waveStep).toInt())
                var lo = 0; var md = 0; var hi = 0
                if (s1 > 0 && s0 < steps) for (s in maxOf(0, s0) until minOf(steps, s1)) {
                    lo = maxOf(lo, wave[s * 3].toInt() and 0xFF)
                    md = maxOf(md, wave[s * 3 + 1].toInt() and 0xFF)
                    hi = maxOf(hi, wave[s * 3 + 2].toInt() and 0xFF)
                }
                env[c * 3] = lo / 255f * mid * 0.98f
                env[c * 3 + 1] = md / 255f * mid * 0.8f
                env[c * 3 + 2] = hi / 255f * mid * 0.55f
            }
            for ((band, col) in listOf(0 to Color(0xFF2E6BFF), 1 to Color(0xFFFFA43A), 2 to Color.White)) {
                val path = paths[band]
                path.reset()
                path.moveTo(0f, mid - env[band])
                for (c in 1 until n) path.lineTo(c * stepPx, mid - env[c * 3 + band])
                for (c in n - 1 downTo 0) path.lineTo(c * stepPx, mid + env[c * 3 + band])
                path.close()
                drawPath(path, col.copy(alpha = if (band == 2) 0.85f else 0.92f))
            }
            // What's been played is dimmer.
            drawRect(Color(0xFF12141A).copy(alpha = 0.45f), Offset.Zero, Size(center, h))
            // Beat grid: a line on every beat, a brighter one every four.
            if (t.period > 0) {
                val first = kotlin.math.ceil((start - t.phase) / t.period).toLong()
                var b = first
                while (true) {
                    val fx = ((t.phase + b * t.period - start) / perPx).toFloat()
                    if (fx > w) break
                    val bar = Math.floorMod(b, 4L) == 0L
                    drawLine(Color.White.copy(alpha = if (bar) 0.5f else 0.18f), Offset(fx, 0f), Offset(fx, if (bar) h else h * 0.18f), if (bar) 1.6f else 1f)
                    if (!bar) drawLine(Color.White.copy(alpha = 0.18f), Offset(fx, h * 0.82f), Offset(fx, h), 1f)
                    b++
                }
            }
            // Cue and hot cues.
            fun marker(at: Double, c: Color) {
                val mx = ((at - start) / perPx).toFloat()
                if (mx < -4 || mx > w + 4) return
                drawLine(c, Offset(mx, 0f), Offset(mx, h), 2f)
                drawCircle(c, 4.dp.toPx(), Offset(mx, 5.dp.toPx()))
            }
            marker(d.cue, Color(0xFFFFFFFF).copy(alpha = 0.8f))
            for (k in 0 until 8) if (d.hot[k] >= 0) marker(d.hot[k], HotColors[k])
            // Playhead.
            drawLine(color, Offset(center, 0f), Offset(center, h), 2.5f)
            if (!t.done) {
                // Still loading: the part not here yet is dimmed.
                val lx = ((t.loaded - start) / perPx).toFloat()
                if (lx < w) drawRect(Color.Black.copy(alpha = 0.35f), Offset(maxOf(0f, lx), 0f), Size(w - maxOf(0f, lx), h))
            }
        }
        DeckTag(i, Modifier.align(Alignment.TopStart).padding(6.dp))
    }
}

@Composable
private fun DeckTag(i: Int, modifier: Modifier) {
    Text(
        DjEngine.decks[i].name, color = Color.Black, fontSize = 11.sp, fontWeight = FontWeight.ExtraBold,
        modifier = modifier.clip(RoundedCornerShape(4.dp)).background(deckColor(i)).padding(horizontal = 6.dp, vertical = 1.dp),
    )
}

/** The whole song small: where the deck is, the cue points, what's still loading. Click to jump. */
@Composable
private fun Overview(i: Int, modifier: Modifier) {
    val tick = LocalTick.current
    val d = DjEngine.decks[i]
    val color = deckColor(i)
    val version = DjEngine.version
    Box(modifier.clip(RoundedCornerShape(6.dp)).background(Color(0xFF12141A))
        .pointerInput(i) { detectTapGestures { o -> if (!learnClick("$i.overview")) DjEngine.seekTo(i, (o.x / size.width).toDouble()) } }
        .drawWithCache {
            // The outline is drawn again only when the song or its loading changes (the version), not every frame.
            @Suppress("UNUSED_VARIABLE") val v = version
            val t = d.track
            val w = size.width
            val h = size.height
            val mid = h / 2
            val low = androidx.compose.ui.graphics.Path()
            val mids = androidx.compose.ui.graphics.Path()
            if (t != null && t.waveSteps > 0) {
                val total = maxOf(t.total, 1)
                val stepsAll = total.toDouble() / t.waveStep
                val n = (w / 2f).toInt() + 1
                val lo = FloatArray(n)
                val md = FloatArray(n)
                for (c in 0 until n) {
                    val s0 = (c * 2f / w * stepsAll).toInt()
                    val s1 = maxOf(s0 + 1, ((c + 1) * 2f / w * stepsAll).toInt())
                    var a = 0; var b = 0
                    for (s in s0 until minOf(t.waveSteps, s1)) {
                        a = maxOf(a, t.wave[s * 3].toInt() and 0xFF)
                        b = maxOf(b, t.wave[s * 3 + 1].toInt() and 0xFF)
                    }
                    lo[c] = a / 255f * mid; md[c] = b / 255f * mid * 0.7f
                }
                for ((p, e) in listOf(low to lo, mids to md)) {
                    p.moveTo(0f, mid - e[0])
                    for (c in 1 until n) p.lineTo(c * 2f, mid - e[c])
                    for (c in n - 1 downTo 0) p.lineTo(c * 2f, mid + e[c])
                    p.close()
                }
            }
            onDrawBehind {
                drawPath(low, Color(0xFF2E6BFF).copy(alpha = 0.9f))
                drawPath(mids, Color(0xFFFFA43A).copy(alpha = 0.75f))
            }
        },
    ) {
        Canvas(Modifier.fillMaxSize()) {
            @Suppress("UNUSED_VARIABLE") val now = tick.value
            val t = d.track ?: return@Canvas
            val w = size.width
            val h = size.height
            val total = maxOf(t.total, 1)
            val px = (d.pos / total * w).toFloat()
            drawRect(Color(0xFF12141A).copy(alpha = 0.5f), Offset.Zero, Size(px, h))
            for (k in 0 until 8) if (d.hot[k] >= 0) {
                val hx = (d.hot[k] / total * w).toFloat()
                drawLine(HotColors[k], Offset(hx, 0f), Offset(hx, h), 1.5f)
            }
            val cx = (d.cue / total * w).toFloat()
            drawLine(Color.White.copy(alpha = 0.7f), Offset(cx, 0f), Offset(cx, h), 1f)
            if (!t.done) {
                val lx = (t.loaded.toFloat() / total * w)
                drawRect(Color.Black.copy(alpha = 0.5f), Offset(lx, 0f), Size(w - lx, h))
            }
            drawLine(color, Offset(px, 0f), Offset(px, h), 2f)
        }
    }
}

// ---------------------------------------------------------------------- a deck

@Composable
private fun DeckHeader(i: Int, compact: Boolean) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val tick = LocalTick.current
    val d = DjEngine.decks[i]
    val t = d.track
    Row(verticalAlignment = Alignment.CenterVertically) {
        if (!compact) {
            Box(Modifier.size(48.dp)) {
                if (t != null) Art(t.track.art, Modifier.fillMaxSize(), corner = 6.dp, size = 150, track = t.track)
                else Box(Modifier.fillMaxSize().clip(RoundedCornerShape(6.dp)).background(Color(0xFF1C1F27)))
            }
            Spacer(Modifier.width(10.dp))
        }
        Column(Modifier.weight(1f)) {
            Text(t?.track?.title ?: "Load a song", color = if (t != null) JW.text else JW.dim, fontWeight = FontWeight.SemiBold,
                fontSize = if (compact) 13.sp else 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                when {
                    t == null -> if (DjPlatform.isComputer) "Pick one below (or ⇧${if (i == 0) "←" else "→"})" else "Choose songs below"
                    t.error != null -> t.error!!
                    !t.done -> "${t.track.artist} • loading ${((t.loaded.toFloat() / maxOf(1, t.total)) * 100).toInt()}%"
                    else -> t.track.artist
                },
                color = if (t?.error != null) Color(0xFFE5484D) else JW.dim, fontSize = if (compact) 11.sp else 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        Column(horizontalAlignment = Alignment.End) {
            Text(
                if (d.hasGrid) "%.1f".format(d.bpmNow) else "— BPM",
                color = if (d.sync) deckColor(i) else JW.text, fontWeight = FontWeight.Bold, fontSize = if (compact) 15.sp else 20.sp,
                fontFamily = FontFamily.Monospace,
            )
            val pct = (d.ratio - 1.0) * 100
            Text(
                (if (pct >= 0) "+" else "") + "%.1f%%".format(pct) + if (!compact) "  ±${(d.range * 100).toInt()}" else "",
                color = JW.dim, fontSize = 11.sp, fontFamily = FontFamily.Monospace,
            )
        }
    }
    Spacer(Modifier.height(4.dp))
    // Times read every frame (the text redraws with the music).
    TimeRow(i, tick)
}

@Composable
private fun TimeRow(i: Int, @Suppress("UNUSED_PARAMETER") tick: State<Long>) {
    val d = DjEngine.decks[i]
    // Ten times a second is plenty for the clock (redrawing text every frame is costly).
    var now by remember { mutableLongStateOf(0L) }
    LaunchedEffect(Unit) { while (true) { delay(100); now++ } }
    @Suppress("UNUSED_VARIABLE") val n = now
    Row(Modifier.fillMaxWidth()) {
        Text(DjEngine.clock(d.seconds), color = JW.text, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.weight(1f))
        if (d.looping) Text("LOOP ${fmtBeats(d.loopBeats)}", color = deckColor(i), fontSize = 11.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.weight(1f))
        Text("-" + DjEngine.clock(d.remaining), color = JW.dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace)
    }
}

private fun fmtBeats(b: Double): String = when {
    b >= 1 -> b.toInt().toString()
    else -> "1/" + (1 / b).toInt()
}

@Composable
private fun DeckPanel(i: Int, platter: Dp, modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val d = DjEngine.decks[i]
    val color = deckColor(i)
    // Deck A: platter on the left, controls on the right; deck B the mirror image, so both platters sit outside.
    Row(
        modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF14161C)).border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(12.dp)).padding(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        val side: @Composable () -> Unit = {
            Row(Modifier.fillMaxHeight(), verticalAlignment = Alignment.CenterVertically) {
                if (i == 1) TempoFader(i, Modifier.width(52.dp).fillMaxHeight())
                if (platter > 0.dp) Platter(i, platter)
                if (i == 0) TempoFader(i, Modifier.width(52.dp).fillMaxHeight())
            }
        }
        if (i == 0) { side(); Spacer(Modifier.width(10.dp)) }
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.SpaceBetween) {
            Column {
                DeckHeader(i, compact = false)
                Spacer(Modifier.height(6.dp))
                Overview(i, Modifier.fillMaxWidth().height(34.dp))
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                DjButton("CUE", "${d.name}.cue", d.cueHeld || d.hotHeld >= 0, Color(0xFFFFC53D), Modifier.weight(1f).height(44.dp))
                DjButton("", "${d.name}.play", d.playing, Color(0xFF46A758), Modifier.weight(1.3f).height(44.dp),
                    icon = if (d.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow)
                DjButton("SYNC", "${d.name}.sync", d.sync, color, Modifier.weight(1f).height(44.dp))
                DjButton("KEY", "${d.name}.keylock", d.keylock, color, Modifier.weight(0.8f).height(44.dp))
            }
            HotCues(i, rows = 2)
            LoopRow(i)
        }
        if (i == 1) { Spacer(Modifier.width(10.dp)); side() }
    }
}

@Composable
private fun CompactDeck(i: Int, platter: Dp, modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val d = DjEngine.decks[i]
    val color = deckColor(i)
    Column(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF14161C)).border(1.dp, color.copy(alpha = 0.25f), RoundedCornerShape(12.dp)).padding(8.dp)) {
        DeckHeader(i, compact = true)
        Spacer(Modifier.height(4.dp))
        Overview(i, Modifier.fillMaxWidth().height(24.dp))
        Spacer(Modifier.height(6.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { Platter(i, platter) }
        Spacer(Modifier.height(6.dp))
        HTempo(i)
        Spacer(Modifier.height(6.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            DjButton("CUE", "${d.name}.cue", d.cueHeld, Color(0xFFFFC53D), Modifier.weight(1f).height(40.dp))
            DjButton("", "${d.name}.play", d.playing, Color(0xFF46A758), Modifier.weight(1f).height(40.dp), icon = if (d.playing) Icons.Rounded.Pause else Icons.Rounded.PlayArrow)
        }
        Spacer(Modifier.height(5.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            DjButton("SYNC", "${d.name}.sync", d.sync, color, Modifier.weight(1f).height(34.dp))
            DjButton("LOOP", "${d.name}.loop", d.looping, color, Modifier.weight(1f).height(34.dp))
        }
        Spacer(Modifier.height(5.dp))
        HotCues(i, rows = 1)
    }
}

/** The platter: the song's cover on a record, turning with the music; touch and turn it to scratch. */
@Composable
private fun Platter(i: Int, size: Dp) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val tick = LocalTick.current
    val d = DjEngine.decks[i]
    val t = d.track
    val color = deckColor(i)
    Box(
        Modifier.size(size).clip(CircleShape).background(Color(0xFF0E0F13))
            .learnable("${d.name}.jog")
            .pointerInput(i) {
                awaitEachGesture {
                    val down = awaitFirstDown()
                    if (learnClick("${d.name}.jog")) return@awaitEachGesture
                    if (d.track == null) return@awaitEachGesture
                    val c = Offset(this.size.width / 2f, this.size.height / 2f)
                    var last = atan2(down.position.y - c.y, down.position.x - c.x)
                    DjEngine.jogTouch(i, true)
                    while (true) {
                        val e = awaitPointerEvent()
                        val ch = e.changes.firstOrNull() ?: break
                        if (!ch.pressed) break
                        val a = atan2(ch.position.y - c.y, ch.position.x - c.x)
                        var da = a - last
                        if (da > PI) da -= 2 * PI.toFloat()
                        if (da < -PI) da += 2 * PI.toFloat()
                        last = a
                        DjEngine.jog(i, da / (2 * PI))
                        ch.consume()
                    }
                    DjEngine.jogTouch(i, false)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (t != null) {
            Art(
                t.track.art,
                Modifier.fillMaxSize().padding(size * 0.06f).graphicsLayer {
                    // One turn per 1.8 s of song, so it moves exactly as far as the music (and backwards when scratching).
                    @Suppress("UNUSED_VARIABLE") val now = tick.value
                    rotationZ = ((d.pos / t.rate / 1.8 * 360.0) % 360.0).toFloat()
                },
                corner = 2000.dp, size = 600, track = t.track,
            )
        }
        // The grooves don't move (a record's grooves look still while it turns), so they're drawn once.
        Canvas(Modifier.fillMaxSize()) {
            val r = this.size.minDimension / 2
            var rr = r * 0.93f
            var k = 0
            while (rr > r * 0.32f) {
                drawCircle(Color.Black.copy(alpha = if (k % 9 == 0) 0.18f else 0.06f), rr, style = Stroke(1.2f))
                rr -= maxOf(r * 0.014f, 2.4f)
                k++
            }
            drawCircle(Color.Black.copy(alpha = 0.6f), r * 0.97f, style = Stroke(r * 0.06f))
            drawCircle(Color(0xFF0B0B0D), r * 0.05f)
            drawCircle(
                Brush.sweepGradient(0f to Color.Transparent, 0.1f to Color.White.copy(alpha = 0.10f), 0.2f to Color.Transparent,
                    0.6f to Color.Transparent, 0.7f to Color.White.copy(alpha = 0.08f), 0.8f to Color.Transparent), r,
            )
        }
        // A marker on the rim turning with the song (the "sticker" DJs watch): turned by its layer, not redrawn.
        Canvas(Modifier.fillMaxSize().graphicsLayer {
            @Suppress("UNUSED_VARIABLE") val now = tick.value
            rotationZ = if (t != null) ((d.pos / t.rate / 1.8 * 360.0) % 360.0).toFloat() else 0f
        }) {
            val r = this.size.minDimension / 2
            drawLine(color, Offset(center.x, center.y - r * 0.80f), Offset(center.x, center.y - r * 0.96f), r * 0.045f, StrokeCap.Round)
        }
        if (d.touching) Canvas(Modifier.fillMaxSize()) { drawCircle(color.copy(alpha = 0.5f), this.size.minDimension / 2 * 0.98f, style = Stroke(this.size.minDimension * 0.015f)) }
        KeyHint("${d.name}.jog", Modifier.align(Alignment.BottomCenter))
    }
}

/** The tempo fader: up and down in the middle of its range (as on DJ decks: down = faster), with the range under it. */
@Composable
private fun TempoFader(i: Int, modifier: Modifier, small: Boolean = false) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val d = DjEngine.decks[i]
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        if (!small) Text("TEMPO", color = JW.dim, fontSize = 9.sp, fontWeight = FontWeight.Bold)
        VSlider(
            // Top = slower, bottom = faster, like Pioneer decks.
            value = ((1f - d.tempo.coerceIn(-1f, 1f)) / 2f), cid = "${d.name}.tempo", color = deckColor(i), center = true,
            modifier = Modifier.weight(1f).width(if (small) 30.dp else 40.dp),
            onReset = { DjEngine.resetTempo(i) },
        ) { DjEngine.setTempo(i, 1f - it * 2f) }
        Text(
            "±${(d.range * 100).toInt()}%", color = JW.dim, fontSize = 11.sp,
            modifier = Modifier.clip(RoundedCornerShape(4.dp)).clickable { if (!learnClick("${d.name}.range")) DjEngine.cycleRange(i) }.padding(4.dp),
        )
        if (!small) Row {
            SmallKey("${d.name}.tempoDown", "–")
            SmallKey("${d.name}.tempoUp", "+")
        }
    }
}

@Composable
private fun HTempo(i: Int) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val d = DjEngine.decks[i]
    HSlider(
        value = (d.tempo.coerceIn(-1f, 1f) + 1f) / 2f, cid = "${d.name}.tempo", color = deckColor(i), center = true,
        modifier = Modifier.fillMaxWidth().height(28.dp), onReset = { DjEngine.resetTempo(i) },
    ) { DjEngine.setTempo(i, it * 2f - 1f) }
}

@Composable
private fun SmallKey(cid: String, label: String) {
    Box(
        Modifier.padding(2.dp).size(24.dp).clip(RoundedCornerShape(5.dp)).background(Color(0xFF1C1F27)).learnable(cid)
            .pointerInput(cid) { awaitEachGesture { awaitFirstDown(); if (!learnClick(cid)) { DjControls.press(cid, true); waitForUpOrCancellation(); DjControls.press(cid, false) } } },
        contentAlignment = Alignment.Center,
    ) { Text(label, color = JW.text, fontSize = 13.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun HotCues(i: Int, rows: Int) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val d = DjEngine.decks[i]
    val per = 8 / rows
    val count = if (rows == 1) 4 else 8
    var padW by remember { mutableStateOf(60.dp) }
    val density = LocalDensity.current
    Column(Modifier.onSizeChanged { padW = with(density) { (it.width / minOf(per, count)).toDp() } }, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        for (r in 0 until (count + per - 1) / per) {
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                for (k in r * per until minOf(count, (r + 1) * per)) {
                    val set = d.hot[k] >= 0
                    val cid = "${d.name}.hot${k + 1}"
                    var hold by remember { mutableStateOf(false) }
                    Box(
                        Modifier.weight(1f).height(if (rows == 1) 30.dp else 34.dp).clip(RoundedCornerShape(6.dp))
                            .background(if (set) HotColors[k].copy(alpha = if (hold) 1f else 0.75f) else Color(0xFF1C1F27))
                            .border(1.dp, HotColors[k].copy(alpha = if (set) 0f else 0.4f), RoundedCornerShape(6.dp))
                            .learnable(cid)
                            .pointerInput(cid) {
                                awaitEachGesture {
                                    awaitFirstDown()
                                    if (learnClick(cid)) return@awaitEachGesture
                                    hold = true
                                    DjControls.press(cid, true)
                                    val t0 = System.currentTimeMillis()
                                    waitForUpOrCancellation()
                                    hold = false
                                    DjControls.press(cid, false)
                                    // Held for a second: clears it.
                                    if (System.currentTimeMillis() - t0 > 900 && set) DjEngine.hotClear(i, k)
                                }
                            },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text((k + 1).toString(), color = if (set) Color.Black else JW.dim, fontWeight = FontWeight.Bold, fontSize = 13.sp)
                        if (padW >= 46.dp) KeyHint(cid, Modifier.align(Alignment.TopEnd))
                    }
                }
            }
        }
    }
}

@Composable
private fun LoopRow(i: Int) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val d = DjEngine.decks[i]
    val color = deckColor(i)
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val loops: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            DjButton("IN", "${d.name}.loopIn", false, color, Modifier.weight(0.8f).height(32.dp))
            DjButton("OUT", "${d.name}.loopOut", false, color, Modifier.weight(0.8f).height(32.dp))
            DjButton("½", "${d.name}.loopHalf", false, color, Modifier.weight(0.7f).height(32.dp))
            DjButton("LOOP ${fmtBeats(d.loopBeats)}", "${d.name}.loop", d.looping, color, Modifier.weight(1.4f).height(32.dp))
            DjButton("×2", "${d.name}.loopDouble", false, color, Modifier.weight(0.7f).height(32.dp))
        }
        val jumps: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit = {
            DjButton("", "${d.name}.jumpBack", false, color, Modifier.weight(0.8f).height(32.dp), icon = Icons.Rounded.FastRewind)
            DjButton("", "${d.name}.jumpFwd", false, color, Modifier.weight(0.8f).height(32.dp), icon = Icons.Rounded.FastForward)
        }
        if (maxWidth >= 380.dp) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { loops(); jumps() }
        } else Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { loops() }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) { jumps() }
        }
    }
}

// ---------------------------------------------------------------------- the mixer

@Composable
private fun Mixer(modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    BoxWithConstraints(modifier) {
    // Knobs as big as the strips allow (two to a row), within reason.
    val knob = ((maxWidth - 20.dp - 46.dp) / 2 / 2 - 10.dp).coerceIn(26.dp, 40.dp)
    Column(Modifier.fillMaxSize().clip(RoundedCornerShape(12.dp)).background(Color(0xFF14161C)).padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Row(Modifier.fillMaxWidth().weight(1f)) {
            Strip(0, knob, Modifier.weight(1f).fillMaxHeight())
            Column(Modifier.width(46.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
                Knob(DjEngine.master, false, "MASTER", "mix.master", 28.dp, onReset = { DjEngine.setMaster(0.85f) }) { DjEngine.setMaster(it) }
                Spacer(Modifier.height(6.dp))
                MasterMeter(Modifier.width(16.dp).weight(1f))
            }
            Strip(1, knob, Modifier.weight(1f).fillMaxHeight())
        }
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeckTag(0, Modifier)
            Box(Modifier.weight(1f).padding(horizontal = 8.dp), contentAlignment = Alignment.Center) {
                HSlider(
                    value = (DjEngine.crossfader + 1f) / 2f, cid = "mix.xfader", color = JW.text, center = true,
                    modifier = Modifier.fillMaxWidth().height(32.dp), onReset = { DjEngine.setCrossfader(0f) },
                ) { DjEngine.setCrossfader(it * 2f - 1f) }
                KeyHint("mix.xfader", Modifier.align(Alignment.TopCenter))
            }
            DeckTag(1, Modifier)
        }
        if (DjPlatform.cueDevice != null) {
            Row(horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                Knob(DjEngine.cueMix, false, "CUE/MST", "mix.cueMix", 26.dp, onReset = { DjEngine.setCueMix(0.5f) }) { DjEngine.setCueMix(it) }
                Knob(DjEngine.phones, false, "PHONES", "mix.phones", 26.dp, onReset = { DjEngine.setPhones(0.85f) }) { DjEngine.setPhones(it) }
            }
        }
    }
    }
}

/** One channel: trim, high/mid/low EQ (all the way left kills it), filter, headphone cue and the fader with its meter. */
@Composable
private fun Strip(i: Int, knob: Dp, modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val d = DjEngine.decks[i]
    val n = d.name
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Knob((d.trim / 12f + 1f) / 2f, true, "TRIM", "$n.trim", knob, onReset = { DjEngine.setTrim(i, 0f) }) { DjEngine.setTrim(i, (it * 2f - 1f) * 12f) }
            Knob((d.eqHi + 1f) / 2f, true, "HI", "$n.eqHi", knob, onReset = { DjEngine.setEq(i, 2, 0f) }) { DjEngine.setEq(i, 2, it * 2f - 1f) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Knob((d.eqMid + 1f) / 2f, true, "MID", "$n.eqMid", knob, onReset = { DjEngine.setEq(i, 1, 0f) }) { DjEngine.setEq(i, 1, it * 2f - 1f) }
            Knob((d.eqLo + 1f) / 2f, true, "LOW", "$n.eqLo", knob, onReset = { DjEngine.setEq(i, 0, 0f) }) { DjEngine.setEq(i, 0, it * 2f - 1f) }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            Knob((d.filter + 1f) / 2f, true, "FILTER", "$n.filter", knob, color = deckColor(i), onReset = { DjEngine.setFilter(i, 0f) }) { DjEngine.setFilter(i, it * 2f - 1f) }
            DjButton("CUE", "$n.pfl", d.pfl, Color(0xFFFFC53D), Modifier.width(44.dp).height(26.dp))
        }
        Row(Modifier.weight(1f).padding(top = 6.dp)) {
            if (i == 1) { VSlider(d.fader, "$n.fader", deckColor(i), modifier = Modifier.width(34.dp).fillMaxHeight(), onReset = { DjEngine.setFader(i, 1f) }) { DjEngine.setFader(i, it) }; Spacer(Modifier.width(4.dp)) }
            Meter(i, Modifier.width(6.dp).fillMaxHeight())
            if (i == 0) { Spacer(Modifier.width(4.dp)); VSlider(d.fader, "$n.fader", deckColor(i), modifier = Modifier.width(34.dp).fillMaxHeight(), onReset = { DjEngine.setFader(i, 1f) }) { DjEngine.setFader(i, it) } }
        }
    }
}

@Composable
private fun CompactMixer() {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(12.dp)).background(Color(0xFF14161C)).padding(horizontal = 8.dp, vertical = 6.dp)) {
        // Each deck's EQ and filter on its own side, with its colour between them.
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            for (i in 0..1) {
                val d = DjEngine.decks[i]
                val n = d.name
                if (i == 1) Box(Modifier.padding(horizontal = 4.dp).width(1.dp).height(40.dp).background(Color.White.copy(alpha = 0.08f)))
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.SpaceEvenly) {
                    Knob((d.eqHi + 1f) / 2f, true, "HI", "$n.eqHi", 28.dp, color = deckColor(i), onReset = { DjEngine.setEq(i, 2, 0f) }) { DjEngine.setEq(i, 2, it * 2f - 1f) }
                    Knob((d.eqMid + 1f) / 2f, true, "MID", "$n.eqMid", 28.dp, color = deckColor(i), onReset = { DjEngine.setEq(i, 1, 0f) }) { DjEngine.setEq(i, 1, it * 2f - 1f) }
                    Knob((d.eqLo + 1f) / 2f, true, "LOW", "$n.eqLo", 28.dp, color = deckColor(i), onReset = { DjEngine.setEq(i, 0, 0f) }) { DjEngine.setEq(i, 0, it * 2f - 1f) }
                    Knob((d.filter + 1f) / 2f, true, "FLT", "$n.filter", 28.dp, color = deckColor(i), onReset = { DjEngine.setFilter(i, 0f) }) { DjEngine.setFilter(i, it * 2f - 1f) }
                }
            }
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            DeckTag(0, Modifier)
            HSlider(DjEngine.decks[0].fader, "A.fader", DeckA, modifier = Modifier.weight(1f).height(26.dp).padding(horizontal = 6.dp), onReset = { DjEngine.setFader(0, 1f) }) { DjEngine.setFader(0, it) }
            Spacer(Modifier.width(6.dp))
            HSlider(DjEngine.decks[1].fader, "B.fader", DeckB, modifier = Modifier.weight(1f).height(26.dp).padding(horizontal = 6.dp), onReset = { DjEngine.setFader(1, 1f) }) { DjEngine.setFader(1, it) }
            DeckTag(1, Modifier)
        }
        Spacer(Modifier.height(2.dp))
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            HSlider(
                value = (DjEngine.crossfader + 1f) / 2f, cid = "mix.xfader", color = JW.text, center = true,
                modifier = Modifier.fillMaxWidth(0.8f).height(32.dp), onReset = { DjEngine.setCrossfader(0f) },
            ) { DjEngine.setCrossfader(it * 2f - 1f) }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) { CurveToggle() }
    }
}

@Composable
private fun Meter(i: Int, modifier: Modifier) {
    val tick = LocalTick.current
    val d = DjEngine.decks[i]
    Canvas(modifier.clip(RoundedCornerShape(3.dp)).background(Color(0xFF0B0C10))) {
        @Suppress("UNUSED_VARIABLE") val now = tick.value
        meterBar(d.vu)
    }
}

@Composable
private fun MasterMeter(modifier: Modifier) {
    val tick = LocalTick.current
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
        Canvas(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Color(0xFF0B0C10))) {
            @Suppress("UNUSED_VARIABLE") val now = tick.value
            meterBar(DjEngine.masterVuL)
        }
        Canvas(Modifier.weight(1f).fillMaxHeight().clip(RoundedCornerShape(3.dp)).background(Color(0xFF0B0C10))) {
            @Suppress("UNUSED_VARIABLE") val now = tick.value
            meterBar(DjEngine.masterVuR)
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.meterBar(level: Float) {
    // dB scale: -40..0 dB fills the bar; green, then amber, red at the top.
    val db = if (level <= 1e-5f) -60f else 20f * kotlin.math.log10(level)
    val x = ((db + 40f) / 40f).coerceIn(0f, 1f)
    val h = size.height
    val segs = 16
    val seg = h / segs
    for (s in 0 until segs) {
        val on = (s + 1f) / segs <= x + 0.001f
        val c = when { s >= segs - 2 -> Color(0xFFE5484D); s >= segs - 5 -> Color(0xFFFFC53D); else -> Color(0xFF46A758) }
        drawRect(if (on) c else c.copy(alpha = 0.10f), Offset(0f, h - (s + 1) * seg + 1f), Size(size.width, seg - 2f))
    }
}

// ---------------------------------------------------------------------- controls

/** In learn mode, a control on screen picks itself as the one to learn instead of acting. */
private fun learnClick(cid: String?): Boolean {
    if (!DjMidi.learning || cid == null) return false
    DjMidi.learnTarget = cid
    return true
}

@Composable
private fun Modifier.learnable(cid: String?): Modifier {
    if (!DjMidi.learning || cid == null) return this
    val target = DjMidi.learnTarget == cid
    val bound = DjMidi.map.bindings.values.contains(cid)
    return this.border(2.dp, if (target) Color(0xFFFFC53D) else if (bound) Color(0xFF46A758).copy(alpha = 0.7f) else Color.White.copy(alpha = 0.25f), RoundedCornerShape(6.dp))
}

/** The keyboard key that does this, printed small on the control (computers only). */
@Composable
private fun KeyHint(cid: String, modifier: Modifier) {
    if (!DjPlatform.isComputer) return
    val k = DjKeys.hint(cid) ?: return
    Text(
        k, color = Color.White.copy(alpha = 0.75f), fontSize = 9.sp, fontWeight = FontWeight.Bold, fontFamily = FontFamily.Monospace,
        modifier = modifier.padding(2.dp).clip(RoundedCornerShape(3.dp)).background(Color.Black.copy(alpha = 0.45f)).padding(horizontal = 3.dp, vertical = 0.dp),
    )
}

/** A button that acts on press and release (cue and hot cues play while held), lit when its function is on. */
@Composable
private fun DjButton(label: String, cid: String, lit: Boolean, color: Color, modifier: Modifier, big: Boolean = false, icon: androidx.compose.ui.graphics.vector.ImageVector? = null) {
    var pressed by remember { mutableStateOf(false) }
    val size = remember { mutableStateOf(androidx.compose.ui.unit.IntSize.Zero) }
    Box(
        modifier.onSizeChanged { size.value = it }.clip(RoundedCornerShape(8.dp))
            .background(if (lit) color else if (pressed) color.copy(alpha = 0.35f) else Color(0xFF1C1F27))
            .border(1.dp, color.copy(alpha = if (lit) 0f else 0.35f), RoundedCornerShape(8.dp))
            .learnable(cid)
            .pointerInput(cid) {
                awaitEachGesture {
                    awaitFirstDown()
                    if (learnClick(cid)) return@awaitEachGesture
                    pressed = true
                    DjControls.press(cid, true)
                    waitForUpOrCancellation()
                    pressed = false
                    DjControls.press(cid, false)
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        if (icon != null) Icon(icon, label.ifEmpty { DjControls.label(cid) }, tint = if (lit) Color.Black else JW.text, modifier = Modifier.size(if (big) 26.dp else 22.dp))
        else Text(label, color = if (lit) Color.Black else JW.text, fontWeight = FontWeight.Bold, fontSize = if (big) 18.sp else 12.sp, maxLines = 1)
        // The key goes in the corner only when the button is wide enough for it not to sit on the label.
        val room = with(LocalDensity.current) { size.value.width.toDp() } >= (if (icon != null) 48.dp else 30.dp + (label.length * 8).dp)
        if (room) KeyHint(cid, Modifier.align(Alignment.TopEnd))
    }
}

/**
 * A knob: drag up/down (or turn the mouse wheel) to change it, double-click/tap to put it back. [value] 0..1;
 * [bipolar] knobs light from the middle.
 */
@Composable
private fun Knob(value: Float, bipolar: Boolean, label: String, cid: String, size: Dp, color: Color = JW.accent, onReset: () -> Unit, onChange: (Float) -> Unit) {
    val cur by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val reset by rememberUpdatedState(onReset)
    val px = with(LocalDensity.current) { 160.dp.toPx() }
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(contentAlignment = Alignment.Center) {
            Canvas(
                Modifier.size(size).learnable(cid)
                    .pointerInput(cid) {
                        var lastTap = 0L
                        awaitPointerEventScope {
                            while (true) {
                                val e = awaitPointerEvent()
                                val c = e.changes.firstOrNull() ?: continue
                                if (e.type == PointerEventType.Scroll) {
                                    change((cur - c.scrollDelta.y * 0.04f).coerceIn(0f, 1f)); c.consume(); continue
                                }
                                if (e.type != PointerEventType.Press) continue
                                if (learnClick(cid)) { c.consume(); continue }
                                val now = System.currentTimeMillis()
                                if (now - lastTap < 300) { reset(); lastTap = 0; c.consume(); continue }
                                lastTap = now
                                var y = c.position.y
                                var v = cur
                                while (true) {
                                    val m = awaitPointerEvent()
                                    val mc = m.changes.firstOrNull() ?: break
                                    if (!mc.pressed) break
                                    v = (v - (mc.position.y - y) / px).coerceIn(0f, 1f)
                                    // A little stickiness at the middle of a centred knob.
                                    change(if (bipolar && abs(v - 0.5f) < 0.015f) 0.5f else v)
                                    y = mc.position.y
                                    mc.consume()
                                }
                            }
                        }
                    },
            ) {
                val r = this.size.minDimension / 2
                val stroke = r * 0.2f
                val start = 135f
                val sweep = 270f
                drawArc(Color(0xFF262A33), start, sweep, false, Offset(stroke / 2, stroke / 2), Size(r * 2 - stroke, r * 2 - stroke), style = Stroke(stroke, cap = StrokeCap.Round))
                val a0 = if (bipolar) start + sweep / 2 else start
                val a1 = start + sweep * cur
                if (abs(a1 - a0) > 0.5f) drawArc(color, minOf(a0, a1), abs(a1 - a0), false, Offset(stroke / 2, stroke / 2), Size(r * 2 - stroke, r * 2 - stroke), style = Stroke(stroke, cap = StrokeCap.Round))
                val ang = Math.toRadians(a1.toDouble())
                drawCircle(Color(0xFF1C1F27), r * 0.62f)
                drawLine(Color.White, center, Offset(center.x + (cos(ang) * r * 0.55f).toFloat(), center.y + (sin(ang) * r * 0.55f).toFloat()), r * 0.12f, StrokeCap.Round)
                // Fully left on an EQ: killed.
                if (bipolar && cur <= 0.01f) drawCircle(Color(0xFFE5484D), r * 0.14f, Offset(center.x, center.y + r * 0.95f))
            }
        }
        Text(label, color = JW.dim, fontSize = 9.sp, fontWeight = FontWeight.Bold)
    }
}

/** A vertical fader (0 at the bottom, 1 at the top). [center]: a notch in the middle. */
@Composable
private fun VSlider(value: Float, cid: String, color: Color, modifier: Modifier, center: Boolean = false, onReset: () -> Unit, onChange: (Float) -> Unit) {
    val cur by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val reset by rememberUpdatedState(onReset)
    Canvas(
        modifier.learnable(cid).pointerInput(cid) {
            var lastTap = 0L
            awaitEachGesture {
                val down = awaitFirstDown()
                if (learnClick(cid)) return@awaitEachGesture
                val now = System.currentTimeMillis()
                if (now - lastTap < 300) { reset(); lastTap = 0; return@awaitEachGesture }
                lastTap = now
                var y = down.position.y
                var v = cur
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull() ?: break
                    if (!c.pressed) break
                    v = (v - (c.position.y - y) / size.height).coerceIn(0f, 1f)
                    change(if (center && abs(v - 0.5f) < 0.012f) 0.5f else v)
                    y = c.position.y
                    c.consume()
                }
            }
        },
    ) {
        val w = size.width
        val h = size.height
        val capH = 16.dp.toPx()
        val track = h - capH
        drawRoundRect(Color(0xFF0B0C10), Offset(w / 2 - 3.dp.toPx(), capH / 2), Size(6.dp.toPx(), track), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
        for (k in 0..10) {
            val ty = capH / 2 + track * k / 10f
            drawLine(Color.White.copy(alpha = if (k == 5 && center) 0.6f else 0.15f), Offset(w * 0.12f, ty), Offset(w * 0.28f, ty), 1f)
        }
        val y = capH / 2 + track * (1f - cur)
        drawRoundRect(Color(0xFF2B2F3A), Offset(w * 0.1f, y - capH / 2), Size(w * 0.8f, capH), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
        drawLine(color, Offset(w * 0.18f, y), Offset(w * 0.82f, y), 2.dp.toPx())
    }
}

/** A horizontal fader (0 at the left). */
@Composable
private fun HSlider(value: Float, cid: String, color: Color, modifier: Modifier, center: Boolean = false, onReset: () -> Unit, onChange: (Float) -> Unit) {
    val cur by rememberUpdatedState(value)
    val change by rememberUpdatedState(onChange)
    val reset by rememberUpdatedState(onReset)
    Canvas(
        modifier.learnable(cid).pointerInput(cid) {
            var lastTap = 0L
            awaitEachGesture {
                val down = awaitFirstDown()
                if (learnClick(cid)) return@awaitEachGesture
                val now = System.currentTimeMillis()
                if (now - lastTap < 300) { reset(); lastTap = 0; return@awaitEachGesture }
                lastTap = now
                var x = down.position.x
                var v = cur
                while (true) {
                    val e = awaitPointerEvent()
                    val c = e.changes.firstOrNull() ?: break
                    if (!c.pressed) break
                    v = (v + (c.position.x - x) / size.width).coerceIn(0f, 1f)
                    change(if (center && abs(v - 0.5f) < 0.012f) 0.5f else v)
                    x = c.position.x
                    c.consume()
                }
            }
        },
    ) {
        val w = size.width
        val h = size.height
        val capW = 22.dp.toPx()
        val track = w - capW
        drawRoundRect(Color(0xFF0B0C10), Offset(capW / 2, h / 2 - 3.dp.toPx()), Size(track, 6.dp.toPx()), androidx.compose.ui.geometry.CornerRadius(3.dp.toPx()))
        if (center) drawLine(Color.White.copy(alpha = 0.4f), Offset(w / 2, h * 0.15f), Offset(w / 2, h * 0.85f), 1f)
        val x = capW / 2 + track * cur
        drawRoundRect(Color(0xFF2B2F3A), Offset(x - capW / 2, h * 0.08f), Size(capW, h * 0.84f), androidx.compose.ui.geometry.CornerRadius(4.dp.toPx()))
        drawLine(color, Offset(x, h * 0.2f), Offset(x, h * 0.8f), 2.dp.toPx())
    }
}

// ---------------------------------------------------------------------- the song list

@Composable
private fun Browser(modifier: Modifier) {
    @Suppress("UNUSED_VARIABLE") val v = DjEngine.version
    val all = remember(Library.visible().size) { Library.visible().sortedBy { it.title.lowercase() } }
    val q = DjBrowser.query.trim().lowercase()
    // Sets: which styles this library has enough measured songs for (worked out in the background).
    val styles by androidx.compose.runtime.produceState<List<Pair<DjSets.Style, Int>>?>(null, all.size) {
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { DjSets.available() }
    }
    if (DjBrowser.style == null) styles?.firstOrNull()?.let { DjBrowser.style = it.first.id }
    val style = DjSets.styles.firstOrNull { it.id == DjBrowser.style }
    val plan by androidx.compose.runtime.produceState<DjSets.SetPlan?>(null, style, DjBrowser.seed, all.size) {
        value = style?.let { st -> kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { DjSets.build(st, DjBrowser.seed) } }
    }
    val list = remember(DjBrowser.tab, q, all, DjBrowser.queue.size, plan) {
        val src = when (DjBrowser.tab) {
            0 -> plan?.picks?.map { it.track }.orEmpty()
            1 -> DjBrowser.queue.toList()
            else -> all
        }
        if (q.isEmpty() || DjBrowser.tab == 0) src else src.filter { it.title.lowercase().contains(q) || it.artist.lowercase().contains(q) || it.album.lowercase().contains(q) }
    }
    DjBrowser.items = list
    val state = rememberLazyListState()
    LaunchedEffect(DjBrowser.selected) { if (list.isNotEmpty()) state.animateScrollToItem((DjBrowser.selected - 2).coerceAtLeast(0)) }
    BoxWithConstraints(modifier.clip(RoundedCornerShape(12.dp)).background(Color(0xFF14161C))) {
    val narrow = maxWidth < 560.dp
    Column(Modifier.fillMaxSize()) {
        val tabs: @Composable () -> Unit = {
            for ((k, name) in listOf("Sets", "DJ list (${DjBrowser.queue.size})", "All songs").withIndex()) {
                Text(
                    name, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                    color = if (DjBrowser.tab == k) Color.Black else JW.dim,
                    modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(50)).background(if (DjBrowser.tab == k) JW.accent else Color.Transparent)
                        .clickable { DjBrowser.tab = k; DjBrowser.selected = 0 }.padding(horizontal = 12.dp, vertical = 5.dp),
                )
            }
        }
        val search: @Composable (Modifier) -> Unit = { m ->
            Row(
                m.clip(RoundedCornerShape(50)).background(Color(0xFF1C1F27)).padding(horizontal = 12.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Search, null, tint = JW.dim, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Box(Modifier.weight(1f)) {
                    if (DjBrowser.query.isEmpty()) Text("Search songs", color = JW.faint, fontSize = 13.sp)
                    BasicTextField(
                        DjBrowser.query, { DjBrowser.query = it; DjBrowser.selected = 0; if (it.isNotEmpty() && DjBrowser.tab == 1) DjBrowser.tab = 2 },
                        singleLine = true, textStyle = androidx.compose.ui.text.TextStyle(color = JW.text, fontSize = 13.sp),
                        cursorBrush = SolidColor(JW.accent),
                        modifier = Modifier.fillMaxWidth().onFocusChangedCompat { DjUi.typing = it },
                    )
                }
                if (DjBrowser.query.isNotEmpty()) Icon(Icons.Rounded.Close, "Clear", tint = JW.dim, modifier = Modifier.size(16.dp).clickable { DjBrowser.query = "" })
            }
        }
        val chips: @Composable (Modifier) -> Unit = { m ->
            // The styles this library has sets for.
            Row(m.horizontalScroll(rememberScrollState()), verticalAlignment = Alignment.CenterVertically) {
                for ((st, n) in styles.orEmpty()) {
                    val on = st.id == DjBrowser.style
                    Text(
                        "${st.name} · $n", fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        color = if (on) Color.Black else JW.text,
                        modifier = Modifier.padding(end = 6.dp).clip(RoundedCornerShape(50)).background(if (on) Color.White else Color(0xFF1C1F27))
                            .clickable { DjBrowser.style = st.id; DjBrowser.selected = 0 }.padding(horizontal = 11.dp, vertical = 5.dp),
                    )
                }
            }
        }
        if (narrow) {
            Row(Modifier.fillMaxWidth().padding(start = 8.dp, end = 8.dp, top = 6.dp), verticalAlignment = Alignment.CenterVertically) { tabs() }
            Spacer(Modifier.height(4.dp))
            if (DjBrowser.tab != 0) search(Modifier.fillMaxWidth().padding(horizontal = 8.dp)) else chips(Modifier.fillMaxWidth().padding(horizontal = 8.dp))
        } else {
            Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                tabs()
                Spacer(Modifier.width(8.dp))
                if (DjBrowser.tab != 0) search(Modifier.weight(1f)) else chips(Modifier.weight(1f))
            }
        }
        if (DjBrowser.tab == 0 && style != null) {
            val actions: @Composable () -> Unit = {
                SmallAction("New set") { DjBrowser.seed++; DjBrowser.selected = 0 }
                SmallAction("Use its settings") {
                    if (DjEngine.sharpCurve != style.sharp) DjEngine.toggleCurve()
                    DjEngine.decks.forEach { it.loopBeats = style.loop }
                    DjEngine.message = "${style.name}: ${if (style.sharp) "sharp" else "smooth"} crossfader, ${style.loop.toInt()}-beat loops"
                }
                SmallAction("Add to DJ list") { plan?.picks?.forEach { p -> if (DjBrowser.queue.none { it.key == p.track.key }) DjBrowser.queue.add(p.track) } }
            }
            if (narrow) {
                Text(style.tip, color = JW.dim, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 14.dp, vertical = 3.dp))
                Row(Modifier.fillMaxWidth().padding(horizontal = 6.dp)) { actions() }
            } else {
                Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(style.tip, color = JW.dim, fontSize = 12.sp, modifier = Modifier.weight(1f), maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.width(8.dp))
                    actions()
                }
            }
        }
        if (list.isEmpty()) {
            Text(
                when (DjBrowser.tab) {
                    0 -> if (styles == null) "Finding sets…" else "No sets yet: they're made from songs whose tempo has been measured (that happens in the background as you listen)."
                    1 -> "Songs you send here (song menu → Send to DJ Deck) wait in this list."
                    else -> "No songs match."
                },
                color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(16.dp),
            )
        }
        val picks = plan?.picks
        LazyColumn(state = state, modifier = Modifier.fillMaxWidth().weight(1f)) {
            itemsIndexed(list, key = { _, t -> t.key }) { idx, t ->
                val sel = idx == DjBrowser.selected
                val pick = if (DjBrowser.tab == 0) picks?.getOrNull(idx) else null
                val bpm = remember(t.key, pick) { pick?.bpm ?: com.andy.jellywave.Analysis.get(t.key)?.let { f -> if (f.period > 0) 60_000.0 / f.period else f.bpm.toDouble() }?.takeIf { it > 0 } }
                val onDeck = DjEngine.decks.indexOfFirst { it.track?.track?.key == t.key }
                Row(
                    Modifier.fillMaxWidth().background(if (sel) JW.accent.copy(alpha = 0.14f) else Color.Transparent)
                        .clickable { DjBrowser.selected = idx }.padding(horizontal = 10.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (DjBrowser.tab == 0) Text("${idx + 1}", color = JW.faint, fontSize = 12.sp, modifier = Modifier.width(24.dp), textAlign = TextAlign.End)
                    Spacer(Modifier.width(6.dp))
                    Art(t.art, Modifier.size(34.dp), corner = 4.dp, size = 100, track = t)
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(t.title, color = if (onDeck >= 0) deckColor(onDeck) else JW.text, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(t.artist, color = JW.dim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    if (pick != null) {
                        // Energy: how hard it hits (the set builds up from left to right in this bar).
                        Box(Modifier.width(44.dp).height(5.dp).clip(RoundedCornerShape(3.dp)).background(Color(0xFF262A33))) {
                            Box(Modifier.fillMaxHeight().fillMaxWidth(pick.energy.coerceIn(0.05f, 1f)).background(Color(0xFFFFA43A)))
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    Text(bpm?.let { "%.0f".format(it) } ?: "", color = JW.dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(36.dp), textAlign = TextAlign.End)
                    Text(formatTime(t.durationMs), color = JW.dim, fontSize = 12.sp, fontFamily = FontFamily.Monospace, modifier = Modifier.width(50.dp), textAlign = TextAlign.End)
                    Spacer(Modifier.width(8.dp))
                    for (deck in 0..1) {
                        Text(
                            DjEngine.decks[deck].name, color = Color.Black, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp,
                            modifier = Modifier.padding(start = 4.dp).clip(RoundedCornerShape(5.dp)).background(deckColor(deck))
                                .clickable { DjBrowser.selected = idx; DjEngine.load(deck, t) }.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun SmallAction(text: String, onClick: () -> Unit) {
    Text(
        text, color = JW.accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
        modifier = Modifier.padding(start = 4.dp).clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(horizontal = 10.dp, vertical = 5.dp),
    )
}

// ---------------------------------------------------------------------- cards

@Composable
private fun KeysCard(onClose: () -> Unit) {
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("Keyboard") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text("Left hand plays deck A, right hand deck B. The keys are also printed on the buttons.", color = JW.dim, fontSize = 13.sp)
                Spacer(Modifier.height(10.dp))
                for ((k, what) in DjKeys.help) {
                    Row(Modifier.padding(vertical = 3.dp)) {
                        Text(k, fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 13.sp, modifier = Modifier.width(150.dp))
                        Text(what, fontSize = 13.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close") } },
    )
}

@Composable
private fun SettingsCard(onClose: () -> Unit) {
    val outs = remember { DjPlatform.outputs() }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text("DJ Deck") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (DjPlatform.isComputer) {
                    Text("Sound output", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    DevicePicker(DjPlatform.outputDevice ?: "System output", listOf("System output") + outs) {
                        DjPlatform.outputDevice = it.takeIf { n -> n != "System output" }
                        DjEngine.restart()
                    }
                    Spacer(Modifier.height(10.dp))
                    Text("Headphones (for cueing)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                    Text("A second sound device for your headphones: the CUE buttons send a deck there before the crowd hears it.", color = JW.dim, fontSize = 12.sp)
                    DevicePicker(DjPlatform.cueDevice ?: "None", listOf("None") + outs) {
                        DjPlatform.cueDevice = it.takeIf { n -> n != "None" }
                        DjEngine.restart()
                    }
                    Spacer(Modifier.height(14.dp))
                }
                Text("Controller", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text(
                    if (DjMidi.devices.isEmpty()) "No DJ controller found. Plug one in over USB (Pioneer DDJ-400 and DDJ-FLX4 work straight away; others with Learn)."
                    else "Connected: " + DjMidi.devices.joinToString(", ") + "\nMapping: " + DjMidi.map.name,
                    color = JW.dim, fontSize = 12.sp,
                )
                Row {
                    TextButton(onClick = { DjMidi.usePreset(DjMidiMap.pioneer400) }) { Text("Use DDJ-400/FLX4 mapping") }
                    TextButton(onClick = { DjMidi.clearLearned() }) { Text("Undo learned") }
                }
                Text("Controller messages", fontWeight = FontWeight.Bold, fontSize = 13.sp)
                Column(Modifier.fillMaxWidth().height(140.dp).clip(RoundedCornerShape(6.dp)).background(Color(0xFF0B0C10)).padding(6.dp).verticalScroll(rememberScrollState())) {
                    if (DjMidi.monitor.isEmpty()) Text("Move something on the controller to see it here.", color = JW.faint, fontSize = 11.sp)
                    for (m in DjMidi.monitor.reversed()) Text(m, color = JW.dim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Done") } },
    )
}

@Composable
private fun DevicePicker(current: String, options: List<String>, onPick: (String) -> Unit) {
    var open by remember { mutableStateOf(false) }
    Box {
        Text(
            current, color = JW.accent, fontSize = 13.sp,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).clickable { open = true }.padding(vertical = 8.dp, horizontal = 4.dp),
        )
        DropdownMenu(open, { open = false }) {
            for (o in options) DropdownMenuItem(text = { Text(o) }, onClick = { open = false; onPick(o) })
        }
    }
}

private fun Modifier.onFocusChangedCompat(on: (Boolean) -> Unit): Modifier =
    this.onFocusChanged { on(it.isFocused) }
