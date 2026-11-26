package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class EpgClockTest {
    private val m = 60_000L

    @Test fun guideOnTimeOrWithPreShowsNeedsNothing() {
        assertNull(EpgClock.suggest(listOf(0, -15 * m, -30 * m, -10 * m, 5 * m), 0))
        assertNull(EpgClock.suggest(listOf(-80 * m, -15 * m, 0), 0))   // Colo Colo 19:10 en la guía, 20:30 el pitazo
    }

    @Test fun guideThreeHoursLateIsMovedBack() =
        assertEquals(-180, EpgClock.suggest(listOf(180 * m, 165 * m, 180 * m, 150 * m), 0))

    @Test fun guideFourHoursEarlyIsMovedForward() =
        assertEquals(240, EpgClock.suggest(listOf(-240 * m, -255 * m, -240 * m), 0))

    @Test fun alreadyCorrectedListAddsToItsShift() =
        assertEquals(-240, EpgClock.suggest(listOf(60 * m, 60 * m, 45 * m), -180))

    @Test fun mixedSignalsOrTooFewMatchesDoNothing() {
        assertNull(EpgClock.suggest(listOf(180 * m, 0, -20 * m, 180 * m, 10 * m), 0))
        assertNull(EpgClock.suggest(listOf(180 * m, 180 * m), 0))
    }
}
