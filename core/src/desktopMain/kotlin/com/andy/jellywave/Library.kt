package com.andy.jellywave

import android.content.Context
import android.net.Uri
import android.os.Build
import android.widget.Toast
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

/** Everything Sonicwave knows about: phone songs, Jellyfin songs, playlists and favorites. */
object Library {
    lateinit var app: Context
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    var local by mutableStateOf(listOf<Track>())
        private set
    var remote by mutableStateOf(listOf<Track>())
        private set
    var remotePlaylists by mutableStateOf(listOf<RemotePlaylist>())
        private set
    var jfFavorites by mutableStateOf(setOf<String>())
        private set
    var localFavorites by mutableStateOf(setOf<String>())
        private set
    var userPlaylists by mutableStateOf(listOf<UserPlaylist>())
        private set
    var playCounts by mutableStateOf(mapOf<String, Int>())
        private set
    var recentPlays by mutableStateOf(listOf<String>())
        private set

    /** Favorite albums, by album key. Jellyfin ones sync with the server. */
    var favAlbums by mutableStateOf(setOf<String>())
        private set
    /** Jellyfin playlists that are kept downloaded. */
    var pinnedPlaylists by mutableStateOf(setOf<String>())
        private set
    /** Jellyfin album id -> album-level volume leveling, in dB. */
    @Volatile var albumGain: Map<String, Float> = emptyMap()
        private set

    /** Favorite artists (lowercase names). Jellyfin ones sync with the server. */
    var favArtists by mutableStateOf(setOf<String>())
        private set
    /** Audiobooks from Jellyfin. */
    var audiobooks by mutableStateOf(listOf<Track>())
        private set

    var syncing by mutableStateOf(false)
        private set
    /** How far the running sync's download has got: songs so far, of [syncTotal] (0 while that isn't known yet). */
    var syncGot by mutableStateOf(0)
        private set
    var syncTotal by mutableStateOf(0)
        private set
    /**
     * True while a server's first sync (nothing saved for it yet) is showing its songs as they arrive, instead of an
     * empty app until the last one is in. Things that need the whole library (the genre and artist picker) wait.
     */
    var filling by mutableStateOf(false)
        private set
    var syncError by mutableStateOf<String?>(null)
        private set
    var lastSync by mutableStateOf(0L)
        private set
    var scanning by mutableStateOf(false)
        private set

    /** Songs seen in playlists or mixes that aren't in the main cache. */
    private val extra = HashMap<String, Track>()

    @Volatile
    private var index: Map<String, Track> = emptyMap()

    private var inited = false

    /** True once the saved song lists have been read from disk (done off the main thread at startup). */
    var loaded by mutableStateOf(false)
        private set
    private val loadedSignal = CompletableDeferred<Unit>()

    /** Waits until the saved song lists are in memory. */
    suspend fun awaitLoaded() = loadedSignal.await()

    /** Runs [block] on the main thread once the saved song lists are in memory. */
    fun whenLoaded(block: () -> Unit) {
        if (loaded) block() else scope.launch { awaitLoaded(); block() }
    }

    fun init(ctx: Context) {
        if (inited) return
        inited = true
        app = ctx.applicationContext
        Settings.init(app)
        Downloads.init(app)
        val p = Settings.prefs
        readAccountPrefs()
        pinnedPlaylists = Settings.autoDlPlaylists.split('\n').filter { it.isNotEmpty() }.toSet()
        Podcasts.init()
        Sound.init()
        reindex()
        // A big library's song lists take a while to parse, so read them off the main thread.
        // Anything that needs them waits with awaitLoaded() / whenLoaded().
        scope.launch {
            val (l, r, b) = withContext(Dispatchers.IO) {
                Analysis.init()
                WebHost.timed("reading the saved library") { Triple(readCache("local_tracks.json"), readCache(Servers.pk("jf_tracks.json")), readCache(Servers.pk("jf_books.json"))) }
            }
            local = l
            remote = r
            audiobooks = b
            extra.putAll(b.associateBy { it.key })
            WebHost.timed("indexing the library") { reindex() }
            loaded = true
            // Which server songs are kept from playing them (they play offline).
            scope.launch(Dispatchers.IO) { runCatching { PlayedCache.refresh() } }
            loadedSignal.complete(Unit)
            Widget.refresh(app)
        }
    }

