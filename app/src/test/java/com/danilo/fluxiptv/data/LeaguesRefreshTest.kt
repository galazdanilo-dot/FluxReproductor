package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class LeaguesRefreshTest {
    @Test fun failedRequestRetriesSoon() {
        // 14/12/2026: un pedido a ESPN falló y Deportes mostró Espanyol vs Celta sin terminar por más de 2 h
        val t0 = 1_000_000L
        assertEquals(10 * 60_000L, Leagues.refreshDelay(anyLive = false, failedAt = 0L, since = t0))
        assertEquals(2 * 60_000L, Leagues.refreshDelay(anyLive = true, failedAt = 0L, since = t0))
        assertEquals(2 * 60_000L, Leagues.refreshDelay(anyLive = false, failedAt = t0 + 5, since = t0))
        // una falla de antes de esta vuelta no cuenta
        assertEquals(10 * 60_000L, Leagues.refreshDelay(anyLive = false, failedAt = t0 - 5, since = t0))
    }
}
