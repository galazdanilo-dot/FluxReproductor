package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Deportes: fútbol chileno primero (todas sus ligas), después la Champions, después el resto */
class SportsOrderTest {
    private val order = listOf("640", "3909", "8312", "783", "5454", "787", "3922", "745", "630", "760", "775", "776", "740", "700", "46")
    private fun card(id: String, league: String) =
        SportsBoard.Card(Leagues.Game(id, listOf("A$id"), listOf("B$id"), 1_000L, "pre", "", null, null, league = league), null)

    @Test fun chileThenChampionsThenTheRest() {
        val cards = listOf(card("1", "3922"), card("2", "775"), card("3", "46"), card("4", "8312"), card("5", "640"),
            card("6", "365f:9"), card("7", "783"), card("8", "365b:6816"))
        val rows = SportsBoard.rows(cards, order, emptySet(), { false }, onlyMine = false)
        assertEquals(listOf("640", "8312", "365f:9", "775", "783", "3922", "46", "365b:6816"), rows.map { it.key })
    }

    @Test fun chileStaysFirstEvenWithAnOldSavedOrder() {
        val saved = listOf("775", "700", "640")
        val rows = SportsBoard.rows(listOf(card("1", "700"), card("2", "775"), card("3", "640")), saved, emptySet(), { false }, false)
        assertEquals(listOf("640", "775", "700"), rows.map { it.key })
    }
}
