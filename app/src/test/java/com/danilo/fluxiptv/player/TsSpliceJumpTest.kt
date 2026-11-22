package com.danilo.fluxiptv.player

import org.junit.Assert.assertEquals
import org.junit.Test

/**
 * Al reconectar, si el servidor se salta un trozo de audio: un salto chico se arregla renovando el
 * audio; solo uno grande obliga a recargar el canal (y botar la reserva). ESPN 7 CL en la Mi Box
 * (22/11): un salto de 1,26 s recargaba el canal con 13 s guardados.
 */
class TsSpliceJumpTest {
    /** Un paquete TS de audio (PID 0x101, stream_id 0xC0) que abre un PES con este PTS */
    private fun audioPes(pts: Long): ByteArray {
        val p = ByteArray(188) { 0xFF.toByte() }
        p[0] = 0x47; p[1] = 0x41; p[2] = 0x01; p[3] = 0x10           // PUSI, PID 0x101, solo carga útil
        val o = 4
        p[o] = 0; p[o + 1] = 0; p[o + 2] = 1; p[o + 3] = 0xC0.toByte() // inicio de PES de audio
        p[o + 4] = 0; p[o + 5] = 0
        p[o + 6] = 0x80.toByte(); p[o + 7] = 0x80.toByte(); p[o + 8] = 5 // solo PTS
        p[o + 9] = (0x21 or ((pts shr 29) and 0x0E).toInt()).toByte()
        p[o + 10] = (pts shr 22).toByte()
        p[o + 11] = (((pts shr 14) and 0xFE) or 1).toByte()
        p[o + 12] = (pts shr 7).toByte()
        p[o + 13] = (((pts shl 1) and 0xFE) or 1).toByte()
        return p
    }

    /** Reconecta tras dos PES y el servidor sigue saltándose [gapMs] */
    private fun spliceWithGap(gapMs: Long): TsSplice {
        val s = TsSplice()
        val a = 90_000L; val b = a + 1_800
        s.filter(audioPes(a), 0, 188)
        s.filter(audioPes(b), 0, 188)
        s.reconnected()
        val c = audioPes(b + gapMs * 90)
        s.filter(c, 0, 188)
        return s
    }

    @Test fun saltoDe1_3sSoloRenuevaElAudio() {
        val s = spliceWithGap(1_260)
        assertEquals(0, s.bigJumps)
        assertEquals(1, s.audioJumps)
    }

    @Test fun saltoDe6sRecarga() {
        val s = spliceWithGap(6_400)
        assertEquals(1, s.bigJumps)
    }

    @Test fun sinSaltoEsContinuo() {
        val s = spliceWithGap(0)
        assertEquals(0, s.bigJumps)
        assertEquals(0, s.audioJumps)
    }
}
