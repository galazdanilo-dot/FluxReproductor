package com.danilo.fluxiptv.player

/**
 * Película o serie que cambió de número en el servidor (la lista se actualizó): el número guardado en
 * «Continuar viendo» da 404 y antes se reintentaba sin fin. Se busca la misma por nombre en la lista
 * actual (sin pantalla, se prueba aparte).
 */
object MovedVod {
    fun isVodUrl(path: String) = path.contains("/movie/") || path.contains("/series/")

    /** El servidor dice que ya no existe (no tiene sentido reintentar) */
    fun gone(code: Int) = code == 404 || code == 410

    /** Número nuevo de la película con el mismo nombre exacto, o null si no hay otra */
    fun pick(name: String, oldId: String, candidates: List<Pair<String, String>>): String? {
        val n = name.trim().lowercase()
        return candidates.firstOrNull { (id, cname) -> id != oldId && cname.trim().lowercase() == n }?.first
    }

    /** "movie:12" con el número nuevo -> "movie:77" (para no perder dónde ibas) */
    fun newKey(oldKey: String, newId: String) = oldKey.substringBeforeLast(':') + ":" + newId
}
