package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AgendaMergeTest {
    private val h = 3_600_000L
    private fun hit(pid: Long, sid: String, start: Long, title: String) = ProgramHit(
        Program(playlistId = pid, channelEpgId = "x", start = start, stop = start + 2 * h, title = title, desc = null, gen = 0),
        sStreamId = sid, sName = "Canal $sid", sLogo = null, sNum = 0, sCategoryId = "c", sArchiveDays = 0,
    )
    private fun item(pid: Long, sid: String, start: Long, title: String, event: Boolean = false, web: Boolean = false) =
        AgendaItem(title, start, start + 2 * h, listOf(hit(pid, sid, start, title)), isMatch = true, isEvent = event, isWeb = web)

    @Test fun guideBlockAndPageKickoffAreOneMatchAtKickoff() {
        // Colo Colo vs La Serena: la guía de Xdplayer lo pone a las 19:10, la página a las 20:30 (pitazo)
        val t = 100 * h
        val kickoff = t + 80 * 60_000L
        val merged = Agenda.mergeLists(listOf(
            listOf(item(1, "a", kickoff, "Colo Colo vs La Serena", web = true)),
            listOf(item(2, "b", t, "Colo Colo vs La Serena")),
        ))
        assertEquals(1, merged.size)
        assertEquals(kickoff, merged[0].start)
        assertEquals(listOf(1L, 2L), merged[0].channels.map { it.program.playlistId })
    }

    @Test fun pageKickoffWinsEvenWhenGuideListComesFirst() {
        val t = 100 * h
        val kickoff = t + 80 * 60_000L
        val merged = Agenda.mergeLists(listOf(
            listOf(item(1, "a", t, "Colo Colo vs La Serena")),
            listOf(item(2, "b", kickoff, "Colo Colo vs La Serena", web = true)),
        ))
        assertEquals(1, merged.size)
        assertEquals(kickoff, merged[0].start)
        assertEquals(true, merged[0].isWeb)
    }

    @Test fun sameMatchInTwoListsIsOneItemWithBothChannels() {
        val t = 100 * h
        val merged = Agenda.mergeLists(listOf(
            listOf(item(1, "a", t, "Montenegro vs Chile")),
            listOf(item(2, "b", t + 10 * 60_000L, "Montenegro - Chile"), item(2, "c", t + 5 * h, "Colo Colo vs Cobreloa")),
        ))
        assertEquals(2, merged.size)
        assertEquals(listOf(1L to "a", 2L to "b"), merged[0].channels.map { it.program.playlistId to it.sStreamId })
        assertEquals("Montenegro vs Chile", merged[0].title)   // manda el título de la lista en uso
    }

    @Test fun matchOnlyInOtherListStays() {
        val t = 100 * h
        val merged = Agenda.mergeLists(listOf(emptyList(), listOf(item(3, "z", t, "República Dominicana vs Chile"))))
        assertEquals(1, merged.size)
        assertEquals(3L, merged[0].channels.single().program.playlistId)
    }

    @Test fun eventChannelsJoinWithWiderTimeWindow() {
        val t = 100 * h
        val merged = Agenda.mergeLists(listOf(
            listOf(item(1, "a", t, "Montenegro vs Chile")),
            listOf(item(2, "e", t - 2 * h, "Montenegro vs Chile", event = true)),
        ))
        assertEquals(1, merged.size)
    }

    @Test fun sameTeamsOtherDayAreDifferentMatches() {
        val t = 100 * h
        val merged = Agenda.mergeLists(listOf(listOf(item(1, "a", t, "Chile vs Peru")), listOf(item(2, "b", t + 48 * h, "Chile vs Peru"))))
        assertEquals(2, merged.size)
    }

    @Test fun inOneListPageKickoffWinsOverEarlierEventTime() {
        // en una misma lista: canal-evento «28/11 19:10 Colo Colo vs La Serena» y la página a las 20:30
        val t = 1000 * h
        val kickoff = t + 80 * 60_000L
        fun hit(epg: String, start: Long, sid: String) = ProgramHit(
            Program(playlistId = 1, channelEpgId = epg, start = start, stop = start + 3 * h, title = "Colo Colo vs La Serena", desc = null, gen = 0),
            sStreamId = sid, sName = "TNT SPORTS PREMIUM $sid", sLogo = null, sNum = 1, sCategoryId = "c", sArchiveDays = 0,
        )
        val items = Agenda.build(listOf(hit(Agenda.EVENT_EPG, t, "a"), hit(Agenda.WEB_EPG, kickoff, "b")), emptyMap(), emptySet())
        assertEquals(1, items.size)
        assertEquals(kickoff, items[0].start)
    }
}
