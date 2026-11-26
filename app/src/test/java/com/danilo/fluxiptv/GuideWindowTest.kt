package com.danilo.fluxiptv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class GuideWindowTest {
    private val h = 3_600_000L

    @Test fun tramoAlrededorDeLoVisible() {
        // desplazada 5 h 40 min: arma de 4 h 30 a 11 h 30 (en tramos de 30 min)
        assertEquals((4 * h + h / 2) to (11 * h + h / 2), GuideWindow.of(0, 340f))
    }

    @Test fun noCambiaDentroDelMismoTramo() =
        assertEquals(GuideWindow.of(0, 331f), GuideWindow.of(0, 359f))

    @Test fun alPrincipioNoSeVaANegativo() =
        assertEquals(-h to 6 * h, GuideWindow.of(0, -5f))
}
