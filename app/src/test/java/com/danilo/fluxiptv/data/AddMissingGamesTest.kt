package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class AddMissingGamesTest {
    private val h = 3_600_000L
    private fun g(id: String, home: String, away: String, start: Long) =
        Leagues.Game(id, listOf(home), listOf(away), start, "pre", "", null, null)

    @Test fun cupMatchThatEspnLacksIsAdded() {
        val espn = listOf(g("e1", "Universidad de Chile", "Cobreloa", 10 * h))
        val chile = listOf(g("365:1", "Colo Colo", "O'Higgins", 18 * h))
        assertEquals(listOf("e1", "365:1"), Leagues.addMissing(espn, chile).map { it.id })
    }

    @Test fun matchEspnAlreadyHasIsNotRepeated() {
        val espn = listOf(g("e1", "Colo-Colo", "O'Higgins", 18 * h))
        val chile = listOf(g("365:1", "Colo Colo", "O'Higgins", 18 * h))
        assertEquals(listOf("e1"), Leagues.addMissing(espn, chile).map { it.id })
    }
}
