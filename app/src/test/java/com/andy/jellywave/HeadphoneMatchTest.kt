package com.andy.jellywave

import com.andy.jellywave.ui.headphoneMatches
import com.andy.jellywave.ui.modelOf
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HeadphoneMatchTest {
    private val list = listOf(
        AutoEqFormat.Entry("Samsung Galaxy Buds3 Pro (ANC on)", "Rtings", "a"),
        AutoEqFormat.Entry("Samsung Galaxy Buds3 Pro", "DHRME", "b"),
        AutoEqFormat.Entry("Samsung Galaxy Buds2 Pro", "oratory1990", "c"),
        AutoEqFormat.Entry("Sony WH-1000XM5", "oratory1990", "d"),
    )

    @Test fun bluetoothNamesLoseTheirIds() {
        assertEquals("Galaxy Buds3 Pro", modelOf("Galaxy Buds3 Pro (BC9B)"))
        assertEquals("WH-1000XM5", modelOf("WH-1000XM5 [LE]"))
        assertEquals("Pixel Buds Pro", modelOf("Pixel Buds Pro LE"))
    }

    @Test fun findsTheModelWithoutTheBrand() {
        val m = headphoneMatches(list, modelOf("Galaxy Buds3 Pro (BC9B)"))
        assertEquals("Samsung Galaxy Buds3 Pro", m.first().name)
        assertTrue(m.none { it.name.contains("Buds2") })
    }

    @Test fun anOddExtraWordStillFindsSomething() {
        assertTrue(headphoneMatches(list, "Sony WH-1000XM5 Black").any { it.name == "Sony WH-1000XM5" })
    }
}
