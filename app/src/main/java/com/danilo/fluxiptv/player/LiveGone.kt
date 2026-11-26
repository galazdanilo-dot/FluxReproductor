package com.danilo.fluxiptv.player

/**
 * Canal en vivo que el servidor dice que no existe (404/410). Pasa cuando el proveedor bota la señal
 * (Xdgo, TNT Sports Premium FHD 25/11: 404 en TS y luego en HLS) o se pasó el límite de conexiones.
 * Antes se reintentaba como cualquier corte y se cambiaba de versión recién al 3er intento: ~1 min
 * en negro. Ahora: el otro formato una vez (a veces HLS sale por otro servidor y anda), y después
 * otra versión del canal.
 */
object LiveGone {
    enum class Action { OTHER_FORMAT, OTHER_VERSION, RETRY }

    /** [gone] = cuántos 404 seguidos van en este canal (contando este) */
    fun next(gone: Int, canSwitchFormat: Boolean, hasOtherVersion: Boolean): Action = when {
        gone == 1 && canSwitchFormat -> Action.OTHER_FORMAT
        hasOtherVersion -> Action.OTHER_VERSION
        else -> Action.RETRY
    }

    /** Reintentos del reproductor ante un 404 en vivo: uno (un segmento HLS puede faltar un instante) */
    fun retryLive404(errorCount: Int) = errorCount <= 1
}
