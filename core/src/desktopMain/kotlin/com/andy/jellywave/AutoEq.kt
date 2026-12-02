package com.andy.jellywave

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File

// AutoEqFormat (reading AutoEQ files) is shared with the other apps: shared/common/.../AutoEqFormat.kt.

/**
 * Headphone correction from AutoEQ: pick your headphone model, and its measured correction (up to 16 filters)
 * runs before your own EQ, so it's flat and neutral before your taste goes on top. Remembered for each output
 * (each Bluetooth device, wired, USB), and switched automatically when that output connects.
 */
object AutoEq {
    private const val RAW = "https://raw.githubusercontent.com/jaakkopasanen/AutoEq/master/results/"
    private const val INDEX_MAX_AGE_MS = 14L * 24 * 3600 * 1000

    /** The correction for the output playing right now, or null. Read by the audio thread. */
    @Volatile var profile: AutoEqFormat.Profile? = null
        private set
    @Volatile var enabled = true
        private set

    private var index: List<AutoEqFormat.Entry>? = null

    private fun pref(route: String) = "autoeq_route_$route"

    /** Switches to the correction saved for this output (called whenever the output changes). */
    fun loadRoute(route: String) {
        val v = Settings.prefs.getString(pref(route), null)
        profile = v?.substringAfter('\n')?.let(AutoEqFormat::decode)
        enabled = v?.substringBefore('\n') != "off"
        Eq.version++
    }

    fun setEnabled(on: Boolean) {
        val p = profile ?: return
        enabled = on
        save(OutputRoute.key, p, on)
    }

    fun use(p: AutoEqFormat.Profile) {
        profile = p
        enabled = true
        save(OutputRoute.key, p, true)
    }

    fun remove() {
        profile = null
        Settings.prefs.edit().remove(pref(OutputRoute.key)).apply()
        Eq.version++
    }

    private fun save(route: String, p: AutoEqFormat.Profile, on: Boolean) {
        Settings.prefs.edit().putString(pref(route), (if (on) "on" else "off") + "\n" + AutoEqFormat.encode(p)).apply()
        Eq.version++
    }

    /** Every headphone AutoEQ has measured (about 9,000), kept on the phone for two weeks. */
    suspend fun headphones(): List<AutoEqFormat.Entry> = withContext(Dispatchers.IO) {
        index?.let { return@withContext it }
        val f = File(Library.app.filesDir, "autoeq_index.md")
        val fresh = f.exists() && System.currentTimeMillis() - f.lastModified() < INDEX_MAX_AGE_MS
        val text = if (fresh) f.readText() else {
            try {
                get(RAW + "INDEX.md").also { t -> runCatching { f.writeText(t) } }
            } catch (e: Exception) {
                // Offline: an old copy is better than nothing.
                if (f.exists()) f.readText() else throw e
            }
        }
        AutoEqFormat.parseIndex(text).also { index = it }
    }

    /** Downloads one headphone's correction. */
    suspend fun fetch(e: AutoEqFormat.Entry): AutoEqFormat.Profile = withContext(Dispatchers.IO) {
        val text = get(RAW + AutoEqFormat.parametricPath(e))
        AutoEqFormat.parseParametric(e.name, e.source, text) ?: throw IllegalStateException("no filters in this profile")
    }

    // await(): the web version doesn't make the page wait (the list of headphones is a big download).
    private suspend fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", "Sonicwave").build()
        Server.http.newCall(req).await().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
            return r.body?.string() ?: throw IllegalStateException("empty response")
        }
    }
}
