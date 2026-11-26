package com.danilo.fluxiptv

import com.danilo.fluxiptv.ui.Stagger
import org.junit.Assert.assertEquals
import org.junit.Test

class StaggerTest {
    @Test fun filasDeLaEntradaSalenEscalonadas() {
        val st = Stagger(start = 1000)
        assertEquals(listOf(0, 1, 2, 3), (1..4).map { Stagger.order(st, 1010) })
    }

    @Test fun filasQueAparecenDespuesSalenAlTiro() {
        val st = Stagger(start = 1000)
        Stagger.order(st, 1010)
        assertEquals(0, Stagger.order(st, 1000 + Stagger.WINDOW_MS))
    }

    @Test fun sinSeccionSalenAlTiro() = assertEquals(0, Stagger.order(null, 5))
}
