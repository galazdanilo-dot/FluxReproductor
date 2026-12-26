package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Páginas de liga y de equipo, con respuestas reales recortadas de ESPN y 365Scores (26/12/2026) */
class SportsPagesTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    @Test fun teamResultsKeepScoreLeagueAndIds() {
        val g = Leagues.parseSchedule(res("espn_team_results.json")).maxByOrNull { it.start }!!
        assertEquals("Deportivo La Coruña vs Real Madrid", g.title)
        assertEquals("0" to "3", g.scoreHome to g.scoreAway)
        assertEquals("90" to "86", g.homeId to g.awayId)
        assertEquals("740", g.league)
        assertTrue(g.done && g.awayLogo!!.startsWith("https://"))
    }

    @Test fun nextMatchesHaveNoScore() {
        val g = Leagues.parseSchedule(res("espn_team_next.json"))
        assertEquals(listOf("Real Madrid vs Getafe", "CE Europa vs Real Madrid"), g.map { it.title })
        assertNull(g.first().scoreHome)
        assertEquals("Copa del Rey", g[1].leagueSlug)
    }

    @Test fun theLeagueOfTheTeamIsNotACup() =
        assertEquals("esp.1", SportsPages.mainLeague(listOf(res("espn_team_results.json"), res("espn_team_next.json"))))

    @Test fun soccerTableIsSortedAndHasGroups() {
        val t = SportsPages.parseTables(res("espn_standings_arg1.json"), "soccer")
        assertEquals(listOf("Grupo A", "Grupo B"), t.map { it.name })
        assertEquals(listOf("PJ", "DG", "Pts"), t[0].head)
        assertEquals(t[0].rows.map { it.pos }.sorted(), t[0].rows.map { it.pos })
    }

    @Test fun aSingleTableNeedsNoName() {
        val t = SportsPages.parseTables(res("espn_standings_esp1.json"), "soccer").single()
        assertNull(t.name)
        assertEquals("Real Madrid", t.rows[1].team)
        assertEquals("86", t.rows[1].teamId)
        assertEquals("43", t.rows[1].cells.last())
    }

    @Test fun nbaTableShowsWinsAndLosses() {
        val t = SportsPages.parseTables(res("espn_standings_nba.json"), "basketball")
        assertEquals(listOf("G", "P", "%"), t[0].head)
        assertEquals((1..15).toList(), t[0].rows.map { it.pos })
    }

    @Test fun table365() {
        val t = SportsPages.parseTables365(res("s365_table.json")).single()
        assertEquals("Colo Colo", t.rows.first().team)
        assertEquals("65", t.rows.first().cells.last())
        assertTrue(t.rows.first().teamId!!.startsWith("365:"))
    }

    @Test fun rowsAroundTheTeam() {
        val rows = (1..20).map { SportsPages.TableRow(it, "$it", "E$it", null, listOf("0")) }
        fun around(p: Int) = SportsPages.around(rows, "$p", 5).map { it.pos }
        assertEquals(listOf(1, 2, 3, 4, 5), around(2))
        assertEquals(listOf(8, 9, 10, 11, 12), around(10))
        assertEquals(listOf(16, 17, 18, 19, 20), around(20))
        assertEquals(emptyList<Int>(), SportsPages.around(rows, "99", 5).map { it.pos })
    }

    @Test fun chileanResultsFrom365HaveTeamIds() {
        val g = Scores365.parse(res("s365_team_results.json")).first()
        assertEquals("365:8541", if (g.home.first() == "Universidad de Chile") g.homeId else g.awayId)
    }

    @Test fun liveAndNextGoFirstToLastAndResultsBackwards() {
        fun g(id: String, state: String, start: Long) = Leagues.Game(id, listOf("a$id"), listOf("b"), start * 60_000L, state, "", "1", "0")
        val (next, last) = SportsPages.split(listOf(g("1", "post", 10), g("2", "post", 20), g("4", "pre", 200), g("3", "in", 90), g("x", "pre", 5)), 100 * 60_000L, 5)
        // «x» quedó «por jugar» hace rato: se aplazó, no va en ninguna
        assertEquals(listOf("3", "4"), next.map { it.id })
        assertEquals(listOf("2", "1"), last.map { it.id })
    }

    @Test fun espnIdFromTheCrest() {
        assertEquals("soccer/all" to "2688", SportsPages.idOfCrest("https://a.espncdn.com/i/teamlogos/soccer/500/2688.png"))
        assertEquals("basketball/nba" to "cle", SportsPages.idOfCrest("https://a.espncdn.com/i/teamlogos/nba/500/cle.png"))
        assertNull(SportsPages.idOfCrest("https://otro/escudo.png"))
    }
}
