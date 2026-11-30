package com.andy.jellywave.core.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.andy.jellywave.core.AppState
import com.andy.jellywave.core.Http
import com.andy.jellywave.core.PickedFile
import com.andy.jellywave.core.urlEnc
import com.andy.jellywave.mix.ImportBatch
import com.andy.jellywave.mix.ImportMatcher
import com.andy.jellywave.mix.Importers
import com.andy.jellywave.mix.Listen
import com.andy.jellywave.mix.ListenFile
import com.andy.jellywave.mix.ListenStats
import com.andy.jellywave.mix.Xlsx
import com.andy.jellywave.mix.mergeListens
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.datetime.Clock
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.atStartOfDayIn
import kotlinx.datetime.minus
import kotlinx.datetime.offsetAt
import kotlinx.datetime.toLocalDateTime

/** All listening history: plays in this app (PlayHistory) and history imported from other apps. */
object ListenStore {
    private const val FILE = "imported_listens.tsv"
    private var cache: List<Listen>? = null

    fun imported(app: AppState): List<Listen> = cache ?: ListenFile.read(app.files.read(FILE)).also { cache = it }

    fun all(app: AppState): List<Listen> {
        val mine = PlayHistory.all(app).mapNotNull { p ->
            val t = app.track(p.key) ?: return@mapNotNull null
            Listen(p.at, t.durationMs.takeIf { it > 0 } ?: Importers.GUESS_MS, t.artistOrAlbumArtist, t.title, t.album, t.genre, t.key, "jellywave")
        }
        return (mine + imported(app)).sortedBy { it.at }
    }

    fun save(app: AppState, listens: List<Listen>): Int {
        val before = imported(app)
        val merged = mergeListens(before, listens)
        app.files.write(FILE, ListenFile.write(merged))
        cache = merged
        return merged.size - before.size
    }

    fun forget(app: AppState) {
        app.files.delete(FILE)
        cache = emptyList()
    }

    fun offset(): Int = TimeZone.currentSystemDefault().offsetAt(Clock.System.now()).totalSeconds

    /** period: 0 = 7 days, 1 = 30 days, 2 = this year, 3 = last year, 4 = all time. */
    fun stats(app: AppState, period: Int): ListenStats.Stats {
        val tz = TimeZone.currentSystemDefault()
        val now = Clock.System.now().epochSeconds
        val today = Clock.System.now().toLocalDateTime(tz).date
        val year = LocalDate(today.year, 1, 1).atStartOfDayIn(tz).epochSeconds
        val lastYear = LocalDate(today.year, 1, 1).minus(1, DateTimeUnit.YEAR).atStartOfDayIn(tz).epochSeconds
        val (from, to) = when (period) {
            0 -> now - 7 * 86400 to now + 1
            1 -> now - 30 * 86400 to now + 1
            2 -> year to now + 1
            3 -> lastYear to year
            else -> 0L to now + 1
        }
        return ListenStats.compute(all(app), from, to, offset())
    }
}

private val sourceNames = mapOf(
    "jellywave" to "Sonicwave", "spotify" to "Spotify", "youtube" to "YouTube Music", "apple" to "Apple Music", "deezer" to "Deezer",
    "lastfm" to "Last.fm", "listenbrainz" to "ListenBrainz", "plex" to "Plex", "jellyfin" to "Jellyfin", "emby" to "Emby", "import" to "imported files",
)

private fun hourName(h: Int) = when { h == 0 -> "12 AM"; h < 12 -> "$h AM"; h == 12 -> "12 PM"; else -> "${h - 12} PM" }

private fun dayName(epochDay: Long): String {
    val d = LocalDate.fromEpochDays(epochDay.toInt())
    return "${d.dayOfWeek.name.lowercase().replaceFirstChar { it.uppercase() }}, ${d.month.name.lowercase().replaceFirstChar { it.uppercase() }} ${d.dayOfMonth}, ${d.year}"
}

private fun thousands(n: Long): String = n.toString().reversed().chunked(3).joinToString(",").reversed()
private fun thousands(n: Int) = thousands(n.toLong())

private val periods = listOf("7 days", "30 days", "This year", "Last year", "All time")

