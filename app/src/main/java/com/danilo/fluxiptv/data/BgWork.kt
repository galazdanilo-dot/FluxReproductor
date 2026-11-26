package com.danilo.fluxiptv.data

import kotlinx.coroutines.asCoroutineDispatcher
import java.util.concurrent.Executors

/**
 * Cálculos de fondo que nadie espera en el momento (partidos con canales, tu equipo, tendencias, revisar la
 * guía): en hilos de prioridad baja, así Android prefiere la pantalla y moverse con el control no se traba.
 */
object BgWork {
    val dispatcher by lazy {
        Executors.newFixedThreadPool(2) { r ->
            Thread({
                android.os.Process.setThreadPriority(android.os.Process.THREAD_PRIORITY_BACKGROUND)
                r.run()
            }, "flux-bg").apply { isDaemon = true }
        }.asCoroutineDispatcher()
    }
}
