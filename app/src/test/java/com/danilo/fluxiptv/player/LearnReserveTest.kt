package com.danilo.fluxiptv.player

import com.danilo.fluxiptv.data.BufferProfile
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class LearnReserveTest {
    private val s = 1_000L
    private val min = 60_000L

    @Test fun oneSilenceIsOneIncident() {
        // silencio, reserva baja y reconexión del mismo tirón: cuentan una sola vez
        assertTrue(LearnReserve.newIncident(0L, 100 * s))
        assertFalse(LearnReserve.newIncident(100 * s, 120 * s))
        assertTrue(LearnReserve.newIncident(100 * s, 130 * s))
    }

    @Test fun threeIncidentsInTenMinutes() {
        val now = 20 * min
        assertFalse(LearnReserve.learn(listOf(now - 2 * min, now - 1 * min), now))
        assertTrue(LearnReserve.learn(listOf(now - 9 * min, now - 5 * min, now), now))
        assertFalse(LearnReserve.learn(listOf(now - 11 * min, now - 5 * min, now), now))
    }

    @Test fun forgetsAfterThirtyCleanMinutes() {
        val since = 0L
        assertFalse(LearnReserve.forget(lastIncidentAt = 0L, watchingSince = since, now = 29 * min))
        assertTrue(LearnReserve.forget(lastIncidentAt = 0L, watchingSince = since, now = 30 * min))
        assertFalse(LearnReserve.forget(lastIncidentAt = 10 * min, watchingSince = since, now = 35 * min))
    }

    @Test fun raisesOneStepUpToMax() {
        assertEquals(BufferProfile.HIGH, LearnReserve.next(BufferProfile.LOW))
        assertEquals(BufferProfile.HIGH, LearnReserve.next(BufferProfile.NORMAL))
        assertEquals(BufferProfile.MAX, LearnReserve.next(BufferProfile.HIGH))
        assertNull(LearnReserve.next(BufferProfile.MAX))
    }

    @Test fun signalThresholds() {
        assertTrue(LearnReserve.isSilence(5_000))
        assertFalse(LearnReserve.isSilence(4_999))
        assertTrue(LearnReserve.isLow(2_999))
        assertFalse(LearnReserve.isLow(3_000))
    }

    @Test fun learnedMoreReserveIsUsedAtTheNextCut() {
        assertEquals(BufferProfile.HIGH, LearnReserve.applyNow(learned = BufferProfile.HIGH, inUse = BufferProfile.NORMAL))
        assertEquals(BufferProfile.MAX, LearnReserve.applyNow(learned = BufferProfile.MAX, inUse = BufferProfile.HIGH))
    }

    @Test fun nothingToApplyWhenAlreadyUsingIt() {
        assertNull(LearnReserve.applyNow(learned = BufferProfile.HIGH, inUse = BufferProfile.HIGH))
        assertNull(LearnReserve.applyNow(learned = null, inUse = BufferProfile.NORMAL))
        // si Ajustes ya pide más que lo aprendido, no se baja
        assertNull(LearnReserve.applyNow(learned = BufferProfile.HIGH, inUse = BufferProfile.MAX))
    }
}
