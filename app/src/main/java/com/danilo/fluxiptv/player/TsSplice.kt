package com.danilo.fluxiptv.player

/**
 * Empalme de un canal TS en vivo tras reconectar "por debajo" ([PlayerSource]).
 *
 * Al reabrir la conexión muchos servidores vuelven a mandar desde 10–15 s ATRÁS (su propio
 * búfer). Pegado a continuación, el reproductor recibe tiempos que retroceden: el audio da
 * "timestamp discontinuity" y en la TV TCL el video se queda congelado con 12–23 s de reserva
 * hasta que la app reconecta del todo (medido en ESPN 2: retrocesos de 11,5 y 15,3 s).
 *
 * Mientras todo va bien solo mira los paquetes (anota el último tiempo de cada pista). Tras una
 * reconexión, por cada pista descarta lo que ya se había recibido y deja pasar desde el primer
 * paquete con tiempo posterior (en video, además, desde un cuadro clave si el canal los marca).
 * Si el servidor reinició su reloj (salto de más de 1 min) o algo no calza, deja pasar todo.
 */
class TsSplice {
    private val last = HashMap<Int, Long>()        // pid → último DTS/PTS visto (90 kHz)
    private val keyMarked = HashSet<Int>()         // pids que marcan cuadros clave
    private val caught = HashSet<Int>()            // pids ya al día tras la reconexión
    private val pkt = ByteArray(PACKET)
    private var pktLen = 0
    private var filtering = false
    private var droppedBytes = 0L

    /** Datos descartados en total (para el registro) */
    var dropped = 0L
        private set

    // salida pendiente cuando se filtra (los paquetes que se quedan)
    private var out = ByteArray(64 * 1024)
    private var outPos = 0
    private var outLen = 0

    val isFiltering get() = filtering
    fun hasOutput() = outPos < outLen

    /** Se reabrió la conexión: desde ahora se filtra lo repetido */
    fun reconnected() {
        if (last.isEmpty()) return       // aún no se vio ningún paquete con tiempo: no hay con qué comparar
        filtering = true
        caught.clear()
        droppedBytes = 0
        pktLen = 0                        // lo que quedó a medias de la conexión anterior no sirve
    }

    /** Modo normal: los bytes pasan tal cual, solo se anotan los tiempos */
    fun observe(b: ByteArray, off: Int, len: Int) = feed(b, off, len, keep = false)

    /** Modo filtro: recibe lo leído y deja en la salida los paquetes que sirven */
    fun filter(b: ByteArray, off: Int, len: Int) = feed(b, off, len, keep = true)

    /** Copia salida pendiente al búfer del reproductor */
    fun drain(b: ByteArray, off: Int, len: Int): Int {
        val n = minOf(len, outLen - outPos)
        System.arraycopy(out, outPos, b, off, n)
        outPos += n
        if (outPos == outLen) { outPos = 0; outLen = 0 }
        return n
    }

    private fun feed(b: ByteArray, off: Int, len: Int, keep: Boolean) {
        var i = off
        val end = off + len
        while (i < end) {
            if (pktLen == 0) {
                // buscar el byte de sincronía
                if (b[i] != SYNC) {
                    if (keep && !filtering) emit(b, i, 1)
                    i++; continue
                }
            }
            val n = minOf(PACKET - pktLen, end - i)
            System.arraycopy(b, i, pkt, pktLen, n)
            pktLen += n; i += n
            if (pktLen == PACKET) {
                pktLen = 0
                val pass = handle(pkt)
                if (keep) {
                    if (pass) emit(pkt, 0, PACKET)
                    else { droppedBytes += PACKET; dropped += PACKET }
                    if (filtering && droppedBytes > MAX_DROP) stop()
                }
            }
        }
    }

    /** Deja pasar todo de nuevo (también lo que estaba a medias) */
    private fun stop() {
        filtering = false
        if (pktLen > 0) { emit(pkt, 0, pktLen); }
        // el paquete a medias ya salió: lo que siga se arma desde cero
        pktLen = 0
    }

    private fun emit(b: ByteArray, off: Int, len: Int) {
        if (outLen + len > out.size) out = out.copyOf(maxOf(out.size * 2, outLen + len))
        System.arraycopy(b, off, out, outLen, len)
        outLen += len
    }

    /** Lee un paquete: anota su tiempo y dice si se queda (siempre true fuera del filtro) */
    private fun handle(p: ByteArray): Boolean {
        val pusi = p[1].toInt() and 0x40 != 0
        val pid = ((p[1].toInt() and 0x1F) shl 8) or (p[2].toInt() and 0xFF)
        val afc = (p[3].toInt() shr 4) and 3
        var o = 4
        var key = false
        if (afc and 2 != 0) {
            val alen = p[4].toInt() and 0xFF
            if (alen > 0 && 5 < PACKET) key = p[5].toInt() and 0x40 != 0   // random_access_indicator
            o = 5 + alen
        }
        var ts = -1L
        if (pusi && afc and 1 != 0 && o + 14 <= PACKET &&
            p[o].toInt() == 0 && p[o + 1].toInt() == 0 && p[o + 2].toInt() == 1) {
            val flags = (p[o + 7].toInt() shr 6) and 3
            if (flags == 3 && o + 19 <= PACKET) ts = readTs(p, o + 14)       // DTS
            else if (flags >= 2) ts = readTs(p, o + 9)                        // PTS
        }
        if (ts >= 0 && key) keyMarked += pid

        if (!filtering || pid !in last || pid in caught) {
            if (ts >= 0) last[pid] = ts
            return true
        }
        // pista que viene repetida: se descarta hasta el primer paquete posterior a lo ya recibido
        if (ts < 0) return false
        val d = diff(ts, last.getValue(pid))
        if (d < -RESET) { stop(); last[pid] = ts; return true }      // el servidor reinició su reloj
        if (d <= 0) return false
        if (pid in keyMarked && !key) return false                      // esperar un cuadro clave
        caught += pid
        last[pid] = ts
        if (caught.containsAll(last.keys)) filtering = false
        return true
    }

    private fun readTs(p: ByteArray, o: Int): Long =
        ((p[o].toLong() and 0x0E) shl 29) or
            ((p[o + 1].toLong() and 0xFF) shl 22) or ((p[o + 2].toLong() and 0xFE) shl 14) or
            ((p[o + 3].toLong() and 0xFF) shl 7) or ((p[o + 4].toLong() and 0xFE) shr 1)

    /** a − b en un reloj de 33 bits que da la vuelta */
    private fun diff(a: Long, b: Long): Long {
        var d = (a - b) and WRAP_MASK
        if (d > WRAP_MASK / 2) d -= WRAP_MASK + 1
        return d
    }

    private companion object {
        const val PACKET = 188
        const val SYNC = 0x47.toByte()
        const val WRAP_MASK = (1L shl 33) - 1
        const val RESET = 90_000L * 60                  // más de 1 min atrás: reloj nuevo, no repetición
        const val MAX_DROP = 40L * 1024 * 1024          // nunca descartar más de 40 MB seguidos
    }
}
