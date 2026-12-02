package com.andy.jellywave

import android.content.Context
import android.net.ConnectivityManager
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import okhttp3.OkHttpClient
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** The kinds of media server Sonicwave can sign in to. */
enum class ServerKind(val label: String, val keyPrefix: String) {
    JELLYFIN("Jellyfin", "jf"),
    EMBY("Emby", "emby"),
    PLEX("Plex", "plex"),
    /** Navidrome, or any other Subsonic-compatible server. */
    SUBSONIC("Subsonic", "sub");

    companion object {
        fun of(name: String?): ServerKind = entries.firstOrNull { it.name == name } ?: JELLYFIN
    }
}

/** What a server knows about an artist (for the artist page's bio). */
data class ServerArtist(val id: String, val name: String, val overview: String, val musicBrainzId: String?)

/**
 * One saved server sign-in. [ns] keeps song ids from different servers apart: it's empty for Jellyfin (its ids are
 * already unique everywhere) and a short id of the server itself for Emby and Plex, whose ids are small numbers.
 */
data class ServerAccount(
    val id: String,
    val kind: ServerKind,
    val url: String,
    val userId: String,
    val userName: String,
    val token: String,
    val serverName: String,
    val ns: String = "",
    /** Plex: the server's machine identifier, used in playlist URIs. */
    val machineId: String = "",
    /** Plex: every address the server can be reached at, newline-separated, best first. */
    val alt: String = "",
) {
    val title: String get() = serverName.ifBlank { url.substringAfter("://").substringBefore('/') }

    fun toJson(): JSONObject = JSONObject()
        .put("id", id).put("kind", kind.name).put("url", url).put("uid", userId).put("user", userName)
        .put("token", token).put("name", serverName).put("ns", ns).put("machine", machineId).put("alt", alt)

    companion object {
        fun fromJson(o: JSONObject) = ServerAccount(
            id = o.str("id"),
            kind = ServerKind.of(o.str("kind")),
            url = o.str("url"),
            userId = o.str("uid"),
            userName = o.str("user"),
            token = o.str("token"),
            serverName = o.str("name"),
            ns = o.str("ns"),
            machineId = o.str("machine"),
            alt = o.str("alt"),
        )
    }
}

/**
 * Everything Sonicwave needs from a media server. One server is active at a time ([Server.api]); song ids passed in
 * are [Track.id]s of that server's songs.
 */
interface MediaServer {
    val kind: ServerKind

    /** File extension of converted (lower quality) downloads. */
    val transcodeExt: String

    /** Whether the server can show and control its other apps (Devices screen). */
    val hasRemoteDevices: Boolean get() = false

    /**
     * Every song. Fills [favorites] with the ids of hearted songs. [progress] hears how it's going as it goes (the songs
     * so far, of how many; 0 while the count isn't known), so they can show while the rest are still coming.
     */
    suspend fun fetchTracks(favorites: MutableSet<String>, progress: (List<Track>, Int) -> Unit = { _, _ -> }): List<Track>

    /** Album volume leveling (album id -> dB) and favorite album ids. */
    suspend fun fetchAlbums(gains: MutableMap<String, Float>, favorites: MutableSet<String>)

    suspend fun playlists(): List<RemotePlaylist>
    suspend fun playlistTracks(id: String): List<Track>
    /** A playlist's songs with the entry ids needed to remove them. */
    suspend fun playlistEntries(id: String): List<Pair<Track, String>>
    suspend fun addToPlaylist(playlistId: String, itemIds: List<String>)
    suspend fun removeFromPlaylist(playlistId: String, entryIds: List<String>)
    suspend fun createPlaylist(name: String, itemIds: List<String>)

    suspend fun setFavorite(itemId: String, favorite: Boolean)
    suspend fun favoriteArtists(): List<String>
    suspend fun setFavoriteArtist(name: String, favorite: Boolean)
    /** Artist photos by lowercase name, as art strings for [imageUrl]. */
    suspend fun artistImages(): Map<String, String>
    /** Blocking. */
    suspend fun artistItem(name: String): ServerArtist?
    /** Blocking. */
    suspend fun similarArtists(artistId: String): List<String>

