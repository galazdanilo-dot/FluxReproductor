package com.danilo.fluxiptv.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.util.Calendar
import java.util.TimeZone

/** Nombres reales de canales-evento de las listas (onn, 14/12/2026) */
class EventNameTest {
    private lateinit var saved: TimeZone
    @Before fun chile() { saved = TimeZone.getDefault(); TimeZone.setDefault(TimeZone.getTimeZone("America/Santiago")) }
    @After fun restore() { TimeZone.setDefault(saved) }

    private fun at(zone: String, y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        Calendar.getInstance(TimeZone.getTimeZone(zone)).apply { clear(); set(y, mo - 1, d, h, mi, 0) }.timeInMillis
    private fun cl(d: Int, h: Int, mi: Int, mo: Int = 12) = at("America/Santiago", 2026, mo, d, h, mi)
    private val noon = cl(13, 12, 0)

    private fun check(name: String, start: Long, title: String, now: Long = noon, zone: String = "") {
        val p = EventName.parse(name, now, zone)
        assertEquals(name, title, p?.title)
        assertEquals(name, start, p?.start)
    }

    @Test fun twelveHourTimeAlone() {
        check("3:40 p. m. || Crystal Palace vs. Manchester United", cl(13, 15, 40), "Crystal Palace vs. Manchester United")
        check("8:00 a. m. || PSV vs. Telstar", cl(13, 8, 0), "PSV vs. Telstar")
        check("12:30 a. m. || A vs. B", cl(13, 0, 30), "A vs. B")
    }

    @Test fun usDateAmPmIsEasternTime() {
        check("12/13 Soccer 7:30am Bochum vs Heidenheim = FOX SPORTS 2 ARGENTINA", at("America/New_York", 2026, 12, 13, 7, 30), "Bochum vs Heidenheim")
        check("12/13 04:00 PM | LIDOM | Gigantes del Cibao @ Estrellas Orientales [EN]", at("America/New_York", 2026, 12, 13, 16, 0),
            "Gigantes del Cibao @ Estrellas Orientales")
    }

    @Test fun longEnglishDateIsLondonTime() {
        check("EPL 09ⓧ: Crystal Palace vs. Manchester United | Sunday, 13 December 2026 19:00", at("Europe/London", 2026, 12, 13, 19, 0),
            "Crystal Palace vs. Manchester United")
    }

    @Test fun timeAloneWithDecorations() {
        check("ARGENTINA VS URUGUAY | 20:00 CL", cl(13, 20, 0), "ARGENTINA VS URUGUAY")
        check("12:00 76ers vs Bucks P", cl(13, 12, 0), "76ers vs Bucks")
        check("EVENTO E\$PN 2  9:00 Internazionale vs Torino", cl(13, 9, 0), "Internazionale vs Torino")
        check("12:00 º Boston Bruins Vs Carolina Hurricanes º NHL º ENG•HD º", cl(13, 12, 0), "Boston Bruins Vs Carolina Hurricanes")
        check("(01) ⏰ 21:00 • Atlanta Hawks x Los Angeles Lakers •", cl(13, 21, 0), "Atlanta Hawks x Los Angeles Lakers")
        check("06:15 ◘ PSV vs. Telstar ◘ Eredivisie ◘", cl(13, 6, 15), "PSV vs. Telstar")
    }

    @Test fun competitionInCapsIsDropped() {
        check("08:00 SERIE A Inter vs Torino", cl(13, 8, 0), "Inter vs Torino")
        check("10:00 SUPER LIGA TURCA Fenerbahce vs Trabzonspor", cl(13, 10, 0), "Fenerbahce vs Trabzonspor")
        check("09:00 SERIE A ᴵᵀᴬᴸᴵ Inter Milan vs Torino", cl(13, 9, 0), "Inter Milan vs Torino")
        check("08:30 Holanda - Eredivisie de Países Bajos - 2026/2027 FC Groningen vs Feyenoord", cl(13, 8, 30), "FC Groningen vs Feyenoord")
    }

    @Test fun formatsReadBeforeStillWork() {
        check("13/12 18:00 CDMX. LMP. Mayos de Navojoa @ Venados de Mazatlán", at("America/Mexico_City", 2026, 12, 13, 18, 0),
            "LMP. Mayos de Navojoa @ Venados de Mazatlán")
        check("05/12 - 18:00 - Palestino vs Everton", cl(5, 18, 0), "Palestino vs Everton")
    }

    @Test fun listZoneAppliesWhenTheNameSaysNone() {
        check("8:00 a. m. || PSV vs. Telstar", at("America/Bogota", 2026, 12, 13, 8, 0), "PSV vs. Telstar", zone = "America/Bogota")
        // la zona escrita en el nombre manda sobre la de la lista
        check("ARGENTINA VS URUGUAY | 20:00 CL", cl(13, 20, 0), "ARGENTINA VS URUGUAY", zone = "America/Bogota")
    }

    @Test fun timeAloneTakesTheNearestDay() {
        check("00:30 A vs B", cl(14, 0, 30), "A vs B", now = cl(13, 23, 0))
        check("23:30 A vs B", cl(12, 23, 30), "A vs B", now = cl(13, 0, 30))
    }

    @Test fun notMatches() {
        assertNull(EventName.parse("Inicio 20:00HRS - La Granja VIP 2nda Temporada", noon))
        assertNull(EventName.parse("Live || Longines Hong Kong International Races 2026", noon))
        assertNull(EventName.parse("ESPN 2 HD", noon))
        assertNull(EventName.parse("CL | T13 EN VIVO *FHD", noon))
        // canal viejo con la fecha en palabras: no es de hoy
        assertNull(EventName.parse("USA | NHL Game 03ⓧ: Columbus @ Montréal | Thu Oct 26th 7:00 PM ET", noon))
    }

    private fun stream(name: String) = Stream(1, Kind.LIVE, "s1", name, null, "c", null, null, 1, 0, null, null, null, null, 0)

    @Test fun agendaReadsTimeAloneWithTheListZone() {
        val now = System.currentTimeMillis()
        val hits = Agenda.events(listOf(stream("3:40 p. m. || Crystal Palace vs. Manchester United")), now - 86_400_000L, 0L, Long.MAX_VALUE, "America/Bogota")
        assertEquals(1, hits.size)
        assertEquals("Crystal Palace vs. Manchester United", hits[0].program.title)
        assertEquals(EventName.parse("3:40 p. m. || Crystal Palace vs. Manchester United", now, "America/Bogota")?.start, hits[0].program.start)
    }

    @Test fun channelNameShowsTheChileTime() {
        // U. Católica vs Everton, 14/12/2026 a las 20:00 en Chile: cada lista lo escribe en su hora
        val kick = cl(14, 20, 0)
        assertEquals("14/12 20:00 | U. Católica vs Everton", EventName.relabel("14/12 18:00 | U. Católica vs Everton", kick))
        assertEquals("20:00 · Chile · U. Católica vs Everton", EventName.relabel("18:00 ET · Chile · U. Católica vs Everton", kick))
        assertEquals("14/12 20:00. LIGA CHILENA. U. Católica vs Everton", EventName.relabel("14/12 17:00 CDMX. LIGA CHILENA. U. Católica vs Everton", kick))
        assertEquals("20:00 ◘ Universidad Católica vs. Everton ◘ Primera División ◘",
            EventName.relabel("19:00 ◘ Universidad Católica vs. Everton ◘ Primera División ◘", kick))
        assertEquals("15:40 || Crystal Palace vs. Manchester United", EventName.relabel("3:40 p. m. || Crystal Palace vs. Manchester United", cl(13, 15, 40)))
        assertNull(EventName.relabel("ESPN 2 HD", kick))
    }
}
