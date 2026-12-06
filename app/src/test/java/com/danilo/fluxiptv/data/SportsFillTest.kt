package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test

class SportsFillTest {
    private val h = 3_600_000L
    private fun game(id: String, state: String = "pre") =
        Leagues.Game(id, listOf("Sacramento Kings", "Kings"), listOf("San Antonio Spurs", "Spurs"), 100 * h, state, "", null, null)
    private fun hit(pid: Long, sid: String) = ProgramHit(
        Program(playlistId = pid, channelEpgId = Agenda.EVENT_EPG, start = 100 * h, stop = 102 * h, title = "Kings vs Spurs", desc = null, gen = 0),
        sStreamId = sid, sName = "NBA 03: Kings vs Spurs", sLogo = null, sNum = 1, sCategoryId = "nba", sArchiveDays = 0,
    )

    @Test fun cardWithoutChannelGetsTheOnesFoundInOtherLists() {
        val g = game("1")
        val out = SportsBoard.fill(listOf(SportsBoard.Card(g, null)), mapOf("1" to listOf(hit(2, "a"), hit(3, "b"))))
        val item = out.single().item!!
        assertEquals(g.start, item.start)
        assertEquals(listOf("a", "b"), item.channels.map { it.sStreamId })
        assertEquals("Sacramento Kings vs San Antonio Spurs", item.title)
    }

    @Test fun cardsWithChannelOrNothingFoundStayTheSame() {
        val had = SportsBoard.Card(game("1"), AgendaItem("Kings vs Spurs", 100 * h, 102 * h, listOf(hit(1, "x")), isMatch = true))
        val none = SportsBoard.Card(game("2"), null)
        val out = SportsBoard.fill(listOf(had, none), mapOf("1" to listOf(hit(2, "a"))))
        assertSame(had, out[0])
        assertNull(out[1].item)
    }

    @Test fun searchTermIsTheShortTeamName() {
        assertEquals("Kings", SportsBoard.searchTerm(game("1")))
        // partido de la página: un solo nombre
        assertEquals("Colo-Colo", SportsBoard.searchTerm(Leagues.Game("w", listOf("Colo-Colo"), listOf("U. de Chile"), 0, "pre", "", null, null)))
        // nombre corto que es una sigla: mejor el largo
        assertEquals("Paris Saint-Germain", SportsBoard.searchTerm(Leagues.Game("p", listOf("Paris Saint-Germain", "PSG"), listOf("x"), 0, "pre", "", null, null)))
    }

    /** Al volver a Deportes salía «sin canal» hasta que la búsqueda terminaba de nuevo (o fallaba) */
    @Test fun foundChannelsAreRememberedAcrossSearches() {
        val memo = SportsBoard.ChannelMemo()
        memo.put(mapOf("1" to listOf(hit(2, "a")), "2" to emptyList()), mapOf("1" to 100 * h, "2" to 100 * h))
        // otra búsqueda que no encontró nada (o falló) no borra lo recordado
        memo.put(emptyMap(), emptyMap())
        assertEquals(listOf("a"), memo.get(now = 101 * h)["1"]?.map { it.sStreamId })
        assertNull(memo.get(now = 101 * h)["2"])
        // lo nuevo reemplaza a lo anterior
        memo.put(mapOf("1" to listOf(hit(3, "b"))), mapOf("1" to 100 * h))
        assertEquals(listOf("b"), memo.get(now = 101 * h)["1"]?.map { it.sStreamId })
        // un día después del partido se olvida
        assertNull(memo.get(now = 125 * h)["1"])
    }

    @Test fun mergeAddsChannelsToCardWithItem() {
        val had = SportsBoard.Card(game("1"), AgendaItem("Kings vs Spurs", 100 * h, 102 * h,
            listOf(hit(1, "a"), hit(1, "b"), hit(1, "c"), hit(1, "d")), isMatch = true))
        val found = listOf("a", "b", "c", "d", "e", "f", "g", "h").map { hit(1, it) }
        val out = SportsBoard.merge(listOf(had), mapOf("1" to found))
        assertEquals(listOf("a", "b", "c", "d", "e", "f", "g", "h"), out.single().item!!.channels.map { it.sStreamId })
    }

    @Test fun mergeCreatesItemWhenMissing() {
        val out = SportsBoard.merge(listOf(SportsBoard.Card(game("1"), null)), mapOf("1" to listOf(hit(2, "a"), hit(3, "b"))))
        assertEquals(listOf("a", "b"), out.single().item!!.channels.map { it.sStreamId })
    }

    @Test fun mergeLeavesCardsWithoutGame() {
        val solo = SportsBoard.Card(null, AgendaItem("Kings vs Spurs", 100 * h, 102 * h, listOf(hit(1, "x")), isMatch = true))
        assertSame(solo, SportsBoard.merge(listOf(solo), mapOf("1" to listOf(hit(2, "a")))).single())
    }

    /** Inicio, Deportes y la ficha no repiten la búsqueda de un partido buscado hace poco (aunque no tuviera canal) */
    @Test fun memoRemembersWhenSearched() {
        val m = SportsBoard.ChannelMemo()
        m.put(emptyMap(), mapOf("a" to 0L, "b" to 0L), now = 1_000L)
        org.junit.Assert.assertTrue(m.searchedWithin("a", 90_000L, now = 50_000L))
        org.junit.Assert.assertFalse(m.searchedWithin("a", 90_000L, now = 200_000L))
        org.junit.Assert.assertFalse(m.searchedWithin("c", 90_000L, now = 50_000L))
    }
}
