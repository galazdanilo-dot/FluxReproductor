package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Títulos reales de la guía del 06/12/2026 (Tottenham–Arsenal, 13:30 en Chile) */
class MatchChannelsTest {
    private val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = java.util.TimeZone.getTimeZone("America/Santiago") }
    private fun t(h: String) = fmt.parse("2026-12-06 $h")!!.time
    private var n = 0
    private fun hit(at: String, ch: String, title: String, epg: String = "e$n", sid: String = "s${n}") = ProgramHit(
        Program(playlistId = 10, channelEpgId = epg, start = t(at), stop = t(at) + 2 * 3_600_000L, title = title, desc = null, gen = 0),
        sStreamId = sid.also { n++ }, sName = ch, sLogo = null, sNum = n, sCategoryId = "c", sArchiveDays = 0)

    private val spurs = Leagues.Game(id = "x", home = listOf("Tottenham Hotspur", "Tottenham"), away = listOf("Arsenal"), start = t("13:30"),
        state = "pre", detail = "", scoreHome = null, scoreAway = null)
    private val tnt = "Tottenham Hotspur vs. Arsenal, Fecha 14, Tottenham Hotspur Stadium"

    @Test fun pickFindsAllTottenhamChannels() {
        val hits = listOf(
            hit("13:00", "TNT *FHD", tnt),
            hit("13:20", "ESPN 2 CO *HD", tnt),
            hit("13:20", "DEP | Dazn 1 FHD (ES)", "DIRECTO Jornada 14: Tottenham - Arsenal T26/27 · Premier League"),
            hit("13:30", "SP | ARENA 1 PREMIUM", "Fudbal - Engleska liga: Tottenham - Arsenal"),
            hit("14:20", "ESPN SUR *FHD", "Tottenham vs. Arsenal"),
            hit("14:20", "ESPN AR *FHD", "Tottenham vs. Arsenal"),
            hit("14:20", "ESPN LATINOAMERICA *HD", "Tottenham vs. Arsenal"),
            hit("14:20", "SP | DAZN 1 ES *HD", "Premier League: Tottenham - Arsenal"),
        )
        val got = MatchChannels.pick(spurs, hits, emptyList())
        assertEquals(8, got.size)
        assertEquals(8, got.map { it.sStreamId }.distinct().size)
    }

    @Test fun pickDropsLateReplay() {
        val got = MatchChannels.pick(spurs, listOf(hit("21:00", "ESPN CO *HD", tnt)), emptyList())
        assertTrue(got.isEmpty())
    }

    @Test fun pickKeepsNearestPerChannel() {
        val hits = listOf(
            hit("13:00", "SP | ARENA 1 PREMIUM", "Fudbal - Klasici Premijer Lige: Tottenham - Arsenal 2015/16", sid = "arena"),
            hit("13:30", "SP | ARENA 1 PREMIUM", "Fudbal - Engleska liga: Tottenham - Arsenal", sid = "arena"),
        )
        val got = MatchChannels.pick(spurs, hits, emptyList())
        assertEquals(1, got.size)
        assertEquals(t("13:30"), got.single().program.start)
    }

    @Test fun pickNeedsBothTeams() {
        val got = MatchChannels.pick(spurs, listOf(hit("13:30", "ESPN 3 *HD", "Tottenham Hotspur vs. Chelsea")), emptyList())
        assertTrue(got.isEmpty())
    }

    @Test fun pickMatchesAbbreviatedNames() {
        val uc = Leagues.Game(id = "y", home = listOf("Universidad Católica", "U. Católica"), away = listOf("Universidad de Concepción"),
            start = t("12:00"), state = "pre", detail = "", scoreHome = null, scoreAway = null)
        val got = MatchChannels.pick(uc, listOf(hit("12:00", "TNT SPORTS CHILE", "U. Católica vs U. de Concepción")), emptyList())
        assertEquals(1, got.size)
    }

    @Test fun pickKeepsWebAndEvents() {
        val web = hit("13:30", "ESPN CHILE", "Tottenham vs Arsenal", epg = Agenda.WEB_EPG)
        val ev = hit("11:30", "EVENTOS 3", "Tottenham vs Arsenal", epg = Agenda.EVENT_EPG)
        val got = MatchChannels.pick(spurs, listOf(web), listOf(ev))
        assertEquals(setOf(web.sStreamId, ev.sStreamId), got.map { it.sStreamId }.toSet())
    }

    @Test fun pickSkipsReplayTitles() {
        val got = MatchChannels.pick(spurs, listOf(hit("13:40", "ESPN 4", "Tottenham vs. Arsenal (R)")), emptyList())
        assertFalse(got.any { it.sName == "ESPN 4" })
    }
}
