package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** «Tu equipo» sin partido hoy: el próximo de los calendarios (07/12/2026: Colo Colo juega el jueves la Copa Chile) */
class MyTeamNextTest {
    private val now = 1_796_700_000_000L
    private val day = 86_400_000L
    private fun g(id: String, home: String, away: String, start: Long, state: String = "pre") =
        Leagues.Game(id = id, home = listOf(home), away = listOf(away), start = start, state = state, detail = "", scoreHome = null, scoreAway = null)
    private val colo = MyTeam.parse("Colo Colo")

    @Test fun picksTheNextOneOfMyTeam() {
        val games = listOf(
            g("1", "Cobresal", "Colo Colo", now - day, state = "post"),
            g("2", "U de Chile", "Coquimbo", now + 3 * day),
            g("3", "Colo Colo", "O'Higgins", now + 3 * day),
            g("4", "Colo-Colo", "Palestino", now + 10 * day),
        )
        assertEquals("3", MyTeam.nextGame(games, colo, now)?.id)
    }

    /** «Chile» no es «U de Chile»: se usa la misma regla que el resto de «Mi equipo» */
    @Test fun sameRulesAsMyTeam() {
        assertNull(MyTeam.nextGame(listOf(g("2", "U de Chile", "Coquimbo", now + day)), MyTeam.parse("Chile"), now))
    }

    @Test fun nothingWhenNoTeamOrNoGame() {
        assertNull(MyTeam.nextGame(listOf(g("3", "Colo Colo", "O'Higgins", now + day)), emptyList(), now))
        assertNull(MyTeam.nextGame(listOf(g("1", "Cobresal", "Colo Colo", now - day, state = "post")), colo, now))
    }
}
