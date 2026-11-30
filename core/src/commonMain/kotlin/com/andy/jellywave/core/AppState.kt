package com.andy.jellywave.core

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer

/** One server's library as saved on disk, so it shows instantly on the next start. */
@Serializable
private data class LibraryCache(
    val tracks: List<Track> = emptyList(),
    val favorites: Set<String> = emptySet(),
    val playlists: List<RemotePlaylist> = emptyList(),
    val lastSync: Long = 0,
)

/**
 * The shared app's state: saved servers, the active server's library, settings and the player. Everything
 * Compose reads is in snapshot state; slow work runs off the main thread.
 */
class AppState(val platform: Platform, engine: AudioEngine) {
    val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val prefs = platform.settings
    val files = DataFiles(platform.dataDir)

    val client: Client = Client(
        deviceId = prefs.getStringOrNull("device_id") ?: newAccountId().drop(1).let { "jw-${platform.name.lowercase()}-$it" }.also { prefs.putString("device_id", it) },
        deviceName = platform.deviceName,
        platform = platform.name,
    )

    // ---------- Servers ----------

    var accounts by mutableStateOf(readAccounts())
        private set
    var active by mutableStateOf(accounts.firstOrNull { it.id == prefs.getString("active", "") })
        private set
    val server: MediaServer? get() = active?.let { serverFor(it, client) }

    private fun readAccounts(): List<ServerAccount> = runCatching {
        json.decodeFromString(ListSerializer(ServerAccount.serializer()), prefs.getString("servers", "[]"))
    }.getOrDefault(emptyList())

    private fun saveAccounts(list: List<ServerAccount>) {
        accounts = list
        prefs.putString("servers", json.encodeToString(ListSerializer(ServerAccount.serializer()), list))
    }

    /** Saves a sign-in and switches to it. The same server and user signing in again keeps its saved library. */
    fun addAccount(a: ServerAccount) {
        val same = accounts.firstOrNull { it.kind == a.kind && it.url == a.url && it.userId == a.userId }
        val acct = if (same != null) a.copy(id = same.id) else a
        saveAccounts(accounts.filter { it.id != acct.id } + acct)
        switchTo(acct)
    }

    fun switchTo(a: ServerAccount?) {
        player.stop()
        active = a
        prefs.putString("active", a?.id.orEmpty())
        tracks = emptyList()
        favorites = emptySet()
        playlists = emptyList()
        lastSync = 0
        syncError = null
        if (a != null) loadLibrary(a, sync = true)
    }

    fun removeAccount(a: ServerAccount) {
        scope.launch { runCatching { serverFor(a, client).logout() } }
        files.delete(cacheName(a))
        saveAccounts(accounts.filter { it.id != a.id })
        if (active?.id == a.id) switchTo(accounts.firstOrNull())
    }

    // ---------- Library ----------

    var tracks by mutableStateOf(emptyList<Track>())
        private set
    var favorites by mutableStateOf(emptySet<String>())
        private set
    var playlists by mutableStateOf(emptyList<RemotePlaylist>())
        private set
    var syncing by mutableStateOf(false)
        private set
    var syncError by mutableStateOf<String?>(null)
        private set
    var lastSync by mutableStateOf(0L)
        private set
    /** True once the saved library has been read (or there was none). */
    var loaded by mutableStateOf(false)
        private set

    private var index: Map<String, Track> = emptyMap()
    fun track(key: String): Track? = index[key]

    private fun cacheName(a: ServerAccount) = "library_${a.id}.json"

    private fun loadLibrary(a: ServerAccount, sync: Boolean) {
        scope.launch {
            val cache = withContext(Dispatchers.Default) {
                files.read(cacheName(a))?.let { runCatching { json.decodeFromString(LibraryCache.serializer(), it) }.getOrNull() }
            }
            if (active?.id == a.id && cache != null) {
                putTracks(cache.tracks)
                favorites = cache.favorites
                playlists = cache.playlists
                lastSync = cache.lastSync
            }
            loaded = true
            sound.load()
            if (sync && active?.id == a.id) sync()
        }
    }

    private fun putTracks(list: List<Track>) {
        tracks = list
        index = list.associateBy { it.key }
    }

    fun remember(list: List<Track>) {
        val missing = list.filter { it.key !in index }
        if (missing.isNotEmpty()) index = index + missing.associateBy { it.key }
    }

