package com.danilo.fluxiptv.data.cloud

import com.danilo.fluxiptv.data.UserStore

/** Decide qué sube y qué baja (sin Android ni internet, para probarlo) */
object SyncPlan {
    /** Un dato: cuándo cambió (hora del servidor), qué dice y si está borrado */
    data class Mark(val at: Long, val sig: String, val gone: Boolean = false)

    data class Plan(val push: List<String>, val pull: List<String>, val erase: List<String>) {
        val empty get() = push.isEmpty() && pull.isEmpty() && erase.isEmpty()
    }

    /**
     * [base]: cómo quedó cada dato la última vez que se sincronizó; [remote]: lo que cambió en la nube desde entonces.
     * [mayDelete]: si lo que falta aquí se puede dar por borrado (no, si falta porque se quitó la lista entera).
     */
    fun plan(local: Map<String, Mark>, base: Map<String, Mark>, remote: Map<String, Mark>, mayDelete: (String) -> Boolean): Plan {
        val push = ArrayList<String>(); val pull = ArrayList<String>(); val erase = ArrayList<String>()
        for ((id, l) in local) {
            val b = base[id]; val r = remote[id]
            val changed = b == null || b.gone || b.sig != l.sig
            when {
                r == null -> if (changed) push += id
                !r.gone && r.sig == l.sig -> Unit
                changed && l.at >= r.at -> push += id
                else -> pull += id
            }
        }
        for ((id, r) in remote) if (id !in local && !r.gone && (base[id]?.let { r.at > it.at } != false)) pull += id
        for ((id, b) in base) if (id !in local && !b.gone && id !in pull && remote[id]?.gone != true && mayDelete(id)) erase += id
        return Plan(push, pull, erase)
    }

    /** Hora de un cambio según el servidor: corrige el reloj de la TV y nunca queda en el futuro */
    fun serverTime(localAt: Long, offset: Long, serverNow: Long): Long = minOf(localAt + offset, serverNow)

    const val MAIN = "main"

    /** Con qué perfil de la nube ([remote]: id -> nombre) va cada uno de este equipo; los que no están, id nuevo */
    fun joinProfiles(local: List<UserStore.Profile>, known: Map<Long, String>, remote: Map<String, String>, newId: () -> String): Map<Long, String> {
        val out = LinkedHashMap<Long, String>()
        val used = known.filterKeys { k -> local.any { it.id == k } }.values.toMutableSet()
        for (p in local) out[p.id] = when {
            p.id == 0L -> MAIN
            known[p.id] != null -> known.getValue(p.id)
            else -> remote.entries.firstOrNull { it.key != MAIN && it.key !in used && it.value.trim().equals(p.name.trim(), true) }?.key ?: newId()
        }.also { used += it }
        return out
    }

    fun mixRecents(first: List<String>, second: List<String>, max: Int): List<String> = (first + second).distinct().take(max)
}
