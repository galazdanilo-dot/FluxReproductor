package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Canales-evento con la hora sola que la lista nunca borra («COLOMBIA VS CHILE | 21:00 CL» de las eliminatorias,
 * visto el 14/12/2026 en Redworld): sin fecha parecen de hoy. Solo cuentan los que aparecieron hace poco.
 */
class EventSeenTest {
    private val h = 3_600_000L
    private val t0 = 1_800_000_000_000L

    @Test fun onTheFirstRunEverythingIsOld() {
        val seen = EventSeen.empty(t0).record(listOf("a", "b"), t0)
        assertFalse(seen.fresh("a", t0 + h))
    }

    @Test fun anEventThatAppearsLaterIsNewForAday() {
        val seen = EventSeen.empty(t0).record(listOf("a"), t0).record(listOf("a", "nuevo"), t0 + 5 * h)
        assertTrue(seen.fresh("nuevo", t0 + 6 * h))
        assertFalse(seen.fresh("a", t0 + 6 * h))
        // al día siguiente ya es viejo
        assertFalse(seen.fresh("nuevo", t0 + 5 * h + 21 * h))
    }

    @Test fun keysNotSeenForThreeDaysAreForgotten() {
        val seen = EventSeen.empty(t0).record(listOf("a"), t0).record(listOf("b"), t0 + 4 * 24 * h)
        assertEquals(setOf("b"), seen.first.keys)
    }

    @Test fun survivesSaving() {
        val seen = EventSeen.empty(t0).record(listOf("a|1"), t0).record(listOf("x;y"), t0 + h)
        assertEquals(seen, EventSeen.parse(seen.encode()))
    }
}
