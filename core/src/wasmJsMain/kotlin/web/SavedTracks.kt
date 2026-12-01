package com.andy.jellywave.core

import com.andy.jellywave.Source
import com.andy.jellywave.Track

/**
 * The saved library read the fast way, for the web version (WebHost.readTracks). The usual way reads each song's line
 * through the browser's JSON a field at a time, and every field crossing from the browser into the app costs a little:
 * about three million crossings for 30,000 songs, seconds on a phone. Here the browser reads the whole file in one go
 * and hands over just two pieces of text (every value one after another, and where each one ends), which the app
 * splits up itself.
 *
 * It reads exactly what Track.fromJson reads. A file with anything unusual in it (not strict JSON, a number written as
 * text, an older version's single list) is left to the usual reader, which copes with all of that.
 */
internal fun readSavedTracks(path: String): List<Track>? {
    val n = jsPrepareTracks(java.io.Fs.textKey(java.io.File(path).absolutePath))
    if (n < 0) return null
    val data = jsTrackValues()
    val ends = jsTrackEnds()
    jsDropTracks()
    if (ends.length != n * FIELDS * 2) return null
    val sources = Source.entries.associateBy { it.name }
    val c = Cursor(data, ends)
    val out = ArrayList<Track>(n)
    repeat(n) {
        val key = c.next()
        val source = sources[c.next()]
        val title = c.next()
        val artist = c.next()
        val album = c.next()
        val albumKey = c.next()
        val albumArtist = c.next()
        val duration = c.next().toLong()
        val trackNo = c.next().toLong().toInt()
        val discNo = c.next().toLong().toInt()
        val year = c.next().toLong().toInt()
        val uri = c.next()
        val art = c.next()
        val notifArt = c.next()
        val folder = c.next()
        val filePath = c.next()
        val gain = c.next()
        val addedAt = c.next().toLong()
        val container = c.next()
        val genre = c.next()
        val genres = c.next()
        // Track.fromJson fails on an unknown source, and the usual reader then leaves that song out: so does this.
        if (source != null) {
            out += Track(
                key = key,
                source = source,
                title = title,
                artist = artist,
                album = album,
                albumKey = albumKey,
                albumArtist = albumArtist,
                durationMs = duration,
                trackNo = trackNo,
                discNo = discNo,
                year = year,
                uri = uri,
                art = art.ifEmpty { null },
                notifArt = notifArt.ifEmpty { null },
                folder = folder,
                path = filePath,
                gainDb = if (gain.isEmpty()) null else (gain.toDoubleOrNull() ?: return null).toFloat(),
                addedAt = addedAt,
                container = container,
                genre = genre,
                genres = genres,
            )
        }
    }
    return out
}

/** Values per song, in the order the browser hands them over (see [jsPrepareTracks]). */
private const val FIELDS = 21

/** Walks the values: each one's end is two characters of 15 bits in [ends]. */
private class Cursor(private val data: String, private val ends: String) {
    private var pos = 0
    private var e = 0
    fun next(): String {
        val end = (ends[e].code shl 15) or ends[e + 1].code
        e += 2
        val s = data.substring(pos, end)
        pos = end
        return s
    }
}

/**
 * The browser reads the saved file at [key] (one song per line, as Track.toJson writes it) and keeps every song's 21
 * values, one after another, plus where each ends: numbers as digits, missing text as "", no gain as "". Returns how
 * many songs, or -1 to leave the file to the usual reader (anything it might read differently).
 */
