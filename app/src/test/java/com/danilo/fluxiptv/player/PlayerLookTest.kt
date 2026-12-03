package com.danilo.fluxiptv.player

import org.junit.Assert.assertEquals
import org.junit.Test

class PlayerLookTest {
    @Test fun quedaMinutos() = assertEquals("Quedan 25 min", PlayerLook.left(stop = 25 * 60_000L, t = 0))
    @Test fun quedaHoras() = assertEquals("Quedan 1 h 5 min", PlayerLook.left(stop = 65 * 60_000L, t = 0))
    @Test fun yaTermino() = assertEquals("Quedan 0 min", PlayerLook.left(stop = 0, t = 60_000))
    @Test fun saltoSegundos() = assertEquals("+45 s", PlayerLook.jump(45_000))
    @Test fun saltoAtrasMinutos() = assertEquals("−2 min 05 s", PlayerLook.jump(-125_000))
    @Test fun saltoHoras() = assertEquals("+1 h 02 min", PlayerLook.jump(3_720_000))
    @Test fun progresoAcotado() {
        assertEquals(0.5f, PlayerLook.progress(0, 100, 50), 0.001f)
        assertEquals(1f, PlayerLook.progress(0, 100, 500), 0.001f)
        assertEquals(0f, PlayerLook.progress(100, 100, 50), 0.001f)
    }

    @Test fun sourceLabelShowsListAndSection() {
        org.junit.Assert.assertEquals("Xdgo · DEPORTES CHILE", PlayerLook.sourceLabel(" Xdgo ", "DEPORTES CHILE"))
        // sin sección conocida, solo la lista
        org.junit.Assert.assertEquals("Latinostream", PlayerLook.sourceLabel("Latinostream", null))
        org.junit.Assert.assertEquals("Latinostream", PlayerLook.sourceLabel("Latinostream", "  "))
        // los adornos de las secciones («|DEP| ▸ ...») se dejan como vienen, sin espacios de más
        org.junit.Assert.assertEquals("Stejar · SP: CL", PlayerLook.sourceLabel("Stejar", " SP:  CL "))
    }

    // al terminar una película (o el último episodio) se vuelve a su ficha; si el servidor corta
    // antes del final, no se cierra el reproductor (03/12/2026)
    @Test fun endedMovieGoesBackToDetail() {
        val m = 60_000L
        org.junit.Assert.assertTrue(PlayerLook.reachedEnd(pos = 120 * m, dur = 120 * m))
        // los créditos: unos minutos antes también cuenta
        org.junit.Assert.assertTrue(PlayerLook.reachedEnd(pos = 117 * m, dur = 120 * m))
        // sin duración conocida: se da por terminada
        org.junit.Assert.assertTrue(PlayerLook.reachedEnd(pos = 50 * m, dur = -1L))
        // cortada a la mitad: no
        org.junit.Assert.assertFalse(PlayerLook.reachedEnd(pos = 60 * m, dur = 120 * m))
    }
}
