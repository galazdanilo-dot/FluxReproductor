package com.danilo.fluxiptv.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.TimeZone

/** El horario en que escribe cada lista, aprendido de las horas reales de los partidos (ESPN, 365Scores, la página) */
class EventShiftTest {
    private lateinit var saved: TimeZone
    @Before fun chile() { saved = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("America/Santiago")) }
    @After fun restore() { TimeZone.setDefault(saved) }

    private val h = 3_600_000L
    private val m = 60_000L
    private val t0 = 1_800_000_000_000L
    // (hora del nombre, hora real del partido)
    private fun p(event: Long, game: Long) = event to game

    @Test fun threeMatchesTwoHoursBehindMeansColombia() {
        // Daleplay: «11:30 Coventry vs Aston Villa» y ESPN dice 13:30 en Chile
        assertEquals(2, EventShift.learn(listOf(p(t0, t0 + 2 * h), p(t0 + h, t0 + 3 * h), p(t0 + 3 * h, t0 + 5 * h - 15 * m))))
    }

    @Test fun broadcastStartBeforeKickoffIsNotAnotherZone() {
        // «3:40 p. m.» para el partido de las 16:00: 20 min antes, misma hora
        assertEquals(0, EventShift.learn(listOf(p(t0 - 20 * m, t0), p(t0 + h - 10 * m, t0 + h), p(t0 + 2 * h, t0 + 2 * h))))
    }

    @Test fun twoMatchesAreNotEnough() {
        assertNull(EventShift.learn(listOf(p(t0, t0 + 2 * h), p(t0 + h, t0 + 3 * h))))
    }

    @Test fun noClearMajorityChangesNothing() {
        assertNull(EventShift.learn(listOf(p(t0, t0 + 2 * h), p(t0, t0 + 2 * h), p(t0, t0 + 2 * h), p(t0, t0), p(t0, t0), p(t0, t0))))
        assertEquals(2, EventShift.learn(listOf(p(t0, t0 + 2 * h), p(t0, t0 + 2 * h), p(t0, t0 + 2 * h), p(t0, t0))))
    }

    @Test fun eventsMoveByTheirCategoryHoursUnlessTheNameSaysItsZone() {
        val now = System.currentTimeMillis()
        fun s(id: String, cat: String, name: String) = Stream(1, Kind.LIVE, id, name, null, cat, null, null, 1, 0, null, null, null, null, 0)
        // Daleplay: el fútbol viene en hora de Colombia (+2) y la NBA en la de Chile (0), cada uno en su categoría
        val streams = listOf(s("a", "futbol", "EVENTO 6 D\$PORTS 15:00 Espanyol vs Celta de Vigo"),
            s("b", "nba", "(01) ⏰ 21:00 • Atlanta Hawks x Los Angeles Lakers •"), s("c", "futbol", "ARGENTINA VS URUGUAY | 20:00 CL"))
        val plain = Agenda.events(streams, now - 86_400_000L, 0L, Long.MAX_VALUE)
        val moved = Agenda.events(streams, now - 86_400_000L, 0L, Long.MAX_VALUE, shift = mapOf("futbol" to 2))
        fun start(l: List<ProgramHit>, id: String) = l.first { it.sStreamId == id }.program.start
        assertEquals(start(plain, "a") + 2 * h, start(moved, "a"))
        assertEquals(start(plain, "b"), start(moved, "b"))
        // «CL» dice la zona: no se corre
        assertEquals(start(plain, "c"), start(moved, "c"))
    }

    @Test fun shiftsAreLearnedPerCategory() {
        val pairs = listOf("futbol" to p(t0, t0 + 2 * h), "futbol" to p(t0, t0 + 2 * h), "futbol" to p(t0, t0 + 2 * h),
            "nba" to p(t0, t0), "nba" to p(t0, t0), "nba" to p(t0, t0), "nba" to p(t0, t0), "nhl" to p(t0, t0 + h))
        assertEquals(mapOf("futbol" to 2, "nba" to 0), EventShift.learnByCategory(pairs))
    }
}
