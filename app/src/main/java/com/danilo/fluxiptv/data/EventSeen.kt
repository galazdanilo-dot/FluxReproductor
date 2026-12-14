package com.danilo.fluxiptv.data

/**
 * Desde cuándo existe cada canal-evento con la hora sola. Sin fecha, uno que la lista nunca borró
 * («COLOMBIA VS CHILE | 21:00 CL», Redworld 14/12/2026) parece de hoy: solo cuentan los que aparecieron
 * después de empezar a llevar la cuenta ([since]) y hace menos de [FRESH_MS]. La primera vez todos son viejos.
 */
data class EventSeen(val since: Long, val first: Map<String, Long>, val last: Map<String, Long>) {
    fun fresh(key: String, now: Long): Boolean {
        val f = first[key] ?: now
        return f > since && now - f < FRESH_MS
    }

    fun record(keys: Collection<String>, now: Long): EventSeen {
        val f = HashMap(first); val l = HashMap(last)
        for (k in keys) { f.putIfAbsent(k, now); l[k] = now }
        val old = l.filterValues { it < now - FORGET_MS }.keys
        return EventSeen(since, f - old, l - old)
    }

    fun encode(): String = buildString {
        append(since)
        for ((k, v) in first) append("\n").append(v).append('\t').append(last[k] ?: v).append('\t').append(k)
    }

    companion object {
        const val FRESH_MS = 20 * 3_600_000L
        private const val FORGET_MS = 3 * 24 * 3_600_000L
        fun empty(now: Long) = EventSeen(now, emptyMap(), emptyMap())
        fun parse(s: String?, now: Long = System.currentTimeMillis()): EventSeen {
            val lines = s.orEmpty().lines()
            val since = lines.firstOrNull()?.toLongOrNull() ?: return empty(now)
            val f = HashMap<String, Long>(); val l = HashMap<String, Long>()
            for (line in lines.drop(1)) {
                val p = line.split('\t', limit = 3); if (p.size < 3) continue
                f[p[2]] = p[0].toLongOrNull() ?: continue; l[p[2]] = p[1].toLongOrNull() ?: continue
            }
            return EventSeen(since, f, l)
        }
    }
}
