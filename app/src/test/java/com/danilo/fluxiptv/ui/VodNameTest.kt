package com.danilo.fluxiptv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

/** Lo que se lee bajo un póster: el título, sin las marcas de la lista; el idioma va aparte */
class VodNameTest {
    private fun t(raw: String) = VodName.of(raw).let { it.title to it.lang }

    @Test fun listMarksAreRemoved() {
        assertEquals("Harry Potter" to null, t("Harry Potter [TRIAL AUDIO]"))
        assertEquals("Moana" to "Latino", t("Moana (LAT)"))
        assertEquals("Duna" to null, t("Duna (2021)"))
        assertEquals("Dune 2" to "Latino", t("LAT - Dune 2 (2024) 4K"))
        assertEquals("Dune 2" to "Subtitulada", t("Dune 2 [SUB] 1080p HEVC"))
        assertEquals("Avatar" to "Dual", t("Avatar 4K DUAL"))
    }

    @Test fun marksThatAreTheTitleStay() {
        assertEquals("1923" to null, t("1923"))
        assertEquals("1917" to null, t("1917 (2019)"))
        assertEquals("Blade Runner 2049" to null, t("Blade Runner 2049"))
        assertEquals("[REC]" to null, t("[REC]"))
        assertEquals("(500) Days of Summer" to null, t("(500) Days of Summer"))
        assertEquals("CAM" to null, t("CAM"))
        assertEquals("Mr. Robot" to null, t("Mr. Robot"))
        assertEquals("" to null, t(""))
    }

    // «en» dentro de un título en español no es el idioma
    @Test fun wordsOfTheTitleAreNotTheLanguage() {
        assertEquals("Emily en París" to null, t("Emily en París"))
        assertEquals("EMILY EN PARIS" to null, t("EMILY EN PARIS"))
        assertEquals("EN - Alien" .let { "Alien" to "Inglés" }, t("EN - Alien"))
        assertEquals(emptyList<String>(), CrossCatalog.versionTags("Emily en París"))
        assertEquals(listOf("Latino"), CrossCatalog.versionTags("LAT - Dune 2"))
    }
}
