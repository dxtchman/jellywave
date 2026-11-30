package com.andy.jellywave.dj

import com.andy.jellywave.Analysis
import com.andy.jellywave.Library
import com.andy.jellywave.Track
import kotlin.math.ln
import kotlin.random.Random

/**
 * Ready-made sets for the DJ Deck, one per style, from your own library: songs whose tempo has been measured, kept
 * within the style's tempo range (half and double time counted), no more than two per artist, favourites and songs
 * you play a lot more likely, and put in an order that builds: a warm-up, a build, the peak and a closer. Each style
 * comes with how it's usually mixed, and settings to match.
 */
object DjSets {
    class Style(
        val id: String,
        val name: String,
        val words: List<String>,
        val not: List<String>,
        val lo: Double,
        val hi: Double,
        /** How it's usually mixed (shown with the set). */
        val tip: String,
        /** Sharp crossfader (cuts) rather than smooth blends. */
        val sharp: Boolean,
        /** A good loop length for extending intros and outros, in beats. */
        val loop: Double,
    )

    val styles = listOf(
        Style("house", "House", listOf("house"), emptyList(), 118.0, 130.0,
            "Long blends: start the next track 16–32 beats before a phrase ends, swap the basses with the LOW knobs halfway, smooth crossfader.", false, 16.0),
        Style("techno", "Techno", listOf("techno"), emptyList(), 124.0, 140.0,
            "Layer for 32 beats or more; loop an intro to stretch the blend; keep only one track's LOW in at a time.", false, 32.0),
        Style("trance", "Trance", listOf("trance"), emptyList(), 128.0, 142.0,
            "Long 32–64 beat blends across breakdowns; ride the HI and the filter into the drop.", false, 32.0),
        Style("dubstep", "Dubstep", listOf("dubstep", "riddim", "brostep"), emptyList(), 135.0, 152.0,
            "Line drops up: start the next track 16 or 32 beats before your drop so both drop together, or cut on the 1 with a sharp crossfader. Keep the incoming LOW off until its drop.", true, 8.0),
        Style("dnb", "Drum & Bass", listOf("drum & bass", "drum and bass", "drum n bass", "drum'n'bass", "dnb", "jungle", "liquid funk"), emptyList(), 160.0, 180.0,
            "Quick 16-beat blends or double drops; use the filter to make room; beat jump straight to a drop.", false, 16.0),
        Style("bass", "Bass & Electro", listOf("electro", "future bass", "bass house", "big room", "edm", "moombahton"), listOf("drum", "jungle", "electronica"), 118.0, 152.0,
            "Short blends on phrase changes (8–16 beats); echo out with a short loop; sharp cuts into drops.", true, 8.0),
        Style("hiphop", "Hip-Hop", listOf("hip hop", "hip-hop", "rap", "r&b", "rnb"), emptyList(), 80.0, 106.0,
            "Cut on the 1: drop the next track on a downbeat with a sharp crossfader; put hot cues on the hooks and verses.", true, 4.0),
        Style("pop", "Pop & Dance", listOf("pop", "dance", "disco"), listOf("k-pop", "j-pop"), 100.0, 130.0,
            "Keep it short and clean: 8-beat blends at the end of a chorus, or cut on the 1.", false, 8.0),
    )

    class Pick(val track: Track, val bpm: Double, val energy: Float)
    class SetPlan(val style: Style, val picks: List<Pick>)

    private fun matches(s: Style, t: Track): Boolean {
        val g = t.genre.lowercase()
        if (g.isEmpty()) return false
        return s.words.any { g.contains(it) } && s.not.none { g.contains(it) }
    }

    /** The tempo folded into the style's range by halving or doubling, or null when it doesn't fit. */
    private fun fold(s: Style, bpm: Double): Double? {
        for (b in listOf(bpm, bpm * 2, bpm / 2)) if (b in s.lo..s.hi) return b
        return null
    }

    private fun candidates(s: Style): List<Pick> = Library.visible().mapNotNull { t ->
        if (t.durationMs !in 120_000..600_000 || !matches(s, t)) return@mapNotNull null
        val f = Analysis.get(t.key) ?: return@mapNotNull null
        val bpm = if (f.period > 0) 60_000.0 / f.period else f.bpm.toDouble()
        if (bpm <= 0) return@mapNotNull null
        Pick(t, fold(s, bpm) ?: return@mapNotNull null, f.energy)
    }

    /** How many songs each style has to choose from (styles with too few are left out). */
    fun available(): List<Pair<Style, Int>> = styles.map { it to candidates(it).size }.filter { it.second >= 8 }

    /** A set of about [size] songs for [s]; another [seed] gives another set. */
    fun build(s: Style, seed: Int, size: Int = 18): SetPlan {
        val rnd = Random(seed * 7919 + s.id.hashCode())
        val counts = Library.playCounts
        val all = candidates(s)
        if (all.isEmpty()) return SetPlan(s, emptyList())
        // The tempo most of these songs share (a 6 BPM window), so the set doesn't swing in tempo.
        val center = (s.lo.toInt()..s.hi.toInt()).maxByOrNull { c -> all.count { kotlin.math.abs(it.bpm - c) <= 3 } }!!.toDouble()
        val near = all.filter { kotlin.math.abs(it.bpm - center) <= 5 }.ifEmpty { all }
        val scored = near.map { p ->
            val fav = if (Library.isFavorite(p.track)) 0.6 else 0.0
            val plays = ln(1.0 + (counts[p.track.key] ?: 0)) * 0.15
            p to (rnd.nextDouble() + fav + plays)
        }.sortedByDescending { it.second }
        val perArtist = HashMap<String, Int>()
        val seen = HashSet<String>()
        val chosen = ArrayList<Pick>()
        for ((p, _) in scored) {
            val a = p.track.artist.lowercase().substringBefore(" feat").substringBefore(",").trim()
            if ((perArtist[a] ?: 0) >= 2) continue
            // The same song from another album or single only once.
            if (!seen.add(a + "|" + p.track.title.lowercase().substringBefore(" (").substringBefore(" [").trim())) continue
            perArtist[a] = (perArtist[a] ?: 0) + 1
            chosen += p
            if (chosen.size >= size) break
        }
        // Warm-up, build, peak, then a closer: by energy, with the tempo creeping up within each part.
        val byEnergy = chosen.sortedBy { it.energy }
        val n = byEnergy.size
        val warm = byEnergy.take((n * 0.3).toInt()).sortedBy { it.bpm }
        val build = byEnergy.drop(warm.size).take((n * 0.45).toInt()).sortedBy { it.bpm }
        val peak = byEnergy.drop(warm.size + build.size).sortedBy { it.energy }
        val closer = build.maxByOrNull { it.energy }
        val order = warm + build.filter { it !== closer } + peak + listOfNotNull(closer)
        return SetPlan(s, order)
    }
}
