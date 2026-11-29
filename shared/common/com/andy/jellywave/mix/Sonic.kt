package com.andy.jellywave.mix

import kotlin.math.roundToInt
import kotlin.math.sqrt
import kotlin.random.Random

/*
 * What songs sound like, from the sound map your PC makes (CLAP2, see the PC's sound.py): every song is a point in
 * a space where songs that sound alike are close, and where a sentence ("dark rainy night drive") can be placed
 * too. Plain Kotlin, shared by the Android app and the desktop/iPhone apps.
 */

/**
 * The sound map: one point (256 numbers, kept as bytes with a scale) per Jellyfin song id, plus the points of a
 * few dozen descriptions ("chill", "sad", "metal"...) so moods and styles work without asking the PC.
 */
class SoundMap private constructor(
    val dim: Int,
    private val rows: HashMap<String, Int>,
    private val q: ByteArray,
    private val scales: FloatArray,
    /** Description name ("chill", "metal"...) -> its point. */
    val tags: Map<String, FloatArray>,
) {
    val size: Int get() = scales.size

    /** The row of a Jellyfin song id (32 hex digits), or -1. */
    fun row(id: String): Int = rows[id] ?: -1

    /** The row of a track key ("jf:<id>"), or -1 for songs that aren't on the map. */
    fun rowOfKey(key: String): Int = if (key.startsWith("jf:")) row(key.substring(3)) else -1

    /** How close a song is to a point (about -1..1; the points are unit length). */
    fun dot(row: Int, v: FloatArray): Float {
        var s = 0f
        val o = row * dim
        for (i in 0 until dim) s += q[o + i] * v[i]
        return s * scales[row]
    }

    /** How alike two songs sound (about -1..1). */
    fun sim(a: Int, b: Int): Float {
        var s = 0
        val oa = a * dim
        val ob = b * dim
        for (i in 0 until dim) s += q[oa + i] * q[ob + i]
        return s * scales[a] * scales[b]
    }

    fun vector(row: Int): FloatArray {
        val o = row * dim
        val sc = scales[row]
        return FloatArray(dim) { q[o + it] * sc }
    }

    private val tagZ = HashMap<String, FloatArray>()

    /**
     * How much each song (by row) fits a point, in standard deviations from the library's average: 0 is typical,
     * 1 clearly more than most, 2 one of the strongest. Comparing songs with each other this way works much
     * better than raw closeness, which differs a lot between descriptions.
     */
    fun zScores(v: FloatArray): FloatArray {
        val out = FloatArray(size)
        var sum = 0.0
        for (r in 0 until size) { val d = dot(r, v); out[r] = d; sum += d }
        val mean = sum / size.coerceAtLeast(1)
        var sq = 0.0
        for (r in 0 until size) { val d = out[r] - mean; sq += d * d }
        val sd = sqrt(sq / size.coerceAtLeast(1)).coerceAtLeast(1e-6)
        for (r in 0 until size) out[r] = ((out[r] - mean) / sd).toFloat()
        return out
    }

    /** [zScores] for a description, worked out once. */
    fun tagScores(name: String): FloatArray? = tags[name]?.let { v -> tagZ.getOrPut(name) { zScores(v) } }

    companion object {
        /** Reads the PC's vectors.bin ("JWS1"), or null if it isn't one. */
        fun parse(b: ByteArray): SoundMap? {
            if (b.size < 20 || b[0] != 'J'.code.toByte() || b[1] != 'W'.code.toByte() || b[2] != 'S'.code.toByte() || b[3] != '1'.code.toByte()) return null
            var p = 4
            fun i32(): Int { val v = (b[p].toInt() and 255) or ((b[p + 1].toInt() and 255) shl 8) or ((b[p + 2].toInt() and 255) shl 16) or ((b[p + 3].toInt() and 255) shl 24); p += 4; return v }
            fun i16(): Int { val v = (b[p].toInt() and 255) or ((b[p + 1].toInt() and 255) shl 8); p += 2; return v }
            fun f32(): Float = Float.fromBits(i32())
            val version = i32()
            val count = i32()
            val dim = i32()
            val tagCount = i32()
            if (version != 1 || count < 0 || dim !in 1..4096) return null
            val tags = LinkedHashMap<String, FloatArray>()
            repeat(tagCount) {
                val n = i16()
                val name = b.decodeToString(p, p + n)
                p += n
                tags[name] = FloatArray(dim) { f32() }
            }
            if (b.size < p + count.toLong() * (20 + dim)) return null
            val rows = HashMap<String, Int>(count * 2)
            val q = ByteArray(count * dim)
            val scales = FloatArray(count)
            val hex = "0123456789abcdef"
            for (r in 0 until count) {
                val sb = StringBuilder(32)
                for (k in 0 until 16) { val x = b[p + k].toInt() and 255; sb.append(hex[x shr 4]).append(hex[x and 15]) }
                p += 16
                rows[sb.toString()] = r
                scales[r] = f32()
                b.copyInto(q, r * dim, p, p + dim)
                p += dim
            }
            return SoundMap(dim, rows, q, scales, tags)
        }

        fun normalize(v: FloatArray): FloatArray {
            var s = 0f
            for (x in v) s += x * x
            val n = sqrt(s).coerceAtLeast(1e-9f)
            return FloatArray(v.size) { v[it] / n }
        }

        /** The average of several points, as a unit-length point. */
        fun average(vs: List<FloatArray>, weights: List<Float>? = null): FloatArray? {
            if (vs.isEmpty()) return null
            val out = FloatArray(vs[0].size)
            vs.forEachIndexed { i, v -> val w = weights?.getOrNull(i) ?: 1f; for (k in out.indices) out[k] += v[k] * w }
            return normalize(out)
        }
    }
}

