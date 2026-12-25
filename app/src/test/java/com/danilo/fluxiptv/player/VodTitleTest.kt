package com.danilo.fluxiptv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Menú de películas y series: título sin repetir y de qué lista viene (25/12/2026) */
class VodTitleTest {
    private fun t(raw: String) = PlayerLook.vodTitle(raw)

    @Test fun episodeDoesNotRepeatTheSeries() = assertEquals(
        "Harry Potter" to "Temporada 1 · Episodio 1", t("Harry Potter · T1E1 Harry Potter - S01E01 - Episodio 1"))

    @Test fun episodeKeepsItsOwnName() {
        assertEquals("Lost" to "Temporada 2 · Episodio 13 · La estafa", t("Lost · T2E13 Lost - S02E13 - La estafa"))
        assertEquals("Lost" to "Temporada 2 · Episodio 13 · La estafa", t("Lost · T2E13 La estafa"))
    }

    @Test fun episodeWithoutName() {
        assertEquals("Lost" to "Temporada 1 · Episodio 4", t("Lost · T1E4"))
        assertEquals("Lost" to "Temporada 1 · Episodio 4", t("Lost · T1E4 Lost"))
        assertEquals("Lost" to "Temporada 1 · Episodio 4", t("Lost · T1E4 Capítulo 04"))
    }

    @Test fun movieYearGoesBelow() = assertEquals("Duna" to "2021", t("Duna (2021)"))

    @Test fun yearThatIsPartOfTheNameStays() {
        assertEquals("Blade Runner 2049" to null, t("Blade Runner 2049"))
        assertEquals("(2012)" to null, t("(2012)"))
    }

    @Test fun otherTitlesStayAsTheyAre() = assertEquals("Noticias · TVN 21:00" to null, t("Noticias · TVN 21:00"))

    @Test fun sourceOfAnEpisodeInTheCombinedList() {
        val lists = listOf("Uno" to "http://uno.example:80", "Dos" to "http://dos.example/", "Vacía" to "")
        assertEquals("Dos", PlayerLook.sourceByUrl("http://dos.example/series/u/p/9.mkv", lists))
        assertNull(PlayerLook.sourceByUrl("http://otro.example/series/u/p/9.mkv", lists))
        assertNull(PlayerLook.sourceByUrl(null, lists))
        // «uno.example» no es «uno.example.net»
        assertNull(PlayerLook.sourceByUrl("http://uno.example.net/x", listOf("Uno" to "http://uno.example")))
    }
}
