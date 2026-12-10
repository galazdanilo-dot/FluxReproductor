package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

/** Pestañas limpias: sin programas que no son eventos, F1 con la próxima carrera, NFL (10/12/2026) */
class SportTabsCleanTest {
    private fun item(title: String, sport: Sport) = SportsBoard.Card(null, AgendaItem(title, 0, 1, emptyList(), isMatch = true, sport = sport))

    @Test fun nflHasItsTab() {
        val g = SportsBoard.Card(Leagues.Game("x", listOf("A"), listOf("B"), 0, "pre", "", null, null, league = "28"), null)
        assertEquals(SportKind.NFL, SportsBoard.kindOf(g))
        assertEquals(SportKind.NFL, SportsBoard.kindOf(item("Chiefs vs Bills", Sport.AMERICANO)))
    }

    @Test fun guideShowsAreNotFights() {
        assertEquals(false, SportsBoard.fitsTab(item("UFC - The Walk", Sport.COMBATE), SportKind.UFC))
        assertEquals(true, SportsBoard.fitsTab(item("UFC 335: Oliveira vs Lopes", Sport.COMBATE), SportKind.UFC))
        // en fútbol «A - B» sigue siendo partido
        assertEquals(true, SportsBoard.fitsTab(item("Colo Colo - O'Higgins", Sport.FUTBOL), SportKind.FUTBOL))
    }

    @Test fun f1OnlyShowsRealRaces() {
        // la guía tiene programas de MotoGP y de Sky F1 con forma «A vs B»: en F1 solo lo de ESPN
        assertEquals(false, SportsBoard.fitsTab(item("Team Marquez vs Team Martin", Sport.MOTOR), SportKind.F1))
        val race = SportsBoard.Card(Leagues.Game("f1:2", listOf("GP Bahréin"), listOf("Carrera"), 0, "pre", "", null, null, league = "2030"), null)
        assertEquals(true, SportsBoard.fitsTab(race, SportKind.F1))
    }

    @Test fun sameNameBothSidesIsNotAMatch() {
        assertEquals(false, SportsBoard.fitsTab(item("Luke vs Luke", Sport.TENIS), SportKind.TENIS))
    }

    @Test fun gpNamedByCountryInSpanish() {
        assertEquals("Bahréin", Leagues.gpPlace("Gulf Air Bahrain Grand Prix", "Sakhir", "Bahréin"))
    }

    @Test fun nextRaceLine() {
        val qual = Leagues.Game("f1:1", listOf("GP Bahréin"), listOf("Clasificación"), 1_804_939_200_000, "pre", "", null, null, league = "2030")
        val race = Leagues.Game("f1:2", listOf("GP Bahréin"), listOf("Carrera"), 1_805_036_400_000, "pre", "", null, null, league = "2030")
        assertEquals("La próxima carrera es el GP Bahréin, el domingo 14/03 a las 12:00.",
            Leagues.nextRaceLine(listOf(qual, race), 1_797_000_000_000, TimeZone.getTimeZone("America/Santiago")))
        assertEquals(null, Leagues.nextRaceLine(listOf(qual), 1_797_000_000_000, TimeZone.getTimeZone("America/Santiago")))
    }
}
