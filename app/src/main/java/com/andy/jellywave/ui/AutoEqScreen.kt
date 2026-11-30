package com.andy.jellywave.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Headphones
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.andy.jellywave.AutoEq
import com.andy.jellywave.AutoEqFormat
import com.andy.jellywave.Library
import com.andy.jellywave.OutputRoute
import kotlinx.coroutines.launch

/** Search AutoEQ's ~9,000 measured headphones and pick yours for the output playing now. */
@Composable
fun AutoEqScreen() {
    val nav = LocalNav.current
    val scope = rememberCoroutineScope()
    var all by remember { mutableStateOf<List<AutoEqFormat.Entry>?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    // Bluetooth names carry extras AutoEQ doesn't use ("Galaxy Buds3 Pro (BC9B)"): search by the model alone.
    var query by remember { mutableStateOf(OutputRoute.name.takeIf { OutputRoute.key.startsWith("bt:") }?.let(::modelOf).orEmpty()) }
    var busy by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(Unit) {
        try {
            all = AutoEq.headphones()
        } catch (e: Exception) {
            error = "Couldn't load the headphone list (${e.message}). Check your connection."
        }
    }
    val matches = remember(all, query) { headphoneMatches(all.orEmpty(), query) }

    Column(Modifier.fillMaxSize()) {
        TopBar("Headphone correction", "For ${OutputRoute.name}")
        OutlinedTextField(
            query, { query = it },
            label = { Text("Search your headphone model") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp),
        )
        Text(
            "Corrections from the AutoEQ project, made from lab measurements by oratory1990, crinacle, Rtings and others. " +
                "If your model is listed more than once, any of them works; oratory1990 is a good first pick. Variants like (ANC On) match a mode.",
            color = JW.faint, fontSize = 12.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp),
        )
        if (AutoEq.profile != null) {
            OutlinedButton(onClick = { AutoEq.remove(); nav.pop() }, modifier = Modifier.padding(horizontal = 16.dp)) { Text("Turn off correction for this output") }
        }
        when {
            error != null -> Text(error!!, color = JW.dim, modifier = Modifier.padding(20.dp))
            all == null -> Box(Modifier.fillMaxWidth().padding(32.dp), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
            matches.isEmpty() -> Text("No headphones match \"$query\". Try just the brand or model number.", color = JW.dim, modifier = Modifier.padding(20.dp))
            else -> LazyColumn(Modifier.fillMaxSize()) {
                items(matches, key = { it.path }) { e ->
                    ListRow(
                        e.name,
                        if (busy == e.path) "Loading…" else "Measured by ${e.source}",
                        icon = Icons.Rounded.Headphones,
                        onClick = {
                            if (busy != null) return@ListRow
                            busy = e.path
                            scope.launch {
                                try {
                                    AutoEq.use(AutoEq.fetch(e))
                                    Library.toast("Correcting ${OutputRoute.name} as ${e.name}")
                                    nav.pop()
                                } catch (ex: Exception) {
                                    Library.toast("Couldn't load that profile (${ex.message})")
                                } finally {
                                    busy = null
                                }
                            }
                        },
                    )
                }
            }
        }
    }
}


/** "Galaxy Buds3 Pro (BC9B)" → "Galaxy Buds3 Pro": drops the pair's own ID and LE/TWS-style extras. */
internal fun modelOf(name: String): String =
    name.replace(Regex("""\s*[(\[][^)\]]*[)\]]"""), " ")
        .split(Regex("\\s+")).filter { w -> w.isNotBlank() && !w.equals("LE", true) && !Regex("""^[-_]?[0-9A-F]{4,}$""").matches(w.trim('-', '_')) }
        .joinToString(" ").trim()

private fun normWords(s: String) = s.lowercase().replace(Regex("[^a-z0-9]+"), " ").trim().split(' ').filter { it.isNotBlank() }

/**
 * Headphones for a search: every word found first (brand optional: "Galaxy Buds3 Pro" finds "Samsung Galaxy Buds3
 * Pro"), then the closest partial matches, so an odd extra word never leaves the list empty. Within those, the
 * shortest name (the plain model before its variants) and the most trusted measurements come first.
 */
internal fun headphoneMatches(all: List<AutoEqFormat.Entry>, query: String): List<AutoEqFormat.Entry> {
    val words = normWords(query)
    if (words.isEmpty()) return all.take(200)
    val trust = listOf("oratory1990", "crinacle", "rtings", "innerfidelity", "headphone.com")
    fun rank(e: AutoEqFormat.Entry) = trust.indexOfFirst { e.source.lowercase().contains(it) }.let { if (it < 0) trust.size else it }
    val scored = all.mapNotNull { e ->
        val n = normWords(e.name)
        val hits = words.count { w -> n.any { it == w } || n.any { it.startsWith(w) } || n.joinToString("").contains(w) }
        if (hits == 0) null else Triple(e, hits, n.size)
    }
    val full = scored.filter { it.second == words.size }
    val pool = full.ifEmpty { scored.filter { it.second * 2 >= words.size }.sortedByDescending { it.second } }
    return pool.sortedWith(compareByDescending<Triple<AutoEqFormat.Entry, Int, Int>> { it.second }.thenBy { it.third }.thenBy { rank(it.first) })
        .map { it.first }.take(200)
}