    suspend fun audiobooks(): List<Track>
    suspend fun instantMix(itemId: String): List<Track>
    /** LRC text, or null. */
    suspend fun lyrics(itemId: String): String?

    /** A play that happened while offline. */
    suspend fun markPlayed(itemId: String, epochSec: Long)
    fun reportStart(itemId: String)
    fun reportProgress(itemId: String, posMs: Long, paused: Boolean)
    fun reportStop(itemId: String, posMs: Long)

    /** One of Sonicwave's own per-user settings kept on the server, or null if never set. */
    suspend fun getServerPref(key: String): String?
    suspend fun setServerPref(key: String, value: String)

    fun imageUrl(art: String, size: Int = 600): String?
    fun streamUrl(t: Track): String
    /** An MP3 a Chromecast can always play. */
    fun castUrl(t: Track): String
    /** The original file, for measuring songs without downloading them. */
    fun originalUrl(t: Track): String
    fun downloadUrl(t: Track): String
    fun transcodeDownloadUrl(t: Track, kbps: Int): String

    /** Your play history on the server, for Stats and Wrapped: every play (Plex) or play counts (Jellyfin, Emby). */
    suspend fun playHistory(): List<com.andy.jellywave.mix.Listen>

    /** Headers that sign a request in, for requests built elsewhere. */
    fun authHeaders(): Map<String, String>

    suspend fun logout()

    /** When the server can't be reached, tries its other addresses. Returns true if it switched to one. */
    suspend fun reconnect(): Boolean = false
}

/** The active server, and things every server shares. */
object Server {
    val http: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .build()

    val kind: ServerKind get() = ServerKind.of(Settings.serverKind)

    /** "Jellyfin", "Emby", "Plex", or what a Subsonic server calls itself ("Navidrome"). */
    val label: String get() = if (kind == ServerKind.SUBSONIC) Servers.active()?.serverName?.ifBlank { null } ?: kind.label else kind.label

    private var cached: Pair<String, MediaServer>? = null

    /** The client for the active server. */
    val api: MediaServer
        get() {
            val k = Settings.serverKind + "|" + Settings.serverNs
            cached?.let { if (it.first == k) return it.second }
            val ns = Settings.serverNs
            val s: MediaServer = when (kind) {
                ServerKind.JELLYFIN -> JellyfinApi(ServerKind.JELLYFIN, ns)
                ServerKind.EMBY -> JellyfinApi(ServerKind.EMBY, ns)
                ServerKind.PLEX -> PlexApi(ns)
                ServerKind.SUBSONIC -> SubsonicApi(ns)
            }
            cached = k to s
            return s
        }

    val signedIn: Boolean get() = Settings.token.isNotEmpty() && Settings.server.isNotEmpty() && Settings.userId.isNotEmpty()

    /** Whether the user's own PC companion (song analysis, DJ voice, AI karaoke under /jellywave/) can be there. */
    val hasCompanion: Boolean get() = kind == ServerKind.JELLYFIN

    /** The Authorization header for Jellyfin requests (the PC companion checks the Jellyfin sign-in). */
    fun authHeader(): String = api.authHeaders().values.firstOrNull().orEmpty()

    /** True when the server can be reached right now (signed in, not in offline mode, and there's a network). */
    fun online(): Boolean {
        if (!signedIn || Settings.offline) return false
        return try {
            (Library.app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).activeNetwork != null
        } catch (e: Exception) {
            true
        }
    }

    fun onMeteredNetwork(): Boolean = try {
        val cm = Library.app.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        cm.isActiveNetworkMetered
    } catch (e: Exception) {
        false
    }

