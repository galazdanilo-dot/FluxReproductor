package com.danilo.fluxiptv.player

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveWaitTest {
    @Test fun silencioCortoNoReconecta() = assertFalse(LiveWait.reconnect(silenceMs = 3_000, aheadMs = 2_000))

    @Test fun silencioLargoConReservaEspera() = assertFalse(LiveWait.reconnect(silenceMs = 9_000, aheadMs = 12_000))

    @Test fun silencioConPocaReservaReconecta() = assertTrue(LiveWait.reconnect(silenceMs = 6_000, aheadMs = 4_000))

    @Test fun silencioMuyLargoReconectaAunqueSobre() = assertTrue(LiveWait.reconnect(silenceMs = 15_000, aheadMs = 30_000))
}
