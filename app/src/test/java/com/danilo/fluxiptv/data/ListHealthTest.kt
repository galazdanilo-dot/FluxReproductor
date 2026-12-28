package com.danilo.fluxiptv.data

import com.danilo.fluxiptv.data.ListHealth.Check
import com.danilo.fluxiptv.data.ListHealth.Level
import com.danilo.fluxiptv.data.ListHealth.Test as Probe
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ListHealthTest {
    private val now = 1_800_000_000_000L
    private val day = 86_400L
    private val ok = Check(true, 400, null, now / 1000 + 90 * day, false, Probe(true, 900), Probe(true, 700, 40.0), 10, 0, net = 100.0)

    @Test fun countsOnlyThisWeek() {
        var s: String? = null
        s = ListHealth.add(s, false, now - 8 * day * 1000)
        s = ListHealth.add(s, true, now - 1000); s = ListHealth.add(s, false, now)
        assertEquals(2 to 1, ListHealth.count(s, now))
        assertEquals(0 to 0, ListHealth.count(null, now)); assertEquals(0 to 0, ListHealth.count("x,1:", now))
        repeat(200) { s = ListHealth.add(s, true, now) }
        assertEquals(80, ListHealth.count(s, now).first)
    }

    @Test fun levels() {
        fun v(c: Check) = ListHealth.verdict(c, now)
        assertEquals(Level.GOOD, v(ok).level); assertNull(v(ok).advice)
        assertEquals("Vencida", v(ok.copy(expires = now / 1000 - 5)).title)
        assertEquals("El servidor no responde", v(ok.copy(answered = false, ms = null, live = null, movie = null)).title)
        assertEquals(Level.BAD, v(ok.copy(live = Probe(false), movie = Probe(false))).level)
        assertEquals("Con fallas", v(ok.copy(movie = Probe(false))).title)
        assertEquals("Con fallas", v(ok.copy(failed = 4)).title)
        assertEquals(Level.GOOD, v(ok.copy(failed = 2)).level)
        assertEquals("Lenta", v(ok.copy(movie = Probe(true, 700, 3.0, need = 5.0))).title)
        // baja a 3 pero pide 2: alcanza
        assertEquals(Level.GOOD, v(ok.copy(movie = Probe(true, 700, 3.0, need = 2.0))).level)
        assertEquals(4.0, ListHealth.need(3_600_000_000, 120)!!, 0.01); assertNull(ListHealth.need(-1, 120)); assertNull(ListHealth.need(9, null))
        // con el internet de la casa igual de lento no es culpa de la lista
        assertEquals(Level.GOOD, v(ok.copy(movie = Probe(true, 700, 3.0), net = 4.0)).level)
        assertEquals(Level.GOOD, v(ok.copy(movie = Probe(true, 700, 3.0), net = null)).level)
        // en uso en otro equipo: no se probó, no es una falla pero tampoco «anda bien»
        assertEquals(Level.UNTESTED, v(ok.copy(busy = true, live = null, movie = null)).level)
        // lista solo de canales
        assertEquals(Level.GOOD, v(ok.copy(movie = null)).level)
    }

    @Test fun renewalAdvice() {
        val soon = ok.copy(expires = now / 1000 + 5 * day + 100)
        val v = ListHealth.verdict(soon, now)
        assertEquals(5, v.daysLeft); assertEquals("Vence en 5 días", ListHealth.expiryText(5))
        assertTrue(v.advice!!.contains("vale la pena"))
        assertTrue(ListHealth.verdict(soon.copy(live = Probe(false), movie = Probe(false)), now).advice!!.contains("no la renueves"))
        assertEquals(-1, ListHealth.daysLeft(now / 1000 - 5, now)); assertNull(ListHealth.daysLeft(0, now))
    }

    @Test fun bestFirst() {
        val l = listOf("lenta" to ok.copy(ms = 9_000), "caída" to ok.copy(answered = false), "en uso" to ok.copy(ms = 1, busy = true, live = null, movie = null), "rápida" to ok.copy(movie = Probe(true, 700, 80.0)), "buena" to ok)
        assertEquals(listOf("rápida", "buena", "en uso", "lenta", "caída"), ListHealth.ranked(l.map { Triple(it.first, it.second, ListHealth.verdict(it.second, now)) }).map { it.first })
    }
}
