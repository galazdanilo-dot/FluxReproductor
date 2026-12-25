package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.SportsBoard
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** «EN DIRECTO» solo con el partido confirmado (25/12/2026, onn: «Morelia vs Venados» lo decía solo la guía) */
class LiveLabelTest {
    private val now = 1_000_000_000L
    private val onAir = AgendaItem("Morelia vs Venados", now - 3_600_000L, now + 3_600_000L, emptyList(), isMatch = true)
    private fun game(state: String) = Leagues.Game("1", listOf("Morelia"), listOf("Venados"), onAir.start, state, "", null, null)

    @Test fun guideAloneIsNotLive() = assertFalse(SportsBoard.liveNow(onAir, null, now))

    @Test fun theScoreServiceDecides() {
        assertTrue(SportsBoard.liveNow(onAir, game("in"), now))
        assertTrue(SportsBoard.liveNow(null, game("in"), now))
        assertFalse(SportsBoard.liveNow(onAir, game("post"), now))
        assertFalse(SportsBoard.liveNow(onAir.copy(isWeb = true), game("pre"), now))
    }

    @Test fun webAgendaAndEventChannelsCountWhileTheyAreOn() {
        assertTrue(SportsBoard.liveNow(onAir.copy(isWeb = true), null, now))
        assertTrue(SportsBoard.liveNow(onAir.copy(isEvent = true), null, now))
        assertFalse(SportsBoard.liveNow(onAir.copy(isWeb = true), null, onAir.stop))
        assertFalse(SportsBoard.liveNow(onAir.copy(isEvent = true), null, onAir.start - 1))
        assertFalse(SportsBoard.liveNow(null, null, now))
    }
}
