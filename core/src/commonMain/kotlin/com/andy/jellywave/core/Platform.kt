package com.andy.jellywave.core

import com.russhwolf.settings.Settings
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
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
}

/** Reading and writing whole files in [Platform.dataDir]. */
class DataFiles(private val dir: String) {
    fun read(name: String): String? = runCatching {
        val p = Path(dir, name)
        if (!SystemFileSystem.exists(p)) null else SystemFileSystem.source(p).buffered().use { it.readString() }
    }.getOrNull()

    fun write(name: String, text: String) {
        runCatching {
            SystemFileSystem.createDirectories(Path(dir))
            val tmp = Path(dir, "$name.tmp")
            SystemFileSystem.sink(tmp).buffered().use { it.writeString(text) }
            SystemFileSystem.atomicMove(tmp, Path(dir, name))
        }
    }

    fun delete(name: String) {
        runCatching { SystemFileSystem.delete(Path(dir, name), mustExist = false) }
    }
}
