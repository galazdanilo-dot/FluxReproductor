package com.danilo.fluxiptv.ui.moderna

import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.VirtualCat
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class LiveTvTest {
    private val cats = listOf(Category(1, "live", "10", "Noticias", 0, 0), Category(1, "live", "11", "Deportes", 1, 0))
    private fun p(start: Long, stop: Long, t: String = "p$start") = Program(playlistId = 1, channelEpgId = "x", start = start, stop = stop, title = t, desc = null, gen = 0)

    @Test fun recentsFirstThenFavsThenAll() =
        assertEquals(listOf(VirtualCat.RECENT, VirtualCat.FAV, VirtualCat.ALL, "10", "11"),
            LiveTv.categories(hasRecents = true, cats).map { it.categoryId })

    @Test fun noRecentsRow() =
        assertEquals(listOf(VirtualCat.FAV, VirtualCat.ALL, "10", "11"),
            LiveTv.categories(hasRecents = false, cats).map { it.categoryId })

    @Test fun nowAndNextFromSchedule() {
        val s = listOf(p(0, 100), p(100, 200), p(200, 300))
        val (cur, next) = LiveTv.nowNext(s, null, 150)
        assertEquals(100L, cur?.start); assertEquals(200L, next?.start)
    }

    @Test fun nowFromNowPlayingWins() {
        val s = listOf(p(0, 100), p(100, 200))
        val (cur, next) = LiveTv.nowNext(s, p(0, 100, "ahora"), 50)
        assertEquals("ahora", cur?.title); assertEquals(100L, next?.start)
    }

    @Test fun nothingWhenNoGuide() {
        val (cur, next) = LiveTv.nowNext(emptyList(), null, 50)
        assertNull(cur); assertNull(next)
    }

    @Test fun progress() {
        assertEquals(0.5f, LiveTv.progress(p(0, 100), 50), 0.001f)
        assertEquals(1f, LiveTv.progress(p(0, 100), 500), 0.001f)
    }
}