/** Sonic radio, Sonic Adventure and smooth ordering, from the sound map. */
object Sonic {
    /**
     * Songs that sound like [seeds] (track keys; the last ones count most), best fits first but varied: no artist
     * twice in a row, at most two songs per artist in every ten, and ordered so each song flows into the next.
     * [avoid] are keys not to use (already queued, just played).
     */
    fun radio(map: SoundMap, songs: List<MixSong>, seeds: List<String>, avoid: Set<String>, size: Int, seed: Int): List<String> {
        val seedRows = seeds.map { map.rowOfKey(it) }.filter { it >= 0 }
        if (seedRows.isEmpty()) return emptyList()
        val weights = seedRows.indices.map { 1f + it.toFloat() / seedRows.size }
        val center = SoundMap.average(seedRows.map { map.vector(it) }, weights) ?: return emptyList()
        val skip = avoid + seeds
        val seedIds = songs.filter { it.key in seeds }.map { it.identity }.toSet()
        val r = Random(seed)
        // Other copies of the seeds (live versions, the compilation copy) don't count as "songs like it".
        val cands = distinctSongs(songs.filter { it.key !in skip && it.identity !in seedIds && !it.isTalk }).mapNotNull { s ->
            val row = map.rowOfKey(s.key)
            if (row < 0) null else Triple(s, row, map.dot(row, center) + r.nextFloat() * 0.015f)
        }.sortedByDescending { it.third }.take(size * 5)
        val picked = pickVaried(map, cands, size)
        val artist = picked.associate { it.first.key to norm(it.first.mainArtist) }
        return separate(flow(map, picked.map { it.first.key }, seeds.lastOrNull())) { artist[it] ?: it }
    }

    /**
     * Moves songs so the same artist never plays twice in a row (when there's anyone else to put between), keeping
     * the order otherwise.
     */
    fun separate(keys: List<String>, artistOf: (String) -> String): List<String> {
        val out = keys.toMutableList()
        for (i in 1 until out.size) {
            if (artistOf(out[i]) != artistOf(out[i - 1])) continue
            val j = (i + 1 until out.size).firstOrNull { artistOf(out[it]) != artistOf(out[i - 1]) } ?: continue
            out.add(i, out.removeAt(j))
        }
        return out
    }

    /**
     * Varied picks from scored candidates: each next song is the best fit that doesn't sound too much like the
     * ones already picked (so ten remixes of one song don't all come up), with the artist rules of [radio].
     */
    private fun pickVaried(map: SoundMap, cands: List<Triple<MixSong, Int, Float>>, size: Int): List<Triple<MixSong, Int, Float>> {
        val out = ArrayList<Triple<MixSong, Int, Float>>()
        val left = cands.toMutableList()
        val perArtist = HashMap<String, Int>()
        while (out.size < size && left.isNotEmpty()) {
            val lastArtist = out.lastOrNull()?.first?.let { norm(it.mainArtist) }
            var best = -1
            var bestScore = -1e9f
            for ((i, c) in left.withIndex()) {
                val a = norm(c.first.mainArtist)
                if (a == lastArtist && left.size > 1) continue
                if ((perArtist[a] ?: 0) >= 2 + out.size / 10) continue
                var near = 0f
                for (o in out.takeLast(12)) near = maxOf(near, map.sim(c.second, o.second))
                // Near-copies (the same song again, a live take, a radio edit) are pushed well down. Songs from one
                // album are usually 90-95% alike, so only closer than that counts.
                val s = c.third - 2f * (near - 0.97f).coerceAtLeast(0f) * 10f - 0.05f * near
                if (s > bestScore) { bestScore = s; best = i }
            }
            if (best < 0) break
            val c = left.removeAt(best)
            out += c
            val a = norm(c.first.mainArtist)
            perArtist[a] = (perArtist[a] ?: 0) + 1
        }
        return out
    }