    /** The streaming bitrate to use right now in kbps, or 0 for the original file. */
    fun streamQuality(): Int =
        if (Settings.dataSaver) 96 else if (Settings.mobileQuality != 0 && onMeteredNetwork()) Settings.mobileQuality else Settings.quality

    /** True for songs of the active server (songs of other saved servers can still be in playlists and downloads). */
    fun owns(t: Track): Boolean {
        if (t.source != Source.JELLYFIN || !t.key.startsWith(kind.keyPrefix + ":")) return false
        val ns = Settings.serverNs
        return ns.isEmpty() || t.id.startsWith("$ns~")
    }

    /** True for track keys, album keys and favorites that belong to a media server (any kind). */
    fun isServerKey(key: String): Boolean = ServerKind.entries.any { key.startsWith(it.keyPrefix + ":") }

    /** The album key for an album id of the active server. */
    fun albumKey(albumId: String): String = "${kind.keyPrefix}:album:$albumId"

    /** The server album id in an album key of the active server, or null for other keys and made-up albums. */
    fun albumId(key: String): String? {
        val p = "${kind.keyPrefix}:album:"
        if (!key.startsWith(p)) return null
        return key.removePrefix(p).takeIf { it.isNotEmpty() && !it.contains('|') }
    }

    /** True for art strings that are images on the media server. */
    fun isServerArt(art: String): Boolean = art.startsWith("jfimg:") || art.startsWith("plximg:") || art.startsWith("subimg:")

    /** The image URL for a server art string, or null when signed out. */
    fun imageUrl(art: String, size: Int = 600): String? = if (Settings.server.isEmpty()) null else api.imageUrl(art, size)
}

/** Percent-encodes a URL part (spaces as %20, so it works in paths too). Plain JVM, so it can be unit tested. */
fun urlEnc(s: String): String = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

/** The saved server sign-ins, and switching between them. */
object Servers {
    /** The account made from the sign-in older versions kept; its saved data keeps the old file and setting names. */
    const val LEGACY_ID = "jf0"

    /** Goes up whenever the saved list changes, so screens showing it redraw. */
    var version by androidx.compose.runtime.mutableIntStateOf(0)
        private set

    fun all(): List<ServerAccount> = try {
        val arr = JSONArray(Settings.prefs.getString("servers", "[]"))
        (0 until arr.length()).map { ServerAccount.fromJson(arr.getJSONObject(it)) }
    } catch (e: Exception) {
        emptyList()
    }

    private fun save(list: List<ServerAccount>) {
        val arr = JSONArray()
        list.forEach { arr.put(it.toJson()) }
        Settings.prefs.edit().putString("servers", arr.toString()).apply()
        version++
    }

    /** The active account, or null when signed out. */
    fun active(): ServerAccount? = all().firstOrNull { it.id == Settings.serverAccount && Server.signedIn }

    /** Turns the single sign-in older versions saved into the first account. Safe to call every start. */
    fun migrate() {
        val p = Settings.prefs
        if (p.contains("servers")) return
        if (Settings.server.isNotEmpty() && Settings.token.isNotEmpty()) {
            val a = ServerAccount(
                LEGACY_ID, ServerKind.JELLYFIN, Settings.server, Settings.userId, Settings.userName, Settings.token, Settings.serverName,
            )
            save(listOf(a))
            Settings.serverAccount = LEGACY_ID
            Settings.serverKind = ServerKind.JELLYFIN.name
        } else {
            save(emptyList())
        }
    }

    /** A setting or cache file name that belongs to the active account (old names for the first account). */
    fun pk(name: String, accountId: String = Settings.serverAccount): String =
        if (accountId == LEGACY_ID || accountId.isEmpty()) name else "s_${accountId}_$name"

    fun newId(): String = "s" + java.util.UUID.randomUUID().toString().replace("-", "").take(8)