    /** Reads the active server's favorites, playlists, leveling and last sync time. */
    /** Another account is signed in: its own plays, favourites and playlists (see [readAccountPrefs]). */
    fun reloadAccount() = readAccountPrefs()

    private fun readAccountPrefs() {
        val p = Settings.prefs
        // Each account's own: plays, what was played lately, favourite albums and artists, and playlists made here.
        // (The first account keeps the names these had before accounts were separate, so nothing is lost.)
        userPlaylists = readPlaylists(p.getString(Servers.pk("user_playlists"), "[]")!!)
        playCounts = readCounts(p.getString(Servers.pk("play_counts"), "{}")!!)
        recentPlays = p.getString(Servers.pk("recent_plays"), "")!!.split('\n').filter { it.isNotEmpty() }
        favAlbums = p.getString(Servers.pk("fav_albums"), "")!!.split('\n').filter { it.isNotEmpty() }.toSet()
        favArtists = p.getString(Servers.pk("fav_artists"), "")!!.split('\n').filter { it.isNotEmpty() }.toSet()
        localFavorites = p.getString(Servers.pk("local_favs"), "")!!.split('\n').filter { it.isNotEmpty() }.toSet()
        jfFavorites = p.getString(Servers.pk("jf_favs"), "")!!.split('\n').filter { it.isNotEmpty() }.toSet()
        lastSync = p.getLong(Servers.pk("last_sync"), 0L)
        remotePlaylists = readRemotePlaylists(p.getString(Servers.pk("jf_playlists"), "[]")!!)
        albumGain = try {
            val o = JSONObject(p.getString(Servers.pk("album_gain"), "{}")!!)
            o.keys().asSequence().associateWith { o.getDouble(it).toFloat() }
        } catch (e: Exception) {
            emptyMap()
        }
    }

    /** Takes the active server's songs out of memory (they stay saved) before switching servers. */
    fun unloadRemote() {
        remote = emptyList()
        remotePlaylists = emptyList()
        jfFavorites = emptySet()
        audiobooks = emptyList()
        albumGain = emptyMap()
        syncError = null
        favAlbums = favAlbums.filter { !Server.isServerKey(it) }.toSet()
        extra.clear()
        extra.putAll(Podcasts.episodes.values.flatten().associateBy { it.key })
        reindex()
        Analysis.clearServer()
    }

    /** Shows the newly active server's saved songs right away, then syncs it. */
    fun loadRemote(sync: Boolean) {
        readAccountPrefs()
        scope.launch {
            awaitLoaded()
            val (r, b) = withContext(Dispatchers.IO) { readCache(Servers.pk("jf_tracks.json")) to readCache(Servers.pk("jf_books.json")) }
            remote = r
            audiobooks = b
            extra.putAll(b.associateBy { it.key })
            reindex()
            Widget.refresh(app)
            TasteProfile.check()
            if (sync) sync(showToast = true)
        }
    }

    /** Deletes what's saved for a server account that isn't the active one. */
    fun deleteAccountData(accountId: String) {
        File(app.filesDir, Servers.pk("jf_tracks.json", accountId)).delete()
        File(app.filesDir, Servers.pk("jf_books.json", accountId)).delete()
        val e = Settings.prefs.edit()
        listOf("jf_favs", "jf_playlists", "album_gain", "last_sync", "pending_plays").forEach { e.remove(Servers.pk(it, accountId)) }
        e.apply()
    }

    private fun reindex() {
        val m = HashMap<String, Track>(local.size + remote.size + extra.size)
        extra.values.forEach { m[it.key] = it }
        remote.forEach { m[it.key] = it }
        local.forEach { m[it.key] = it }
        index = m
    }

    fun get(key: String?): Track? = key?.let { index[it] }

    fun remember(tracks: List<Track>) {
        var changed = false
        tracks.forEach { if (!index.containsKey(it.key)) { extra[it.key] = it; changed = true } }
        if (changed) reindex()
    }

    // ---------- What's shown ----------

