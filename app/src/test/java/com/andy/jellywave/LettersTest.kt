package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Test

class LettersTest {
    @Test fun filesNamesUnderTheirLetter() {
        assertEquals('A', Letters.of("alt-J"))
        assertEquals('E', Letters.of("Éric Prydz"))
        assertEquals('#', Letters.of("3 Libras"))
        assertEquals('#', Letters.of("!"))
        assertEquals('#', Letters.of(""))
    }

    @Test fun firstIndexAndNearest() {
        val names = listOf("#ImSippin", "3WW", "Alpha", "Apple", "Delta", "Zed")
        val first = Letters.firstIndex(names) { it }
        assertEquals(0, first['#'])
        assertEquals(2, first['A'])
        assertEquals(4, first['D'])
        // B has nothing, so it jumps to the next letter that does (D).
        assertEquals(4, Letters.nearest(first, 'B'))
        assertEquals(5, Letters.nearest(first, 'Z'))
        assertEquals(1, Letters.nearest(Letters.firstIndex(listOf("Mid", "Zed")) { it }, 'Z'))
        assertEquals(1, Letters.nearest(Letters.firstIndex(listOf("Bee", "Cat")) { it }, 'Y'))
    }
}
