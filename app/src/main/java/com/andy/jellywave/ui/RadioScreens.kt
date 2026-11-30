package com.andy.jellywave.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.Radio
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.PlayerUi
import com.andy.jellywave.RadioBrowser
import com.andy.jellywave.RadioMine
import kotlinx.coroutines.delay

// The same file is in the Android app (app/.../ui/RadioScreens.kt) and the desktop app (core/src/desktopMain/.../ui/RadioScreens.kt).

/** Genres to browse by (Radio Browser's own tags). */
private val radioGenres = listOf(
    "house", "techno", "dubstep", "drum and bass", "edm", "trance", "hip hop", "rnb", "pop", "rock", "metal",
    "jazz", "lofi", "chillout", "ambient", "classical", "country", "latin", "reggae", "80s", "90s", "news", "talk",
)

/**
 * The Radio tab: thousands of internet radio stations from Radio Browser. Search by name, or browse: your
 * favorites, what you played, popular and most liked stations, stations from your country, and genres.
 */
@Composable
fun RadioTab() {
    var query by rememberSaveable { mutableStateOf("") }
    // "fav", "recent", "popular", "liked", "near", or a genre.
    var pick by rememberSaveable { mutableStateOf(if (RadioMine.favorites().isNotEmpty()) "fav" else "popular") }
    var stations by remember { mutableStateOf<List<RadioBrowser.Station>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    val mine = RadioMine.version
    val country = remember { java.util.Locale.getDefault().country.takeIf { it.length == 2 } }
    LaunchedEffect(query, pick, mine) {
        error = null
        val q = query.trim()
        if (q.isEmpty() && (pick == "fav" || pick == "recent")) {
            stations = if (pick == "fav") RadioMine.favorites() else RadioMine.recent()
            return@LaunchedEffect
        }
        if (q.isNotEmpty()) delay(350) // typing
        stations = null
        stations = runCatching {
            when {
                q.length >= 2 -> RadioBrowser.search(q)
                pick == "liked" -> RadioBrowser.mostLiked()
                pick == "near" && country != null -> RadioBrowser.byCountry(country)
                pick == "popular" || pick == "near" -> RadioBrowser.popular()
                else -> RadioBrowser.byTag(pick)
            }
        }.getOrElse { error = "Couldn't reach the radio directory. Check your connection and try again."; emptyList() }
    }

    Column(Modifier.fillMaxSize()) {
        OutlinedTextField(
            value = query,
            onValueChange = { query = it },
            singleLine = true,
            placeholder = { Text("Search radio stations") },
            leadingIcon = { Icon(Icons.Rounded.Search, null) },
            trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { query = "" }) { Icon(Icons.Rounded.Close, "Clear") } },
            shape = RoundedCornerShape(8.dp),
            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = JW.accent, cursorColor = JW.accent),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 6.dp),
        )
        if (query.isBlank()) {
            val chips = buildList {
                if (RadioMine.favorites().isNotEmpty()) add("fav" to "Favorites")
                if (RadioMine.recent().isNotEmpty()) add("recent" to "Recent")
                add("popular" to "Popular")
                add("liked" to "Most liked")
                if (country != null) add("near" to "Near you")
                radioGenres.forEach { add(it to it.replaceFirstChar { c -> c.uppercase() }) }
            }
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(horizontal = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                chips.forEach { (id, label) ->
                    FilterChip(
                        selected = pick == id,
                        onClick = { pick = id },
                        label = { Text(label) },
                        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = JW.accent.copy(alpha = 0.22f), selectedLabelColor = JW.text),
                    )
                }
            }
        }
        val list = stations
        when {
            list == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            error != null -> Text(error!!, color = JW.dim, modifier = Modifier.padding(24.dp))
            list.isEmpty() -> Text(
                if (pick == "fav") "Heart a station to keep it here." else "No stations found.",
                color = JW.dim, modifier = Modifier.padding(24.dp),
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(list, key = { it.id + it.url }) { s -> StationRow(s) }
                item { Text("Stations from radio-browser.info", color = JW.faint, fontSize = 11.sp, modifier = Modifier.padding(16.dp)) }
            }
        }
    }
}

/** One station: its logo, name and what it plays; tap to listen, the heart to keep it. */
@Composable
fun StationRow(s: RadioBrowser.Station) {
    val playing = PlayerUi.currentKey == "radio:${s.id}"
    val fav = remember(RadioMine.version) { RadioMine.isFavorite(s.id) }
    Row(
        Modifier.fillMaxWidth().clickable { RadioMine.play(s) }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StationLogo(s, Modifier.size(52.dp))
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(s.name, fontWeight = FontWeight.SemiBold, color = if (playing) JW.accent else JW.text, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(s.about, color = JW.dim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        IconButton(onClick = { RadioMine.toggleFavorite(s) }) {
            Icon(if (fav) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder, if (fav) "Unfavorite" else "Favorite", tint = if (fav) JW.accent else JW.dim)
        }
    }
}

/** A station's logo, or a radio when it has none. */
@Composable
fun StationLogo(s: RadioBrowser.Station, modifier: Modifier) {
    Box(modifier.clip(RoundedCornerShape(10.dp)).background(JW.surface2), contentAlignment = Alignment.Center) {
        Icon(Icons.Rounded.Radio, null, tint = JW.dim, modifier = Modifier.fillMaxSize(0.5f))
        if (s.favicon.isNotBlank()) Art(s.favicon, Modifier.fillMaxSize(), corner = 10.dp, size = 300)
    }
}

/** A station as a tile in a row (For you). */
@Composable
fun StationTile(s: RadioBrowser.Station) {
    Column(Modifier.width(120.dp).clickable { RadioMine.play(s) }.padding(8.dp)) {
        StationLogo(s, Modifier.fillMaxWidth().aspectRatio(1f))
        Spacer(Modifier.height(6.dp))
        Text(s.name, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(s.country.ifBlank { "Radio" }, color = JW.dim, fontSize = 12.sp, maxLines = 1)
    }
}

/** In place of the seek bar while a station plays: it's live, and (when the station says) what's on. */
@Composable
fun LiveBar(color: Color) {
    Row(Modifier.fillMaxWidth().height(56.dp).padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(
            Modifier.clip(RoundedCornerShape(50)).background(color.copy(alpha = 0.18f)).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Box(Modifier.size(8.dp).clip(CircleShape).background(color))
            Spacer(Modifier.width(6.dp))
            Text("LIVE", color = color, fontSize = 12.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(12.dp))
        Text(PlayerUi.streamTitle ?: "Internet radio", color = JW.dim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}
