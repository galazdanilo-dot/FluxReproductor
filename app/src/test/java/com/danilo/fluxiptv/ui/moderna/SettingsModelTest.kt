package com.danilo.fluxiptv.ui.moderna

import org.junit.Assert.assertEquals
import org.junit.Test

class SettingsModelTest {
    @Test fun sectionsInOrder() = assertEquals(
        listOf("Perfiles", "Listas", "Guía de TV", "Inicio", "TV en directo", "Deportes", "Reproductor", "Grabaciones",
            "Rendimiento y almacenamiento", "Información"),
        SettingsModel.sections.map { it.second },
    )

    @Test fun labelOfCurrentOption() {
        val opts = listOf(6 to "6 h", 12 to "12 h")
        assertEquals("12 h", SettingsModel.label(opts, 12))
        assertEquals("", SettingsModel.label(opts, 99))
    }

    @Test fun sizes() {
        assertEquals("0 MB", SettingsModel.size(0))
        assertEquals("12 MB", SettingsModel.size(12L * 1024 * 1024 + 300))
        assertEquals("1,5 GB", SettingsModel.size(1536L * 1024 * 1024))
    }

    @Test fun onOff() {
        assertEquals("Activado", SettingsModel.onOff(true))
        assertEquals("Desactivado", SettingsModel.onOff(false))
    }

    @Test fun shiftLabels() {
        assertEquals("Sin cambio", SettingsModel.shift(0))
        assertEquals("+2 h", SettingsModel.shift(2))
        assertEquals("-3 h", SettingsModel.shift(-3))
    }
}
