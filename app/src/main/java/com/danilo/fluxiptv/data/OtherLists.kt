package com.danilo.fluxiptv.data

import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

/**
 * Películas y series de las listas que NO están en uso: una vez al día, de a una lista y nunca con un video
 * abierto. Antes solo se actualizaban al usar esa lista, y un estreno que otra ya tenía no salía (25/12/2026).
 */
object OtherLists {
    private const val DAY = 24 * 3_600_000L
    private const val RETRY = 6 * 3_600_000L
    private const val MIN_FREE = 300_000_000L

    /** [lastFull]: última vez que llegó todo; [lastTry]: último intento; [free]: espacio libre en bytes */
    fun catalogDue(now: Long, lastFull: Long, lastTry: Long, free: Long): Boolean =
        now - lastFull >= DAY && now - lastTry >= RETRY && free >= MIN_FREE

    /** El servidor contestó vacío donde antes había títulos: es una falla, no se borra lo guardado */
    fun suspicious(received: Int, saved: Int): Boolean = received == 0 && saved > 0
}

/** Se abrió un video mientras se actualizaba otra lista: se deja para después */
class PausedForVideo : kotlinx.coroutines.CancellationException("video abierto")

/** Pantallas de video abiertas (reproductor o pantalla dividida) */
class Watching {
    private val open = AtomicInteger()
    val now: Boolean get() = open.get() > 0
    fun started() { open.incrementAndGet() }
    fun stopped() { open.decrementAndGet() }

    companion object { val screens = Watching() }
}

/** Memoria con vencimiento */
class AgedCache<T : Any>(private val maxAge: Long) {
    private val map = ConcurrentHashMap<String, Pair<Long, T>>()
    fun get(key: String, now: Long = System.currentTimeMillis()): T? = map[key]?.takeIf { now - it.first <= maxAge }?.second
    fun put(key: String, value: T, now: Long = System.currentTimeMillis()) { map[key] = now to value }
}
