package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class WebChannelCountryTest {
    @Test fun countryInName() {
        assertEquals("AR", WebChannel.countryOf("AR| ESPN 2 HD", ""))
        assertEquals("BR", WebChannel.countryOf("ESPN 4 BR *HD", ""))
        assertEquals("CL", WebChannel.countryOf("TNT SPORTS PREMIUM CHILE", ""))
        assertEquals("MX", WebChannel.countryOf("ESPN MX", ""))
        assertEquals("US", WebChannel.countryOf("US: FOX", ""))
        assertEquals("ES", WebChannel.countryOf("DAZN 1 ES", ""))
        assertEquals("CL", WebChannel.countryOf("CL• ESPN 2 »1«", ""))
    }

    @Test fun countryInCategory() {
        assertEquals("BR", WebChannel.countryOf("ESPN 4", "Brasil"))
        assertEquals("AR", WebChannel.countryOf("ESPN", "ARGENTINA"))
        assertEquals("MX", WebChannel.countryOf("TUDN", "MX | DEPORTES"))
    }

    @Test fun noCountry() {
        assertEquals(null, WebChannel.countryOf("ESPN 4", ""))
        assertEquals(null, WebChannel.countryOf("ESPN 4", "Deportes"))
        // «ES» dentro de una palabra no es España
        assertEquals(null, WebChannel.countryOf("ESPN EXTRA", "DEPORTES"))
    }

    @Test fun nameWinsOverCategory() =
        assertEquals("AR", WebChannel.countryOf("AR ESPN", "Brasil"))
}
