package com.andy.jellywave

import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * Who made a song (like Tidal's credits): writers, producers, engineers and players.
 *
 * First choice is your PC, which works them out for the whole library every night (credits.py: MusicBrainz per
 * album, so album-wide producers and players count too, then Discogs, then your files' composer tags) and
 * answers instantly. Songs the PC doesn't know (other servers, just added, PC off) are asked of MusicBrainz
 * directly, trying the song's album when the song itself lists nobody. Answers, including "nothing known", are
 * kept on the phone.
 */
object Credits {
    data class Person(val name: String, val role: String)
    data class Result(val groups: List<Pair<String, List<Person>>>, val link: String?, val source: String = "MusicBrainz")

    private const val UA = "Sonicwave/0.3 (https://github.com/dxtchman/jellywave)"
    private const val KEEP_MS = 30L * 86400_000
    private const val NONE_MS = 3L * 86400_000
    private fun dir() = File(Library.app.filesDir, "credits2").apply { mkdirs() }
    private val pc by lazy { Server.http.newBuilder().callTimeout(6, java.util.concurrent.TimeUnit.SECONDS).build() }
    private val memory = java.util.concurrent.ConcurrentHashMap<String, Result>()
    private val none = Result(emptyList(), null)
    @Volatile private var lastMb = 0L

    private fun get(url: String, headers: Map<String, String> = mapOf("User-Agent" to UA, "Accept" to "application/json")): String? {
        val req = Request.Builder().url(url).apply { headers.forEach { (k, v) -> header(k, v) } }.build()
        Server.http.newCall(req).execute().use { r -> return if (r.isSuccessful) r.body?.string() else null }
    }

    /** MusicBrainz allows a request a second and says 503 when busy: wait our turn, and retry a busy answer. */
    private fun mb(url: String): JSONObject? {
        repeat(3) { attempt ->
            synchronized(this) {
                val wait = lastMb + 1100 - System.currentTimeMillis()
                if (wait > 0) Thread.sleep(wait)
                lastMb = System.currentTimeMillis()
            }
            val req = Request.Builder().url(url).header("User-Agent", UA).header("Accept", "application/json").build()
            Server.http.newCall(req).execute().use { r ->
                when {
                    r.isSuccessful -> return r.body?.string()?.let { JSONObject(it) }
                    r.code == 404 || r.code == 400 -> return null
                    else -> Thread.sleep(1500L * (attempt + 1))
                }
            }
        }
        throw IllegalStateException("MusicBrainz is busy")
    }

    /** The PC's answer: credits, [none] when it knows the song has none, or null when it can't be asked. */
    private fun fromPc(t: Track): Result? {
        if (!Server.owns(t) || Server.kind == ServerKind.PLEX || !Server.hasCompanion || !Server.signedIn || Settings.offline) return null
        val url = Settings.server.trimEnd('/') + "/jellywave/voice/credits/" + t.id.substringAfter('~')
        return runCatching {
            pc.newCall(Request.Builder().url(url).header("Authorization", Server.authHeader()).build()).execute().use { r ->
                when {
                    r.isSuccessful -> parsePc(JSONObject(r.body!!.string()))
                    r.code == 404 && r.header("content-type").orEmpty().contains("json") -> none
                    else -> null
                }
            }
        }.getOrNull()
    }

    fun parsePc(o: JSONObject): Result {
        val groups = o.optJSONArray("groups") ?: JSONArray()
        val out = (0 until groups.length()).map { i ->
            val g = groups.getJSONObject(i)
            val people = g.optJSONArray("people") ?: JSONArray()
            g.str("title") to (0 until people.length()).map { j -> people.getJSONObject(j).let { Person(it.str("name"), it.str("role")) } }
        }.filter { it.second.isNotEmpty() }
        return Result(out, o.str("link").ifEmpty { null }, o.str("source").ifEmpty { "MusicBrainz" })
    }

    /** The song's MusicBrainz recording and album ids: from the server, or by searching MusicBrainz. Blocking. */
    private fun ids(t: Track): Pair<String?, String?> {
        if (Server.owns(t) && Server.kind != ServerKind.PLEX && Server.signedIn && !Settings.offline) {
            val base = JellyfinApi.apiBase(Server.kind, Settings.server)
            val body = runCatching {
                get("$base/Users/${Settings.userId}/Items/${t.id.substringAfter('~')}?Fields=ProviderIds", Server.api.authHeaders() + ("Accept" to "application/json"))
            }.getOrNull()
            val p = body?.let { JSONObject(it).optJSONObject("ProviderIds") }
            val rec = p?.str("MusicBrainzRecording")?.ifEmpty { null }
            if (rec != null) return rec to p.str("MusicBrainzAlbum").ifEmpty { null }
        }
        // Not tagged: the best MusicBrainz match by artist and title (and roughly the same length).
        val q = "recording:\"${t.title.replace("\"", "")}\" AND artist:\"${t.artist.split(", ").first().replace("\"", "")}\""
        val recs = mb("https://musicbrainz.org/ws/2/recording?fmt=json&limit=5&query=" + java.net.URLEncoder.encode(q, "UTF-8"))?.optJSONArray("recordings") ?: return null to null
        return (0 until recs.length()).map { recs.getJSONObject(it) }
            .filter { it.optInt("score") >= 90 }
            .minByOrNull { if (t.durationMs > 0 && it.has("length")) kotlin.math.abs(it.optLong("length") - t.durationMs) else 0L }
            ?.str("id") to null
    }

    /** Asks MusicBrainz directly: the song, then (if it lists nobody) the song's entry on its album plus the album's own credits. */
    private fun fromMusicBrainz(t: Track): Result {
        val (rec, album) = ids(t)
        if (rec == null) return none
        val song = mb("https://musicbrainz.org/ws/2/recording/$rec?fmt=json&inc=artist-credits+artist-rels+work-rels+work-level-rels")
        val first = song?.let { parse(it) } ?: none
        if (first.groups.any { it.first == "Produced by" } || album == null) return if (song == null) none else first
        val rel = mb("https://musicbrainz.org/ws/2/release/$album?fmt=json&inc=recordings+artist-rels+recording-level-rels+work-level-rels") ?: return first
        val track = rel.optJSONArray("media")?.let { media ->
            (0 until media.length()).flatMap { m -> media.getJSONObject(m).optJSONArray("tracks")?.let { ts -> (0 until ts.length()).map { ts.getJSONObject(it) } }.orEmpty() }
        }?.firstOrNull { it.optJSONObject("recording")?.str("id") == rec }?.optJSONObject("recording") ?: return first
        val merged = JSONObject().put("id", rec).put("relations", JSONArray().apply {
            track.optJSONArray("relations")?.let { a -> for (i in 0 until a.length()) put(a.get(i)) }
            rel.optJSONArray("relations")?.let { a -> for (i in 0 until a.length()) put(a.get(i)) }
        })
        return parse(merged).takeIf { it.groups.isNotEmpty() } ?: first
    }

    private fun toJson(r: Result) = JSONObject().put("link", r.link ?: "").put("source", r.source).put("groups", JSONArray().apply {
        r.groups.forEach { (title, people) ->
            put(JSONObject().put("title", title).put("people", JSONArray().apply { people.forEach { put(JSONObject().put("name", it.name).put("role", it.role)) } }))
        }
    })

    /** Credits for a song; an empty result when nobody knows. Blocking. */
    fun load(t: Track): Result? {
        memory[t.key]?.let { return it }
        val cache = File(dir(), t.key.replace(Regex("[^A-Za-z0-9._-]"), "_") + ".json")
        if (cache.exists()) {
            val saved = runCatching { parsePc(JSONObject(cache.readText())) }.getOrNull()
            val age = System.currentTimeMillis() - cache.lastModified()
            if (saved != null && age < if (saved.groups.isEmpty()) NONE_MS else KEEP_MS) return saved.also { memory[t.key] = it }
        }
        val r = fromPc(t)?.takeIf { it.groups.isNotEmpty() } ?: runCatching { fromMusicBrainz(t) }.getOrElse { return null }
        runCatching { cache.writeText(toJson(r).toString()) }
        memory[t.key] = r
        return r
    }

    /** Fetches credits for songs coming up, so they're there when you look (the PC answers in milliseconds). */
    fun prefetch(tracks: List<Track>) {
        // Not in the web version: each one made the page wait for the PC, at every song change. They load when opened.
        if (!Server.hasCompanion || WebHost.isWeb) return
        Thread {
            for (t in tracks.take(8)) if (memory[t.key] == null) runCatching { fromPc(t)?.let { r -> if (r.groups.isNotEmpty()) { memory[t.key] = r } } }
        }.apply { isDaemon = true }.start()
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