@Composable
fun StatsScreen(app: AppState, nav: Nav) {
    var period by remember { mutableIntStateOf(1) }
    var wrapped by remember { mutableStateOf(false) }
    var version by remember { mutableIntStateOf(0) }
    val st = produceState<ListenStats.Stats?>(null, period, app.tracks, version) {
        value = withContext(Dispatchers.Default) { ListenStore.stats(app, period) }
    }.value
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Your stats", nav) {
            IconButton(onClick = { nav.go(Screen.Import) }) { Icon(JwIcons.Download, "Import history from other apps") }
        }
        Row(Modifier.padding(horizontal = 16.dp), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            periods.forEachIndexed { i, p -> FilterChip(selected = period == i, onClick = { period = i }, label = { Text(p, fontSize = 12.sp) }) }
        }
        if (st == null) {
            CircularProgressIndicator(Modifier.padding(32.dp))
            return@Column
        }
        Row(Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Tile("Minutes", thousands(st.minutes), Modifier.weight(1f))
            Tile("Plays", thousands(st.plays), Modifier.weight(1f))
            Tile("Artists", thousands(st.artistCount), Modifier.weight(1f))
        }
        Button(onClick = { wrapped = true }, enabled = st.plays > 0, modifier = Modifier.padding(horizontal = 16.dp).widthIn(max = 520.dp).fillMaxWidth()) {
            Text("Play your ${when (period) { 2 -> "year"; 3 -> "last year"; 4 -> "all-time"; else -> periods[period].lowercase() }} Wrapped")
        }
        if (ListenStore.imported(app).isEmpty()) {
            Text(
                "Bring your history: import plays, playlists and liked songs from Spotify, YouTube Music, Apple Music, Deezer, Last.fm and more.",
                color = JW.accent, fontSize = 14.sp, modifier = Modifier.padding(16.dp).clickable { nav.go(Screen.Import) },
            )
        }
        if (st.plays == 0) {
            Text("Nothing here yet. Plays count after 30 seconds; importing your history fills this in.", color = JW.dim, modifier = Modifier.padding(16.dp))
            return@Column
        }
        Text("Listening personality: ${st.personality.name}. ${st.personality.line}.", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp))
        SectionTitle("Top songs")
        st.topSongs.take(5).forEachIndexed { i, r ->
            val t = r.key?.let { app.track(it) }
            Rank(i, r.name, "${r.sub} • ${r.plays} plays") { if (t != null) app.player.play(listOf(t)) }
        }
        SectionTitle("Top artists")
        st.topArtists.take(5).forEachIndexed { i, r -> Rank(i, r.name, "${r.plays} plays") { nav.go(Screen.ArtistDetail(r.name)) } }
        if (st.topAlbums.isNotEmpty()) {
            SectionTitle("Top albums")
            st.topAlbums.take(5).forEachIndexed { i, r -> Rank(i, r.name, "${r.sub} • ${r.plays} plays") }
        }
        if (st.topGenres.isNotEmpty()) {
            SectionTitle("Top genres")
            st.topGenres.take(5).forEachIndexed { i, r -> Rank(i, r.name, "${r.plays} plays") }
        }
        SectionTitle("When you listen")
        Hours(st.byHour, Modifier.fillMaxWidth().widthIn(max = 700.dp).height(110.dp).padding(horizontal = 16.dp))
        Text(
            "Most at ${hourName(st.peakHour)} • longest streak ${st.longestStreak} day${if (st.longestStreak == 1) "" else "s"}" +
                if (st.busiestDay >= 0) " • biggest day ${dayName(st.busiestDay)} (${st.busiestDayMinutes} min)" else "",
            color = JW.dim, fontSize = 12.sp, modifier = Modifier.padding(16.dp),
        )
        if (st.sources.keys.any { it != "jellywave" }) {
            SectionTitle("Where your history comes from")
            st.sources.entries.sortedByDescending { it.value }.forEachIndexed { i, (k, n) -> Rank(i, sourceNames[k] ?: k, "${thousands(n)} plays") }
        }
        Spacer(Modifier.height(32.dp))
    }
    if (wrapped && st != null) Wrapped(app, st, periods[period]) { wrapped = false; version++ }
}

