package com.danilo.fluxiptv.player

import java.io.Closeable
import java.io.IOException
import java.io.InputStream
import java.io.InterruptedIOException

/**
 * Películas y series por una conexión que se renueva si queda lenta. Con el servidor de la lista
 * (lejos, 160 ms) cada conexión sale distinta: una quedaba pegada en ~1,6 Mbps con la película
 * gastando ~5 y el buffer en 0, y la siguiente daba 30 (Mi Box, 08/12/2026). El servidor no deja dos
 * conexiones a la vez (cortaba una), así que no se suman: se cambia la lenta por una nueva.
 *
 * El reproductor avisa cada segundo el buffer ([tune]). Si está bajo y llega menos de lo que gasta la
 * película (tamaño ÷ duración), se corta la conexión y se reabre en el byte exacto donde iba; mientras
 * tanto la imagen sigue con el buffer. Al abrir no se cambia en los primeros [SWAP_GAP_MS] (el buffer
 * parte en 0 y la primera medida lleva la espera del servidor: a los 4 s se cambiaba una conexión que
 * daba 5,2 Mbps para 4,7), y entre un cambio y otro, al menos lo mismo.
 *
 * De paso, si la conexión se cae a medias, se retoma donde iba en vez de dejar que el reproductor
 * se entere del error. Si el servidor no da rangos (responde 200), se lee de corrido como siempre.
 *
 * [fetch] pide los bytes from..to (to = -1: hasta el final) y devuelve la respuesta.
 */
class VodStream(
    private val fetch: (from: Long, to: Long) -> Part,
    private val log: (String) -> Unit = {},
) : Closeable {

    /** Respuesta del servidor. [cancel] corta la descarga desde otro hilo (desbloquea la lectura). */
    class Part(
        val code: Int, val total: Long, val stream: InputStream,
        private val release: () -> Unit = {}, val cancel: () -> Unit = release,
    ) : Closeable {
        override fun close() {
            try { stream.close() } catch (_: IOException) {}
            release()
        }
    }

    @Volatile private var part: Part? = null
    @Volatile private var closed = false
    @Volatile private var swap = false
    private var ranged = false
    private var pos = 0L
    private var end = -1L          // incluido; -1 = no se sabe
    private var total = -1L
    private var failures = 0
    private var sinceOk = 0L
    @Volatile private var bytes = 0L

    /** Conexiones cambiadas por lentas (para el registro) */
    @Volatile var swaps = 0
        private set

    private var tuneAt = 0L
    private var tuneBytes = 0L
    private var lastSwapAt = 0L
    private var reportNext = false

    /** Abre desde [position] ([length] -1 = hasta el final). Devuelve los bytes que vienen, o -1 si no se sabe. */
    fun open(position: Long, length: Long): Long {
        val p = fetch(position, if (length >= 0) position + length - 1 else -1)
        when (p.code) {
            206 -> ranged = true
            200 -> {
                // sin rangos: de corrido, saltando hasta la posición
                var skip = position
                val buf = ByteArray(64 * 1024)
                while (skip > 0) {
                    val n = p.stream.read(buf, 0, minOf(buf.size.toLong(), skip).toInt())
                    if (n < 0) { p.close(); throw IOException("terminó antes de la posición") }
                    skip -= n
                }
            }
            else -> { p.close(); throw IOException("HTTP ${p.code}") }
        }
        total = p.total
        pos = position
        end = when {
            length >= 0 -> position + length - 1
            total >= 0 -> total - 1
            else -> -1
        }
        part = p
        return if (end >= 0) end - position + 1 else -1
    }

    /** Como InputStream.read: -1 al final */
    fun read(buf: ByteArray, off: Int, len: Int): Int {
        while (true) {
            if (closed) throw IOException("cerrado")
            if (end in 0 until pos) return -1
            val p = part ?: reopen()
            val want = if (end >= 0) minOf(len.toLong(), end - pos + 1).toInt() else len
            val n = try {
                p.stream.read(buf, off, want)
            } catch (e: IOException) {
                if (closed) throw e
                if (e is InterruptedIOException || Thread.currentThread().isInterrupted) throw e
                drop(p)
                if (!ranged) throw e
                if (!swap) fail(e)
                continue
            }
            if (n < 0) {
                // fin antes de tiempo: el servidor cortó
                if (end < 0 || !ranged) return -1
                drop(p)
                fail(IOException("el servidor cortó antes"))
                continue
            }
            pos += n; bytes += n
            sinceOk += n
            if (sinceOk >= RECOVERED_BYTES) failures = 0
            return n
        }
    }

    private fun fail(e: IOException) {
        failures++
        if (failures > MAX_FAILS) throw e
    }

    private fun drop(p: Part) {
        p.close()
        if (part === p) part = null
    }

    private fun reopen(): Part {
        while (true) {
            if (closed) throw IOException("cerrado")
            if (swap) swap = false
            else if (failures > 0) {
                try { Thread.sleep(minOf(300L * failures, 2_000L)) } catch (_: InterruptedException) {
                    Thread.currentThread().interrupt(); throw InterruptedIOException()
                }
            }
            val p = try { fetch(pos, end) } catch (e: IOException) {
                if (e is InterruptedIOException) throw e
                fail(e); continue
            }
            if (p.code != 206) { p.close(); fail(IOException("HTTP ${p.code}")); continue }
            sinceOk = 0
            if (closed) { p.close(); throw IOException("cerrado") }
            part = p
            return p
        }
    }

    /**
     * El reproductor avisa cada segundo cuánto buffer tiene. Cada [TUNE_MS] se mide lo que llegó: si el
     * buffer está bajo y llega menos que lo que gasta la película, se cambia la conexión por una nueva.
     */
    fun tune(bufferedMs: Long, durationMs: Long, now: Long = System.currentTimeMillis()) {
        if (closed || !ranged) return
        val got = bytes
        if (tuneAt == 0L) {
            tuneAt = now; tuneBytes = got
            if (lastSwapAt == 0L) lastSwapAt = now   // los primeros segundos no se cambia
            return
        }
        if (now - tuneAt < TUNE_MS) return
        val arrival = (got - tuneBytes) * 8_000.0 / (now - tuneAt)
        tuneAt = now; tuneBytes = got
        val need = if (durationMs > 0 && total > 0) total * 8_000.0 / durationMs else 0.0
        if (reportNext) {
            reportNext = false
            log("películas: la conexión nueva llega a %.1f Mbps (gasta %.1f)".format(arrival / 1e6, need / 1e6))
        }
        if (bufferedMs >= LOW_MS || need <= 0 || arrival >= need) return
        if (now - lastSwapAt < SWAP_GAP_MS) return
        if (end in 0 until pos) return
        val p = part ?: return
        lastSwapAt = now
        swaps++
        swap = true
        reportNext = true
        tuneAt = 0L   // la próxima medida parte con la conexión nueva ya abierta
        log("películas: buffer ${bufferedMs / 1000} s, llega %.1f Mbps y gasta %.1f: cambio la conexión".format(arrival / 1e6, need / 1e6))
        p.cancel()
    }

    override fun close() {
        closed = true
        part?.let { it.cancel(); it.close() }
        part = null
    }

    private companion object {
        const val MAX_FAILS = 6
        const val RECOVERED_BYTES = 256L * 1024
        const val TUNE_MS = 4_000L
        const val LOW_MS = 15_000L
        const val SWAP_GAP_MS = 20_000L
    }
}
