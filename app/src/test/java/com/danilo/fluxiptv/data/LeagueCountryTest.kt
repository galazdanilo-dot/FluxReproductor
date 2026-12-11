package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Las ligas que Flux no conoce llevan el país delante: «Apertura Playoffs Semifinals» no decía de dónde era (Motagua, 10/12) */
class LeagueCountryTest {
    @Test fun ligaNacionalLlevaElPais() {
        assertEquals("Honduras · Primera División", SportsBoard.leagueName("3929", "Primera División"))
        assertEquals("Costa Rica · Primera División", SportsBoard.leagueName("4005", "Primera División"))
        assertEquals("Arabia Saudita · Saudi Pro League", SportsBoard.leagueName("21231", "Saudi Pro League"))
    }

    @Test fun noRepiteElPaisSiYaEstaEnElNombre() {
        assertEquals("Liga Guatemala", SportsBoard.leagueName("3928", "Liga Guatemala"))
    }

    @Test fun torneoEntrePaisesSinPais() {
        assertEquals("Mundial Sub 17", SportsBoard.leagueName("5697", "Mundial Sub 17"))
        assertEquals("UEFA Conference League", SportsBoard.leagueName("20296", "UEFA Conference League"))
    }

    @Test fun usaElNombreDeLaCompeticionDeEspn() {
        val body = """{"events":[{"id":"1","uid":"s:600~l:3929~e:1","date":"2026-12-11T01:30Z",
          "season":{"slug":"apertura-playoffs---semifinals"},
          "competitions":[{"altGameNote":"Primera División, Semifinals - Ida","status":{"type":{"state":"in"}},
          "competitors":[{"homeAway":"home","team":{"displayName":"Motagua"}},{"homeAway":"away","team":{"displayName":"Marathón"}}]}]}]}"""
        val g = Leagues.parse(body).single()
        assertEquals("Honduras · Primera División", SportsBoard.leagueName(g.league, g.leagueSlug))
    }
}
