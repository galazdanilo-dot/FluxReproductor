package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Próximamente: la guía de cada día queda guardada aparte (antes solo un día y se rehacían los 6) — 10/12/2026 */
class DayMemoTest {
    @Test fun keepsEveryDay() {
        val m = DayMemo<String>(8)
        (1..6).forEach { m.put("d$it", "guía $it", at = 1_000) }
        (1..6).forEach { assertEquals("guía $it", m.get("d$it", maxAgeMs = 600_000, now = 2_000)) }
    }

    @Test fun oldOnesExpire() {
        val m = DayMemo<String>(8)
        m.put("d1", "vieja", at = 0)
        assertEquals(null, m.get("d1", maxAgeMs = 60_000, now = 61_000))
    }

    @Test fun dropsTheOldestWhenFull() {
        val m = DayMemo<String>(2)
        m.put("a", "1", at = 0); m.put("b", "2", at = 1); m.put("c", "3", at = 2)
        assertEquals(null, m.get("a", maxAgeMs = 60_000, now = 3))
        assertEquals("3", m.get("c", maxAgeMs = 60_000, now = 3))
    }
}