    fun visible(): List<Track> {
        val offline = Settings.offline
        // Offline: downloads, and the songs kept from playing them (Settings → Keep played music).
        val kept = if (Settings.keepPlayed) PlayedCache.kept else emptySet()
        val jf = if (offline) remote.filter { Downloads.done.contains(it.id) || it.key in kept } else remote
        // Blocked songs are gone from the whole app (they stay on the server).
        return Blocked.filter(when (Settings.sourceFilter) {
            1 -> local
            2 -> jf
            3 -> remote.filter { Downloads.done.contains(it.id) }
            else -> local + jf
        })
    }

    fun albums(tracks: List<Track>): List<Album> = tracks.groupBy { it.albumKey }.map { (key, ts) ->
        val sorted = ts.sortedWith(compareBy<Track>({ it.discNo }, { it.trackNo }, { it.title.lowercase() }))
        val first = sorted.first()
        Album(
            key = key,
            title = first.album,
            artist = sorted.firstOrNull { it.albumArtist.isNotBlank() }?.albumArtist ?: first.artist,
            year = sorted.maxOf { it.year },
            art = sorted.firstNotNullOfOrNull { it.art },
            source = first.source,
            tracks = sorted,
        )
    }

    fun artists(tracks: List<Track>): List<Artist> =
        tracks.groupBy { it.artistOrAlbumArtist.trim().lowercase() }
            .map { (_, ts) -> Artist(ts.first().artistOrAlbumArtist.trim(), ts) }
            .sortedBy { it.name.lowercase().removePrefix("the ") }

    fun folders(tracks: List<Track>): List<Folder> =
        tracks.filter { it.source == Source.LOCAL }.groupBy { it.folder }
            .map { (path, ts) -> Folder(path, ts.sortedWith(compareBy<Track>({ it.discNo }, { it.trackNo }, { it.title.lowercase() }))) }
            .sortedBy { it.path.lowercase() }

    fun genres(tracks: List<Track>): Map<String, List<Track>> =
        tracks.filter { it.genre.isNotBlank() }.groupBy { it.genre.trim() }.toSortedMap(String.CASE_INSENSITIVE_ORDER)

    // ---------- Artwork ----------

    /** Turns a stored art reference into something Coil can load. */
    fun artModel(art: String?, size: Int = 600): Any? = when {
        art == null -> null
        Server.isServerArt(art) -> Server.imageUrl(art, size)
        art.startsWith("content://") -> AudioArt(Uri.parse(art))
        else -> art
    }

    // ---------- Playback items ----------

    fun metadata(t: Track): MediaMetadata {
        val artUri = when (t.source) {
            Source.LOCAL -> (ArtLookup.urlFor(t) ?: t.notifArt)?.let { Uri.parse(it) }
            Source.JELLYFIN -> (t.art?.let { Server.imageUrl(it, 800) } ?: ArtLookup.urlFor(t))?.let { Uri.parse(it) }
            Source.PODCAST -> t.art?.let { Uri.parse(it) }
        }
        return MediaMetadata.Builder()
            .setTitle(t.title)
            .setArtist(t.artist)
            .setAlbumTitle(t.album)
            .setAlbumArtist(t.albumArtist)
            .setArtworkUri(artUri)
            .setTrackNumber(t.trackNo)
            .setGenre(t.genre)
            .setIsPlayable(true)
            .setIsBrowsable(false)
            .setMediaType(MediaMetadata.MEDIA_TYPE_MUSIC)
            .build()
    }

    /** A playable item for the player, with a real file or stream address. */
    fun mediaItemFor(key: String): MediaItem? {
        if (Engine.casting) return CastItems.item(key)
        val t = index[key] ?: return null
        val uri = when (t.source) {
            Source.LOCAL -> t.uri
            Source.PODCAST -> if (Settings.offline) return null else t.uri
            Source.JELLYFIN -> {
                // A download, or the file kept from playing it before (plays at once, and offline).
                val f = Downloads.file(t.id) ?: PlayedCache.file(t.key)
                when {
                    f != null -> Uri.fromFile(f).toString()
                    Settings.offline || !Server.signedIn || !Server.owns(t) -> return null
                    else -> Server.api.streamUrl(t)
                }
            }
        }
        return MediaItem.Builder().setMediaId(key).setUri(uri).setMediaMetadata(metadata(t)).build()
    }