    /**
     * A path from one song to another that changes a little at a time, like Plexamp's Sonic Adventure: each step
     * is the song closest to a point a bit further along the way, that also sounds like the step before.
     * Returns keys from [from] to [to] (both included), or an empty list if either isn't on the map.
     */
    fun adventure(map: SoundMap, songs: List<MixSong>, from: String, to: String, steps: Int? = null, avoid: Set<String> = emptySet()): List<String> {
        val ra = map.rowOfKey(from)
        val rb = map.rowOfKey(to)
        if (ra < 0 || rb < 0 || from == to) return emptyList()
        val a = map.vector(ra)
        val b = map.vector(rb)
        val gap = 1f - map.sim(ra, rb)
        val n = steps ?: (gap * 40).roundToInt().coerceIn(6, 24)
        // No other copies of the first and last song on the way, and no song twice.
        val ends = songs.filter { it.key == from || it.key == to }.map { it.identity }.toSet()
        val pool = distinctSongs(songs.filter { it.key != from && it.key != to && it.key !in avoid && it.identity !in ends && !it.isTalk })
            .mapNotNull { s -> map.rowOfKey(s.key).takeIf { it >= 0 }?.let { s to it } }
        val used = HashSet<String>()
        val out = arrayListOf(from)
        var prevRow = ra
        var prevArtist = norm(songs.firstOrNull { it.key == from }?.mainArtist ?: "")
        val endArtist = norm(songs.firstOrNull { it.key == to }?.mainArtist ?: "")
        for (i in 1 until n) {
            val t = i.toFloat() / n
            val target = SoundMap.normalize(FloatArray(a.size) { a[it] * (1 - t) + b[it] * t })
            var best: Pair<MixSong, Int>? = null
            var bestScore = -1e9f
            for (c in pool) {
                if (c.first.key in used) continue
                val artist = norm(c.first.mainArtist)
                var s = 0.75f * map.dot(c.second, target) + 0.25f * map.sim(c.second, prevRow)
                if (artist == prevArtist) s -= 0.06f
                if (artist == endArtist && i < n - 1) s -= 0.03f
                if (s > bestScore) { bestScore = s; best = c }
            }
            val pick = best ?: break
            used += pick.first.key
            out += pick.first.key
            prevRow = pick.second
            prevArtist = norm(pick.first.mainArtist)
        }
        out += to
        return out
    }

    /**
     * Orders songs so each flows into the next (the closest-sounding song next), starting near [after] if given.
     * Songs not on the map keep their place at the end.
     */
    fun flow(map: SoundMap, keys: List<String>, after: String? = null): List<String> {
        val on = keys.filter { map.rowOfKey(it) >= 0 }.toMutableList()
        val off = keys.filter { map.rowOfKey(it) < 0 }
        if (on.size < 3) return keys
        val out = ArrayList<String>()
        var cur = after?.let { map.rowOfKey(it) }?.takeIf { it >= 0 }
        if (cur == null) {
            out += on.removeAt(0)
            cur = map.rowOfKey(out[0])
        }
        while (on.isNotEmpty()) {
            val c = cur!!
            val i = on.indices.maxBy { map.sim(c, map.rowOfKey(on[it])) }
            val k = on.removeAt(i)
            out += k
            cur = map.rowOfKey(k)
        }
        return out + off
    }

    /** How alike two songs sound, 0..100 ("92% alike"), or null when either isn't on the map. */
    fun likeness(map: SoundMap, a: String, b: String): Int? {
        val ra = map.rowOfKey(a)
        val rb = map.rowOfKey(b)
        if (ra < 0 || rb < 0) return null
        return (map.sim(ra, rb).coerceIn(0f, 1f) * 100).roundToInt()
    }

}
