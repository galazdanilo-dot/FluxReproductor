package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class GuideBorrowTest {
    private fun s(pid: Long, name: String, epg: String?) = Stream(playlistId = pid, kind = "live", streamId = name, name = name, logo = null,
        categoryId = "c", url = null, epgId = epg, num = 1, sortOrder = 0, ext = null, plot = null, rating = null, userAgent = null, gen = 0)

    private val xdgo = listOf(s(1, "TNT SPORTS PREMIUM CHILE *FHD", "tntpremium.cl"), s(1, "ESPN 4 AR *HD", "espn4.ar"),
        s(1, "CANAL 13 CL *HD", "canal13.cl"), s(1, "D.SPORTS 1 *FHD", null))

    @Test fun channelsWithoutGuideBorrowTheSameChannel() {
        val myUltra = listOf(s(3, "FCL• TNT SPORTS PREMIUM (HD) »3«", "1738dtv.cl"), s(3, "CL• CANAL 13 (HD) »4«", "742dtv.cl"),
            s(3, "CL• ESPN 4 (HD)", "762dtv.cl"), s(3, "FCL• DIRECTV SPORTS (HD) »1«", "dsports.cl"))
        val plan = GuideBorrow.plan(myUltra, emptySet(), listOf(Triple(1L, xdgo, setOf("tntpremium.cl", "espn4.ar", "canal13.cl"))))
        assertEquals(mapOf("1738dtv.cl" to (1L to "tntpremium.cl"), "742dtv.cl" to (1L to "canal13.cl")), plan)
        // ESPN 4 de Argentina no sirve para el de Chile; DSports de Xdgo no tiene id de guía
    }

    @Test fun channelsThatHaveTheirOwnGuideKeepIt() {
        val myUltra = listOf(s(3, "FCL• TNT SPORTS PREMIUM (HD) »3«", "1738dtv.cl"))
        assertEquals(emptyMap<String, Pair<Long, String>>(),
            GuideBorrow.plan(myUltra, setOf("1738dtv.cl"), listOf(Triple(1L, xdgo, setOf("tntpremium.cl")))))
    }

    @Test fun sourceChannelWithoutProgramsIsNotUsed() {
        val myUltra = listOf(s(3, "CL• CANAL 13 (HD) »4«", "742dtv.cl"))
        assertEquals(emptyMap<String, Pair<Long, String>>(), GuideBorrow.plan(myUltra, emptySet(), listOf(Triple(1L, xdgo, setOf("tntpremium.cl")))))
    }

    @Test fun listasGrandesTerminanRapido() {
        val dst = (1..2000).map { s(1, "FCL• CANAL $it (HD)", "d$it") }
        val src = (1..20000).map { s(2, "CANAL $it CHILE *FHD", "s$it") }
        val t0 = System.currentTimeMillis()
        val plan = GuideBorrow.plan(dst, emptySet(), listOf(Triple(2L, src, src.map { it.epgId!! }.toSet())))
        val ms = System.currentTimeMillis() - t0
        org.junit.Assert.assertTrue("tardó $ms ms", ms < 5000)
        assertEquals(2000, plan.size)
    }

    @Test fun otherVersionInTheSameListLendsToo() {
        val l = listOf(s(1, "ESPN 2 CL *HD", "espn2.cl"), s(1, "ESPN 2 CL *FHD", "vacio"))
        assertEquals(mapOf("vacio" to (1L to "espn2.cl")), GuideBorrow.plan(l, setOf("espn2.cl"), listOf(Triple(1L, l, setOf("espn2.cl")))))
    }

    @Test fun channelsWithoutGuideIdGetOne() {
        val l = listOf(s(3, "CL• CANAL 13 (HD) »4«", null), s(3, "ESPN 4 CL", null), s(3, "OTRO", null))
        assertEquals(mapOf("CL• CANAL 13 (HD) »4«" to (1L to "canal13.cl")),
            GuideBorrow.missingIds(l, listOf(Triple(1L, xdgo, setOf("tntpremium.cl", "espn4.ar", "canal13.cl")))))
        assertEquals("flux:1:canal13.cl", GuideBorrow.lentId(1L to "canal13.cl"))
    }

    @Test fun lentIdSurvivesTheListUpdate() {
        val lent = mapOf("a" to "flux:1:x")
        assertEquals("flux:1:x", GuideBorrow.keepLent(listOf(s(3, "a", null)), lent).single().epgId)
        assertEquals("propio", GuideBorrow.keepLent(listOf(s(3, "a", "propio")), lent).single().epgId)
    }

    @Test fun superscriptQualityIsTheSameChannel() {
        assertEquals(WebChannel.key("CANAL 13C"), WebChannel.key("CANAL 13Cᴴᴰ"))
    }
}
