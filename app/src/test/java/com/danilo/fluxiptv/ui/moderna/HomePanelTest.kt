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

    @Test fun justStartedStaysUntilTheScoreArrives() {
        // 25/12, onn: Bears vs Packers a las 15:00; a las 15:03 el marcador aún decía «por empezar» y salía el de las 16:00
        val started = m("Bears vs Packers", -3 * 60_000L); val later = m("Celtics vs Heat", hour)
        assertEquals(started, HomePanel.pick(emptyList(), listOf(later, started), now) { false })
        assertEquals(started, HomePanel.pick(listOf(started), listOf(later), now) { false })
        // si pasa media hora y nadie lo da en vivo, ya no se destaca
        assertEquals(later, HomePanel.pick(emptyList(), listOf(m("X", -31 * 60_000L), later), now) { false })
    }

    @Test fun askMoreOftenAroundKickoff() {
        fun g(state: String, startsIn: Long) = com.danilo.fluxiptv.data.Leagues.Game("1", listOf("A"), listOf("B"), now + startsIn, state, "", null, null)
        assertEquals(true, HomePanel.watchClosely(listOf(g("in", -hour)), now))
        assertEquals(true, HomePanel.watchClosely(listOf(g("pre", -5 * 60_000L)), now))
        assertEquals(true, HomePanel.watchClosely(listOf(g("pre", 5 * 60_000L)), now))
        assertEquals(false, HomePanel.watchClosely(listOf(g("pre", hour), g("post", -hour), g("pre", -2 * hour)), now))
    }

    @Test fun guideAloneDoesNotConfirmAMatch() {
        fun g(state: String) = com.danilo.fluxiptv.data.Leagues.Game("1", listOf("A"), listOf("B"), now, state, "", null, null)
        val guide = m("Morelia vs Venados", -hour)
        assertEquals(false, HomePanel.confirmed(guide, null))
        assertEquals(true, HomePanel.confirmed(guide, g("in")))
        assertEquals(true, HomePanel.confirmed(guide, g("pre")))
        assertEquals(false, HomePanel.confirmed(guide, g("post")))
        assertEquals(true, HomePanel.confirmed(guide.copy(isWeb = true), null))
    }

    @Test fun episodeFitsInTheCard() {
        assertEquals("T1 E2", HomePanel.shortEpisode("Temporada 1 · Episodio 2"))
        assertEquals("T1 E2 · El tren", HomePanel.shortEpisode("Temporada 1 · Episodio 2 · El tren"))
        assertEquals("2026", HomePanel.shortEpisode("2026"))
    }

    @Test fun timeLeft() {
        assertEquals("quedan 18 min", HomePanel.left(42 * 60_000L, hour))
        assertEquals("quedan 1 h 05 min", HomePanel.left(55 * 60_000L, 2 * hour))
        assertEquals("queda 1 min", HomePanel.left(hour - 20_000L, hour))
        assertNull(HomePanel.left(0, 0))
    }

    @Test fun sideShowsMyTeamOnlyIfItIsNotTheMatchAbove() {
        val a = m("Aston Villa – Leeds", hour); val mine = m("Real Madrid – Getafe", 24 * hour); val later = m("Real Madrid – Betis", 72 * hour)
        assertEquals(mine, HomePanel.side(listOf(mine, later), null, a))
        assertEquals(later, HomePanel.side(listOf(mine, later), null, mine))
        assertNull(HomePanel.side(listOf(mine), null, mine))
        // todavía sin canal: el próximo del calendario
        assertEquals(mine, HomePanel.side(emptyList(), mine, a))
        assertNull(HomePanel.side(emptyList(), mine, mine))
    }
}
