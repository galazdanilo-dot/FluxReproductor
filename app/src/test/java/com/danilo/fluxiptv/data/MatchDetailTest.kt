package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Respuestas reales recortadas: ESPN Chelsea–Liverpool (eng.1, 401879213) y 365Scores Concepción–U. de Chile (4650500) */
class MatchDetailTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()
    private val espn by lazy { MatchDetail.parseEspn(res("espn_summary_eng1.json"), "363", "364") }
    private val s365 by lazy { MatchDetail.parse365(res("s365_game.json"), res("s365_stats.json"), res("s365_table.json")) }

    @Test fun espnRecordsAndForm() {
        assertEquals("7-1-6", espn.home.record)
        assertEquals(listOf('G', 'P', 'P', 'P', 'G'), espn.home.form)
        assertEquals("7-4-3", espn.away.record)
        assertEquals(listOf('G', 'G', 'G', 'E', 'G'), espn.away.form)
    }

    @Test fun espnLineups() {
        assertEquals("4-2-3-1", espn.home.formation)
        assertEquals("4-2-3-1", espn.away.formation)
        assertEquals(11, espn.home.lineup.size)
        assertEquals(11, espn.away.lineup.size)
        assertEquals(MatchDetail.Player("1", "Emiliano Martínez", 'G'), espn.home.lineup.first())
    }

    @Test fun espnStats() {
        val pos = espn.stats.first { it.label == "Posesión" }
        assertEquals("53.9%", pos.home)
        assertTrue(pos.homeShare in 0.53f..0.55f)
        val shots = espn.stats.first { it.label == "Remates" }
        assertEquals("23", shots.home)
        assertEquals("9", shots.away)
    }

    @Test fun espnTable() {
        assertEquals("Arsenal", espn.table.first().team)
        assertEquals(30, espn.table.first().pts)
        assertTrue(espn.table.first { it.team == "Chelsea" }.highlight)
        assertTrue(espn.table.first { it.team == "Liverpool" }.highlight)
        assertEquals(20, espn.table.size)
    }

    @Test fun s365LineupsAndTable() {
        assertEquals("4-2-3-1", s365.home.formation)
        assertEquals("3-5-2", s365.away.formation)
        assertEquals(11, s365.home.lineup.size)
        assertEquals(MatchDetail.Player("25", "Nicolás Araya", 'G'), s365.home.lineup.first())
        val top = s365.table.first()
        assertEquals("Colo Colo", top.team)
        assertEquals(29, top.pj)
        assertEquals(65, top.pts)
        assertEquals(1, top.zone)
        assertTrue(s365.table.first { it.team == "Universidad de Chile" }.highlight)
        // la racha sale de la tabla (1 = ganó, 0 = empató, 2 = perdió)
        assertEquals(listOf('G', 'G', 'G', 'E', 'G'), s365.away.form)
    }

    @Test fun s365Stats() {
        val pos = s365.stats.first { it.label == "Posesión" }
        assertEquals("43%", pos.home)
        assertTrue(pos.homeShare in 0.42f..0.44f)
    }

    /** En vivo la ficha refresca el marcador con estos datos */
    @Test fun scoresAndClock() {
        assertEquals("3", espn.scoreHome); assertEquals("0", espn.scoreAway); assertEquals("F", espn.clock)
        assertEquals("1", s365.scoreHome); assertEquals("5", s365.scoreAway); assertEquals("Final", s365.clock)
    }

    @Test fun emptyJsonGivesNoTabs() {
        for (d in listOf(MatchDetail.parseEspn("{}", null, null), MatchDetail.parse365("{}", null, null))) {
            assertTrue(d.stats.isEmpty())
            assertTrue(d.table.isEmpty())
            assertTrue(d.home.lineup.isEmpty() && d.away.lineup.isEmpty())
        }
    }

    /** 365 en vivo: si un refresco no trae estadísticas o tabla, se queda lo de antes (la pestaña no desaparece) */
    @Test fun refreshKeepsWhatCameBefore() {
        val partial = s365.copy(stats = emptyList(), table = emptyList(),
            home = s365.home.copy(lineup = emptyList()), away = s365.away.copy(lineup = emptyList()), scoreHome = "2")
        val kept = MatchDetail.keep(s365, partial)
        assertEquals(s365.stats, kept.stats)
        assertEquals(s365.table, kept.table)
        assertEquals(s365.home.lineup, kept.home.lineup)
        assertEquals("2", kept.scoreHome)
        assertEquals(partial, MatchDetail.keep(null, partial))
    }

    @Test fun tabsInOrder() {
        assertEquals(listOf("Estadísticas", "Alineación", "Tabla"), MatchDetail.tabsOf(s365))
        assertEquals(listOf("Tabla"), MatchDetail.tabsOf(s365.copy(stats = emptyList(),
            home = s365.home.copy(lineup = emptyList()), away = s365.away.copy(lineup = emptyList()))))
    }

    private fun g(id: String, state: String, start: Long) = Leagues.Game(id = id, home = listOf("A"), away = listOf("B"), start = start,
        state = state, detail = "", scoreHome = null, scoreAway = null)

    /** Los partidos de la página (web:…) no tienen ficha en ESPN ni en 365 */
    @Test fun webGamesHaveNoSource() {
        assertEquals(false, MatchDetail.hasSource(g("web:Colo Colo|U. de Chile", "pre", 0)))
        assertEquals(true, MatchDetail.hasSource(g("401879213", "pre", 0)))
        assertEquals(true, MatchDetail.hasSource(g("365:4650500", "pre", 0)))
    }

    /** La ficha abierta se refresca desde poco antes del pitazo hasta el final (antes: solo si abría en vivo) */
    @Test fun refreshWindow() {
        val now = 1_000_000_000L
        assertEquals(true, MatchDetail.keepRefreshing(g("1", "in", now - 3_600_000L), now))
        assertEquals(true, MatchDetail.keepRefreshing(g("1", "pre", now + 5 * 60_000L), now))
        assertEquals(false, MatchDetail.keepRefreshing(g("1", "pre", now + 3 * 3_600_000L), now))
        assertEquals(false, MatchDetail.keepRefreshing(g("1", "post", now - 3_600_000L), now))
    }
}
