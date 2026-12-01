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
}
