package com.danilo.fluxiptv.player

import android.content.Context

/**
 * Lo que la app aprendió de cada canal en vivo:
 * - el formato que le funcionó (TS o HLS), si es distinto del elegido en Ajustes;
 * - el buffer que necesitó (si se cortaba seguido y hubo que agrandarlo).
 *
 * Así, al volver a un canal problemático, parte directo con lo que sirve en vez de repetir
 * todos los intentos fallidos (TS → HLS → otra calidad…) cada vez.
 */
class ChannelMemory(ctx: Context) {
    private val sp = ctx.applicationContext.getSharedPreferences("channel_memory", Context.MODE_PRIVATE)

    init {
        // hasta la 1.24 un canal quedaba guardado en HLS por un solo tropiezo, aunque TS le anduviera mejor:
        // se olvidan una vez los formatos aprendidos (los buffers se mantienen)
        if (!sp.getBoolean("formats_v2", false)) {
            val e = sp.edit()
            for ((k, v) in sp.all) {
                val parts = (v as? String)?.split(';') ?: continue
                val buffer = parts.getOrNull(1).orEmpty()
                if (buffer.isEmpty()) e.remove(k) else e.putString(k, ";$buffer;${parts.getOrNull(2).orEmpty()}")
            }
            e.putBoolean("formats_v2", true).apply()
        }
    }

    data class Entry(val format: String?, val buffer: String?)

    private fun key(pid: Long, streamId: String) = "$pid|$streamId"

    fun get(pid: Long, streamId: String): Entry? {
        val raw = sp.getString(key(pid, streamId), null) ?: return null
        val parts = raw.split(';')
        return Entry(parts.getOrNull(0)?.ifBlank { null }, parts.getOrNull(1)?.ifBlank { null })
    }

    /** Guarda el formato que funcionó; si es el mismo de Ajustes no hace falta recordarlo. */
    fun rememberFormat(pid: Long, streamId: String, format: String, defaultFormat: String) {
        val old = get(pid, streamId)
        save(pid, streamId, format.takeIf { it != defaultFormat }, old?.buffer)
    }

    fun rememberBuffer(pid: Long, streamId: String, buffer: String) {
        val old = get(pid, streamId)
        save(pid, streamId, old?.format, buffer)
    }

    /** Vuelve a la reserva de Ajustes para este canal (el formato aprendido se mantiene) */
    fun forgetBuffer(pid: Long, streamId: String) {
        val old = get(pid, streamId) ?: return
        save(pid, streamId, old.format, null)
    }

    fun clearAll() { sp.edit().clear().apply() }

    private fun save(pid: Long, streamId: String, format: String?, buffer: String?) {
        val e = sp.edit()
        if (format == null && buffer == null) e.remove(key(pid, streamId))
        else e.putString(key(pid, streamId), "${format.orEmpty()};${buffer.orEmpty()};${System.currentTimeMillis()}")
        e.apply()
        prune()
    }

    /** Máximo ~500 canales recordados: se olvidan los más antiguos. */
    private fun prune() {
        val all = sp.all.filterValues { it is String }
        if (all.size <= 500) return
        val oldest = all.entries
            .sortedBy { (it.value as? String)?.substringAfterLast(';')?.toLongOrNull() ?: 0L }
            .take(all.size - 400)
        val e = sp.edit()
        oldest.forEach { e.remove(it.key) }
        e.apply()
    }
}