    private fun apply(a: ServerAccount?) {
        val changed = Settings.serverAccount != a?.id.orEmpty() || Settings.userId != a?.userId.orEmpty()
        // The last person's music stops and their queue is saved as theirs, before anything switches over.
        if (changed) Engine.leaveAccount?.invoke()
        Settings.server = a?.url.orEmpty()
        Settings.token = a?.token.orEmpty()
        Settings.userId = a?.userId.orEmpty()
        Settings.userName = a?.userName.orEmpty()
        Settings.serverName = a?.serverName.orEmpty()
        Settings.serverKind = (a?.kind ?: ServerKind.JELLYFIN).name
        Settings.serverNs = a?.ns.orEmpty()
        Settings.plexMachine = a?.machineId.orEmpty()
        Settings.serverAccount = a?.id.orEmpty()
        if (changed) {
            // Nothing of one person's carries over to the next: their DJ, taste and history are their own.
            History.accountChanged()
            TasteProfile.accountChanged()
            YourTaste.accountChanged()
            Dj.accountChanged()
            Podcasts.init()
            Library.reloadAccount()
            PlayerUi.accountChanged()
        }
    }

    /**
     * Saves a new sign-in and makes it the active server. Signing in to a server that's already saved (same kind,
     * address and user) updates that account instead, so its downloads and history come back.
     */
    fun add(a: ServerAccount) {
        val list = all()
        val same = list.firstOrNull { it.kind == a.kind && it.url == a.url && it.userId == a.userId }
        val acct = if (same != null) a.copy(id = same.id) else a
        save(list.filter { it.id != acct.id } + acct)
        switchTo(acct)
    }

    /** Saves changes to an account (a new address, say); if it's the active one, uses them right away. */
    fun update(a: ServerAccount) {
        save(all().map { if (it.id == a.id) a else it })
        if (a.id == Settings.serverAccount) apply(a)
    }

    /** Makes [a] the active server: the library shows its songs (cached ones right away), then syncs. */
    fun switchTo(a: ServerAccount) {
        if (a.id == Settings.serverAccount && Server.signedIn) {
            apply(a)
            Library.sync(showToast = true)
            return
        }
        Library.unloadRemote()
        apply(a)
        Library.loadRemote(sync = true)
    }

    /** Signs out of an account and forgets it. If it was the active one, switches to another saved server. */
    suspend fun remove(a: ServerAccount) {
        val wasActive = a.id == Settings.serverAccount
        if (wasActive) {
            runCatching { Server.api.logout() }
            Library.clearRemote()
        } else {
            Library.deleteAccountData(a.id)
        }
        val left = all().filter { it.id != a.id }
        save(left)
        if (wasActive) {
            apply(null)
            left.firstOrNull()?.let { switchTo(it) }
        }
    }

    /**
     * Puts the account signed in now back in the saved list when it isn't there (an older version could sign in without
     * listing it), from the sign-in in use, so it can be found again after switching away.
     */
    fun ensureActiveListed() {
        if (!Server.signedIn || Settings.serverAccount.isEmpty()) return
        val list = all()
        if (list.any { it.id == Settings.serverAccount }) return
        save(
            list + ServerAccount(
                Settings.serverAccount, ServerKind.of(Settings.serverKind), Settings.server, Settings.userId, Settings.userName,
                Settings.token, Settings.serverName, Settings.serverNs, Settings.plexMachine,
            ),
        )
    }

    /**
     * Puts the active account aside without forgetting it (its saved songs, downloads and history stay for when it's
     * used again): nothing of it shows until another account is signed in. Sonicwave Web inside Jellyfin does this when
     * someone else is signed in to Jellyfin's page, so nobody sees the last person's music.
     */
    fun leave() {
        if (Settings.serverAccount.isEmpty() && !Server.signedIn) return
        Library.unloadRemote()
        apply(null)
    }

    /** Signs out of the active server (keeps it saved so it can be signed in again). */
    suspend fun signOut() {
        val a = active()
        if (a != null) remove(a) else {
            runCatching { Server.api.logout() }
            Library.clearRemote()
            apply(null)
        }
    }
}
