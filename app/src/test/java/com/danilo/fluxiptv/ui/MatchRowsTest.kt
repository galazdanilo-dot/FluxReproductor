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

    /** Canal-evento «06/12 18:00 TNT SPORTS PREMIUM»: el botón decía «06 12» */
    @Test fun versionLabelIgnoresDates() {
        assertEquals("Ver", versionLabel("06/12 18:00 TNT SPORTS PREMIUM"))
        assertEquals("HD op2", versionLabel("D.SPORTS 1 *HD | op2"))
    }

    /** FHD antes que 4K (pesa menos y se corta menos), como channelScore */
    @Test fun fhdBefore4k() {
        val rows = channelRows(listOf(hit(10, "TNT SPORTS *4K"), hit(10, "TNT SPORTS *FHD"), hit(10, "TNT SPORTS *HD | op2")), activeId = 10, listOrder = emptyMap())
        assertEquals("TNT SPORTS *FHD", rows.single().second.single().first().sName)
    }
}
