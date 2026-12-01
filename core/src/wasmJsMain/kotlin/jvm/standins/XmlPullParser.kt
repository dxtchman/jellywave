package org.xmlpull.v1

import java.io.InputStream

/**
 * The browser's version of the PC app's XML pull parser (podcast feeds): a small reader of tags, attributes, text
 * and CDATA, with names as written ("itunes:image"), the way Android's parser gives them without namespaces.
 */
class XmlPullParser {
    private var s = ""
    private var i = 0
    private var curName = ""
    private var curText: String? = null
    private var attrs: Map<String, String> = emptyMap()
    private var pendingEnd: String? = null
    var eventType = START_DOCUMENT
        private set

    fun setFeature(name: String, on: Boolean) {}

    fun setInput(input: InputStream, encoding: String?) {
        s = input.readBytes().decodeToString()
        i = 0
        eventType = START_DOCUMENT
    }

    val name: String get() = if (eventType == START_TAG || eventType == END_TAG) curName else ""
    val text: String? get() = if (eventType == TEXT) curText else null

    fun getAttributeValue(ns: String?, attr: String): String? {
        if (eventType != START_TAG) return null
        attrs[attr]?.let { return it }
        return attrs.entries.firstOrNull { it.key.substringAfter(':') == attr }?.value
    }

    fun next(): Int {
        pendingEnd?.let { curName = it; pendingEnd = null; eventType = END_TAG; return eventType }
        while (i < s.length) {
            if (s[i] != '<') {
                val end = s.indexOf('<', i).let { if (it < 0) s.length else it }
                val raw = s.substring(i, end)
                i = end
                if (raw.isNotEmpty()) { curText = unescape(raw); eventType = TEXT; return eventType }
                continue
            }
            when {
                s.startsWith("<!--", i) -> { i = s.indexOf("-->", i).let { if (it < 0) s.length else it + 3 } }
                s.startsWith("<![CDATA[", i) -> {
                    val end = s.indexOf("]]>", i).let { if (it < 0) s.length else it }
                    curText = s.substring(i + 9, end)
                    i = (end + 3).coerceAtMost(s.length)
                    eventType = TEXT
                    return eventType
                }
                s.startsWith("<?", i) -> { i = s.indexOf("?>", i).let { if (it < 0) s.length else it + 2 } }
                s.startsWith("<!", i) -> { i = s.indexOf('>', i).let { if (it < 0) s.length else it + 1 } }
                s.startsWith("</", i) -> {
                    val end = s.indexOf('>', i).let { if (it < 0) s.length else it }
                    curName = s.substring(i + 2, end).trim()
                    i = (end + 1).coerceAtMost(s.length)
                    eventType = END_TAG
                    return eventType
                }
                else -> {
                    val end = tagEnd(i)
                    var body = s.substring(i + 1, end)
                    i = (end + 1).coerceAtMost(s.length)
                    val selfClosing = body.endsWith("/")
                    if (selfClosing) body = body.dropLast(1)
                    curName = body.trim().takeWhile { !it.isWhitespace() }
                    attrs = parseAttrs(body.trim().substring(curName.length))
                    if (selfClosing) pendingEnd = curName
                    eventType = START_TAG
                    return eventType
                }
            }
        }
        eventType = END_DOCUMENT
        return eventType
    }

    /** The '>' that ends a tag, skipping any inside quoted attribute values. */
    private fun tagEnd(from: Int): Int {
        var q = 0.toChar()
        var k = from + 1
        while (k < s.length) {
            val c = s[k]
            if (q != 0.toChar()) { if (c == q) q = 0.toChar() } else if (c == '"' || c == '\'') q = c else if (c == '>') return k
            k++
        }
        return s.length
    }

    private fun parseAttrs(t: String): Map<String, String> {
        val out = HashMap<String, String>()
        Regex("""([^\s=]+)\s*=\s*("([^"]*)"|'([^']*)')""").findAll(t).forEach { m ->
            out[m.groupValues[1]] = unescape(m.groupValues[3].ifEmpty { m.groupValues[4] })
        }
        return out
    }

    private fun unescape(x: String): String {
        if ('&' !in x) return x
        return Regex("&(#x[0-9a-fA-F]+|#[0-9]+|amp|lt|gt|quot|apos);").replace(x) { m ->
            when (val e = m.groupValues[1]) {
                "amp" -> "&"; "lt" -> "<"; "gt" -> ">"; "quot" -> "\""; "apos" -> "'"
                else -> {
                    val code = if (e.startsWith("#x")) e.substring(2).toIntOrNull(16) else e.substring(1).toIntOrNull()
                    code?.let { if (it < 0x10000) it.toChar().toString() else { val v = it - 0x10000; charArrayOf((0xD800 + (v shr 10)).toChar(), (0xDC00 + (v and 0x3FF)).toChar()).concatToString() } } ?: m.value
                }
            }
        }
    }

    fun nextText(): String {
        val sb = StringBuilder()
        while (next() == TEXT) sb.append(text)
        return sb.toString()
    }

    companion object {
        const val START_DOCUMENT = 0
        const val END_DOCUMENT = 1
        const val START_TAG = 2
        const val END_TAG = 3
        const val TEXT = 4
        const val FEATURE_PROCESS_NAMESPACES = "http://xmlpull.org/v1/doc/features.html#process-namespaces"
    }
}
