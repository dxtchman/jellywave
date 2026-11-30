package com.andy.jellywave

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Music files on this computer: the folders picked in Settings → Library, scanned for songs (tags read with
 * JAudioTagger, which reads MP3, FLAC, Ogg/Opus, M4A/ALAC, WAV, AIFF, WMA and DSF). A scan only reads files that are
 * new or changed since the last one, so it's quick after the first time. Covers: a cover.jpg (folder.jpg,
 * front.jpg…) next to the songs, else the picture inside the first song of the album, saved once.
 */
object LocalFolders {
    private const val KEY = "music_folders"
    private val audio = setOf("mp3", "flac", "m4a", "mp4", "aac", "ogg", "oga", "opus", "wav", "aif", "aiff", "wma", "dsf", "wv", "ape", "mka")
    private val coverNames = listOf("cover", "folder", "front", "album", "albumart", "artwork")

    /** The folders to scan (this computer's, whoever is signed in). */
    var folders: List<String>
        get() = Settings.prefs.getString(KEY, "").orEmpty().split('\n').filter { it.isNotBlank() }
        set(v) { Settings.prefs.edit().putString(KEY, v.distinct().joinToString("\n")).apply() }

    /**
     * Reads a file JAudioTagger can't (Opus, WavPack, APE…): its length in ms and tags (FFmpeg's names: title,
     * artist, album, album_artist, genre, date, track, disc). Set by the desktop app, which has FFmpeg.
     */
    @Volatile var probe: ((File) -> Pair<Long, Map<String, String>>?)? = null

    fun add(path: String) { folders = folders + File(path).absolutePath }
    fun remove(path: String) { folders = folders - path }

    private fun dataDir() = Library.app.filesDir
    private fun indexFile() = File(dataDir(), "local_files.json")
    private fun artDir() = File(dataDir(), "localart").apply { mkdirs() }

    private fun md5(s: String) = MessageDigest.getInstance("MD5").digest(s.toByteArray()).joinToString("") { "%02x".format(it) }

    /** Every song in [folders] at least [minMs] long. Blocking (call it off the main thread). */
    fun scan(minMs: Long): List<Track> {
        Logger.getLogger("org.jaudiotagger").level = Level.OFF
        dirCovers.clear()
        val old = readIndex()
        val seen = HashMap<String, Pair<Long, Track>>()
        val roots = folders.map { File(it) }.filter { it.isDirectory }
        for (root in roots) {
            root.walkTopDown()
                .onEnter { !it.name.startsWith('.') }
                .filter { it.isFile && !it.name.startsWith('.') && it.extension.lowercase() in audio }
                .forEach { f ->
                    val path = f.absolutePath
                    if (path in seen) return@forEach
                    val mtime = f.lastModified()
                    val cached = old[path]?.takeIf { it.first == mtime }?.second
                    val t = cached ?: runCatching { read(f) }.getOrNull() ?: runCatching { readProbed(f) }.getOrNull() ?: return@forEach
                    seen[path] = mtime to t
                }
        }
        // Covers, once per album: a picture file in the folder, else the one inside a song.
        val withArt = seen.values.map { it.second }.groupBy { it.albumKey }.flatMap { (albumKey, songs) ->
            val art = songs.firstNotNullOfOrNull { it.art } ?: cover(albumKey, songs)
            songs.map { if (it.art == null && art != null) it.copy(art = art, notifArt = art) else it }
        }
        writeIndex(withArt.associate { it.path to (seen[it.path]!!.first to it) })
        return withArt.filter { it.durationMs >= minMs }
    }

    private fun read(f: File): Track {
        val file = org.jaudiotagger.audio.AudioFileIO.read(f)
        val tag = file.tag
        val header = file.audioHeader
        fun get(k: org.jaudiotagger.tag.FieldKey) = runCatching { tag?.getFirst(k) }.getOrNull().orEmpty().trim()
        val title = get(org.jaudiotagger.tag.FieldKey.TITLE).ifBlank { f.nameWithoutExtension }
        val artist = get(org.jaudiotagger.tag.FieldKey.ARTIST).ifBlank { "Unknown artist" }
        val albumArtist = get(org.jaudiotagger.tag.FieldKey.ALBUM_ARTIST)
        val album = get(org.jaudiotagger.tag.FieldKey.ALBUM).ifBlank { f.parentFile?.name ?: "Unknown album" }
        val genres = get(org.jaudiotagger.tag.FieldKey.GENRE).split(';', '/', '\u0000').map { it.trim() }.filter { it.isNotBlank() }
        val gain = listOf("REPLAYGAIN_TRACK_GAIN", "replaygain_track_gain")
            .firstNotNullOfOrNull { k -> runCatching { tag?.getFirst(k) }.getOrNull()?.ifBlank { null } }
            ?.replace("dB", "", ignoreCase = true)?.trim()?.toFloatOrNull()
        val dir = f.parentFile
        return Track(
            key = "local:f" + md5(f.absolutePath).take(16),
            source = Source.LOCAL,
            title = title,
            artist = artist,
            album = album,
            albumKey = "local:album:${album.lowercase()}|${albumArtist.ifBlank { artist }.lowercase()}",
            albumArtist = albumArtist,
            durationMs = ((header?.preciseTrackLength ?: 0.0) * 1000).toLong(),
            trackNo = get(org.jaudiotagger.tag.FieldKey.TRACK).substringBefore('/').toIntOrNull() ?: 0,
            discNo = (get(org.jaudiotagger.tag.FieldKey.DISC_NO).substringBefore('/').toIntOrNull() ?: 1).coerceAtLeast(1),
            year = get(org.jaudiotagger.tag.FieldKey.YEAR).take(4).toIntOrNull() ?: 0,
            uri = f.absolutePath,
            art = dir?.let { folderCover(it) },
            notifArt = null,
            folder = dir?.absolutePath.orEmpty(),
            path = f.absolutePath,
            gainDb = gain,
            addedAt = f.lastModified() / 1000,
            container = f.extension.lowercase(),
            genre = genres.firstOrNull().orEmpty(),
            genres = if (genres.size > 1) genres.joinToString("|") else "",
        )
    }

