package com.andy.jellywave.core

import kotlinx.serialization.json.JsonObject

/**
 * Who made a song (writers, producers, engineers, players), like Tidal's credits. Asks your PC first (it works
 * them out nightly for the whole library from MusicBrainz albums, Discogs and your tags, and answers instantly),
 * then MusicBrainz directly.
 */
object Credits {
    data class Person(val name: String, val role: String)
    data class Result(val groups: List<Pair<String, List<Person>>>, val link: String?, val source: String = "MusicBrainz")

    private const val UA = "Jellywave/0.2 (https://github.com/dxtchman/jellywave)"
    private val cache = HashMap<String, Result?>()

    private suspend fun fromPc(app: AppState, t: Track): Result? {
        val a = app.active?.takeIf { it.kind == ServerKind.JELLYFIN } ?: return null
        val url = a.url.trimEnd('/') + "/jellywave/voice/credits/" + t.id.substringAfter('~')
        val r = runCatching { Http.get(url, JellyfinClient.headers(a.kind, app.client, a.token)) }.getOrNull() ?: return null
        if (!r.ok) return null
        val o = parseObj(r.body)
        val groups = o.arr("groups").objs().map { g -> g.str("title") to g.arr("people").objs().map { Person(it.str("name"), it.str("role")) } }
            .filter { it.second.isNotEmpty() }
        return Result(groups, o.str("link").ifEmpty { null }, o.str("source").ifEmpty { "MusicBrainz" }).takeIf { groups.isNotEmpty() }
    }

    suspend fun load(app: AppState, t: Track): Result? {
        cache[t.key]?.let { return it }
        fromPc(app, t)?.let { r -> cache[t.key] = r; return r }
        val s = app.server
        val id = s?.musicBrainzId(t.id) ?: search(t) ?: return null
        val r = Http.get("https://musicbrainz.org/ws/2/recording/$id?fmt=json&inc=artist-credits+artist-rels+work-rels+work-level-rels", mapOf("User-Agent" to UA, "Accept" to "application/json"))
        if (!r.ok) return null
        return parse(parseObj(r.body)).also { cache[t.key] = it }
    }

    private suspend fun search(t: Track): String? {
        val q = "recording:\"${t.title.replace("\"", "")}\" AND artist:\"${t.artist.split(", ").first().replace("\"", "")}\""
        val r = Http.get("https://musicbrainz.org/ws/2/recording?fmt=json&limit=5&query=${urlEnc(q)}", mapOf("User-Agent" to UA, "Accept" to "application/json"))
        if (!r.ok) return null
        return parseObj(r.body).arr("recordings").objs().filter { it.int("score") >= 90 }
            .minByOrNull { if (t.durationMs > 0 && it.has("length")) kotlin.math.abs(it.long("length") - t.durationMs) else 0L }?.str("id")
    }

    fun parse(o: JsonObject): Result {
        val written = LinkedHashMap<String, Person>()
        val produced = LinkedHashMap<String, Person>()
        val performed = LinkedHashMap<String, Person>()
        val engineered = LinkedHashMap<String, Person>()
        fun name(r: JsonObject) = r.obj("artist")?.str("name").orEmpty()
        fun add(into: LinkedHashMap<String, Person>, n: String, role: String) {
            if (n.isBlank()) return
            val prev = into[n]
            into[n] = if (prev == null) Person(n, role) else if (role in prev.role) prev else prev.copy(role = prev.role + ", " + role)
        }
        fun cap(s: String) = s.replaceFirstChar { it.uppercase() }
        for (r in o.arr("relations").objs()) {
            when (val type = r.str("type")) {
                "producer", "co-producer", "executive producer" -> add(produced, name(r), cap(type))
                "engineer", "audio", "sound", "recording", "mix", "mastering", "programming", "editor" ->
                    add(engineered, name(r), when (type) { "mix" -> "Mixing"; "mastering" -> "Mastering"; "recording" -> "Recording"; else -> cap(type) })
                "instrument", "vocal", "performer", "performing orchestra", "conductor", "remixer", "arranger" ->
                    add(performed, name(r), cap(r.arr("attributes").strings().joinToString(", ").ifBlank { type }))
                "performance" -> for (w in r.obj("work")?.arr("relations")?.objs().orEmpty()) {
                    val role = when (w.str("type")) { "composer" -> "Composer"; "lyricist" -> "Lyricist"; "writer" -> "Writer"; "arranger" -> "Arranger"; else -> null }
                    if (role != null) add(written, name(w), role)
                }
            }
        }
        val groups = listOf("Written by" to written.values.toList(), "Produced by" to produced.values.toList(),
            "Performed by" to performed.values.toList(), "Engineering" to engineered.values.toList()).filter { it.second.isNotEmpty() }
        val id = o.str("id")
        return Result(groups, if (id.isNotEmpty()) "https://musicbrainz.org/recording/$id" else null)
    }
}
