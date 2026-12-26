package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** La línea bajo el marcador de la tarjeta: «Finalizado», el minuto o «Entretiempo» (01/12/2026) */
class MatchStatusTest {
    private fun g(state: String, detail: String, status: String = "") =
        Leagues.Game("1", listOf("Holstein Kiel"), listOf("Cologne"), 0L, state, detail, "5", "2", statusName = status)

    @Test fun finishedSaysFinalizado() {
        assertEquals("Finalizado", MatchArt.statusLine(g("post", "F", "STATUS_FULL_TIME")))
        assertEquals("Finalizado (penales)", MatchArt.statusLine(g("post", "MF - Pens", "STATUS_FINAL_PEN")))
        assertEquals("Cancelado", MatchArt.statusLine(g("post", "Cancelado", "STATUS_CANCELED")))
    }

    @Test fun liveShowsMinute() {
        assertEquals("56'", MatchArt.statusLine(g("in", "56'", "STATUS_SECOND_HALF")))
        assertEquals("45'+2'", MatchArt.statusLine(g("in", "45'+2'", "STATUS_FIRST_HALF")))
    }

    @Test fun halftimeSaysEntretiempo() {
        assertEquals("Entretiempo", MatchArt.statusLine(g("in", "HT", "STATUS_HALFTIME")))
        // FotMob (partidos de la página) solo trae el texto corto
        assertEquals("Entretiempo", MatchArt.statusLine(g("in", "HT")))
        assertEquals("Entretiempo", MatchArt.statusLine(g("in", "Medio tiempo")))
    }

    @Test fun notStartedHasNoLine() {
        assertNull(MatchArt.statusLine(g("pre", "Scheduled", "STATUS_SCHEDULED")))
        assertNull(MatchArt.statusLine(g("in", "")))
    }

    @Test fun parseKeepsStatusName() {
        val body = """{"events":[{"id":"9","date":"2026-12-01T17:00Z","competitions":[{"status":{"type":{"state":"in","name":"STATUS_HALFTIME","shortDetail":"HT"}},
            "competitors":[{"homeAway":"home","score":"1","team":{"displayName":"Holstein Kiel"}},{"homeAway":"away","score":"0","team":{"displayName":"Cologne"}}]}]}]}"""
        assertEquals("STATUS_HALFTIME", Leagues.parse(body).single().statusName)
    }

    private fun live(detail: String, status: String, at: Long) =
        Leagues.Game("1", listOf("A"), listOf("B"), 0L, "in", detail, "1", "0", statusName = status, at = at)

    @Test fun minuteAdvancesBetweenRefreshes() {
        val at = 1_000_000_000L
        val m = 60_000L
        assertEquals("57'", MatchArt.statusLine(live("57'", "STATUS_SECOND_HALF", at), at + 30_000))
        assertEquals("59'", MatchArt.statusLine(live("57'", "STATUS_SECOND_HALF", at), at + 2 * m + 5_000))
        // no pasa del final de cada tiempo
        assertEquals("45'", MatchArt.statusLine(live("43'", "STATUS_FIRST_HALF", at), at + 6 * m))
        assertEquals("90'", MatchArt.statusLine(live("88'", "STATUS_SECOND_HALF", at), at + 6 * m))
        // el entretiempo y los descuentos que ya trae ESPN no se tocan
        assertEquals("Entretiempo", MatchArt.statusLine(live("HT", "STATUS_HALFTIME", at), at + 6 * m))
        assertEquals("45'+2'", MatchArt.statusLine(live("45'+2'", "STATUS_FIRST_HALF", at), at + 3 * m))
        // FotMob no dice el tiempo: hasta el 90'
        assertEquals("90'", MatchArt.statusLine(live("88'", "", at), at + 4 * m))
        assertEquals("30'", MatchArt.statusLine(live("28'", "", at), at + 2 * m))
        // sin hora de consulta, el minuto queda como vino
        assertEquals("57'", MatchArt.statusLine(live("57'", "STATUS_SECOND_HALF", 0L), at))
    }

    @Test fun liveGamesAreCachedShorter() {
        assertEquals(55_000L, Leagues.cacheAge(listOf(live("57'", "STATUS_SECOND_HALF", 1L))))
        assertEquals(5 * 60_000L, Leagues.cacheAge(listOf(g("post", "F", "STATUS_FULL_TIME"))))
    }

    @Test fun kickoffIsNoticedSoon() {
        val pre = g("pre", "", "STATUS_SCHEDULED"); val min = 60_000L
        assertEquals(5 * min, Leagues.cacheAge(listOf(pre), pre.start - min))
        assertEquals(55_000L, Leagues.cacheAge(listOf(pre), pre.start + min))
        // aplazado: no se pregunta cada rato toda la tarde
        assertEquals(5 * min, Leagues.cacheAge(listOf(pre), pre.start + 60 * min))
    }

    /** 26/12/2026: el marcador general iba 0-0 en el 15' cuando el de la liga ya decía 1-0 en el 17' */
    @Test fun leagueScoreboardIsAheadOfTheGeneralOne() {
        val base = live("15'", "STATUS_FIRST_HALF", 1L).copy(id = "1", scoreHome = "0", scoreAway = "0", homeLogo = "logo")
        val fresh = live("17'", "STATUS_FIRST_HALF", 2L).copy(id = "1", scoreHome = "1", scoreAway = "0", homeLogo = null)
        val r = Leagues.freshest(listOf(base), listOf(fresh)).single()
        assertEquals("17'", r.detail); assertEquals("1", r.scoreHome); assertEquals("logo", r.homeLogo); assertEquals(2L, r.at)
        // y nunca hacia atrás
        assertEquals(base, Leagues.freshest(listOf(base), listOf(fresh.copy(state = "pre", detail = ""))).single())
        assertEquals(listOf(base), Leagues.freshest(listOf(base), emptyList()))
    }
}
