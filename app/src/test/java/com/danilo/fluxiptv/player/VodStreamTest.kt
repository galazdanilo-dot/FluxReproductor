package com.danilo.fluxiptv.player

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.atomic.AtomicInteger
import kotlin.random.Random

class VodStreamTest {
    private val file = Random(7).nextBytes(1_000_000)

    /** Servidor de prueba: responde rangos (206) como un servidor de películas */
    private open inner class Server(val ranges: Boolean = true, val delayMs: Long = 0) {
        val calls = AtomicInteger(0)
        val froms = java.util.Collections.synchronizedList(ArrayList<Long>())

        fun fetch(from: Long, to: Long): VodStream.Part {
            calls.incrementAndGet(); froms += from
            if (!ranges) return VodStream.Part(200, file.size.toLong(), ByteArrayInputStream(file))
            val end = if (to < 0) file.size - 1L else minOf(to, file.size - 1L)
            val body = Body(ByteArrayInputStream(file, from.toInt(), (end - from + 1).toInt()))
            return VodStream.Part(206, file.size.toLong(), body, cancel = { body.cancelled = true })
        }

        open fun cut(sent: Int): Boolean = false

        inner class Body(private val s: InputStream) : InputStream() {
            @Volatile var cancelled = false
            var sent = 0
            override fun read(): Int = s.read()
            override fun read(b: ByteArray, off: Int, len: Int): Int {
                if (delayMs > 0) Thread.sleep(delayMs)
                if (cancelled) throw IOException("Canceled")
                if (cut(sent)) throw IOException("se cortó")
                val n = s.read(b, off, minOf(len, 8_192))
                if (n > 0) sent += n
                return n
            }
        }
    }

    private fun readAll(p: VodStream): ByteArray {
        val out = ByteArrayOutputStream()
        val buf = ByteArray(5_000)
        while (true) {
            val n = p.read(buf, 0, buf.size)
            if (n < 0) break
            out.write(buf, 0, n)
        }
        return out.toByteArray()
    }

    private fun readInBackground(p: VodStream): () -> ByteArray {
        var out: ByteArray? = null
        val t = Thread { out = readAll(p) }.apply { start() }
        return { t.join(20_000); out!! }
    }

    @Test fun readsTheWholeFileWithOneRequest() {
        val s = Server()
        val p = VodStream(s::fetch)
        assertEquals(file.size.toLong(), p.open(0, -1))
        assertArrayEquals(file, readAll(p))
        p.close()
        assertEquals(1, s.calls.get())
    }

    @Test fun readsFromTheMiddleWithALength() {
        val p = VodStream(Server()::fetch)
        assertEquals(300_000L, p.open(123_456, 300_000))
        assertArrayEquals(file.copyOfRange(123_456, 423_456), readAll(p))
        p.close()
    }

    @Test fun serverWithoutRangesStillPlaysFromThePosition() {
        val p = VodStream(Server(ranges = false)::fetch)
        assertEquals(file.size - 1000L, p.open(1000, -1))
        assertArrayEquals(file.copyOfRange(1000, file.size), readAll(p))
        p.close()
    }

    @Test fun connectionThatDiesMidwayResumesWhereItWas() {
        var cuts = 2
        val s = object : Server() {
            override fun cut(sent: Int) = synchronized(this) { (sent > 100_000 && cuts > 0).also { if (it) cuts-- } }
        }
        val p = VodStream(s::fetch)
        p.open(0, -1)
        assertArrayEquals(file, readAll(p))
        p.close()
        assertEquals(3, s.calls.get())
    }

    @Test fun reconnectsWhenTheBufferIsLowAndSlow() {
        val s = Server(delayMs = 20)
        val p = VodStream(s::fetch)
        p.open(0, -1)
        val done = readInBackground(p)
        // 1 MB en 1 s de película: pide 8 Mbps y el servidor de prueba da mucho menos
        // al abrir el buffer siempre está bajo: los primeros 20 s no se cambia
        for (now in listOf(1_000L, 6_000L, 22_000L)) { p.tune(bufferedMs = 2_000, durationMs = 1_000, now = now); Thread.sleep(150) }
        assertArrayEquals(file, done())
        p.close()
        assertEquals(2, s.calls.get())
        // la conexión nueva sigue donde iba la anterior, no desde el principio
        assert(s.froms[1] > 0) { "desde ${s.froms[1]}" }
    }

    @Test fun waitsBetweenReconnects() {
        val s = Server(delayMs = 30)
        val p = VodStream(s::fetch)
        p.open(0, -1)
        val done = readInBackground(p)
        for (now in listOf(1_000L, 22_000L, 27_000L, 37_000L, 43_000L)) {
            p.tune(bufferedMs = 2_000, durationMs = 1_000, now = now); Thread.sleep(150)
        }
        assertArrayEquals(file, done())
        p.close()
        // a los 22 s y a los 43 s; no a los 27 ni a los 37 (menos de 20 s del anterior)
        assertEquals(3, s.calls.get())
    }

    @Test fun noReconnectInTheFirstSeconds() {
        val s = Server(delayMs = 20)
        val p = VodStream(s::fetch)
        p.open(0, -1)
        val done = readInBackground(p)
        for (now in listOf(1_000L, 6_000L, 11_000L, 16_000L)) { p.tune(bufferedMs = 0, durationMs = 1_000, now = now); Thread.sleep(80) }
        assertArrayEquals(file, done())
        p.close()
        assertEquals(1, s.calls.get())
    }

    @Test fun fastEnoughDoesNotReconnect() {
        val s = Server(delayMs = 20)
        val p = VodStream(s::fetch)
        p.open(0, -1)
        val done = readInBackground(p)
        // la película dura mucho: con lo que llega sobra
        p.tune(bufferedMs = 2_000, durationMs = 10_000_000, now = 1_000); Thread.sleep(100)
        p.tune(bufferedMs = 2_000, durationMs = 10_000_000, now = 22_000); Thread.sleep(100)
        assertArrayEquals(file, done())
        p.close()
        assertEquals(1, s.calls.get())
    }

    @Test fun plentyOfBufferDoesNotReconnect() {
        val s = Server(delayMs = 20)
        val p = VodStream(s::fetch)
        p.open(0, -1)
        val done = readInBackground(p)
        p.tune(bufferedMs = 60_000, durationMs = 1_000, now = 1_000); Thread.sleep(100)
        p.tune(bufferedMs = 60_000, durationMs = 1_000, now = 22_000); Thread.sleep(100)
        assertArrayEquals(file, done())
        p.close()
        assertEquals(1, s.calls.get())
    }
}
