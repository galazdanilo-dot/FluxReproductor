package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FotMobScoresTest {
    private val t1800 = 1795899600000L // 2026-11-28 21:00 UTC
    private fun g(id: String, h: String, a: String, start: Long, state: String, sh: String?, sa: String?, detail: String = "") =
        Leagues.Game(id, listOf(h), listOf(a), start, state, detail, sh, sa)
    // los partidos de 365Scores ya empezados (el que no empezó no da marcador)
    private val scores = FotMobScores.fromGames(listOf(
        g("365:1", "Magallanes", "San Marcos", t1800, "post", "1", "1", "F"),
        g("365:2", "Cobreloa", "Santiago Wanderers", t1800 + 2 * 3_600_000L, "in", "2", "0", "67'"),
        g("365:3", "Rangers", "Deportes Copiapó", t1800 + 23 * 3_600_000L, "pre", null, null)))

    @Test fun fromGames_onlyStartedMatches() {
        assertEquals(listOf("Magallanes", "Cobreloa"), scores.map { it.home })
        assertEquals(t1800, scores[0].start)
    }

    private fun web(h: String, a: String, start: Long) =
        Leagues.Game("web:$h|$a|$start", listOf(h), listOf(a), start, "post", "", null, null)

    @Test fun apply_finishedGetsScore() {
        val g = FotMobScores.apply(listOf(web("Magallanes", "San Marcos", t1800)), scores).single()
        assertEquals("post", g.state)
        assertEquals("1", g.scoreHome); assertEquals("1", g.scoreAway)
    }

    @Test fun apply_liveGetsMinute() {
        val g = FotMobScores.apply(listOf(web("Cobreloa", "S. Wanderers", t1800 + 2 * 3_600_000L)), scores).single()
        assertEquals("in", g.state)
        assertEquals("2", g.scoreHome); assertEquals("0", g.scoreAway)
        assertEquals("67'", g.detail)
    }

    // la página escribe «SM Arica» y FotMob «San Marcos»: misma hora y un equipo igual basta
    @Test fun apply_sameTimeAndOneTeam() {
        val g = FotMobScores.apply(listOf(web("Magallanes", "SM Arica", t1800)), scores).single()
        assertEquals("1", g.scoreHome); assertEquals("1", g.scoreAway)
    }

    @Test fun apply_oneTeamButOtherTimeUntouched() {
        val g0 = web("Magallanes", "SM Arica", t1800 + 3_600_000L)
        assertEquals(g0, FotMobScores.apply(listOf(g0), scores).single())
    }

    @Test fun apply_otherMatchUntouched() {
        val g0 = web("Huachipato", "Everton", t1800)
        assertEquals(g0, FotMobScores.apply(listOf(g0), scores).single())
    }

    @Test fun apply_espnGameUntouched() {
        val g0 = Leagues.Game("401", listOf("Magallanes"), listOf("San Marcos"), t1800, "pre", "", null, null)
        assertEquals(g0, FotMobScores.apply(listOf(g0), scores).single())
    }
}
