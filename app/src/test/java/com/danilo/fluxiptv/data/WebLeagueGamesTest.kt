package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Deportes no mostraba la Primera B: ESPN no la trae y la página sí («Campeonato Ascenso», 27/11) */
class WebLeagueGamesTest {
    private val t = 1_800_000_000_000L
    private fun m(h: String, a: String, c: String, s: Long = t) = WebAgenda.Match(h, a, c, s, listOf("TNT Sports Premium"))

    @Test fun ascensoVaALaFilaDePrimeraB() {
        val g = Leagues.webGames(listOf(m("Antofagasta", "Deportes Copiapó", "Campeonato Ascenso")), t - 1, t + 1, emptyList())
        assertEquals(1, g.size)
        assertEquals("Chile · Primera B (Ascenso)", SportsBoard.leagueName(g[0].league, g[0].leagueSlug))
        assertEquals("Antofagasta vs Deportes Copiapó", g[0].title)
    }

    @Test fun noRepiteLoQueEspnYaTrae() {
        val espn = Leagues.Game("1", listOf("Colo Colo"), listOf("La Serena"), t, "pre", "", null, null, league = "640")
        val g = Leagues.webGames(listOf(m("Colo Colo", "La Serena", "Liga de Primera Mercado Libre")), t - 1, t + 1, listOf(espn))
        assertEquals(0, g.size)
    }

    @Test fun competicionesDesconocidasYFueraDelDiaNo() {
        val g = Leagues.webGames(listOf(m("A Team", "B Team", "Liga de Ucrania"), m("Magallanes", "SM Arica", "Campeonato Ascenso", t + 86_400_000L)),
            t - 1, t + 1, emptyList())
        assertEquals(0, g.size)
    }
}
