package com.danilo.fluxiptv.ui.moderna

import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.VirtualCat
import org.junit.Assert.assertEquals
import org.junit.Test

class LiveTvColumnsTest {
    private fun p(start: Long, stop: Long, epg: String = "x") = Program(playlistId = 1, channelEpgId = epg, start = start, stop = stop, title = "p$start", desc = null, gen = 0)

    @Test fun laterSkipsTheCurrentOne() {
        val s = listOf(p(0, 100), p(100, 200), p(200, 300), p(300, 400))
        assertEquals(listOf(100L, 200L), LiveTv.later(s, s[0], 50, 2).map { it.start })
    }

    @Test fun laterWithoutCurrentStartsAfterNow() =
        assertEquals(listOf(100L), LiveTv.later(listOf(p(0, 40), p(100, 200)), null, 50, 3).map { it.start })

    @Test fun laterDropsRepeatedStarts() =
        assertEquals(listOf(100L, 200L), LiveTv.later(listOf(p(100, 200), p(100, 200), p(200, 300)), null, 50, 3).map { it.start })

    @Test fun countsAddTotalsWithoutHiddenCategories() {
        val c = LiveTv.counts(mapOf("10" to 5, "11" to 7, "12" to 9), hiddenByCat = mapOf("10" to 2), hiddenCats = setOf("12"), favorites = 4)
        assertEquals(3, c["10"]); assertEquals(7, c["11"]); assertEquals(10, c[VirtualCat.ALL]); assertEquals(4, c[VirtualCat.FAV])
    }
}
