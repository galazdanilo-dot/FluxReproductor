package com.danilo.fluxiptv.data

/**
 * Valores guardados por clave con su hora, hasta [max] (se va el más viejo). Para la agenda de cada día:
 * Próximamente pide 6 días y con una sola casilla cada uno borraba el anterior (10/12/2026).
 */
class DayMemo<V>(private val max: Int) {
    private val map = LinkedHashMap<String, Pair<Long, V>>()

    @Synchronized fun get(key: String, maxAgeMs: Long, now: Long = System.currentTimeMillis()): V? =
        map[key]?.takeIf { now - it.first < maxAgeMs }?.second

    @Synchronized fun put(key: String, value: V, at: Long = System.currentTimeMillis()) {
        map.remove(key)
        map[key] = at to value
        while (map.size > max) map.remove(map.keys.first())
    }
}