@Composable
private fun Tile(label: String, value: String, modifier: Modifier) {
    Column(modifier.clip(RoundedCornerShape(14.dp)).background(JW.surface2).padding(12.dp)) {
        Text(value, fontWeight = FontWeight.ExtraBold, fontSize = 22.sp, color = JW.accent)
        Text(label, color = JW.dim, fontSize = 12.sp)
    }
}

@Composable
private fun Rank(i: Int, title: String, sub: String, onClick: (() -> Unit)? = null) {
    Row(
        Modifier.fillMaxWidth().let { if (onClick != null) it.clickable(onClick = onClick) else it }.padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text("${i + 1}", color = JW.accent, fontWeight = FontWeight.Bold, modifier = Modifier.width(28.dp))
        Text(title, fontSize = 15.sp, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(sub, color = JW.dim, fontSize = 13.sp, maxLines = 1)
    }
}

@Composable
private fun Hours(hours: IntArray, modifier: Modifier) {
    val max = (hours.maxOrNull() ?: 0).coerceAtLeast(1)
    val accent = JW.accent
    Canvas(modifier) {
        val w = size.width / 24
        for (h in 0 until 24) {
            val v = hours[h].toFloat() / max
            val x = h * w + w / 2
            drawLine(accent.copy(alpha = 0.3f + 0.7f * v), Offset(x, size.height), Offset(x, size.height - (v * size.height).coerceAtLeast(3f)), strokeWidth = w * 0.6f, cap = StrokeCap.Round)
        }
    }
}

private data class WrapCard(val top: String, val big: String, val bottom: String, val c1: Long, val c2: Long)

private fun wrapCards(st: ListenStats.Stats, period: String): List<WrapCard> = buildList {
    add(WrapCard("Your $period", "Wrapped", "Tap to start", 0xFF8E2DE2, 0xFF4A00E0))
    val others = st.sources.filterKeys { it != "jellywave" }.entries.sortedByDescending { it.value }
    add(WrapCard("You listened for", "${thousands(st.minutes)} minutes",
        "That's ${(st.minutes / 6) / 10.0} hours of music" + if (others.isNotEmpty()) ", including ${others.joinToString(", ") { sourceNames[it.key] ?: it.key }}" else "",
        0xFFFF416C, 0xFFFF4B2B))
    st.topArtists.firstOrNull()?.let { add(WrapCard("Your top artist", it.name, "${it.plays} plays • ${it.minutes} minutes", 0xFF11998E, 0xFF38EF7D)) }
    if (st.topArtists.size >= 3) add(WrapCard("Your top artists", st.topArtists.take(5).mapIndexed { i, r -> "${i + 1}. ${r.name}" }.joinToString("\\n"), "", 0xFF0F2027, 0xFF2C5364))
    st.topSongs.firstOrNull()?.let { add(WrapCard("Your top song", it.name, "by ${it.sub} • ${it.plays} plays", 0xFFF7971E, 0xFFFFD200)) }
    st.topGenres.firstOrNull()?.let { add(WrapCard("Your top genre", it.name, "${it.plays} plays", 0xFF3A7BD5, 0xFF00D2FF)) }
    add(WrapCard("Your music hour", hourName(st.peakHour), "That's when you pressed play the most", 0xFF141E30, 0xFF243B55))
    if (st.longestStreak >= 2) add(WrapCard("Your longest streak", "${st.longestStreak} days", "of music in a row", 0xFFDA22FF, 0xFF9733EE))
    if (st.busiestDay >= 0) add(WrapCard("Your biggest day", dayName(st.busiestDay), "${st.busiestDayMinutes} minutes of music", 0xFF141E30, 0xFF6A3093))
    add(WrapCard("You played", "${thousands(st.artistCount)} artists", if (st.newArtists > 0) "${st.newArtists} of them were new to you" else "${thousands(st.songCount)} different songs", 0xFFED213A, 0xFF93291E))
    add(WrapCard("Your listening personality", st.personality.name, st.personality.line, 0xFFB24592, 0xFFF15F79))
    add(WrapCard("Your top 5", st.topSongs.take(5).mapIndexed { i, r -> "${i + 1}. ${r.name}" }.joinToString("\\n"), "Thanks for listening", 0xFFB66CF0, 0xFF00A4DC))
}

/** Story cards summarizing your listening, like Spotify Wrapped. Tap for the next card; share any card as a picture. */
@Composable
private fun Wrapped(app: AppState, st: ListenStats.Stats, period: String, onClose: () -> Unit) {
    val cards = remember(st, period) { wrapCards(st, period) }
    var i by remember { mutableIntStateOf(0) }
    var sharing by remember { mutableStateOf(false) }
    val c = cards[i.coerceIn(0, cards.size - 1)]
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Brush.linearGradient(listOf(Color(c.c1), Color(c.c2)))).clickable { if (i < cards.size - 1) i++ else onClose() }) {
            Row(Modifier.fillMaxWidth().padding(12.dp), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                cards.indices.forEach { k -> Box(Modifier.weight(1f).height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = if (k <= i) 0.95f else 0.3f))) }
            }
            Row(Modifier.align(Alignment.TopEnd).padding(top = 16.dp)) {
                if (i > 0) IconButton(onClick = { sharing = true }) { Icon(Icons.Rounded.Share, "Share this card", tint = Color.White) }
                IconButton(onClick = onClose) { Icon(Icons.Rounded.Close, "Close", tint = Color.White) }
            }
            Column(Modifier.align(Alignment.Center).padding(32.dp).widthIn(max = 600.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(c.top, color = Color.White.copy(alpha = 0.85f), fontSize = 20.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(12.dp))
                Text(c.big, color = Color.White, fontSize = if (c.big.length > 30) 24.sp else 40.sp, fontWeight = FontWeight.ExtraBold, textAlign = TextAlign.Center, lineHeight = if (c.big.length > 30) 34.sp else 46.sp)
                Spacer(Modifier.height(12.dp))
                Text(c.bottom, color = Color.White.copy(alpha = 0.85f), fontSize = 16.sp, textAlign = TextAlign.Center)
            }
        }
        if (sharing) ShareCardDialog(app, 1080, 1920, "Sonicwave Wrapped - ${c.top}", "${c.top}: ${c.big.replace("\\n", ", ")} — my Sonicwave Wrapped", { sharing = false }) { w ->
            StoryCard(c.top, c.big, c.bottom, Color(c.c1), Color(c.c2), w)
        }
    }
}

