package com.andy.jellywave.core

import com.russhwolf.settings.Settings
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlinx.io.readByteArray
import kotlinx.io.readString
import kotlinx.io.writeString

/** What each app (desktop, iPhone) provides to the shared code. */
interface Platform {
    /** "Windows", "macOS", "Linux" or "iOS". */
    val name: String
    val deviceName: String
    /** A folder for the library cache and the queue. */
    val dataDir: String
    /** Small saved values (sign-ins, settings). */
    val settings: Settings
    val stream: StreamProfile
    /** True on phones: one column, bottom bar. */
    val isPhone: Boolean
    fun openUrl(url: String)

    /** Lets you pick files (to import history from other apps). Empty when cancelled. */
    suspend fun pickFiles(): List<PickedFile> = emptyList()

    /** The files inside a .zip or .xlsx, or null where this app can't unzip (iPhone: unzip it in Files first). */
    fun unzip(bytes: ByteArray): List<PickedFile>? = null

    /** Shares a picture (phone: the share sheet) or saves and copies it (desktop). Returns a message to show, or null. */
    fun shareImage(png: ByteArray, name: String, text: String): String? = null
    /** Keeps the screen from going dark by itself (while on), or lets it time out as usual. */
    fun keepScreenOn(on: Boolean) {}
    /** Offers a file to save or send (the share sheet). Returns an error message, or null when it opened. */
    fun shareFile(bytes: ByteArray, name: String): String? = "Saving files isn't available here"

    /** Where the app's files go when there's no file system to write to (the browser), or null for [dataDir]. */
    val fileStore: FileStore? get() = null
    /** Whether covers are also kept on disk (the browser keeps them in its own cache instead). */
    val diskImageCache: Boolean get() = true

    /**
     * The Jellyfin server this app is served from (Sonicwave Web inside Jellyfin), with the sign-in Jellyfin's own
     * web page has in this browser if there is one, or null.
     */
    val hostServer: HostServer? get() = null

    /** Back to the Jellyfin page this app was opened from (see [hostServer]). */
    fun backToHost() {}
}

/** See [Platform.hostServer]: the server's address, and the token its web page signed in with (or null). */
class HostServer(val url: String, val token: String?)

/** Whole files by name, for a platform without a file system. */
interface FileStore {
    fun read(name: String): String?
    fun write(name: String, text: String)
    fun delete(name: String)
}

/** A picked file, or one found inside a .zip. */
class PickedFile(val name: String, val bytes: ByteArray)

/** Reading and writing whole files in [Platform.dataDir] (or the platform's [FileStore]). */
class DataFiles(private val dir: String, private val store: FileStore? = null) {
    fun read(name: String): String? = if (store != null) store.read(name) else runCatching {
        val p = Path(dir, name)
        if (!SystemFileSystem.exists(p)) null else SystemFileSystem.source(p).buffered().use { it.readString() }
    }.getOrNull()

    fun write(name: String, text: String) {
        if (store != null) return store.write(name, text)
        runCatching {
            SystemFileSystem.createDirectories(Path(dir))
            val tmp = Path(dir, "$name.tmp")
            SystemFileSystem.sink(tmp).buffered().use { it.writeString(text) }
            SystemFileSystem.atomicMove(tmp, Path(dir, name))
        }
    }

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun readBytes(name: String): ByteArray? = if (store != null) store.read(name)?.let { runCatching { kotlin.io.encoding.Base64.decode(it) }.getOrNull() } else runCatching {
        val p = Path(dir, name)
        if (!SystemFileSystem.exists(p)) null else SystemFileSystem.source(p).buffered().use { it.readByteArray() }
    }.getOrNull()

    @OptIn(kotlin.io.encoding.ExperimentalEncodingApi::class)
    fun writeBytes(name: String, bytes: ByteArray) {
        if (store != null) return store.write(name, kotlin.io.encoding.Base64.encode(bytes))
        runCatching {
            SystemFileSystem.createDirectories(Path(dir))
            val tmp = Path(dir, "$name.tmp")
            SystemFileSystem.sink(tmp).buffered().use { it.write(bytes) }
            SystemFileSystem.atomicMove(tmp, Path(dir, name))
        }
    }

    fun delete(name: String) {
        if (store != null) return store.delete(name)
        runCatching { SystemFileSystem.delete(Path(dir, name), mustExist = false) }
    }
}
