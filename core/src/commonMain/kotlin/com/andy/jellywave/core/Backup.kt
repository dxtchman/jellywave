package com.andy.jellywave.core

import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.floatOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonObject

/**
 * A backup in one file: the app's settings, each sign-in's history, thumbs down, smart playlists and radio stations,
 * and imported listening history. Sign-ins themselves and secrets (server tokens, Last.fm sessions, ListenBrainz
 * tokens) are left out, so the file is safe to keep anywhere.
 */
object Backup {
    private val strings = listOf("swipe_right", "swipe_left", "radio_mode", "home_layout", "home_hidden")
    private val ints = listOf("quality", "crossfade", "accent_v2")
    private val floats = listOf("volume", "speed")
    private val bools = listOf("online_lyrics", "np_disc", "even_loudness", "art_lookup", "keep_screen_on")
    /** Settings each sign-in keeps (key = name + "_" + account, or account + "_" + name for scrobbling). */
    private val perAccount = listOf("radio_favorites", "radio_recent", "smart_playlists")
    private val perAccountScrobble = listOf("lfm_key", "lfm_user")

    private fun files(app: AppState): List<String> =
        app.accounts.flatMap { listOf("plays_${it.id}.json", "disliked_${it.id}.json") } + listOf("imported_listens.tsv", "art_lookup.json")

    fun make(app: AppState): String {
        val s = app.platform.settings
        val o = buildJsonObject {
            put("app", "Sonicwave")
            put("platform", app.platform.name)
            put("version", 1)
            putJsonObject("strings") {
                strings.forEach { k -> s.getStringOrNull(k)?.let { put(k, it) } }
                app.accounts.forEach { a ->
                    perAccount.forEach { n -> val k = if (n == "smart_playlists") "smart_playlists_${a.id}" else "${n}_${a.id}"; s.getStringOrNull(k)?.let { put(k, it) } }
                    perAccountScrobble.forEach { n -> s.getStringOrNull("${a.id}_$n")?.let { put("${a.id}_$n", it) } }
                }
            }
            putJsonObject("ints") { ints.forEach { k -> s.getIntOrNull(k)?.let { put(k, it) } } }
            putJsonObject("floats") { floats.forEach { k -> s.getFloatOrNull(k)?.let { put(k, it) } } }
            putJsonObject("bools") { bools.forEach { k -> s.getBooleanOrNull(k)?.let { put(k, it) } } }
            putJsonObject("files") { files(app).forEach { f -> app.files.read(f)?.let { put(f, it) } } }
        }
        return o.toString()
    }

    /** Puts a backup back. Returns how many settings and files it restored (the app should be reopened after). */
    fun restore(app: AppState, text: String): Int {
        val o = parseObj(text)
        if (o.str("app") != "Sonicwave") throw ServerError("That isn't a Sonicwave backup")
        val s = app.platform.settings
        var n = 0
        fun each(name: String, block: (String, JsonPrimitive) -> Unit) {
            (o[name] as? JsonObject)?.forEach { (k, v) -> runCatching { block(k, v.jsonPrimitive); n++ } }
        }
        each("strings") { k, v -> v.contentOrNull?.let { s.putString(k, it) } }
        each("ints") { k, v -> v.intOrNull?.let { s.putInt(k, it) } }
        each("floats") { k, v -> v.floatOrNull?.let { s.putFloat(k, it) } }
        each("bools") { k, v -> v.booleanOrNull?.let { s.putBoolean(k, it) } }
        // Only files a backup makes, never anything else in the app's folder.
        val allowed = Regex("""^(plays_[A-Za-z0-9]+\.json|disliked_[A-Za-z0-9]+\.json|imported_listens\.tsv|art_lookup\.json)$""")
        each("files") { k, v -> if (allowed.matches(k)) v.contentOrNull?.let { app.files.write(k, it) } }
        return n
    }
}

/**
 * Playlist files (.m3u / .m3u8, .pls, .xspf, and .csv like Exportify's Spotify exports) matched to the songs in your
 * library by artist and title (or file name, or a Jellyfin address in the file).
 */
object PlaylistFiles {
    data class Result(val name: String, val matched: List<Track>, val missed: Int)

