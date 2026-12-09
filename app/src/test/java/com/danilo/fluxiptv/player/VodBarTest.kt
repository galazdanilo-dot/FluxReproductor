package com.danilo.fluxiptv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class VodBarTest {
    private val min = 60_000L

    @Test fun playedAndLoadedParts() {
        val (seen, loaded) = PlayerLook.vodBar(pos = 30 * min, buffered = 31 * min, dur = 120 * min)
        assertEquals(0.25f, seen, 0.001f)
        assertEquals(31f / 120f, loaded, 0.001f)
    }

    @Test fun loadedNeverBehindWhatWasSeen() {
        val (seen, loaded) = PlayerLook.vodBar(pos = 60 * min, buffered = 10 * min, dur = 120 * min)
        assertEquals(0.5f, seen, 0.001f)
        assertEquals(0.5f, loaded, 0.001f)
    }

    @Test fun unknownLengthShowsNothing() {
        assertEquals(0f to 0f, PlayerLook.vodBar(pos = 5 * min, buffered = 6 * min, dur = 0))
    }

    @Test fun bufferLabel() {
        assertEquals("Cargado: 45 s más", PlayerLook.bufferLabel(45_000))
        assertEquals("Cargado: 2 min 05 s más", PlayerLook.bufferLabel(125_000))
        assertEquals("Cargando…", PlayerLook.bufferLabel(400))
    }
}
