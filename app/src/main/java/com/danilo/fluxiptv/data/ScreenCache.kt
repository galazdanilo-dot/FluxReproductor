package com.danilo.fluxiptv.data

/**
 * Lo que una pantalla calcula al abrirse y sirve igual la próxima vez (filas por género, recién
 * agregados): se guarda por clave unos minutos. La clave lleva lo que lo invalida (lista, cuándo se
 * actualizó…). Medido en la Mi Box 27/11: al cambiar de pestaña, Películas/Serie volvía a leer y
 * ordenar todo el catálogo; las lecturas se acumulaban en los 4 núcleos (43 % de la CPU) y la
 * pantalla daba cuadros de 60-90 ms.
 */
class ScreenCache<T>(private val maxAgeMs: Long, private val max: Int = 16) {
    private val map = object : LinkedHashMap<String, Pair<Long, T>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, Pair<Long, T>>) = size > max
    }

    @Synchronized fun get(key: String, now: Long = System.currentTimeMillis()): T? =
        map[key]?.takeIf { now - it.first <= maxAgeMs }?.second

    @Synchronized fun put(key: String, value: T, now: Long = System.currentTimeMillis()) { map[key] = now to value }
}
