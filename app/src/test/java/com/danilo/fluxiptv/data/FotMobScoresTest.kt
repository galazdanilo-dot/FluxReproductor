package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FotMobScoresTest {
    private val json = """{"leagues":[
      {"name":"Primera B - Promotion Play-offs","ccode":"CHI","matches":[
        {"home":{"score":1,"name":"Magallanes"},"away":{"score":1,"name":"San Marcos"},
         "status":{"utcTime":"2026-11-28T21:00:00.000Z","finished":true,"started":true,"cancelled":false}},
        {"home":{"score":2,"name":"Cobreloa"},"away":{"score":0,"name":"Santiago Wanderers"},
         "status":{"utcTime":"2026-11-28T23:00:00.000Z","finished":false,"started":true,"cancelled":false,"liveTime":{"short":"67’"}}},
        {"home":{"name":"Rangers"},"away":{"name":"Deportes Copiapó"},
         "status":{"utcTime":"2026-11-29T20:00:00.000Z","finished":false,"started":false,"cancelled":false}}]},
      {"name":"Premier League","ccode":"ENG","matches":[
        {"home":{"score":3,"name":"Everton"},"away":{"score":0,"name":"Liverpool"},
         "status":{"utcTime":"2026-11-28T15:00:00.000Z","finished":true,"started":true}}]}]}"""
    private val t1800 = 1795899600000L // 2026-11-28 21:00 UTC

    @Test fun parse_onlyChileStartedMatches() {
        val l = FotMobScores.parse(json)
        assertEquals(listOf("Magallanes", "Cobreloa"), l.map { it.home })
        assertEquals(t1800, l[0].start)
    }

    private fun web(h: String, a: String, start: Long) =
        Leagues.Game("web:$h|$a|$start", listOf(h), listOf(a), start, "post", "", null, null)

    @Test fun apply_finishedGetsScore() {
        val g = FotMobScores.apply(listOf(web("Magallanes", "San Marcos", t1800)), FotMobScores.parse(json)).single()
        assertEquals("post", g.state)
        assertEquals("1", g.scoreHome); assertEquals("1", g.scoreAway)
    }

    @Test fun apply_liveGetsMinute() {
        val g = FotMobScores.apply(listOf(web("Cobreloa", "S. Wanderers", t1800 + 2 * 3_600_000L)), FotMobScores.parse(json)).single()
        assertEquals("in", g.state)
        assertEquals("2", g.scoreHome); assertEquals("0", g.scoreAway)
        assertEquals("67’", g.detail)
    }

    // la página escribe «SM Arica» y FotMob «San Marcos»: misma hora y un equipo igual basta
    @Test fun apply_sameTimeAndOneTeam() {
        val g = FotMobScores.apply(listOf(web("Magallanes", "SM Arica", t1800)), FotMobScores.parse(json)).single()
        assertEquals("1", g.scoreHome); assertEquals("1", g.scoreAway)
    }

    @Test fun apply_oneTeamButOtherTimeUntouched() {
        val g0 = web("Magallanes", "SM Arica", t1800 + 3_600_000L)
        assertEquals(g0, FotMobScores.apply(listOf(g0), FotMobScores.parse(json)).single())
    }

    @Test fun apply_otherMatchUntouched() {
        val g0 = web("Huachipato", "Everton", t1800)
        assertEquals(g0, FotMobScores.apply(listOf(g0), FotMobScores.parse(json)).single())
    }

    @Test fun apply_espnGameUntouched() {
        val g0 = Leagues.Game("401", listOf("Magallanes"), listOf("San Marcos"), t1800, "pre", "", null, null)
        assertEquals(g0, FotMobScores.apply(listOf(g0), FotMobScores.parse(json)).single())
    }
}