// ---------------- Importing ----------------

private class Service(val name: String, val how: String, val url: String)

private val services = listOf(
    Service("Spotify", "Account → Privacy → Download your data. Tick Extended streaming history (every play; can take a few days) and Account data (liked songs and playlists).", "https://www.spotify.com/account/privacy/"),
    Service("YouTube Music", "Google Takeout: choose only YouTube and YouTube Music, with the history format set to JSON.", "https://takeout.google.com/"),
    Service("Apple Music", "privacy.apple.com → Request a copy of your data → Apple Media Services information (has Play History Daily Tracks.csv).", "https://privacy.apple.com/"),
    Service("Deezer", "Account settings → Privacy → My personal data → download the .xlsx.", "https://www.deezer.com/account/privacy"),
    Service("Any playlist", "A CSV with Track Name and Artist Name columns (Exportify, TuneMyMusic, Soundiiz...). Each file becomes a playlist.", "https://exportify.net/"),
)

/** Reads picked files: JSON and CSV, plus .zip downloads and .xlsx spreadsheets where this app can unzip. */
private fun readPicked(app: AppState, files: List<PickedFile>): ImportBatch {
    var batch = ImportBatch()
    for (f in files) {
        val lower = f.name.lowercase()
        val zipped = lower.endsWith(".zip") || lower.endsWith(".xlsx") || (f.bytes.size > 4 && f.bytes[0] == 'P'.code.toByte() && f.bytes[1] == 'K'.code.toByte())
        if (!zipped) {
            batch += Importers.read(f.name, f.bytes.decodeToString())
            continue
        }
        val inside = app.platform.unzip(f.bytes)
        if (inside == null) {
            batch += ImportBatch(notes = listOf("${f.name}: unzip it first (tap it in the Files app), then pick the files inside" + if (lower.endsWith(".xlsx")) ", or save the sheet as CSV" else ""))
            continue
        }
        if (lower.endsWith(".xlsx")) {
            val strings = Xlsx.sharedStrings(inside.firstOrNull { it.name == "xl/sharedStrings.xml" }?.bytes?.decodeToString().orEmpty())
            var b = ImportBatch()
            inside.filter { it.name.startsWith("xl/worksheets/sheet") }.sortedBy { it.name }.forEach { s ->
                val r = Importers.readTable(f.name, Xlsx.rows(s.bytes.decodeToString(), strings))
                if (!r.isEmpty) b += r.copy(notes = emptyList())
            }
            batch += if (b.isEmpty) ImportBatch(notes = listOf("${f.name}: no listening history in this spreadsheet")) else b
            continue
        }
        val useful = inside.filter { e ->
            val n = e.name.lowercase()
            !n.contains("__macosx") && (n.endsWith(".json") && (n.contains("stream") || n.contains("library") || n.contains("playlist") || n.contains("watch-history") || n.contains("listens")) ||
                n.endsWith(".csv") && (n.contains("play") || n.contains("music") || n.contains("song") || n.contains("track")) || n.endsWith(".xlsx"))
        }
        batch += if (useful.isEmpty()) ImportBatch(notes = listOf("${f.name}: no music history inside")) else readPicked(app, useful)
    }
    return batch
}

