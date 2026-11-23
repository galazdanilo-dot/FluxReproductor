package com.danilo.fluxiptv.player

import com.danilo.fluxiptv.data.BufferProfile

/**
 * Reserva que aprende de cada canal en vivo (sin pantalla, se prueba aparte).
 * Canales que van justos sin llegar a cortarse (ESPN 7: silencios de 6-10 s) nunca subían el buffer, porque
 * eso pedía 3 cortes. Ahora cuentan los avisos: silencio largo del servidor, reconexión propia o reserva
 * baja. 3 avisos en 10 min = la próxima vez el canal parte con más reserva. 30 min sin avisos = se olvida.
 */
object LearnReserve {
    const val SILENCE_MS = 5_000L
    const val LOW_AHEAD_MS = 3_000L
    private const val COOLDOWN_MS = 30_000L       // un mismo tirón trae silencio + reserva baja + reconexión
    private const val WINDOW_MS = 10 * 60_000L
    private const val INCIDENTS = 3
    private const val CLEAN_MS = 30 * 60_000L

    fun isSilence(silenceMs: Long) = silenceMs >= SILENCE_MS
    fun isLow(aheadMs: Long) = aheadMs < LOW_AHEAD_MS

    /** ¿Es un aviso nuevo, o parte del mismo tirón que el anterior? */
    fun newIncident(lastIncidentAt: Long, now: Long): Boolean = lastIncidentAt == 0L || now - lastIncidentAt >= COOLDOWN_MS

    /** ¿Ya hay avisos suficientes para que el canal parta con más reserva la próxima vez? */
    fun learn(incidents: List<Long>, now: Long): Boolean = incidents.count { now - it <= WINDOW_MS } >= INCIDENTS

    /** ¿El canal anduvo bien el rato suficiente para volver a la reserva normal? */
    fun forget(lastIncidentAt: Long, watchingSince: Long, now: Long): Boolean =
        now - maxOf(lastIncidentAt, watchingSince) >= CLEAN_MS

    /** Un escalón más de reserva (null = ya está al máximo) */
    fun next(profile: String): String? = when (profile) {
        BufferProfile.HIGH -> BufferProfile.MAX
        BufferProfile.MAX -> null
        else -> BufferProfile.HIGH
    }
}