private fun jsPrepareTracks(key: String): Int = js(
    """(function (key) {
    var text = globalThis.swFiles ? globalThis.swFiles.get(key) : null;
    if (typeof text !== 'string') return -1;
    if (text.charCodeAt(0) === 91) return -1;
    var ORDER = ['k', 's', 't', 'a', 'al', 'ak', 'aa', 'd', 'n', 'dn', 'y', 'u', 'art', 'na', 'f', 'p', 'g', 'at', 'c', 'ge', 'gs'];
    var NUM = { d: 1, n: 1, dn: 1, y: 1, at: 1 };
    var has = Object.prototype.hasOwnProperty;
    var parts = [], ends = [], pos = 0, count = 0, rec = new Array(21);
    var lines = text.split('\n');
    for (var li = 0; li < lines.length; li++) {
        var line = lines[li];
        if (line.length && line.charCodeAt(line.length - 1) === 13) line = line.slice(0, -1);
        if (!line.trim()) continue;
        var o;
        try { o = JSON.parse(line); } catch (e) { return -1; }
        if (o === null || typeof o !== 'object' || Array.isArray(o)) return -1;
        if (typeof o.k !== 'string' || typeof o.s !== 'string') return -1;
        for (var fi = 0; fi < 21; fi++) {
            var f = ORDER[fi], v = has.call(o, f) ? o[f] : undefined, out;
            if (fi < 2) out = v;
            else if (f === 'g') {
                if (v === undefined) out = '';
                else if (typeof v === 'number' && isFinite(v)) out = String(v);
                else return -1;
            } else if (NUM[f]) {
                if (v === undefined || v === null) out = '0';
                else if (typeof v === 'number' && Number.isSafeInteger(v)) out = String(v);
                else return -1;
            } else {
                if (v === undefined || v === null) out = '';
                else if (typeof v === 'string') out = v;
                else return -1;
            }
            rec[fi] = out;
        }
        for (var r = 0; r < 21; r++) {
            parts.push(rec[r]);
            pos += rec[r].length;
            ends.push(String.fromCharCode((pos >>> 15) & 32767, pos & 32767));
        }
        count++;
    }
    globalThis.swTracks = { d: parts.join(''), e: ends.join('') };
    return count;
})(key)"""
)

private fun jsTrackValues(): String = js("globalThis.swTracks.d")
private fun jsTrackEnds(): String = js("globalThis.swTracks.e")
private fun jsDropTracks(): Unit = js("{ globalThis.swTracks = null; }")

/**
 * The server's sound measurements (analysis_server.json, see Analysis) read by the browser in one go and handed over as
 * compact lines (Analysis.parseServerCompact): through the browser's JSON a value at a time it took ~4 s on a phone at
 * every start. Null, to leave it to the usual reader, for anything it might read differently.
 */
internal fun compactAnalysis(path: String): String? = jsCompactAnalysis(java.io.Fs.textKey(java.io.File(path).absolutePath))

private fun jsCompactAnalysis(key: String): String? = js(
    """(function (key) {
    var text = globalThis.swFiles ? globalThis.swFiles.get(key) : null;
    if (typeof text !== 'string') return null;
    var o;
    try { o = JSON.parse(text); } catch (e) { return null; }
    if (o === null || typeof o !== 'object' || Array.isArray(o)) return null;
    var has = Object.prototype.hasOwnProperty;
    var isObj = function (v) { return v !== null && typeof v === 'object' && !Array.isArray(v); };
    var num = function (v) { return typeof v === 'number' && isFinite(v); };
    var plain = function (s) { return typeof s === 'string' && s.indexOf('\t') < 0 && s.indexOf('\n') < 0; };
    var opt = function (v) { return v === undefined || v === null ? '0' : (num(v) ? String(v) : null); };
    var ver = opt(o.version), bars = opt(o.bars);
    if (ver === null || bars === null) return null;
    var waves = (o.waves === undefined || o.waves === null) ? '' : o.waves;
    if (!plain(waves)) return null;
    if (!isObj(o.songs)) return null;
    var out = [ver + '\t' + bars + '\t' + waves];
    for (var id in o.songs) {
        if (!has.call(o.songs, id)) continue;
        var a = o.songs[id];
        if (!Array.isArray(a) || a.length < 4 || !plain(id)) return null;
        var row = 'S\t' + id;
        for (var i = 0; i < 4; i++) { if (!num(a[i])) return null; row += '\t' + a[i]; }
        if (a.length > 4) { if (!num(a[4])) return null; row += '\t' + a[4]; }
        out.push(row);
    }
    if (isObj(o.artists)) {
        for (var name in o.artists) {
            if (!has.call(o.artists, name)) continue;
            var n = opt(o.artists[name]);
            if (n === null || !plain(name)) return null;
            out.push('A\t' + name + '\t' + n);
        }
    }
    if (isObj(o.moved)) {
        for (var k in o.moved) {
            if (!has.call(o.moved, k)) continue;
            var to = o.moved[k];
            if (to === undefined || to === null) to = '';
            if (!plain(to) || !plain(k)) return null;
            out.push('M\t' + k + '\t' + to);
        }
    }
    return out.join('\n');
})(key)"""
)