    // ---------- Loading ----------

    /** The desktop scans the music folders picked in Settings → Library (none until one is picked). */
    fun hasAudioPermission(): Boolean = LocalFolders.folders.isNotEmpty()

    fun scanLocal() {
        if (scanning) return
        if (!hasAudioPermission()) {
            // The last music folder was taken away: so are its songs.
            if (local.isNotEmpty()) {
                local = emptyList()
                reindex()
                scope.launch(Dispatchers.IO) { writeCache("local_tracks.json", emptyList()) }
            }
            return
        }
        scanning = true
        scope.launch {
            try {
                awaitLoaded()
                val list = withContext(Dispatchers.IO) { LocalSource.scan(app, Settings.minDurationSec * 1000L) }
                local = list
                reindex()
                withContext(Dispatchers.IO) { writeCache("local_tracks.json", list) }
            } finally {
                scanning = false
                Analysis.start()
            }
        }
    }

    fun sync(showToast: Boolean = false) {
        if (!Server.signedIn || syncing || Settings.offline) return
        syncing = true
        syncError = null
        var switched = false
        scope.launch {
            try {
                awaitLoaded()
                val favs = HashSet<String>()
                val account = Settings.serverAccount
                val before = remote
                // The first sync of a server: its songs show as they come in (the first ones within a second), a few
                // times along the way rather than every page, since every screen showing the library redraws (and the
                // mixes are made again) each time: each time about twice as many, and none past halfway, as all of
                // them follow soon after. Later syncs keep showing the saved library until the new one is complete.
                filling = before.isEmpty()
                syncGot = 0
                syncTotal = 0
                var shown = 0
                var shownAt = 0L
                val progress: (List<Track>, Int) -> Unit = { soFar, total ->
                    val n = soFar.size
                    val now = System.currentTimeMillis()
                    val show = filling && n < total && (shown == 0 || (n >= shown * 2 && n * 2 <= total && now - shownAt >= 2_500))
                    val copy = if (show) ArrayList(soFar) else null
                    if (show) { shown = n; shownAt = now }
                    scope.launch {
                        if (account != Settings.serverAccount || !syncing) return@launch
                        syncGot = n
                        syncTotal = total
                        if (copy != null && filling) { remote = copy; reindex() }
                    }
                }
                val tracks = try {
                    WebHost.timed("downloading the library") { Server.api.fetchTracks(favs, progress) }
                } catch (e: java.io.IOException) {
                    // A Plex server reached at a home address from outside (or the other way round): try its others.
                    if (!Server.api.reconnect()) throw e
                    favs.clear()
                    Server.api.fetchTracks(favs, progress)
                }
                // Switched to another server while this one was loading: drop what came back.
                if (account != Settings.serverAccount) {
                    switched = true
                    return@launch
                }
                val pls = runCatching { Server.api.playlists() }.getOrDefault(remotePlaylists)
                // Songs whose files moved come back with new ids: carry everything kept by the old ids across.
                // (Off the main thread: matching 20k songs froze the screen for seconds on every sync.)
                val moved = withContext(Dispatchers.Default) { runCatching { IdMigration.run(before, tracks, favs) }.getOrDefault(0) }
                if (moved > 0) toast("${Server.label} moved $moved songs: your playlists, downloads and history came along")
                // Only replace the list when it really changed: every screen showing the library redraws when it does.
                val same = withContext(Dispatchers.Default) { tracks == before }
                if (!same) { remote = tracks; scope.launch(Dispatchers.IO) { runCatching { PlayedCache.refresh() } } }
                jfFavorites = favs
                remotePlaylists = pls
                lastSync = System.currentTimeMillis()
                reindex()
                filling = false
                Settings.prefs.edit()
                    .putString(Servers.pk("jf_favs"), favs.joinToString("\n"))
                    .putLong(Servers.pk("last_sync"), lastSync)
                    .putString(Servers.pk("jf_playlists"), writeRemotePlaylists(pls))
                    .apply()
                withContext(Dispatchers.IO) { writeCache(Servers.pk("jf_tracks.json"), tracks) }
                runCatching {
                    val gains = HashMap<String, Float>()
                    val favA = HashSet<String>()
                    Server.api.fetchAlbums(gains, favA)
                    albumGain = gains
                    favAlbums = favAlbums.filter { !Server.isServerKey(it) }.toSet() + favA.map { Server.albumKey(it) }
                    val o = JSONObject()
                    gains.forEach { (k, v) -> o.put(k, v.toDouble()) }
                    Settings.prefs.edit().putString(Servers.pk("album_gain"), o.toString()).putString(Servers.pk("fav_albums"), favAlbums.joinToString("\n")).apply()
                }
                runCatching {
                    val names = Server.api.favoriteArtists()
                    val onServer = withContext(Dispatchers.Default) { remote.mapTo(HashSet()) { it.artistOrAlbumArtist.lowercase() } }
                    val locals = favArtists.filter { n -> n !in onServer }
                    favArtists = locals.toSet() + names.map { it.lowercase() }
                    Settings.prefs.edit().putString(Servers.pk("fav_artists"), favArtists.joinToString("\n")).apply()
                }
                runCatching {
                    val books = Server.api.audiobooks()
                    audiobooks = books
                    remember(books)
                    withContext(Dispatchers.IO) { writeCache(Servers.pk("jf_books.json"), books) }
                }
                runCatching { flushPendingPlays() }
                Scrobbler.flush()
                runCatching { Analysis.fetchServer() }
                Sound.refresh()
                // If this phone synced the new ids before it could match them itself, the server's list of moved
                // songs carries everything across instead.
                runCatching { IdMigration.applyServerMap(Analysis.serverMoved, remote) }
                Analysis.start()
                runCatching { autoDownload() }
                TasteProfile.check()
                YourTaste.rebuild()
                YourTaste.sync()
                Dj.prepare()
                if (showToast) toast("Synced ${tracks.size} songs from ${Server.label}")
            } catch (e: Exception) {
                syncError = e.message ?: e.toString()
                if (showToast) toast("Sync failed: $syncError")
            } finally {
                syncing = false
                filling = false
                // The sync that was running belonged to the server switched away from: sync the new one now.
                if (switched) sync(showToast)
            }
        }
    }

