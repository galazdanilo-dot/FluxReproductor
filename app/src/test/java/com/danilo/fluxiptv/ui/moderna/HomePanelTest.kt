package com.danilo.fluxiptv.ui.moderna

import com.danilo.fluxiptv.data.AgendaItem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Panel neón del Inicio: saludo, partido destacado y «Sigue viendo» */
class HomePanelTest {
    private val hour = 3_600_000L
    private val now = 1_000 * hour
    private fun m(t: String, startsIn: Long) = AgendaItem(t, now + startsIn, now + startsIn + 2 * hour, emptyList(), isMatch = true)
    private val live: (AgendaItem) -> Boolean = { it.start <= now && it.stop > now }

    @Test fun greetingFollowsTheClock() {
        assertEquals("Buenas noches", HomePanel.greeting(4))
        assertEquals("Buenos días", HomePanel.greeting(6))
        assertEquals("Buenas tardes", HomePanel.greeting(12))
        assertEquals("Buenas tardes", HomePanel.greeting(19))
        assertEquals("Buenas noches", HomePanel.greeting(20))
    }

    @Test fun myTeamLiveGoesFirst() {
        val mine = m("Mío", -hour); val other = m("Otro", -hour)
        assertEquals(mine, HomePanel.pick(listOf(m("Mío después", 48 * hour), mine), listOf(other), now, live))
    }

    @Test fun myTeamSoonBeatsAnotherLiveMatch() {
        val mine = m("Mío", 3 * hour)
        assertEquals(mine, HomePanel.pick(listOf(mine), listOf(m("Otro", -hour)), now, live))
    }

    @Test fun liveTodayBeatsMyTeamInDays() {
        val other = m("Otro", -hour)
        assertEquals(other, HomePanel.pick(listOf(m("Mío", 72 * hour)), listOf(m("Más tarde", hour), other), now, live))
    }

    @Test fun nextOneWhenNothingIsLive() {
        val next = m("Próximo", hour)
        assertEquals(next, HomePanel.pick(emptyList(), listOf(m("Tarde", 5 * hour), next), now, live))
        assertEquals("Mío", HomePanel.pick(listOf(m("Mío", 72 * hour)), emptyList(), now, live)?.title)
        assertNull(HomePanel.pick(emptyList(), emptyList(), now, live))
    }

    @Test fun timeLeft() {
        assertEquals("quedan 18 min", HomePanel.left(42 * 60_000L, hour))
        assertEquals("quedan 1 h 05 min", HomePanel.left(55 * 60_000L, 2 * hour))
        assertEquals("queda 1 min", HomePanel.left(hour - 20_000L, hour))
        assertNull(HomePanel.left(0, 0))
    }
}