    private fun clean(s: String) = s.lowercase().replace(Regex("""\(.*?\)|\[.*?]"""), "").replace(Regex("[^a-z0-9]"), "")

    fun read(fileName: String, text: String, library: List<Track>): Result {
        val name = fileName.substringAfterLast('/').substringBeforeLast('.').ifBlank { "Imported" }
        val byName = library.groupBy { clean(it.artist.split(", ").first()) + "|" + clean(it.title) }
        val byTitle = library.groupBy { clean(it.title) }
        val byId = library.associateBy { it.id.substringAfter('~') }
        fun find(artist: String, title: String): Track? =
            byName[clean(artist.split(",", ";", " & ", " feat").first()) + "|" + clean(title)]?.firstOrNull()
                ?: byTitle[clean(title)]?.singleOrNull()
        val wanted = ArrayList<Track?>()
        val lower = fileName.lowercase()
        val body = text.removePrefix("﻿")
        when {
            lower.endsWith(".csv") -> {
                val rows = body.lines().filter { it.isNotBlank() }.map { csvRow(it) }
                val head = rows.firstOrNull()?.map { it.lowercase() } ?: emptyList()
                val ti = head.indexOfFirst { it == "track name" || it == "title" || it == "name" || it == "song" }
                val ai = head.indexOfFirst { it.startsWith("artist") }
                if (ti >= 0 && ai >= 0) rows.drop(1).forEach { r -> wanted += find(r.getOrElse(ai) { "" }, r.getOrElse(ti) { "" }) }
            }
            lower.endsWith(".xspf") -> {
                Regex("<track>(.*?)</track>", RegexOption.DOT_MATCHES_ALL).findAll(body).forEach { m ->
                    fun tag(t: String) = Regex("<$t>(.*?)</$t>", RegexOption.DOT_MATCHES_ALL).find(m.groupValues[1])?.groupValues?.get(1)?.let { unxml(it) }.orEmpty()
                    wanted += find(tag("creator"), tag("title"))
                }
            }
            lower.endsWith(".pls") -> {
                body.lines().map { it.trim() }.filter { it.startsWith("Title", true) && it.contains('=') }.forEach { l ->
                    val v = l.substringAfter('=')
                    wanted += find(v.substringBefore(" - ", ""), v.substringAfter(" - ", v))
                }
            }
            else -> {
                var info: String? = null
                for (raw in body.lines()) {
                    val line = raw.trim()
                    if (line.isEmpty() || line == "#EXTM3U") continue
                    if (line.startsWith("#EXTINF", true)) { info = line.substringAfter(',', ""); continue }
                    if (line.startsWith("#")) continue
                    val jf = Regex("""/(?:Audio|Items)/([0-9a-fA-F]{32})""").find(line)?.groupValues?.get(1)
                    val file = line.substringAfterLast('/').substringAfterLast('\\').substringBeforeLast('.')
                    wanted += jf?.let { byId[it] }
                        ?: info?.let { i -> find(i.substringBefore(" - ", ""), i.substringAfter(" - ", i)) }
                        ?: find(file.substringBefore(" - ", ""), file.substringAfter(" - ", file).replace(Regex("^\\d+[ .-]+"), ""))
                    info = null
                }
            }
        }
        val matched = wanted.filterNotNull().distinctBy { it.key }
        return Result(name, matched, wanted.count { it == null })
    }

    private fun unxml(s: String) = s.replace("&amp;", "&").replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&apos;", "'").trim()

    /** One CSV line's cells (quoted cells may hold commas and doubled quotes). */
    internal fun csvRow(line: String): List<String> {
        val out = ArrayList<String>()
        val cell = StringBuilder()
        var quoted = false
        var i = 0
        while (i < line.length) {
            val c = line[i]
            when {
                quoted && c == '"' && line.getOrNull(i + 1) == '"' -> { cell.append('"'); i++ }
                c == '"' -> quoted = !quoted
                c == ',' && !quoted -> { out += cell.toString(); cell.clear() }
                else -> cell.append(c)
            }
            i++
        }
        out += cell.toString()
        return out.map { it.trim() }
    }
}
