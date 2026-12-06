package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.ProgramHit
import org.junit.Assert.assertEquals
import org.junit.Test

class MatchRowsTest {
    private var n = 0
    private fun hit(pid: Long, name: String) = ProgramHit(
        Program(playlistId = pid, channelEpgId = "e$n", start = 0, stop = 1, title = "Tottenham vs. Arsenal", desc = null, gen = 0),
        sStreamId = "s${n++}", sName = name, sLogo = null, sNum = n, sCategoryId = "c", sArchiveDays = 0)

    @Test fun activeListFirst() {
        val rows = channelRows(listOf(hit(4, "TNT *HD"), hit(10, "ESPN SUR *FHD")), activeId = 10, listOrder = mapOf(4L to 0, 10L to 1))
        assertEquals(listOf(10L, 4L), rows.map { it.first })
    }

    @Test fun versionsGroupedBestFirst() {
        val rows = channelRows(listOf(hit(10, "TNT *LQ"), hit(10, "TNT *FHD"), hit(10, "TNT *HD")), activeId = 10, listOrder = emptyMap())
        val groups = rows.single().second
        assertEquals(1, groups.size)
        assertEquals("TNT *FHD", groups.single().first().sName)
    }

    @Test fun chileBeforeOthers() {
        val rows = channelRows(listOf(hit(10, "ESPN 2 CO *HD"), hit(10, "ESPN SUR *FHD")), activeId = 10, listOrder = emptyMap())
        assertEquals("ESPN SUR *FHD", rows.single().second.first().first().sName)
    }
}
