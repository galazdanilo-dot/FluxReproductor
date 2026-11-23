package com.danilo.fluxiptv.player

/**
 * Paciencia con el 4K: antes de pasar a otra versión del canal se pregunta (con cuenta atrás), y si se
 * pasó por un problema del 4K, se vuelve a probar el 4K cada vez más espaciado (sin pantalla, se prueba aparte).
 */
object Patience4k {
    const val COUNTDOWN_S = 10
    const val SNOOZE_MS = 120_000L                 // tras «Seguir esperando», sin preguntar de nuevo
    private const val FIRST_RETRY_MS = 5 * 60_000L
    private const val MAX_STEPS = 4                // 5, 10, 20, 40, 80 min
    private const val CUSHION_MS = 10_000L

    /** Espera antes de volver al 4K, según cuántas veces ya se volvió en este canal */
    fun retryAfterMs(returns: Int): Long = FIRST_RETRY_MS shl returns.coerceIn(0, MAX_STEPS)

    /** Volver al 4K: buena reserva y sin cortes desde que se bajó (o desde el último corte) */
    fun shouldRetry(now: Long, lightAt: Long, lastStallAt: Long, returns: Int, aheadMs: Long): Boolean =
        aheadMs >= CUSHION_MS && now - maxOf(lightAt, lastStallAt) >= retryAfterMs(returns)

    /** El 4K se arregló solo mientras estaba el aviso */
    fun recovered(playing: Boolean, aheadMs: Long): Boolean = playing && aheadMs >= CUSHION_MS

    /** Calidad de la versión a la que se cambiaría, para el botón «Cambiar a FHD» */
    fun label(targetName: String): String = when (Variants.rank(targetName)) {
        4 -> "4K"
        3 -> "FHD"
        1 -> "SD"
        else -> "HD"
    }

    /** Reconexiones sin datos: se pregunta al 3er intento y luego cada 3 */
    fun askAt(attempt: Int): Boolean = attempt >= 3 && attempt % 3 == 0
}
