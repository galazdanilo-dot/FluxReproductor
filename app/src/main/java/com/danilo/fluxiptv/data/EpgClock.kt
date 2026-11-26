package com.danilo.fluxiptv.data

/**
 * Hora de la guía de una lista: muchas EPG escriben la hora de otro país (o de Europa marcada como
 * UTC) y todo sale corrido 1-4 h. Se compara con partidos cuya hora real se sabe (la página de
 * partidos y FotMob): el mismo partido en el mismo canal. El bloque de la guía suele empezar 0-30
 * min antes del pitazo (previa), así que se mira la mediana y solo cuenta un desfase de horas.
 */
object EpgClock {
    private const val H = 3_600_000L
    const val MAX_SHIFT_H = 6

    /**
     * Nueva corrección total (minutos) para la lista, o null si está bien. [deltas] = inicio en la
     * guía - pitazo real (ms), ya con la corrección actual [currentMin] aplicada.
     */
    fun suggest(deltas: List<Long>, currentMin: Int): Int? {
        if (deltas.size < 3) return null
        val sorted = deltas.sorted()
        val median = sorted[sorted.size / 2]
        if (kotlin.math.abs(median) < 50 * 60_000L) return null
        val h = Math.round(median.toDouble() / H).toInt()
        if (h == 0) return null
        // que la mayoría diga lo mismo (si no, son previas largas o partidos mal cruzados)
        val agree = deltas.count { kotlin.math.abs(it - h * H) <= 45 * 60_000L }
        if (agree * 10 < deltas.size * 6) return null
        return (currentMin - h * 60).coerceIn(-MAX_SHIFT_H * 60, MAX_SHIFT_H * 60)
    }
}
