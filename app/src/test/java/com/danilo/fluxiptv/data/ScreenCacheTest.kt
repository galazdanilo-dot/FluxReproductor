package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class ScreenCacheTest {
    @Test fun devuelveLoGuardadoMientrasNoVenza() {
        val c = ScreenCache<String>(maxAgeMs = 1_000)
        c.put("k", "filas", now = 0)
        assertEquals("filas", c.get("k", now = 999))
        assertNull(c.get("k", now = 1_001))
    }
    @Test fun otraClaveNoSirve() {
        val c = ScreenCache<String>(maxAgeMs = 1_000)
        c.put("1:movie:100", "a", now = 0)
        assertNull(c.get("1:movie:200", now = 1))   // la lista se actualizó: otra clave
    }
    @Test fun guardaPocas() {
        val c = ScreenCache<Int>(maxAgeMs = 1_000, max = 2)
        c.put("a", 1, 0); c.put("b", 2, 0); c.put("c", 3, 0)
        assertNull(c.get("a", 1)); assertEquals(3, c.get("c", 1))
    }
}
