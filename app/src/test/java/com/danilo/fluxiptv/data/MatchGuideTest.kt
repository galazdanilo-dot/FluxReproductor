package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Los partidos de la agenda como programación de los canales que no traen guía (ESPN Premium, TNT Sports) */
class MatchGuideTest {
    private val h = 3_600_000L
    private val t = 1_798_300_000_000L
    private fun m(a: String, b: String, start: Long, vararg ch: String, abroad: Map<String, List<String>> = emptyMap()) =
        WebAgenda.Match(a, b, "Liga", start, ch.toList(), abroad = abroad)
    private val index = MatchGuide.Index(listOf(
        m("Boca", "River", t + h, "ESPN Premium", abroad = mapOf("AR" to listOf("TNT Sports Premium"))),
        m("Colo Colo", "Cobresal", t - h, "TNT Sports Premium"),
        m("Vélez", "Lanús", t + 30 * h, "ESPN Premium"),
    ))

    @Test fun matchesOfTheChannelInTheWindow() {
        val p = index.programs("ESPN PREMIUM HD", "Deportes", t, t + 12 * h).single()
        assertEquals("Boca vs River", p.title)
        assertEquals("Liga", p.desc)
        assertEquals(t + h, p.start)
        assertEquals(t + h + WebAgenda.MATCH_LEN, p.stop)
    }

    @Test fun nowOnlyWhileItIsPlayed() {
        assertEquals("Colo Colo vs Cobresal", index.now("CL | TNT SPORTS PREMIUM FHD", "", t)?.title)
        assertNull(index.now("ESPN PREMIUM", "", t))
    }

    @Test fun eachCountryHasItsOwnMatches() {
        assertEquals("Boca vs River", index.programs("AR | TNT SPORTS PREMIUM", "", t, t + 12 * h).single().title)
        assertEquals("Boca vs River", index.programs("TNT SPORTS PREMIUM", "Argentina", t, t + 12 * h).single().title)
        // de un país que la agenda no cubre: nada, antes que un partido equivocado
        assertTrue(index.programs("PE | ESPN PREMIUM", "", t, t + 12 * h).isEmpty())
    }

    @Test fun otherChannelsHaveNothing() = assertTrue(index.programs("ESPN 2", "", t - 9 * h, t + 99 * h).isEmpty())

    @Test fun matchesThatOverlapDoNotCoverEachOther() {
        val i = MatchGuide.Index(listOf(m("A1", "B1", t, "TNT Sports 2"), m("C1", "D1", t, "TNT Sports 2"), m("E1", "F1", t + h, "TNT Sports 2")))
        val l = i.programs("TNT SPORTS 2", "", t, t + 12 * h)
        assertEquals(listOf("A1 vs B1 / C1 vs D1", "E1 vs F1"), l.map { it.title })
        assertEquals(l[1].start, l[0].stop)
    }
}