    fun clearRemote() {
        remote = emptyList()
        remotePlaylists = emptyList()
        jfFavorites = emptySet()
        audiobooks = emptyList()
        albumGain = emptyMap()
        // Jellyfin album and artist favorites belong to that server; phone ones stay.
        favAlbums = favAlbums.filter { !Server.isServerKey(it) }.toSet()
        extra.clear()
        extra.putAll(Podcasts.episodes.values.flatten().associateBy { it.key })
        reindex()
        File(app.filesDir, Servers.pk("jf_tracks.json")).delete()
        File(app.filesDir, Servers.pk("jf_books.json")).delete()
        Analysis.clearServer()
        TasteProfile.check()
        Settings.prefs.edit()
            .remove(Servers.pk("jf_favs")).remove(Servers.pk("jf_playlists")).remove(Servers.pk("album_gain"))
            .remove(Servers.pk("last_sync")).remove(Servers.pk("pending_plays"))
            .putString(Servers.pk("fav_albums"), favAlbums.joinToString("\n"))
            .apply()
    }

    /**
     * The songs saved on the phone, one song per line (read a line at a time: holding 20,000+ songs as one big
     * piece of text ran the app out of memory). Files from older versions (one big JSON list) still read.
     */
    private fun readCache(name: String): List<Track> = try {
        val f = File(app.filesDir, name)
        if (!f.exists()) emptyList() else WebHost.readTracks?.invoke(f.path) ?: f.bufferedReader().use { r ->
            r.mark(4)
            val first = r.read()
            r.reset()
            if (first == '['.code) {
                val arr = JSONArray(r.readText())
                (0 until arr.length()).map { Track.fromJson(arr.getJSONObject(it)) }
            } else {
                r.lineSequence().filter { it.isNotBlank() }.mapNotNull { runCatching { Track.fromJson(JSONObject(it)) }.getOrNull() }.toList()
            }
        }
    } catch (e: Throwable) {
        emptyList()
    }