    fun sync() {
        val a = active ?: return
        if (syncing) return
        syncing = true
        syncError = null
        scope.launch {
            try {
                var s = serverFor(a, client)
                val favs = HashSet<String>()
                val list = try {
                    s.fetchTracks(favs)
                } catch (e: Exception) {
                    // A Plex server reached at its home address from outside (or back): try its other addresses.
                    val moved = s.reconnect() ?: throw e
                    saveAccounts(accounts.map { if (it.id == moved.id) moved else it })
                    active = moved
                    s = serverFor(moved, client)
                    favs.clear()
                    s.fetchTracks(favs)
                }
                if (active?.id != a.id) return@launch
                val pls = runCatching { s.playlists() }.getOrDefault(playlists)
                putTracks(list)
                favorites = favs
                playlists = pls
                lastSync = nowSec()
                scope.launch { sound.refresh() }
                val cache = LibraryCache(list, favs, pls, lastSync)
                withContext(Dispatchers.Default) { files.write(cacheName(a), json.encodeToString(LibraryCache.serializer(), cache)) }
            } catch (e: Exception) {
                syncError = e.message ?: e.toString()
            } finally {
                syncing = false
            }
        }
    }

    fun isFavorite(t: Track) = t.id in favorites

    fun toggleFavorite(t: Track) {
        val s = server ?: return
        val fav = !isFavorite(t)
        favorites = if (fav) favorites + t.id else favorites - t.id
        scope.launch {
            runCatching { s.setFavorite(t.id, fav) }.onFailure {
                favorites = if (fav) favorites - t.id else favorites + t.id
                toast("Couldn't change the favorite: ${it.message}")
            }
        }
    }

    /** Hearts many songs at once (liked songs imported from another app); tells the server one at a time. */
    suspend fun markFavorites(ids: List<String>, progress: (Int) -> Unit): Int {
        val s = server ?: return 0
        val todo = ids.filter { it !in favorites }
        favorites = favorites + todo
        var fails = 0
        todo.forEachIndexed { i, id ->
            runCatching { s.setFavorite(id, true) }.onFailure { fails++ }
            progress(i + 1)
        }
        return fails
    }

    suspend fun playlistTracks(p: RemotePlaylist): List<Track> {
        val list = server?.playlistTracks(p.id).orEmpty()
        remember(list)
        return list
    }

    fun imageUrl(art: String?, size: Int = 400): String? = art?.let { if (it.startsWith("http")) it else server?.imageUrl(it, size) }

    // ---------- Settings ----------

    /** The song shown as a spinning record (true) or its square cover: tap the big one in the player to switch. */
    var discArt by mutableStateOf(prefs.getBoolean("np_disc", true))
        private set

    fun toggleDiscArt() {
        discArt = !discArt
        prefs.putBoolean("np_disc", discArt)
    }

    /** Streaming quality in kbps; 0 = original files. */
    var quality by mutableStateOf(prefs.getInt("quality", 0))
        private set
    var crossfade by mutableStateOf(prefs.getInt("crossfade", 0))
        private set
    var eq by mutableStateOf(readEq())
        private set
    var volume by mutableStateOf(prefs.getFloat("volume", 1f))
        private set
    var onlineLyrics by mutableStateOf(prefs.getBoolean("online_lyrics", true))
        private set

    private fun readEq() = EqSettings(
        enabled = prefs.getBoolean("eq_on", false),
        bands = prefs.getString("eq_bands", "").split(',').mapNotNull { it.toFloatOrNull() }.takeIf { it.size == 10 } ?: List(10) { 0f },
        preamp = prefs.getFloat("eq_preamp", 0f),
    )

    fun changeQuality(kbps: Int) { quality = kbps; prefs.putInt("quality", kbps) }
    fun changeCrossfade(s: Int) { crossfade = s; prefs.putInt("crossfade", s) }
    fun changeEq(e: EqSettings) {
        eq = e
        prefs.putBoolean("eq_on", e.enabled)
        prefs.putString("eq_bands", e.bands.joinToString(","))
        prefs.putFloat("eq_preamp", e.preamp)
        player.engine.setSound(e.toSound())
    }
    fun changeVolume(v: Float) { volume = v; prefs.putFloat("volume", v); player.engine.setVolume(v) }
    fun changeOnlineLyrics(on: Boolean) { onlineLyrics = on; prefs.putBoolean("online_lyrics", on) }

    /** The first-run setup was finished or skipped. */
    var setupDone by mutableStateOf(prefs.getBoolean("setup_done", false) || accounts.isNotEmpty())
        private set
    fun finishSetup() { setupDone = true; prefs.putBoolean("setup_done", true) }

    // ---------- Messages ----------

    var message by mutableStateOf<String?>(null)
    fun toast(m: String) { message = m }

    // ---------- Player ----------

    val player = PlayerController(this, engine)

    /** What songs sound like, from the PC (sonic radio, Sonic Adventure, sentence playlists). */
    val sound = SoundStore(this)

    init {
        engine.setVolume(volume)
        engine.setSound(eq.toSound())
        val a = active
        if (a != null) loadLibrary(a, sync = true) else loaded = true
    }
}

fun nowSec(): Long = kotlinx.datetime.Clock.System.now().epochSeconds
