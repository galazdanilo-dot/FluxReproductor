package com.danilo.fluxiptv.player

import kotlin.math.abs

/**
 * Reglas para no quedar en negro cuando el servidor falla (Mi Box, 10/12/2026): el servidor 64.31.56.62
 * dio 403 a las dos listas, porque ambas redirigen ahí, y saltar de una a otra no servía. Después la
 * imagen quedaba en la versión liviana (2MB) aunque la HD ya anduviera.
 */
object Recovery {
    /** Espera entre reintentos de un canal en vivo que ya agotó los intentos rápidos (no se rinde) */
    const val SLOW_RETRY_MS = 15_000L
    /** Cada cuánto se prueba, sin cortar la imagen, si la versión de mejor calidad volvió */
    const val PROBE_EVERY_MS = 60_000L

    /**
     * La lista de [listHost] usa el mismo servidor que rechazó la conexión ([refusingHost]): es ese
     * servidor, o hace poco nos redirigió a él ([redirects]: servidor de la lista → servidores a los que mandó).
     */
    fun sameServer(refusingHost: String?, listHost: String, redirects: Map<String, Set<String>>): Boolean {
        if (refusingHost.isNullOrBlank()) return false
        return listHost.equals(refusingHost, true) || redirects[listHost.lowercase()].orEmpty().any { it.equals(refusingHost, true) }
    }

    /** La prueba trajo video: TS con datos de sobra o una lista HLS válida (no una página de error) */
    fun probeOk(code: Int, contentType: String?, head: ByteArray): Boolean {
        if (code != 200) return false
        val ct = contentType?.lowercase().orEmpty()
        val text = head.take(16).toByteArray().toString(Charsets.US_ASCII)
        if (text.startsWith("#EXTM3U")) return true
        if (ct.startsWith("text/")) return false
        return head.size >= 64 * 1024
    }

    /**
     * Vale la pena probar la versión de antes: es de mejor calidad y probarla no corta lo que se ve.
     * En la misma cuenta la prueba ocupa una conexión más (con 1 sola, el servidor cortaría la actual);
     * en otra cuenta (la lista de antes) su conexión está libre.
     */
    fun shouldProbe(currentRank: Int, originalRank: Int, sameAccount: Boolean, maxConnections: Int): Boolean =
        originalRank > currentRank && (!sameAccount || maxConnections >= 2)

    /** Dos frecuencias que en la práctica son la misma (59,94 y 60; 23,976 y 24): no se cambia la TV */
    fun sameRate(a: Float, b: Float): Boolean = abs(a - b) < 0.1f
}
