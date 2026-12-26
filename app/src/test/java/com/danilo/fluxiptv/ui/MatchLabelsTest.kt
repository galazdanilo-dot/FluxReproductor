package com.danilo.fluxiptv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Ficha del partido: nombres de canal y botones de calidad */
class MatchLabelsTest {
    @Test fun knownInitialsStayInCapitals() {
        assertEquals("ESPN", channelName("ESPN FHD"))
        assertEquals("ESPN 2", channelName("ESPN 2 HD"))
        assertEquals("TNT Sports", channelName("TNT SPORTS HD"))
        assertEquals("La Red", channelName("LA RED HD"))
    }
    @Test fun versionWithoutQualityIsNormalAmongOthers() {
        assertEquals(listOf("FHD", "Normal"), versionLabels(listOf("ESPN FHD", "ESPN")))
        assertEquals(listOf("Ver"), versionLabels(listOf("ESPN")))
    }

    @Test fun listMarksAreCleaned() {
        assertEquals("ESPN", channelName("FCL• ESPN (HD) »2«"))
        assertEquals("HD op2", versionLabel("FCL• ESPN (HD) »2«"))
        assertEquals("HD", versionLabel("CANAL 13Cᴴᴰ"))
    }
}
