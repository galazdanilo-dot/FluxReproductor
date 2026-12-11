package com.danilo.fluxiptv.player

import com.danilo.fluxiptv.data.Reminder
import com.danilo.fluxiptv.data.Reminders
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Mi Box, 10/12: el servidor 64.31.56.62 dio 403 a las dos listas (ambas redirigen ahí) y la imagen quedó negra */
class RecoveryTest {
    private val redirects = mapOf("23.153.217.158" to setOf("64.31.56.62"), "myultratv.com" to setOf("64.31.56.62", "23.153.216.168"))

    @Test fun listaQueRedirigeAlServidorQueRechazaEsElMismoServidor() {
        assertTrue(Recovery.sameServer("64.31.56.62", "myultratv.com", redirects))
        assertTrue(Recovery.sameServer("64.31.56.62", "64.31.56.62", emptyMap()))
        assertFalse(Recovery.sameServer("64.31.56.62", "otra.tv", redirects))
        assertFalse(Recovery.sameServer(null, "myultratv.com", redirects))
    }

    @Test fun pruebaDeLaVersionHdValeSoloConVideo() {
        assertTrue(Recovery.probeOk(200, "video/mp2t", "G".toByteArray() + ByteArray(70_000)))
        assertTrue(Recovery.probeOk(200, "application/vnd.apple.mpegurl", "#EXTM3U\n#EXT-X-VERSION:3".toByteArray()))
        assertFalse(Recovery.probeOk(403, "text/html", ByteArray(0)))
        assertFalse(Recovery.probeOk(200, "text/html; charset=UTF-8", ByteArray(70_000)))
        assertFalse(Recovery.probeOk(200, "video/mp2t", ByteArray(1_000)))
    }

    @Test fun soloSeVuelveAUnaVersionMejor() {
        // misma cuenta: probar ocupa una conexión más, así que hace falta que la cuenta permita 2
        assertTrue(Recovery.shouldProbe(currentRank = 1, originalRank = 2, sameAccount = true, maxConnections = 3))
        assertFalse(Recovery.shouldProbe(currentRank = 1, originalRank = 2, sameAccount = true, maxConnections = 1))
        assertFalse(Recovery.shouldProbe(currentRank = 1, originalRank = 2, sameAccount = true, maxConnections = 0))
        // otra cuenta (la lista de antes): su conexión está libre
        assertTrue(Recovery.shouldProbe(currentRank = 1, originalRank = 2, sameAccount = false, maxConnections = 0))
        assertFalse(Recovery.shouldProbe(currentRank = 2, originalRank = 2, sameAccount = false, maxConnections = 3))
    }

    @Test fun cincuentaYNueveNoventaYCuatroYSesentaSonLaMismaFrecuencia() {
        // cambiar entre ellas renegocia el HDMI: pantalla negra unos segundos y se apretaba Atrás
        assertTrue(Recovery.sameRate(59.94f, 60.0f))
        assertTrue(Recovery.sameRate(23.976f, 24.0f))
        assertFalse(Recovery.sameRate(59.94f, 50.0f))
    }

    @Test fun recordatorioDelPartidoPasaAlCanalElegido() {
        val start = 1_765_400_000_000L
        val old = Reminder(7L, "111", "5", start, "Colo Colo vs O'Higgins", "CA | MAX", lead = 2)
        val other = Reminder(7L, "222", "5", start, "Audax vs Everton", "ESPN", lead = 2)
        val moved = Reminders.repoint(listOf(old, other), "Colo Colo vs O'Higgins", start + 30 * 60_000L, 9L, "333", "8", "DEP | TNT SPORTS EN MAX")
        assertEquals(1, moved.size)
        val (from, to) = moved.single()
        assertEquals(old, from)
        assertEquals(Reminder(9L, "333", "8", start, "Colo Colo vs O'Higgins", "DEP | TNT SPORTS EN MAX", lead = 2), to)
    }

    @Test fun recordatorioYaEnElCanalElegidoNoSeToca() {
        val start = 1_765_400_000_000L
        val r = Reminder(9L, "333", "8", start, "Colo Colo vs O'Higgins", "DEP | TNT SPORTS EN MAX")
        assertTrue(Reminders.repoint(listOf(r), "Colo Colo vs O'Higgins", start, 9L, "333", "8", "DEP | TNT SPORTS EN MAX").isEmpty())
    }
}
