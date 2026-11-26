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
        // agrupados por nombre limpio una sola vez: comparar cada canal contra los miles de la otra
        // lista recalculando nombres dejaba la CPU al 100 % varios minutos
        val usable = sources.map { (pid, streams, have) ->
            pid to streams.filter { s -> s.epgId?.let { it in have } == true }.groupBy { WebChannel.key(it.name) }
        }
        for (s in dst) {
            val epg = s.epgId?.takeIf { it.isNotBlank() } ?: continue
            if (epg in dstHave || epg in out) continue
            val key = WebChannel.key(s.name) ?: continue
            for ((pid, byKey) in usable) {
                val hit = CrossList.pick(s.name, byKey[key] ?: continue).firstOrNull() ?: continue
                out[epg] = pid to hit.epgId!!
                break
            }
        }
        return out
    }
}
