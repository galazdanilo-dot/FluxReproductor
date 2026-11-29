package com.danilo.fluxiptv.ui.moderna

import com.danilo.fluxiptv.data.Program
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveTvFillerTest {
    private val h = 3_600_000L
    private fun p(hours: Long) = Program(playlistId = 1, channelEpgId = "x", start = 0, stop = hours * h, title = "t", desc = null, gen = 0)

    @Test fun sevenHoursIsFiller() = assertTrue(LiveTv.isFiller(p(7)))
    @Test fun twoHoursIsNot() = assertFalse(LiveTv.isFiller(p(2)))
    @Test fun exactlySixIsNot() = assertFalse(LiveTv.isFiller(p(6)))
}