    private val dirCovers = HashMap<String, String?>()

    /** A song from what FFmpeg reads (for files JAudioTagger can't open). */
    private fun readProbed(f: File): Track? {
        val (ms, tags) = probe?.invoke(f) ?: return null
        if (ms <= 0) return null
        fun get(k: String) = tags.entries.firstOrNull { it.key.equals(k, ignoreCase = true) }?.value.orEmpty().trim()
        val artist = get("artist").ifBlank { "Unknown artist" }
        val albumArtist = get("album_artist")
        val album = get("album").ifBlank { f.parentFile?.name ?: "Unknown album" }
        val genres = get("genre").split(';', '/').map { it.trim() }.filter { it.isNotBlank() }
        val dir = f.parentFile
        return Track(
            key = "local:f" + md5(f.absolutePath).take(16),
            source = Source.LOCAL,
            title = get("title").ifBlank { f.nameWithoutExtension },
            artist = artist,
            album = album,
            albumKey = "local:album:${album.lowercase()}|${albumArtist.ifBlank { artist }.lowercase()}",
            albumArtist = albumArtist,
            durationMs = ms,
            trackNo = get("track").substringBefore('/').toIntOrNull() ?: 0,
            discNo = (get("disc").substringBefore('/').toIntOrNull() ?: 1).coerceAtLeast(1),
            year = get("date").take(4).toIntOrNull() ?: 0,
            uri = f.absolutePath,
            art = dir?.let { folderCover(it) },
            notifArt = null,
            folder = dir?.absolutePath.orEmpty(),
            path = f.absolutePath,
            gainDb = get("replaygain_track_gain").replace("dB", "", ignoreCase = true).trim().toFloatOrNull(),
            addedAt = f.lastModified() / 1000,
            container = f.extension.lowercase(),
            genre = genres.firstOrNull().orEmpty(),
            genres = if (genres.size > 1) genres.joinToString("|") else "",
        )
    }

    /** A picture file next to the songs (cover.jpg, folder.png…), as a file address (looked for once per folder). */
    private fun folderCover(dir: File): String? = dirCovers.getOrPut(dir.absolutePath) { findFolderCover(dir) }

    private fun findFolderCover(dir: File): String? {
        val pics = dir.listFiles { f -> f.isFile && f.extension.lowercase() in setOf("jpg", "jpeg", "png", "webp") } ?: return null
        val pick = pics.firstOrNull { p -> coverNames.any { p.nameWithoutExtension.equals(it, ignoreCase = true) } }
            ?: pics.firstOrNull { p -> coverNames.any { p.nameWithoutExtension.lowercase().contains(it) } }
            ?: return null
        return pick.toURI().toString()
    }

    /** The picture inside one of the album's songs, saved once as a file. */
    private fun cover(albumKey: String, songs: List<Track>): String? {
        val out = File(artDir(), md5(albumKey).take(20) + ".jpg")
        if (out.exists() && out.length() > 0) return out.toURI().toString()
        for (t in songs.take(3)) {
            val bytes = runCatching { org.jaudiotagger.audio.AudioFileIO.read(File(t.path)).tag?.firstArtwork?.binaryData }.getOrNull() ?: continue
            if (bytes.isEmpty()) continue
            runCatching { out.writeBytes(bytes) }.onSuccess { return out.toURI().toString() }
        }
        return null
    }

    private fun readIndex(): Map<String, Pair<Long, Track>> = runCatching {
        val a = JSONArray(indexFile().readText())
        (0 until a.length()).associate { i ->
            val o = a.getJSONObject(i)
            val t = Track.fromJson(o.getJSONObject("t"))
            t.path to (o.getLong("m") to t)
        }
    }.getOrDefault(emptyMap())

    private fun writeIndex(map: Map<String, Pair<Long, Track>>) {
        runCatching {
            val a = JSONArray()
            for ((_, v) in map) a.put(JSONObject().put("m", v.first).put("t", v.second.toJson()))
            val tmp = File(indexFile().path + ".tmp")
            tmp.writeText(a.toString())
            tmp.renameTo(indexFile())
        }
    }
}
