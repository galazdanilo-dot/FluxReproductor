package com.danilo.fluxiptv.player

/**
 * Empalme de un canal TS en vivo tras reconectar "por debajo" ([PlayerSource]).
 *
 * Al reabrir la conexión muchos servidores vuelven a mandar desde 10–15 s ATRÁS (su propio
 * búfer). Pegado a continuación, el reproductor recibe tiempos que retroceden: el audio da
 * "timestamp discontinuity" y en la TV TCL el video se queda congelado con 12–23 s de reserva
 * hasta que la app reconecta del todo (medido en ESPN 2: retrocesos de 11,5 y 15,3 s).
 *
 * Empalme sin huecos (1.23): cada pista se entrega por PES COMPLETOS. Los paquetes de un PES se
 * retienen hasta que empieza el siguiente de esa pista (unos pocos cuadros). Si la conexión se corta
 * a mitad de un PES, ese trozo a medias se descarta y se toma entero de la conexión nueva. Antes se
 * entregaba a medias y la conexión nueva seguía desde el PES siguiente: se perdía o repetía un pedazo
 * de audio de menos de 0,2 s (ExoPlayer no corrige eso) y el audio quedaba adelantado o atrasado
 * hasta cambiar de canal, sumándose en cada empalme (TCL, 14/11).
 *
 * Tras una reconexión, por cada pista se descarta lo ya entregado y se deja pasar desde el primer PES
 * posterior al último entregado entero. Si la conexión nueva no trae ese PES (el servidor saltó hacia
 * adelante), el video espera un cuadro clave. Si el servidor reinició su reloj (salto de más de 1 min)
 * o algo no calza, deja pasar todo.
 */
class TsSplice {
    private class Track {
        var done = -1L                         // tiempo del último PES entregado entero
        var heldTs = -1L                       // tiempo del PES retenido (a medias)
        var held = ByteArray(16 * 1024)
        var heldLen = 0
        var keyMarked = false                  // la pista marca cuadros clave
        var audio = false                      // pista de audio (según el stream_id del PES)
        var caught = true                      // ya al día tras la reconexión
        var expect = -1L                       // tras reconectar: el PES que se había quedado a medias
    }

    private val tracks = HashMap<Int, Track>()
    private val notes = StringBuilder()           // salto de cada pista en el empalme (para el registro)
    private val pkt = ByteArray(PACKET)
    private var pktLen = 0
    private var filtering = false
    private var droppedBytes = 0L

    /** Datos descartados en total (para el registro) */
    var dropped = 0L
        private set

    /**
     * Empalmes en que el audio NO quedó continuo (el servidor saltó hacia adelante o reinició su
     * reloj): falta o sobra un trozo de audio y ExoPlayer no corrige saltos de menos de 0,2 s, así que
     * el audio queda corrido. Quien reproduce renueva la salida de audio al ver que esto sube.
     */
    @Volatile var audioJumps = 0
        private set

    /**
     * Empalmes en que el servidor saltó varios segundos hacia adelante (no repitió lo que mandó
     * mientras estuvo callado). Ese hueco ExoPlayer no lo cruza bien: el audio da "Unexpected audio
     * track timestamp discontinuity", la reserva cae a 0 y el canal terminaba recargándose varias
     * veces seguidas, ~30 s cortado (TCL, Dep. Santa Cruz 15/11 18:46: salto de 6,4 s). Quien
     * reproduce recarga el canal limpio apenas esto sube.
     */
    @Volatile var bigJumps = 0
        private set

    /** Cómo terminó el último empalme (para el registro) */
    var lastNote = ""
        private set

    /** Salto de cada pista en el último empalme: " · audio exacto · video +1200 ms (cuadro clave)" */
    val trackNotes: String get() = notes.toString()

    // salida pendiente
    private var out = ByteArray(64 * 1024)
    private var outPos = 0
    private var outLen = 0

    val isFiltering get() = filtering
    fun hasOutput() = outPos < outLen

    /** Se reabrió la conexión: desde ahora se filtra lo repetido */
    fun reconnected() {
        pktLen = 0                             // lo que quedó a medias de la conexión anterior no sirve
        if (tracks.values.none { it.done >= 0 || it.heldTs >= 0 }) {
            tracks.values.forEach { it.heldLen = 0; it.heldTs = -1 }
            return                             // aún no se vio ningún PES con tiempo: no hay con qué comparar
        }
        filtering = true
        droppedBytes = 0
        notes.setLength(0)
        for (t in tracks.values) {
            // el PES a medias se bota: se pedirá entero a la conexión nueva
            if (t.heldLen > 0) { droppedBytes += t.heldLen; dropped += t.heldLen }
            t.expect = t.heldTs
            t.heldLen = 0; t.heldTs = -1
            t.caught = t.done < 0              // pista sin nada entregado: no hay con qué comparar
        }
    }

    /** Recibe lo leído y deja en la salida lo que se entrega */
    fun filter(b: ByteArray, off: Int, len: Int) {
        var i = off
        val end = off + len
        while (i < end) {
            if (pktLen == 0 && b[i] != SYNC) {
                // fuera de sincronía: tal cual (si no se está filtrando)
                if (!filtering) emit(b, i, 1)
                i++; continue
            }
            val n = minOf(PACKET - pktLen, end - i)
            System.arraycopy(b, i, pkt, pktLen, n)
            pktLen += n; i += n
            if (pktLen == PACKET) { pktLen = 0; handle(pkt) }
        }
    }

    /** Copia salida pendiente al búfer del reproductor */
    fun drain(b: ByteArray, off: Int, len: Int): Int {
        val n = minOf(len, outLen - outPos)
        System.arraycopy(out, outPos, b, off, n)
        outPos += n
        if (outPos == outLen) { outPos = 0; outLen = 0 }
        return n
    }

