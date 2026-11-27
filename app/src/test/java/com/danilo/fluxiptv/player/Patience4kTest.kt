package com.danilo.fluxiptv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Patience4kTest {
    private val min = 60_000L

    @Test fun retryDoublesUpTo80Min() {
        assertEquals(5 * min, Patience4k.retryAfterMs(0))
        assertEquals(10 * min, Patience4k.retryAfterMs(1))
        assertEquals(80 * min, Patience4k.retryAfterMs(4))
        assertEquals(80 * min, Patience4k.retryAfterMs(9))
    }

    @Test fun retryNeedsCushionAndQuietTime() {
        val light = 1_000_000L
        assertFalse(Patience4k.shouldRetry(light + 6 * min, light, 0, 0, 9_000))           // poca reserva
        assertFalse(Patience4k.shouldRetry(light + 6 * min, light, light + 3 * min, 0, 20_000)) // corte hace 3 min
        assertFalse(Patience4k.shouldRetry(light + 4 * min, light, 0, 0, 20_000))          // aún no pasan 5 min
        assertTrue(Patience4k.shouldRetry(light + 5 * min, light, 0, 0, 20_000))
        assertFalse(Patience4k.shouldRetry(light + 9 * min, light, 0, 1, 20_000))          // 2ª vuelta: 10 min
    }

    @Test fun recoveredWhenPlayingWithCushion() {
        assertTrue(Patience4k.recovered(true, 10_000))
        assertFalse(Patience4k.recovered(true, 9_999))
        assertFalse(Patience4k.recovered(false, 30_000))
    }

    @Test fun labelFromTargetName() {
        assertEquals("FHD", Patience4k.label("TNT SPORTS PREMIUM CHILE *FHD"))
        assertEquals("HD", Patience4k.label("TNT SPORTS PREMIUM CHILE HD"))
        assertEquals("SD", Patience4k.label("TNT SPORTS PREMIUM CHILE SD"))
    }

    @Test fun asksEveryThirdAttemptFromThird() {
        assertFalse(Patience4k.askAt(2))
        assertTrue(Patience4k.askAt(3))
        assertFalse(Patience4k.askAt(4))
        assertTrue(Patience4k.askAt(6))
        assertTrue(Patience4k.askAt(9))
    }

    // «Canal 13 UHD» de Tvpremiumhd llega en 1280x720: no es 4K, no se ofrece bajar a HD
    @Test fun nombre4kConImagen720NoEs4k() = org.junit.Assert.assertFalse(Patience4k.really4k(720))
    @Test fun imagen2160Es4k() = org.junit.Assert.assertTrue(Patience4k.really4k(2160))
    @Test fun sinImagenTodaviaSeCreeElNombre() = org.junit.Assert.assertTrue(Patience4k.really4k(0))

    // 407 = el servidor no deja abrir otra conexión (la cuenta permite una a la vez)
    @Test fun conexionOcupadaEs407() {
        org.junit.Assert.assertTrue(Patience4k.connectionBusy(407))
        org.junit.Assert.assertFalse(Patience4k.connectionBusy(404))
    }

    // así llega de verdad: OkHttp sin proxy convierte el 407 en ProtocolException, envuelta
    @Test fun conexionOcupadaEnvueltaEnProtocolException() {
        val e = java.io.IOException("open", java.net.ProtocolException("Received HTTP_PROXY_AUTH (407) code while not using proxy"))
        org.junit.Assert.assertTrue(Patience4k.connectionBusy(e))
        org.junit.Assert.assertFalse(Patience4k.connectionBusy(java.io.IOException("timeout")))
    }
}