    private suspend fun writeCache(name: String, tracks: List<Track>) {
        val tmp = File(app.filesDir, "$name.tmp")
        tmp.bufferedWriter().use { w ->
            for ((i, t) in tracks.withIndex()) {
                w.write(t.toJson().toString())
                w.write("\n")
                // The web version writes on the page's only thread: a breath every thousand songs keeps it moving.
                if (WebHost.isWeb && i % 1000 == 999) kotlinx.coroutines.yield()
            }
        }
        tmp.renameTo(File(app.filesDir, name))
    }

    // ---------- Favorites ----------

    fun isFavorite(t: Track): Boolean =
        if (t.source == Source.JELLYFIN) jfFavorites.contains(t.id) else localFavorites.contains(t.key)

    fun toggleFavorite(t: Track) {
        val fav = !isFavorite(t)
        if (t.source == Source.JELLYFIN) {
            if (!Server.owns(t)) return toast("That song is on another server. Switch to it in Settings to change its favorite.")
            jfFavorites = if (fav) jfFavorites + t.id else jfFavorites - t.id
            Settings.prefs.edit().putString(Servers.pk("jf_favs"), jfFavorites.joinToString("\n")).apply()
            scope.launch {
                try {
                    Server.api.setFavorite(t.id, fav)
                } catch (e: Exception) {
                    toast("Couldn't update favorite on ${Server.label}: ${e.message}")
                }
            }
        } else {
            localFavorites = if (fav) localFavorites + t.key else localFavorites - t.key
            Settings.prefs.edit().putString(Servers.pk("local_favs"), localFavorites.joinToString("\n")).apply()
        }
        Engine.buttonsChanged?.invoke()
    }

    fun isFavoriteAlbum(key: String) = key in favAlbums

    fun isFavoriteArtist(name: String) = name.trim().lowercase() in favArtists

    fun isAudiobook(t: Track) = t.genre.equals("Audiobook", true) || audiobooks.any { it.key == t.key } || t.folder.contains("audiobook", true)

    fun toggleFavoriteArtist(name: String) {
        val n = name.trim().lowercase()
        val fav = n !in favArtists
        favArtists = if (fav) favArtists + n else favArtists - n
        Settings.prefs.edit().putString(Servers.pk("fav_artists"), favArtists.joinToString("\n")).apply()
        if (Server.signedIn && remote.any { it.artistOrAlbumArtist.lowercase() == n }) {
            scope.launch {
                try {
                    Server.api.setFavoriteArtist(name.trim(), fav)
                } catch (e: Exception) {
                    toast("Couldn't update favorite on ${Server.label}: ${e.message}")
                }
            }
        }
    }

    fun toggleFavoriteAlbum(key: String) {
        val fav = key !in favAlbums
        favAlbums = if (fav) favAlbums + key else favAlbums - key
        Settings.prefs.edit().putString(Servers.pk("fav_albums"), favAlbums.joinToString("\n")).apply()
        val id = Server.albumId(key)
        if (id != null && Server.signedIn) {
            scope.launch {
                try {
                    Server.api.setFavorite(id, fav)
                } catch (e: Exception) {
                    toast("Couldn't update favorite on ${Server.label}: ${e.message}")
                }
            }
        }
    }

    // ---------- Jellyfin playlists: keep downloaded, offline copies ----------

    fun togglePinned(playlistId: String) {
        val on = playlistId !in pinnedPlaylists
        pinnedPlaylists = if (on) pinnedPlaylists + playlistId else pinnedPlaylists - playlistId
        Settings.autoDlPlaylists = pinnedPlaylists.joinToString("\n")
        if (on) {
            toast("This playlist will stay downloaded")
            scope.launch { runCatching { autoDownload() } }
        } else {
            toast("No longer keeping this playlist downloaded")
        }
    }

    fun cachePlaylist(playlistId: String, tracks: List<Track>) {
        Settings.prefs.edit().putString("plk_$playlistId", tracks.joinToString("\n") { it.key }).apply()
    }

