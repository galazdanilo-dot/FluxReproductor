package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamCacheTest {
    private val h = 3_600_000L
    private fun hit(pid: Long, sid: String, start: Long) = ProgramHit(
        Program(id = 0, playlistId = pid, channelEpgId = Agenda.WEB_EPG, start = start, stop = start + 2 * h, title = "Colo Colo vs La Serena", desc = "Liga", gen = 0),
        sStreamId = sid, sName = "FCL• TNT SPORTS PREMIUM (HD) »3«", sLogo = null, sNum = 238, sCategoryId = "c1", sArchiveDays = 0,
    )

    @Test fun roundTripKeepsMatchesAndChannels() {
        val t = 1000 * h
        val items = listOf(AgendaItem("Colo Colo vs La Serena", t, t + 2 * h, listOf(hit(1, "a", t), hit(2, "b", t)),
            isMatch = true, sport = Sport.FUTBOL, isEvent = false, isWeb = true))
        assertEquals(items, TeamCache.decode(TeamCache.encode(items)))
    }

    @Test fun brokenTextGivesNothing() {
        assertTrue(TeamCache.decode("no es json").isEmpty())
        assertTrue(TeamCache.decode("").isEmpty())
    }
}