    /** Deja pasar todo de nuevo */
    private fun stop(why: String) {
        if (filtering) { audioJumps++; lastNote = why }
        filtering = false
        for (t in tracks.values) t.caught = true
    }

    private fun emit(b: ByteArray, off: Int, len: Int) {
        if (outLen + len > out.size) out = out.copyOf(maxOf(out.size * 2, outLen + len))
        System.arraycopy(b, off, out, outLen, len)
        outLen += len
    }

    private fun hold(t: Track, p: ByteArray) {
        if (t.heldLen + PACKET > t.held.size) t.held = t.held.copyOf(maxOf(t.held.size * 2, t.heldLen + PACKET))
        System.arraycopy(p, 0, t.held, t.heldLen, PACKET)
        t.heldLen += PACKET
        // un PES enorme (o una pista que nunca marca el siguiente): no retener sin límite
        if (t.heldLen >= MAX_HELD) { emit(t.held, 0, t.heldLen); t.heldLen = 0; t.done = t.heldTs }
    }

    /** El PES retenido está completo: se entrega */
    private fun release(t: Track) {
        if (t.heldLen > 0) { emit(t.held, 0, t.heldLen); t.heldLen = 0 }
        if (t.heldTs >= 0) t.done = t.heldTs
        t.heldTs = -1
    }

    private fun handle(p: ByteArray) {
        val pusi = p[1].toInt() and 0x40 != 0
        val pid = ((p[1].toInt() and 0x1F) shl 8) or (p[2].toInt() and 0xFF)
        val afc = (p[3].toInt() shr 4) and 3
        var o = 4
        var key = false
        if (afc and 2 != 0) {
            val alen = p[4].toInt() and 0xFF
            if (alen > 0) key = p[5].toInt() and 0x40 != 0   // random_access_indicator
            o = 5 + alen
        }
        var ts = -1L
        val pesStart = pusi && afc and 1 != 0 && o + 14 <= PACKET &&
            p[o].toInt() == 0 && p[o + 1].toInt() == 0 && p[o + 2].toInt() == 1
        if (pesStart) {
            val flags = (p[o + 7].toInt() shr 6) and 3
            if (flags == 3 && o + 19 <= PACKET) ts = readTs(p, o + 14)       // DTS
            else if (flags >= 2) ts = readTs(p, o + 9)                        // PTS
        }

        var t = tracks[pid]
        if (t == null) {
            // tablas (PAT/PMT), relleno y pistas sin tiempos: pasan tal cual
            if (ts < 0) { emit(p, 0, PACKET); return }
            t = Track().also { tracks[pid] = it }
        }
        if (ts >= 0 && key) t.keyMarked = true
        if (pesStart) { val sid = p[o + 3].toInt() and 0xFF; t.audio = sid in 0xC0..0xDF || sid == 0xBD }

        if (!t.caught) {
            // pista que viene repetida tras reconectar: se descarta hasta el PES que corresponde
            val pass = when {
                !pesStart || ts < 0 -> false
                else -> {
                    val d = diff(ts, t.done)
                    when {
                        d < -RESET -> { stop("reloj nuevo"); true }                              // el servidor reinició su reloj
                        d <= 0 -> false                                             // ya entregado
                        // el que se había quedado a medias (o anterior a él): continuidad exacta
                        t.expect >= 0 && diff(ts, t.expect) <= 0 -> true
                        // el servidor saltó hacia adelante: el video espera un cuadro clave
                        t.keyMarked && !key -> false
                        else -> true
                    }
                }
            }
            if (!pass) {
                droppedBytes += PACKET; dropped += PACKET
                if (droppedBytes > MAX_DROP) stop("demasiado repetido")
                return
            }
            t.caught = true
            if (filtering) {
                val g = (if (t.expect >= 0) diff(ts, t.expect) else diff(ts, t.done)) / 90
                notes.append(if (t.audio) " · audio " else " · video ").append(if (t.expect >= 0 && ts == t.expect) "exacto" else "+$g ms")
                if (!t.audio && t.keyMarked) notes.append(" (cuadro clave)")
            }
            if (t.audio && filtering) {
                // continua solo si llegó justo el PES que se había quedado a medias
                val gapMs = (if (t.expect >= 0) diff(ts, t.expect) else diff(ts, t.done)) / 90
                when {
                    t.expect >= 0 && ts == t.expect -> lastNote = "audio continuo"
                    gapMs > BIG_JUMP_MS -> { bigJumps++; lastNote = "el servidor saltó $gapMs ms" }
                    else -> { audioJumps++; lastNote = "audio con salto de $gapMs ms" }
                }
            }
            if (tracks.values.all { it.caught }) filtering = false
            // sigue abajo como un PES nuevo
        }

        if (pesStart && ts >= 0) {
            release(t)          // empieza el PES siguiente: el anterior ya está entero
            t.heldTs = ts
            hold(t, p)
        } else if (t.heldTs >= 0 || t.heldLen > 0) {
            hold(t, p)
        } else {
            emit(p, 0, PACKET)  // continuación de algo que no se retuvo
        }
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
        const val MAX_HELD = 2 * 1024 * 1024            // un PES nunca mide tanto: si pasa, se entrega
        // salto hacia adelante que ya no se arregla renovando el audio. Era 1 s, pero ESPN 7 CL en la Mi Box
        // (22/11) saltaba ~1,3 s y cada vez se recargaba el canal botando 13 s de reserva; el caso que
        // trababa ExoPlayer ~30 s fue de 6,4 s (TCL, 15/11). Los saltos de hasta 3 s se arreglan renovando el audio.
        const val BIG_JUMP_MS = 3_000L
    }
}
