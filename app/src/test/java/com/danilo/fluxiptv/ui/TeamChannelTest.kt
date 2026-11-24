package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.ProgramHit
import org.junit.Assert.assertEquals
import org.junit.Test

class TeamChannelTest {
    private fun hit(pid: Long, name: String) = ProgramHit(
        Program(playlistId = pid, channelEpgId = "x", start = 0, stop = 1, title = "A vs B", desc = null, gen = 0),
        sStreamId = name, sName = name, sLogo = null, sNum = 0, sCategoryId = "c", sArchiveDays = 0,
    )

    @Test fun prefersActiveListEvenIfOtherScoresHigher() {
        val m = AgendaItem("A vs B", 0, 1, listOf(hit(2, "CL: ESPN FHD"), hit(1, "ESPN HD")), isMatch = true)
        assertEquals(1L, teamChannel(m, activeId = 1).program.playlistId)
    }

    @Test fun usesOtherListWhenActiveHasNone() {
        val m = AgendaItem("A vs B", 0, 1, listOf(hit(2, "ESPN HD"), hit(3, "CL: ESPN FHD")), isMatch = true)
        assertEquals("CL: ESPN FHD", teamChannel(m, activeId = 1).sName)
    }
}