private suspend fun lastFm(user: String, key: String, progress: (String) -> Unit): ImportBatch {
    val out = ArrayList<Listen>()
    var page = 1
    var pages = 1
    while (page <= pages) {
        val r = Http.get("https://ws.audioscrobbler.com/2.0/?method=user.getrecenttracks&user=${urlEnc(user)}&api_key=${urlEnc(key)}&format=json&limit=200&page=$page")
        if (!r.ok) throw Exception(if (r.code == 404) "That user wasn't found" else "Last.fm returned HTTP ${r.code}")
        val (ls, total) = Importers.lastFmPage(r.body)
        out += ls
        pages = total.coerceAtLeast(1)
        progress("Fetching your Last.fm scrobbles… page $page of $pages")
        page++
    }
    return ImportBatch(out)
}

private suspend fun listenBrainz(user: String, progress: (String) -> Unit): ImportBatch {
    val out = ArrayList<Listen>()
    var maxTs = Long.MAX_VALUE
    while (true) {
        val r = Http.get("https://api.listenbrainz.org/1/user/${urlEnc(user)}/listens?count=1000" + if (maxTs != Long.MAX_VALUE) "&max_ts=$maxTs" else "")
        if (!r.ok) throw Exception(if (r.code == 404) "That user wasn't found" else "ListenBrainz returned HTTP ${r.code}")
        val page = Importers.read("listens.json", r.body).listens
        if (page.isEmpty()) break
        out += page
        progress("Fetching your ListenBrainz listens… ${out.size} so far")
        val oldest = page.minOf { it.at }
        if (oldest >= maxTs) break
        maxTs = oldest
    }
    return ImportBatch(out)
}

private class Preview(val batch: ImportBatch, val result: ImportMatcher.Result)

