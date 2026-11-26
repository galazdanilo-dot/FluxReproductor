package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class StrMemoTest {
    @Test fun calculaUnaSolaVez() {
        var calls = 0
        val m = StrMemo { calls++; it.uppercase() }
        assertEquals("ESPN", m("espn")); assertEquals("ESPN", m("espn"))
        assertEquals(1, calls)
    }

    @Test fun recuerdaTambienLosNulos() {
        var calls = 0
        val m = StrMemo { calls++; null }
        assertNull(m("x")); assertNull(m("x"))
        assertEquals(1, calls)
    }

    @Test fun seVaciaAlLlenarse() {
        val m = StrMemo(max = 2) { it }
        m("a"); m("b"); assertEquals("c", m("c")); assertEquals("a", m("a"))
    }
}

class StrMemoFileTest {
    @Test fun guardaYCargaConLaMismaVersion() {
        val f = java.io.File.createTempFile("memo", ".txt")
        val a = StrMemo { if (it == "nada") null else it.uppercase() }
        a("espn"); a("nada"); a.save(f, "7")
        var calls = 0
        val b = StrMemo { calls++; "?" }
        assertEquals(2, b.load(f, "7"))
        assertEquals("ESPN", b("espn")); assertNull(b("nada"))
        assertEquals(0, calls)
    }

    @Test fun otraVersionNoCarga() {
        val f = java.io.File.createTempFile("memo", ".txt")
        val a = StrMemo { it.uppercase() }
        a("espn"); a.save(f, "7")
        assertEquals(0, StrMemo { it }.load(f, "8"))
    }
}
