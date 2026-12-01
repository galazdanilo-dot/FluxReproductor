package com.danilo.fluxiptv.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** Canales-evento con la hora de México: «01/12 14:00 CDMX. COPA DEL REY. FC Cartagena vs Elche» (Latinostream, 01/12/2026) */
class EventZoneTest {
    private lateinit var saved: TimeZone
    @Before fun chile() { saved = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("America/Santiago")) }
    @After fun restore() { TimeZone.setDefault(saved) }

    private fun stream(name: String) = Stream(1, Kind.LIVE, "s1", name, null, "c", null, null, 1, 0, null, null, null, null, 0)

    private fun chileTime(ms: Long): String {
        val c = Calendar.getInstance(TimeZone.getTimeZone("America/Santiago")).apply { timeInMillis = ms }
        return "%02d:%02d".format(c.get(Calendar.HOUR_OF_DAY), c.get(Calendar.MINUTE))
    }

    @Test fun cdmxHourIsMexicoTime() {
        val now = System.currentTimeMillis()
        val c = Calendar.getInstance(TimeZone.getTimeZone("America/Mexico_City")).apply { timeInMillis = now }
        val day = "%02d/%02d".format(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1)
        val hits = Agenda.events(listOf(stream("$day 14:00 CDMX. COPA DEL REY. FC Cartagena vs Elche")), 0L, 0L, Long.MAX_VALUE)
        assertEquals(1, hits.size)
        // 14:00 en Ciudad de México = 17:00 en Chile con horario de verano (y 16:00 en invierno)
        val mx = Calendar.getInstance(TimeZone.getTimeZone("America/Mexico_City")).apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, 14); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        assertEquals(chileTime(mx.timeInMillis), chileTime(hits[0].program.start))
        assertEquals(mx.timeInMillis, hits[0].program.start)
        // «CDMX» no queda en el título
        assertFalse(hits[0].program.title.contains("CDMX"))
        // ni el punto que venía después de «CDMX»
        assertEquals("COPA DEL REY. FC Cartagena vs Elche", hits[0].program.title)
    }

    @Test fun nameShowsChileTimeWithoutZoneTag() {
        val now = System.currentTimeMillis()
        val c = Calendar.getInstance(TimeZone.getTimeZone("America/Mexico_City")).apply { timeInMillis = now }
        val day = "%02d/%02d".format(c.get(Calendar.DAY_OF_MONTH), c.get(Calendar.MONTH) + 1)
        val mx = Calendar.getInstance(TimeZone.getTimeZone("America/Mexico_City")).apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, 14); set(Calendar.MINUTE, 0); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        val cl = Calendar.getInstance(TimeZone.getTimeZone("America/Santiago")).apply { timeInMillis = mx.timeInMillis }
        val clDay = "%02d/%02d".format(cl.get(Calendar.DAY_OF_MONTH), cl.get(Calendar.MONTH) + 1)
        val name = "$day 14:00 CDMX. COPA DEL REY. FC Cartagena vs Elche"
        assertEquals("$clDay ${chileTime(mx.timeInMillis)}. COPA DEL REY. FC Cartagena vs Elche", Agenda.localName(name))
        // la tarjeta muestra el nombre ya corregido
        assertEquals(Agenda.localName(name), Agenda.events(listOf(stream(name)), 0L, 0L, Long.MAX_VALUE)[0].sName)
        // sin zona escrita, el nombre no cambia
        assertEquals("$day 14:00 COPA DEL REY. A vs B", Agenda.localName("$day 14:00 COPA DEL REY. A vs B"))
        assertEquals("ESPN 2 HD", Agenda.localName("ESPN 2 HD"))
    }

    @Test fun competitionPrefixIsNotPartOfTheHomeTeam() {
        assertEquals(listOf("Southern Indiana Screaming Eagles", "West Georgia Wolves"),
            Agenda.matchSides("NCAA BASKETBALL. Southern Indiana Screaming Eagles @ West Georgia Wolves")?.map { it.trim() })
        assertEquals(listOf("FC Cartagena", "Elche"), Agenda.matchSides("COPA DEL REY. FC Cartagena vs Elche")?.map { it.trim() })
        assertEquals(listOf("Club Sando FC", "Violette AC"),
            Agenda.matchSides("CONCACAF CARIBBEAN CUP. Club Sando FC vs Violette AC (Paramount+)")?.map { it.trim() })
        // todo en mayúsculas: igual se saca la competición
        assertEquals(listOf("AMERICA", "TOLUCA"), Agenda.matchSides("LIGA MX. AMERICA VS TOLUCA")?.map { it.trim() })
        // iniciales con punto siguen siendo parte del equipo
        assertEquals(listOf("U. de Chile", "Colo Colo"), Agenda.matchSides("U. de Chile vs Colo Colo")?.map { it.trim() })
        assertEquals(listOf("St. Louis Blues", "Dallas Stars"), Agenda.matchSides("NHL: St. Louis Blues vs Dallas Stars")?.map { it.trim() })
    }
}