    fun cachedPlaylist(playlistId: String): List<Track> =
        Settings.prefs.getString("plk_$playlistId", "")!!.split('\n').mapNotNull { get(it) }

    fun refreshPlaylists() {
        scope.launch {
            runCatching {
                val pls = Server.api.playlists()
                remotePlaylists = pls
                Settings.prefs.edit().putString(Servers.pk("jf_playlists"), writeRemotePlaylists(pls)).apply()
            }
        }
    }

    /** Downloads favorites and pinned playlists, if those options are on. */
    private suspend fun autoDownload() {
        if (!Settings.autoDlFavorites && pinnedPlaylists.isEmpty()) return
        if (Settings.offline || (Settings.autoDlWifiOnly && Server.onMeteredNetwork())) return
        val want = LinkedHashMap<String, Track>()
        if (Settings.autoDlFavorites) {
            remote.forEach { if (it.id in jfFavorites || it.albumKey in favAlbums || it.artistOrAlbumArtist.lowercase() in favArtists) want[it.key] = it }
        }
        for (pid in pinnedPlaylists) {
            runCatching {
                val ts = Server.api.playlistTracks(pid)
                remember(ts)
                cachePlaylist(pid, ts)
                ts.forEach { want[it.key] = it }
            }
        }
        Downloads.enqueue(want.values.toList(), quiet = true)
    }

    // ---------- Plays made while offline, sent to Jellyfin later ----------

    fun addPendingPlay(itemId: String) {
        val p = Settings.prefs
        val cur = p.getString(Servers.pk("pending_plays"), "")!!
        p.edit().putString(Servers.pk("pending_plays"), (cur + "\n" + itemId + "|" + System.currentTimeMillis() / 1000).trim()).apply()
    }

    private suspend fun flushPendingPlays() {
        val lines = Settings.prefs.getString(Servers.pk("pending_plays"), "")!!.split('\n').filter { it.contains('|') }
        if (lines.isEmpty()) return
        val left = ArrayList<String>()
        for (l in lines) {
            try {
                Server.api.markPlayed(l.substringBefore('|'), l.substringAfter('|').toLong())
            } catch (e: Exception) {
                left += l
            }
        }
        Settings.prefs.edit().putString(Servers.pk("pending_plays"), left.joinToString("\n")).apply()
    }

    /** Songs got new ids on the server (see [IdMigration]): moves playlists, play counts, history and favorites. */
    fun remapKeys(keys: Map<String, String>, ids: Map<String, String>) {
        userPlaylists = userPlaylists.map { p -> p.copy(keys = p.keys.map { keys[it] ?: it }.distinct()) }
        savePlaylists()
        val counts = HashMap<String, Int>()
        playCounts.forEach { (k, v) -> val n = keys[k] ?: k; counts[n] = (counts[n] ?: 0) + v }
        playCounts = counts
        recentPlays = recentPlays.map { keys[it] ?: it }.distinct()
        jfFavorites = jfFavorites.mapTo(HashSet()) { ids[it] ?: it }
        val o = JSONObject()
        playCounts.forEach { (k, v) -> o.put(k, v) }
        Settings.prefs.edit()
            .putString(Servers.pk("play_counts"), o.toString())
            .putString(Servers.pk("recent_plays"), recentPlays.joinToString("\n"))
            .putString(Servers.pk("jf_favs"), jfFavorites.joinToString("\n"))
            .apply()
    }

    // ---------- Play history ----------

    fun notePlayed(key: String) {
        playCounts = playCounts + (key to ((playCounts[key] ?: 0) + 1))
        recentPlays = (listOf(key) + recentPlays.filter { it != key }).take(200)
        val o = JSONObject()
        playCounts.forEach { (k, v) -> o.put(k, v) }
        Settings.prefs.edit()
            .putString(Servers.pk("play_counts"), o.toString())
            .putString(Servers.pk("recent_plays"), recentPlays.joinToString("\n"))
            .apply()
    }

