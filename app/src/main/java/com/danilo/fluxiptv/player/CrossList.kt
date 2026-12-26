package com.danilo.fluxiptv.player

import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.WebChannel

/**
 * El mismo canal en otra lista, para cuando se cae en todas sus versiones de la lista en uso
 * ("TNT SPORTS PREMIUM CHILE *FHD" de Xdgo -> "FCL• TNT SPORTS PREMIUM (HD) »3«" de My ultra).
 * Se compara por el nombre limpio de WebChannel (sin etiquetas, calidad ni país) y se descartan las
 * señales de otro país: "ESPN 4 AR" no pasa el mismo partido que "ESPN 4 CL".
 */
object CrossList {
    // también sin número pegado delante: «NU9VE» no es de Venezuela
    private val countryRx = Regex("(^|[^A-Z0-9])(AR|ARG|MX|MEX|CO|COL|PE|PER|UY|URU|EC|VE|BO|PY|BR|US|USA|ES|ESP|UK|PT|DE|IT|FR)([^A-Z]|$)")
    private val chileRx = Regex("(^|[^A-Z])(CL|CHI|CHILE)([^A-Z]|$)")
    private val tagRx = Regex("^\\s*([A-Z]{1,5})\\s*•")

    /** País que dice el nombre: la etiqueta delante ("FCL•" = Chile) o la sigla ("ESPN 4 AR") */
    internal fun country(name: String): String? {
        val up = name.uppercase()
        tagRx.find(up)?.groupValues?.get(1)?.let { t -> if (t.endsWith("CL")) return "CL" }
        val clean = Variants.base(up.replace(tagRx, " "))
        return when {
            chileRx.containsMatchIn(clean) -> "CL"
            else -> countryRx.find(clean)?.groupValues?.get(2)
        }
    }

    /** Candidatos de [others] para el canal [current], el mejor primero (máx. 3) */
    fun pick(current: String, others: List<Stream>): List<Stream> {
        val key = WebChannel.key(current) ?: return emptyList()
        if (key.length < 3) return emptyList()
        val mine = country(current)
        return others.asSequence()
            .filter { WebChannel.key(it.name) == key }
            .filter { s -> val c = country(s.name); c == null || mine == null && c == "CL" || c == mine }
            .sortedWith(compareByDescending<Stream> { country(it.name) == (mine ?: "CL") }
                .thenBy { Variants.preference(current, it.name) })
            .take(3).toList()
    }

    // listas ya probadas para un canal (no volver a la que se cayó y armar un ping-pong)
    private val tried = HashMap<String, Pair<Long, MutableSet<Long>>>()
    private const val TRIED_MS = 10 * 60_000L

    @Synchronized fun markTried(name: String, playlistId: Long, now: Long = System.currentTimeMillis()) {
        val k = WebChannel.key(name) ?: return
        val e = tried[k]?.takeIf { now - it.first < TRIED_MS } ?: (now to mutableSetOf())
        e.second += playlistId
        tried[k] = now to e.second
    }

    @Synchronized fun wasTried(name: String, playlistId: Long, now: Long = System.currentTimeMillis()): Boolean {
        val e = tried[WebChannel.key(name) ?: return false] ?: return false
        return now - e.first < TRIED_MS && playlistId in e.second
    }
}
