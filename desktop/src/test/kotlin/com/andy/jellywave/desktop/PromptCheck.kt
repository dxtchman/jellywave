package com.andy.jellywave.desktop

import com.andy.jellywave.core.Track
import com.andy.jellywave.core.json
import com.andy.jellywave.core.parseObj
import com.andy.jellywave.mix.MixSong
import com.andy.jellywave.mix.PromptMix
import com.andy.jellywave.mix.Sonic
import com.andy.jellywave.mix.SoundMap
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.doubleOrNull
import java.io.File
import java.net.URI
import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse

/**
 * Developer check: playlists from sentences with and without the sound map, on a real library.
 * Args: vectors.bin, a library cache (library_*.json from the desktop app), the PC's sound URL, prompts file.
 */
fun main(args: Array<String>) {
    val map = SoundMap.parse(File(args[0]).readBytes())!!
    val cache = parseObj(File(args[1]).readText())
    val tracks = json.decodeFromJsonElement(ListSerializer(Track.serializer()), cache["tracks"]!!).filter { map.rowOfKey(it.key) >= 0 }
    val favs = (cache["favorites"] as? JsonArray)?.map { (it as JsonPrimitive).content }?.toSet().orEmpty()
    val byKey = tracks.associateBy { it.key }
    val fams = com.andy.jellywave.mix.GenreFamilies.library(tracks.map { Triple(it.key, it.artistOrAlbumArtist, it.genres.ifEmpty { it.genre }) })
    val songs = tracks.map { t ->
        val tags = com.andy.jellywave.mix.GenreFamilies.splitTags(t.genres.ifEmpty { t.genre }).let { if (it.size > 6) emptyList() else it }
        MixSong(t.key, t.title, t.artist, t.albumArtist, t.album, tags + fams[t.key].orEmpty(), t.year, t.durationMs, t.addedAt, favorite = t.id in favs)
    }
    val http = HttpClient.newHttpClient()
    fun text(texts: List<String>): List<FloatArray> {
        if (texts.isEmpty()) return emptyList()
        val body = buildJsonObject { put("texts", JsonArray(texts.map { JsonPrimitive(it) })) }.toString()
        val r = http.send(HttpRequest.newBuilder(URI(args[2] + "/text")).header("Content-Type", "application/json").POST(HttpRequest.BodyPublishers.ofString(body)).build(), HttpResponse.BodyHandlers.ofString())
        return (parseObj(r.body())["vectors"] as JsonArray).map { row -> (row as JsonArray).map { ((it as JsonPrimitive).doubleOrNull ?: 0.0).toFloat() }.toFloatArray() }
    }
    println("${tracks.size} songs on the map")
    val genres = songs.flatMap { it.genres }.toSet()
    val artists = tracks.flatMap { listOf(it.artistOrAlbumArtist) + it.artist.split(", ") }.toSet()
    fun show(keys: List<String>, n: Int = 12) = keys.take(n).joinToString("\n") { k -> byKey[k]?.let { "      ${it.artist} - ${it.title}" } ?: k }
    for (p in File(args[3]).readLines().filter { it.isNotBlank() }) {
        val q = PromptMix.parse(p, genres, artists)
        val old = PromptMix.make(q, songs, System.currentTimeMillis() / 1000, 7)
        val (main, excl) = PromptMix.captions(p, q)
        val vecs = text(main + excl)
        val input = PromptMix.SoundInput(map, vecs.take(main.size).takeIf { it.isNotEmpty() }?.let { SoundMap.average(it) }, vecs.drop(main.size))
        val new = PromptMix.make(q, songs, System.currentTimeMillis() / 1000, 7, input)
        println("\n=== \"$p\"   (heard as: ${main.joinToString(" / ")})")
        println("   OLD (${old.keys.size}, exact=${old.exact}): understood ${q.summary}")
        println(show(old.keys))
        println("   NEW (${new.keys.size}, exact=${new.exact}, by sound=${new.heard})")
        println(show(new.keys))
    }
    // Sonic radio and an adventure from the first songs of two different artists.
    val seed = tracks.firstOrNull { it.artist.contains("Avicii") } ?: tracks.first()
    println("\n=== Sonic radio from ${seed.artist} - ${seed.title}")
    println(show(Sonic.radio(map, songs, listOf(seed.key), emptySet(), 12, 1)))
    val end = tracks.firstOrNull { it.artist.contains("Pink Floyd") } ?: tracks.last()
    println("\n=== Sonic Adventure ${seed.artist} - ${seed.title}  ->  ${end.artist} - ${end.title}")
    println(show(Sonic.adventure(map, songs, seed.key, end.key), 30))
}
