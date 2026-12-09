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

    private fun rank(profile: String?) = when (profile) {
        BufferProfile.LOW -> 0
        BufferProfile.HIGH -> 2
        BufferProfile.MAX -> 3
        null -> -1
        else -> 1
    }

    /**
     * Reserva aprendida que hay que usar ya, en el corte que está ocurriendo (null = nada que cambiar).
     * Antes se usaba recién al volver a abrir el canal: ESPN PREMIUM CL (09/12/2026) llevaba 7 avisos en
     * 10 min y seguía con 3-7 s de reserva y cortes. En el corte la imagen ya está detenida: rearmar el
     * reproductor con más reserva cuesta unos segundos más esa vez y deja ~12 s de margen.
     */
    fun applyNow(learned: String?, inUse: String?): String? = learned?.takeIf { rank(it) > rank(inUse) }
}

