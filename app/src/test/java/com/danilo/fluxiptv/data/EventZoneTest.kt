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
    }
}
