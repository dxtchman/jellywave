package com.andy.jellywave

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.io.File
import java.net.URLDecoder
import java.util.Locale

/**
 * Reading AutoEQ's files (github.com/jaakkopasanen/AutoEq): its list of headphones, and each headphone's
 * correction as parametric filters. Plain Kotlin, so it's unit tested.
 */
object AutoEqFormat {
    /** One measured headphone: [path] is its folder under results/, as written in the index (URL-encoded). */
    data class Entry(val name: String, val source: String, val path: String)

    /** type: PK peaking, LSC low shelf, HSC high shelf. */
    data class Filter(val type: String, val fc: Float, val gain: Float, val q: Float)

    data class Profile(val name: String, val source: String, val preamp: Float, val filters: List<Filter>)

    private val indexLine = Regex("""^- \[(.+)]\(\./(.+)\) by (.+)$""")

    /** results/INDEX.md: "- [Name](./source/rig/Name%20Encoded) by source on rig" */
    fun parseIndex(text: String): List<Entry> = text.lineSequence().mapNotNull { line ->
        val m = indexLine.matchEntire(line.trim()) ?: return@mapNotNull null
        Entry(m.groupValues[1], m.groupValues[3], m.groupValues[2])
    }.toList()

    /** Where a headphone's parametric EQ file is, under the repository's results/ folder. */
    fun parametricPath(e: Entry): String {
        val folder = e.path.trimEnd('/')
        return "$folder/" + folder.substringAfterLast('/') + "%20ParametricEQ.txt"
    }

    private val preampLine = Regex("""^Preamp:\s*(-?[\d.]+)\s*dB""", RegexOption.IGNORE_CASE)
    private val filterLine = Regex(
        """^Filter\s*\d+:\s*ON\s+(PK|LSC|HSC|LS|HS)\s+Fc\s+([\d.]+)\s*Hz\s+Gain\s+(-?[\d.]+)\s*dB(?:\s+Q\s+([\d.]+))?""",
        RegexOption.IGNORE_CASE,
    )

    /** "Preamp: -6.0 dB" then "Filter 1: ON PK Fc 514 Hz Gain -4.4 dB Q 0.68" lines. Null if nothing usable. */
    fun parseParametric(name: String, source: String, text: String): Profile? {
        var preamp = 0f
        val filters = ArrayList<Filter>()
        for (raw in text.lineSequence()) {
            val line = raw.trim()
            preampLine.find(line)?.let { preamp = it.groupValues[1].toFloat() }
            val m = filterLine.find(line) ?: continue
            val type = when (m.groupValues[1].uppercase()) { "LS", "LSC" -> "LSC"; "HS", "HSC" -> "HSC"; else -> "PK" }
            val fc = m.groupValues[2].toFloat()
            val gain = m.groupValues[3].toFloat()
            val q = m.groupValues[4].toFloatOrNull() ?: 0.707f
            if (fc in 10f..24000f && q > 0f && gain in -30f..30f) filters += Filter(type, fc, gain, q)
        }
        if (filters.isEmpty()) return null
        return Profile(name, source, preamp.coerceIn(-30f, 0f), filters.take(MAX_FILTERS))
    }

    const val MAX_FILTERS = 16

    fun encode(p: Profile): String = buildString {
        append(p.name.replace('\t', ' ').replace('\n', ' ')).append('\t')
        append(p.source.replace('\t', ' ').replace('\n', ' ')).append('\t')
        append(String.format(Locale.ROOT, "%.2f", p.preamp)).append('\t')
        append(p.filters.joinToString(";") { String.format(Locale.ROOT, "%s,%.1f,%.2f,%.3f", it.type, it.fc, it.gain, it.q) })
    }

    fun decode(s: String): Profile? {
        val p = s.split('\t')
        if (p.size < 4) return null
        val filters = p[3].split(';').mapNotNull { f ->
            val v = f.split(',')
            if (v.size < 4) null else Filter(v[0], v[1].toFloatOrNull() ?: return@mapNotNull null, v[2].toFloatOrNull() ?: 0f, v[3].toFloatOrNull() ?: 0.707f)
        }
        if (filters.isEmpty()) return null
        return Profile(p[0], p[1], p[2].toFloatOrNull() ?: 0f, filters)
    }

    /** "Sennheiser HD%20600" -> "Sennheiser HD 600" (for showing a folder name). */
    fun decodePath(s: String): String = runCatching { URLDecoder.decode(s.replace("+", "%2B"), "UTF-8") }.getOrDefault(s)
}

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

    private fun get(url: String): String {
        val req = Request.Builder().url(url).header("User-Agent", "Jellywave").build()
        Jellyfin.http.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("HTTP ${r.code}")
            return r.body?.string() ?: throw IllegalStateException("empty response")
        }
    }
}
