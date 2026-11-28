package com.andy.jellywave

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class AutoEqFormatTest {
    private val index = """
        # Index
        This is a list of all equalization profiles.

        - [Apple AirPods Pro](./crinacle/711%20in-ear/Apple%20AirPods%20Pro) by crinacle on 711
        - [1MORE Aero (ANC Off)](./HypetheSonics/GRAS%20RA0045%20in-ear/1MORE%20Aero%20(ANC%20Off)) by HypetheSonics on GRAS RA0045
        - [Sennheiser HD 600](./oratory1990/over-ear/Sennheiser%20HD%20600) by oratory1990
    """.trimIndent()

    @Test fun readsTheIndex() {
        val e = AutoEqFormat.parseIndex(index)
        assertEquals(3, e.size)
        assertEquals("1MORE Aero (ANC Off)", e[1].name)
        assertEquals("HypetheSonics on GRAS RA0045", e[1].source)
        assertEquals("HypetheSonics/GRAS%20RA0045%20in-ear/1MORE%20Aero%20(ANC%20Off)", e[1].path)
        assertEquals("oratory1990", e[2].source)
    }

    @Test fun buildsTheProfilePath() {
        val e = AutoEqFormat.parseIndex(index)[2]
        assertEquals("oratory1990/over-ear/Sennheiser%20HD%20600/Sennheiser%20HD%20600%20ParametricEQ.txt", AutoEqFormat.parametricPath(e))
    }

    private val parametric = """
        Preamp: -6.0 dB
        Filter 1: ON LSC Fc 105 Hz Gain 2.6 dB Q 0.70
        Filter 2: ON PK Fc 514 Hz Gain -4.4 dB Q 0.68
        Filter 3: ON PK Fc 8903 Hz Gain 6.0 dB Q 1.66
        Filter 4: OFF PK Fc 183 Hz Gain 2.0 dB Q 0.77
        Filter 5: ON HSC Fc 10000 Hz Gain -0.5 dB Q 0.70
    """.trimIndent()

    @Test fun readsParametricFilters() {
        val p = AutoEqFormat.parseParametric("AirPods Pro", "crinacle", parametric)
        assertNotNull(p)
        p!!
        assertEquals(-6.0f, p.preamp, 0.001f)
        assertEquals(4, p.filters.size) // the OFF filter is skipped
        assertEquals(AutoEqFormat.Filter("LSC", 105f, 2.6f, 0.70f), p.filters[0])
        assertEquals(AutoEqFormat.Filter("PK", 514f, -4.4f, 0.68f), p.filters[1])
        assertEquals("HSC", p.filters[3].type)
    }

    @Test fun roundTripsThroughSettings() {
        val p = AutoEqFormat.parseParametric("AirPods Pro", "crinacle on 711", parametric)!!
        val back = AutoEqFormat.decode(AutoEqFormat.encode(p))
        assertNotNull(back)
        back!!
        assertEquals(p.name, back.name)
        assertEquals(p.source, back.source)
        assertEquals(p.preamp, back.preamp, 0.01f)
        assertEquals(p.filters.size, back.filters.size)
        for (i in p.filters.indices) {
            assertEquals(p.filters[i].type, back.filters[i].type)
            assertEquals(p.filters[i].fc, back.filters[i].fc, 0.1f)
            assertEquals(p.filters[i].gain, back.filters[i].gain, 0.01f)
            assertEquals(p.filters[i].q, back.filters[i].q, 0.001f)
        }
    }

    @Test fun rejectsFilesWithoutFilters() {
        assertNull(AutoEqFormat.parseParametric("x", "y", "404: Not Found"))
        assertNull(AutoEqFormat.decode("garbage"))
    }
}
