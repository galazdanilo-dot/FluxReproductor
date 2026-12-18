package com.danilo.fluxiptv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/**
 * Canal-evento con la hora sola que la lista no borró (Xdgo 18/12/2026: «⚽ 2:00 PM | Real Ávila vs
 * Real Madrid | …», jugado el 17/12): si ESPN dice que esos equipos ya jugaron otro día, no es de hoy.
 */
class PlayedEventTest {
    private val cl = TimeZone.getTimeZone("America/Santiago")
    private fun at(y: Int, mo: Int, d: Int, h: Int, mi: Int = 0) = java.util.Calendar.getInstance(cl).apply {
        clear(); set(y, mo - 1, d, h, mi)
    }.timeInMillis

    private val today0 = at(2026, 12, 18, 0)
    private val now = at(2026, 12, 18, 13, 36)
    private val name = "⚽ 2:00 PM | Real Ávila vs Real Madrid | Spain Copa del Rey"
    private fun game(home: String, away: String, start: Long, state: String = "post") =
        Leagues.Game("1", listOf(home), listOf(away), start, state, "", "0", "3")

    @Test fun matchPlayedYesterdayIsNotToday() {
        val played = listOf(game("Real Ávila", "Real Madrid", at(2026, 12, 17, 17)))
        assertTrue(Agenda.playedEarlier(name, now, played, today0))
    }

    @Test fun teamsInEitherOrder() {
        val played = listOf(game("Real Madrid", "Real Ávila", at(2026, 12, 17, 17)))
        assertTrue(Agenda.playedEarlier(name, now, played, today0))
    }

    @Test fun otherMatchesDoNotCount() {
        val played = listOf(game("Real Madrid", "Barcelona", at(2026, 12, 17, 17)))
        assertFalse(Agenda.playedEarlier(name, now, played, today0))
    }

    @Test fun aGameTodayIsNotAnEarlierOne() {
        val played = listOf(game("Real Ávila", "Real Madrid", at(2026, 12, 18, 10)))
        assertFalse(Agenda.playedEarlier(name, now, played, today0))
    }

    // NBA 18/12/2026: Lakers y Timberwolves jugaron el 16/12 y vuelven a jugar hoy
    @Test fun rematchTodayKeepsTheChannel() {
        val games = listOf(
            game("Minnesota Timberwolves", "Los Angeles Lakers", at(2026, 12, 16, 23, 47)),
            game("Minnesota Timberwolves", "Los Angeles Lakers", at(2026, 12, 18, 22), state = "pre"),
        )
        assertFalse(Agenda.playedEarlier("20:00 ET · NBA · Timberwolves vs Lakers", now, games, today0))
    }

    @Test fun unfinishedEarlierGameDoesNotCount() {
        val games = listOf(game("Real Ávila", "Real Madrid", at(2026, 12, 17, 17), state = "in"))
        assertFalse(Agenda.playedEarlier(name, now, games, today0))
    }

    // 18/12/2026: se ocultaba «Murray State vs Indiana State» de hoy por calzar con otro partido de «State» e «Indiana»
    @Test fun sharedGenericWordsAreNotTheSameMatch() {
        val games = listOf(game("Ohio State", "Indiana", at(2026, 12, 17, 20)))
        assertFalse(Agenda.playedEarlier("18:00 ET · Murray State vs Indiana State", now, games, today0))
    }

    @Test fun shortNbaNamesStillMatch() {
        val games = listOf(game("Denver Nuggets", "Atlanta Hawks", at(2026, 12, 17, 23)))
        assertTrue(Agenda.playedEarlier("🏀 8:00 PM | Hawks vs Nuggets | Altitude Denver", now, games, today0))
    }
}
