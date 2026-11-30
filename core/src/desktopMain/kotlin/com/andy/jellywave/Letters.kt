package com.andy.jellywave

/** The letter index behind the A–Z scrubber. Plain Kotlin, so it's unit tested. */
object Letters {
    val ALL: List<Char> = listOf('#') + ('A'..'Z')

    /** The letter a name files under: its first letter (accents removed), or '#' for numbers and symbols. */
    fun of(name: String): Char {
        val c = name.trimStart().firstOrNull() ?: return '#'
        val plain = java.text.Normalizer.normalize(c.toString(), java.text.Normalizer.Form.NFD).firstOrNull()?.uppercaseChar() ?: return '#'
        return if (plain in 'A'..'Z') plain else '#'
    }

    /** Where each letter first appears in a sorted list. */
    fun <T> firstIndex(items: List<T>, name: (T) -> String): Map<Char, Int> {
        val m = HashMap<Char, Int>()
        items.forEachIndexed { i, t -> m.putIfAbsent(of(name(t)), i) }
        return m
    }

    /** The position for a letter, or for the next letter that has items (else the previous one). */
    fun nearest(first: Map<Char, Int>, c: Char): Int? {
        first[c]?.let { return it }
        val i = ALL.indexOf(c)
        for (j in i + 1 until ALL.size) first[ALL[j]]?.let { return it }
        for (j in i - 1 downTo 0) first[ALL[j]]?.let { return it }
        return null
    }
}