    /**
     * Hearts many songs at once (liked songs imported from another app). Returns the server ids that still need
     * telling the server, which the caller does one at a time.
     */
    fun addFavorites(keys: List<String>): List<String> {
        val tracks = keys.mapNotNull { get(it) }.filter { !isFavorite(it) }
        val server = tracks.filter { it.source == Source.JELLYFIN && Server.owns(it) }.map { it.id }
        val local = tracks.filter { it.source != Source.JELLYFIN }.map { it.key }
        jfFavorites = jfFavorites + server
        localFavorites = localFavorites + local
        Settings.prefs.edit()
            .putString(Servers.pk("jf_favs"), jfFavorites.joinToString("\n"))
            .putString(Servers.pk("local_favs"), localFavorites.joinToString("\n"))
            .apply()
        return server
    }

    /** Adds plays imported from other services to play counts (they help mixes; recent plays stay as they are). */
    fun addPlayCounts(add: Map<String, Int>) {
        val m = playCounts.toMutableMap()
        add.forEach { (k, n) -> m[k] = (m[k] ?: 0) + n }
        playCounts = m
        val o = JSONObject()
        playCounts.forEach { (k, v) -> o.put(k, v) }
        Settings.prefs.edit().putString(Servers.pk("play_counts"), o.toString()).apply()
    }

    private fun readCounts(s: String): Map<String, Int> = try {
        val o = JSONObject(s)
        o.keys().asSequence().associateWith { o.getInt(it) }
    } catch (e: Exception) {
        emptyMap()
    }

    // ---------- Your playlists ----------

    fun createPlaylist(name: String, keys: List<String> = emptyList()): UserPlaylist {
        val p = UserPlaylist(UUID.randomUUID().toString(), name.ifBlank { "New playlist" }, keys)
        userPlaylists = userPlaylists + p
        savePlaylists()
        return p
    }

    fun addToPlaylist(id: String, keys: List<String>) {
        userPlaylists = userPlaylists.map { if (it.id == id) it.copy(keys = it.keys + keys.filter { k -> k !in it.keys }) else it }
        savePlaylists()
    }

    fun removeFromPlaylist(id: String, key: String) {
        userPlaylists = userPlaylists.map { if (it.id == id) it.copy(keys = it.keys - key) else it }
        savePlaylists()
    }

    fun moveInPlaylist(id: String, from: Int, to: Int) {
        userPlaylists = userPlaylists.map { p ->
            if (p.id != id || from !in p.keys.indices || to !in p.keys.indices) p else {
                val l = p.keys.toMutableList()
                l.add(to, l.removeAt(from))
                p.copy(keys = l)
            }
        }
        savePlaylists()
    }

    fun renamePlaylist(id: String, name: String) {
        userPlaylists = userPlaylists.map { if (it.id == id) it.copy(name = name) else it }
        savePlaylists()
    }

    fun deletePlaylist(id: String) {
        userPlaylists = userPlaylists.filter { it.id != id }
        savePlaylists()
    }

    private fun savePlaylists() {
        val arr = JSONArray()
        userPlaylists.forEach { p -> arr.put(JSONObject().put("id", p.id).put("name", p.name).put("keys", JSONArray(p.keys))) }
        Settings.prefs.edit().putString(Servers.pk("user_playlists"), arr.toString()).apply()
    }

    private fun readPlaylists(s: String): List<UserPlaylist> = try {
        val arr = JSONArray(s)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            val k = o.getJSONArray("keys")
            UserPlaylist(o.getString("id"), o.getString("name"), (0 until k.length()).map { k.getString(it) })
        }
    } catch (e: Exception) {
        emptyList()
    }

    private fun writeRemotePlaylists(list: List<RemotePlaylist>): String {
        val arr = JSONArray()
        list.forEach { arr.put(JSONObject().put("id", it.id).put("name", it.name).put("count", it.count).put("art", it.art ?: "")) }
        return arr.toString()
    }

    private fun readRemotePlaylists(s: String): List<RemotePlaylist> = try {
        val arr = JSONArray(s)
        (0 until arr.length()).map { i ->
            val o = arr.getJSONObject(i)
            RemotePlaylist(o.getString("id"), o.getString("name"), o.optInt("count"), o.optString("art").ifEmpty { null })
        }
    } catch (e: Exception) {
        emptyList()
    }

    fun toast(msg: String) {
        Toast.makeText(app, msg, Toast.LENGTH_SHORT).show()
    }
}
