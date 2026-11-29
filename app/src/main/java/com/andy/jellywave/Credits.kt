package com.andy.jellywave

import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Who made a song (like Tidal's credits): writers, producers, engineers and players, from MusicBrainz. Andyfin
 * knows each song's MusicBrainz recording id (from its tags); songs without one are looked up by artist and title.
 * Answers are kept on the phone.
 */
object Credits {
    data class Person(val name: String, val role: String)
    data class Result(val groups: List<Pair<String, List<Person>>>, val link: String?)

    private const val UA = "Jellywave/0.2 (https://github.com/dxtchman/jellywave)"
    private fun dir() = File(Library.app.filesDir, "credits").apply { mkdirs() }

    private fun get(url: String, headers: Map<String, String> = mapOf("User-Agent" to UA, "Accept" to "application/json")): String? {
        val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        Server.http.newCall(req).execute().use { r -> return if (r.isSuccessful) r.body?.string() else null }
    }

    /** The song's MusicBrainz recording id: from the server, or by searching MusicBrainz. Blocking. */
    private fun recordingId(t: Track): String? {
        if (Server.owns(t) && Server.kind != ServerKind.PLEX && Server.signedIn && !Settings.offline) {
            val base = JellyfinApi.apiBase(Server.kind, Settings.server)
            val body = runCatching {
                get("$base/Users/${Settings.userId}/Items/${t.id.substringAfter('~')}?Fields=ProviderIds", Server.api.authHeaders() + ("Accept" to "application/json"))
            }.getOrNull()
            body?.let { JSONObject(it).optJSONObject("ProviderIds")?.str("MusicBrainzRecording")?.ifEmpty { null } }?.let { return it }
        }
        // Not tagged: the best MusicBrainz match by artist and title (and roughly the same length).
        val q = "recording:\"${t.title.replace("\"", "")}\" AND artist:\"${t.artist.split(", ").first().replace("\"", "")}\""
        val body = get("https://musicbrainz.org/ws/2/recording?fmt=json&limit=5&query=" + java.net.URLEncoder.encode(q, "UTF-8")) ?: return null
        val recs = JSONObject(body).optJSONArray("recordings") ?: return null
        return (0 until recs.length()).map { recs.getJSONObject(it) }
            .filter { it.optInt("score") >= 90 }
            .minByOrNull { if (t.durationMs > 0 && it.has("length")) kotlin.math.abs(it.optLong("length") - t.durationMs) else 0L }
            ?.str("id")
    }

    /** Credits for a song, or null when MusicBrainz doesn't know it. Blocking (MusicBrainz allows a request a second). */
    fun load(t: Track): Result? {
        val cache = File(dir(), t.key.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json")
        if (cache.exists() && System.currentTimeMillis() - cache.lastModified() < 30L * 86400_000) {
            return runCatching { parse(JSONObject(cache.readText())) }.getOrNull()
        }
        val id = recordingId(t) ?: return null
        Thread.sleep(1100)
        val body = get("https://musicbrainz.org/ws/2/recording/$id?fmt=json&inc=artist-credits+artist-rels+work-rels+work-level-rels") ?: return null
        cache.writeText(body)
        return parse(JSONObject(body))
    }

    /** Groups MusicBrainz relationships into readable sections. */
    fun parse(o: JSONObject): Result {
        val written = LinkedHashMap<String, Person>()
        val produced = LinkedHashMap<String, Person>()
        val performed = LinkedHashMap<String, Person>()
        val engineered = LinkedHashMap<String, Person>()
        fun name(r: JSONObject) = r.optJSONObject("artist")?.str("name").orEmpty()
        fun attrs(r: JSONObject) = r.optJSONArray("attributes")?.let { a -> (0 until a.length()).joinToString(", ") { a.optString(it) } }.orEmpty()
        fun add(into: LinkedHashMap<String, Person>, n: String, role: String) {
            if (n.isBlank()) return
            val prev = into[n]
            into[n] = if (prev == null) Person(n, role) else if (role in prev.role) prev else prev.copy(role = prev.role + ", " + role)
        }
        val rels = o.optJSONArray("relations") ?: JSONArray()
        for (i in 0 until rels.length()) {
            val r = rels.getJSONObject(i)
            when (val type = r.str("type")) {
                "producer", "co-producer", "executive producer" -> add(produced, name(r), type.replaceFirstChar { it.uppercase() })
                "engineer", "audio", "sound", "recording", "mix", "mastering", "programming", "editor" ->
                    add(engineered, name(r), when (type) { "mix" -> "Mixing"; "mastering" -> "Mastering"; "recording" -> "Recording"; else -> type.replaceFirstChar { it.uppercase() } })
                "instrument", "vocal", "performer", "performing orchestra", "conductor", "remixer", "arranger" ->
                    add(performed, name(r), attrs(r).ifBlank { type }.replaceFirstChar { it.uppercase() })
                "performance" -> {
                    // The song as written: composers, lyricists and writers.
                    val wrels = r.optJSONObject("work")?.optJSONArray("relations") ?: continue
                    for (j in 0 until wrels.length()) {
                        val w = wrels.getJSONObject(j)
                        val role = when (w.str("type")) { "composer" -> "Composer"; "lyricist" -> "Lyricist"; "writer" -> "Writer"; "arranger" -> "Arranger"; else -> null }
                        if (role != null) add(written, name(w), role)
                    }
                }
            }
        }
        val groups = listOf("Written by" to written.values.toList(), "Produced by" to produced.values.toList(),
            "Performed by" to performed.values.toList(), "Engineering" to engineered.values.toList()).filter { it.second.isNotEmpty() }
        val id = o.str("id")
        return Result(groups, if (id.isNotEmpty()) "https://musicbrainz.org/recording/$id" else null)
    }
}
