package com.danilo.fluxiptv.data

import com.danilo.fluxiptv.player.CrossList

/**
 * Guía prestada: canales sin guía (My ultra la entrega vacía) toman la del mismo canal en otra
 * lista ("FCL• TNT SPORTS PREMIUM (HD) »3«" usa la de "TNT SPORTS PREMIUM CHILE *FHD" de Xdgo).
 * El mismo canal se reconoce como al cambiar de lista cuando uno se cae (CrossList: nunca otro país).
 */
object GuideBorrow {
    /**
     * id de guía de cada canal de [dst] sin programas -> (lista, id de guía) de donde copiarla.
     * [dstHave] = ids de [dst] que ya tienen guía; [sources] = otras listas con sus canales y los ids con guía.
     */
    fun plan(dst: List<Stream>, dstHave: Set<String>, sources: List<Triple<Long, List<Stream>, Set<String>>>): Map<String, Pair<Long, String>> {
        val out = HashMap<String, Pair<Long, String>>()
        val find = finder(sources)
        for (s in dst) {
            val epg = s.epgId?.takeIf { it.isNotBlank() } ?: continue
            if (epg in dstHave || epg in out) continue
            find(s)?.let { out[epg] = it }
        }
        return out
    }

    /** Canales que la lista trae sin id de guía: streamId -> de dónde copiarla */
    fun missingIds(dst: List<Stream>, sources: List<Triple<Long, List<Stream>, Set<String>>>): Map<String, Pair<Long, String>> {
        val find = finder(sources)
        return dst.filter { it.epgId.isNullOrBlank() }.mapNotNull { s -> find(s)?.let { s.streamId to it } }.toMap()
    }

    /** Id de guía para un canal que no traía: el mismo para todos los que usan el mismo original */
    fun lentId(src: Pair<Long, String>) = "$LENT${src.first}:${src.second}"
    const val LENT = "flux:"

    /** La lista se actualiza y vuelve sin id: se conserva el que se le había puesto */
    fun keepLent(batch: List<Stream>, lent: Map<String, String>): List<Stream> =
        if (lent.isEmpty()) batch else batch.map { s -> if (s.epgId.isNullOrBlank()) lent[s.streamId]?.let { s.copy(epgId = it) } ?: s else s }

    private fun finder(sources: List<Triple<Long, List<Stream>, Set<String>>>): (Stream) -> Pair<Long, String>? {
        // agrupados por nombre limpio una sola vez: comparar cada canal contra los miles de la otra
        // lista recalculando nombres dejaba la CPU al 100 % varios minutos
        val usable = sources.map { (pid, streams, have) ->
            pid to streams.filter { s -> s.epgId?.let { it in have } == true }.groupBy { WebChannel.key(it.name) }
        }
        return { s ->
            WebChannel.key(s.name)?.let { key ->
                usable.firstNotNullOfOrNull { (pid, byKey) -> byKey[key]?.let { CrossList.pick(s.name, it).firstOrNull() }?.let { pid to it.epgId!! } }
            }
        }
    }
}
