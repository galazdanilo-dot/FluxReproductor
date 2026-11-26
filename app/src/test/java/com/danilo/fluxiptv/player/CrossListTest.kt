package com.danilo.fluxiptv.player

import com.danilo.fluxiptv.data.Stream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class CrossListTest {
    private fun s(id: String, name: String, pid: Long = 2) = Stream(playlistId = pid, kind = "live", streamId = id, name = name, logo = null,
        categoryId = "c", url = null, epgId = null, num = 1, sortOrder = 0, ext = null, plot = null, rating = null, userAgent = null, gen = 0)

    @Test fun findsSameChannelInOtherListWithItsTags() {
        val others = listOf(s("1", "FCL• TNT SPORTS PREMIUM (HD) »3«"), s("2", "FCL• TNT SPORTS (HD) »1«"), s("3", "FCL• CANAL 13 (HD) »1«"))
        assertEquals(listOf("1"), CrossList.pick("TNT SPORTS PREMIUM CHILE *FHD", others).map { it.streamId })
    }

    @Test fun skipsOtherCountries() {
        val others = listOf(s("ar", "ESPN 4 AR *HD"), s("cl", "ESPN 4 CL *FHD"), s("plain", "ESPN 4 HD"))
        assertEquals(listOf("cl", "plain"), CrossList.pick("ESPN 4 CL *HD", others).map { it.streamId })
    }

    @Test fun nothingWhenTheOtherListDoesNotHaveIt() =
        assertEquals(emptyList<Stream>(), CrossList.pick("DSPORTS 2 *HD", listOf(s("1", "ESPN 2 CL"))))

    @Test fun remembersListsAlreadyTriedForAWhile() {
        CrossList.markTried("TNT SPORTS PREMIUM CHILE *FHD", 1, now = 1_000)
        assertTrue(CrossList.wasTried("FCL• TNT SPORTS PREMIUM (HD) »3«", 1, now = 2_000))
        assertFalse(CrossList.wasTried("TNT SPORTS PREMIUM CHILE *HQ", 2, now = 2_000))
        assertFalse(CrossList.wasTried("TNT SPORTS PREMIUM CHILE *HQ", 1, now = 1_000 + 11 * 60_000L))
    }

    // nombres reales de My ultra y Xdgo (detalle de Montenegro vs Chile, 25/11)
    @Test fun directvSportsBetweenMyUltraAndXdgo() {
        val xdgo = listOf(s("a", "D Sports 1 Cl HD"), s("b", "D.SPORTS 1 *FHD"), s("c", "D.SPORTS 2 *FHD"))
        assertEquals(setOf("a", "b"), CrossList.pick("FCL• DIRECTV SPORTS (HD) »1«", xdgo).map { it.streamId }.toSet())
    }
}