@Composable
fun ImportScreen(app: AppState, nav: Nav) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    var preview by remember { mutableStateOf<Preview?>(null) }
    var message by remember { mutableStateOf<String?>(null) }
    var lfmUser by remember { mutableStateOf("") }
    var lfmKey by remember { mutableStateOf("") }
    var lbUser by remember { mutableStateOf("") }
    var forgetting by remember { mutableStateOf(false) }

    fun run(label: String, block: suspend () -> ImportBatch) {
        busy = label
        message = null
        preview = null
        scope.launch {
            runCatching {
                val b = block()
                withContext(Dispatchers.Default) {
                    val songs = app.tracks.map { t ->
                        com.andy.jellywave.mix.MixSong(t.key, t.title, t.artist, t.albumArtist, t.album, t.genreList, t.year, t.durationMs, t.addedAt, favorite = t.id in app.favorites)
                    }
                    Preview(b, ImportMatcher(songs).match(b))
                }
            }.onSuccess { p ->
                preview = p
                if (p.batch.isEmpty) message = p.batch.notes.firstOrNull() ?: "Nothing to import in that."
            }.onFailure { message = "Couldn't import: ${it.message}" }
            busy = null
        }
    }

    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState())) {
        TopBar("Import your history", nav)
        Column(Modifier.widthIn(max = 760.dp)) {
            Text(
                "Bring your plays, liked songs and playlists from other apps. They fill your Stats and Wrapped and make the daylist smarter. Songs are matched to your library by artist and title.",
                color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp),
            )
            busy?.let { b ->
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    Text(b, color = JW.dim, modifier = Modifier.padding(start = 12.dp))
                }
            }
            message?.let { Text(it, color = JW.accent, fontSize = 14.sp, modifier = Modifier.padding(16.dp)) }
            preview?.takeIf { !it.batch.isEmpty }?.let { p -> PreviewCard(app, p) { msg -> message = msg } }

            SectionTitle("From a download")
            services.forEach { s ->
                Column(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp)) {
                    Text(s.name, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
                    Text(s.how, color = JW.dim, fontSize = 13.sp)
                    Text("Open ${s.url.substringAfter("://").substringBefore('/')}", color = JW.accent, fontSize = 13.sp, modifier = Modifier.padding(top = 2.dp).clickable { app.platform.openUrl(s.url) })
                }
            }
            Button(onClick = {
                scope.launch {
                    val files = app.platform.pickFiles()
                    if (files.isNotEmpty()) run("Reading ${files.size} file${if (files.size == 1) "" else "s"}…") { withContext(Dispatchers.Default) { readPicked(app, files) } }
                }
            }, enabled = busy == null, modifier = Modifier.padding(16.dp)) { Text("Choose files (.zip, .json, .csv, .xlsx)") }

            SectionTitle("From an account")
            Column(Modifier.padding(horizontal = 16.dp)) {
                Text("Last.fm: every scrobble. Needs a free API key (last.fm/api/account/create).", color = JW.dim, fontSize = 13.sp)
                OutlinedTextField(lfmUser, { lfmUser = it }, label = { Text("Last.fm username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(lfmKey, { lfmKey = it }, label = { Text("Last.fm API key") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { run("Fetching your Last.fm scrobbles…") { lastFm(lfmUser.trim(), lfmKey.trim()) { busy = it } } },
                    enabled = busy == null && lfmUser.isNotBlank() && lfmKey.isNotBlank(), modifier = Modifier.padding(top = 6.dp)) { Text("Import from Last.fm") }
                Spacer(Modifier.height(12.dp))
                Text("ListenBrainz: every listen, no key needed.", color = JW.dim, fontSize = 13.sp)
                OutlinedTextField(lbUser, { lbUser = it }, label = { Text("ListenBrainz username") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedButton(onClick = { run("Fetching your ListenBrainz listens…") { listenBrainz(lbUser.trim()) { busy = it } } },
                    enabled = busy == null && lbUser.isNotBlank(), modifier = Modifier.padding(top = 6.dp)) { Text("Import from ListenBrainz") }
            }

            val s = app.server
            if (s != null) {
                SectionTitle("From your server")
                Text(
                    if (s.kind == com.andy.jellywave.core.ServerKind.PLEX) "Plex remembers every play (Plexamp's too). Brings them all in."
                    else "${s.kind.label} remembers how often and when you last played each song.",
                    color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp),
                )
                OutlinedButton(onClick = {
                    run("Reading your ${s.kind.label} history…") {
                        // Plays this app already counted aren't added again.
                        val mine = PlayHistory.all(app).groupingBy { it.key }.eachCount().toMutableMap()
                        ImportBatch(s.playHistory().filter { l ->
                            val k = l.key ?: return@filter true
                            val left = mine[k] ?: 0
                            if (left > 0) { mine[k] = left - 1; false } else true
                        })
                    }
                }, enabled = busy == null, modifier = Modifier.padding(16.dp)) { Text("Import from ${s.kind.label}") }
            }

            val imported = ListenStore.imported(app).size
            if (imported > 0) {
                SectionTitle("Imported so far")
                Text("${thousands(imported)} plays from other apps.", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 16.dp))
                TextButton(onClick = { forgetting = true }, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Forget imported history", color = JW.dim) }
            }
            Spacer(Modifier.height(40.dp))
        }
    }
    if (forgetting) {
        AlertDialog(
            onDismissRequest = { forgetting = false },
            title = { Text("Forget imported history?") },
            text = { Text("Plays imported from other apps leave your Stats and Wrapped. Your own plays, playlists and favorites stay.") },
            confirmButton = { TextButton(onClick = { ListenStore.forget(app); forgetting = false; message = "Imported history forgotten." }) { Text("Forget") } },
            dismissButton = { TextButton(onClick = { forgetting = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun PreviewCard(app: AppState, p: Preview, done: (String) -> Unit) {
    val scope = rememberCoroutineScope()
    val r = p.result
    var savedPlays by remember(p) { mutableStateOf(false) }
    var lists by remember(p) { mutableStateOf<String?>(null) }
    var hearting by remember(p) { mutableStateOf<String?>(null) }
    var showMissing by remember(p) { mutableStateOf(false) }
    val sources = p.batch.listens.groupingBy { it.source }.eachCount()
    val source = sources.maxByOrNull { it.value }?.key?.let { sourceNames[it] ?: it } ?: "import"
    val server = app.active?.kind?.label ?: "your server"
    Column(Modifier.fillMaxWidth().padding(16.dp).clip(RoundedCornerShape(16.dp)).background(JW.surface).padding(16.dp)) {
        Text("Ready to import", fontWeight = FontWeight.Bold, fontSize = 18.sp)
        if (r.listens.isNotEmpty()) {
            Text("${thousands(r.listens.size)} plays from ${sources.keys.joinToString(", ") { sourceNames[it] ?: it }} (${thousands(r.matchedListens)} are songs in your library)", color = JW.dim, fontSize = 13.sp)
            Button(onClick = {
                val n = ListenStore.save(app, r.listens)
                savedPlays = true
                done(if (n > 0) "Added ${thousands(n)} plays to your history." else "Those plays were already imported.")
            }, enabled = !savedPlays, modifier = Modifier.padding(top = 6.dp)) { Text(if (savedPlays) "Added" else "Add to my Stats and Wrapped") }
        }
        if (r.playlists.isNotEmpty()) {
            Text("${r.playlists.size} playlists (${r.playlists.sumOf { it.second.size }} songs found in your library)", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            OutlinedButton(onClick = {
                val s = app.server ?: return@OutlinedButton
                lists = "Making playlists on $server…"
                scope.launch {
                    var made = 0
                    r.playlists.forEach { (name, keys) ->
                        val ids = keys.mapNotNull { k -> app.track(k)?.id }
                        if (ids.isNotEmpty() && runCatching { s.createPlaylist("$name ($source)", ids) }.isSuccess) made++
                    }
                    lists = "Made $made"
                    app.sync()
                    done("Made $made playlists on $server.")
                }
            }, enabled = lists == null && app.server != null) { Text(lists ?: "Make ${r.playlists.size} playlists on $server") }
        }
        if (r.liked.isNotEmpty()) {
            Text("${r.liked.size} liked songs found in your library", color = JW.dim, fontSize = 13.sp, modifier = Modifier.padding(top = 10.dp))
            OutlinedButton(onClick = {
                val ids = r.liked.mapNotNull { k -> app.track(k)?.id }
                hearting = "Hearting on $server…"
                scope.launch {
                    val fails = app.markFavorites(ids) { n -> hearting = "Hearting on $server… $n of ${ids.size}" }
                    hearting = "Done"
                    done("Hearted ${ids.size} songs" + if (fails > 0) " ($fails couldn't be saved on $server)" else ".")
                }
            }, enabled = hearting == null) { Text(hearting ?: "Heart ${r.liked.size} songs") }
        }
        if (r.missing.isNotEmpty()) {
            Text("${thousands(r.missing.size)} songs aren't in your library" + if (showMissing) "" else " (show)", color = JW.accent, fontSize = 13.sp,
                modifier = Modifier.padding(top = 10.dp).clickable { showMissing = !showMissing })
            if (showMissing) r.missing.take(50).forEach { (a, t, n) -> Text("$a – $t" + if (n > 0) " ($n plays)" else "", color = JW.dim, fontSize = 12.sp) }
        }
        p.batch.notes.take(5).forEach { Text(it, color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp)) }
    }
}
