package org.xmlpull.v1

import java.io.InputStream
import javax.xml.stream.XMLInputFactory
import javax.xml.stream.XMLStreamConstants
import javax.xml.stream.XMLStreamReader

/** Desktop stand-in for Android's XML pull parser, on the JDK's StAX parser (podcast feeds). */
class XmlPullParser {
    private var r: XMLStreamReader? = null
    var eventType = START_DOCUMENT
        private set

    fun setFeature(name: String, on: Boolean) {}

    fun setInput(input: InputStream, encoding: String?) {
        val f = XMLInputFactory.newInstance().apply {
            setProperty(XMLInputFactory.IS_NAMESPACE_AWARE, false)
            setProperty(XMLInputFactory.SUPPORT_DTD, false)
            setProperty(XMLInputFactory.IS_COALESCING, true)
        }
        r = if (encoding != null) f.createXMLStreamReader(input, encoding) else f.createXMLStreamReader(input)
    }

    fun next(): Int {
        val rd = r ?: return END_DOCUMENT.also { eventType = it }
        while (rd.hasNext()) {
            val e = rd.next()
            eventType = when (e) {
                XMLStreamConstants.START_ELEMENT -> START_TAG
                XMLStreamConstants.END_ELEMENT -> END_TAG
                XMLStreamConstants.CHARACTERS, XMLStreamConstants.CDATA, XMLStreamConstants.SPACE -> TEXT
                XMLStreamConstants.END_DOCUMENT -> END_DOCUMENT
                else -> continue
            }
            return eventType
        }
        eventType = END_DOCUMENT
        return eventType
    }

    /** The element's name as written (with its prefix, like "itunes:image"), the way Android's parser gives it without namespaces. */
    val name: String get() = r?.let { rd ->
        if (rd.isStartElement || rd.isEndElement) rd.name.let { q -> if (q.prefix.isNullOrEmpty()) q.localPart else q.prefix + ":" + q.localPart } else ""
    } ?: ""
    val text: String? get() = r?.let { if (it.isCharacters) it.text else null }

    fun getAttributeValue(ns: String?, attr: String): String? {
        val rd = r ?: return null
        if (!rd.isStartElement) return null
        for (i in 0 until rd.attributeCount) {
            val q = rd.getAttributeName(i)
            val full = if (q.prefix.isNullOrEmpty()) q.localPart else q.prefix + ":" + q.localPart
            if (full == attr || q.localPart == attr) return rd.getAttributeValue(i)
        }
        return null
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
