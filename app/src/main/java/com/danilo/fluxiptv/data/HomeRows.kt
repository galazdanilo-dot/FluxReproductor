package com.danilo.fluxiptv.data

/** Filas de Inicio: cuáles se ven y en qué orden (se guarda como "team,-rec,cont": "-" = oculta) */
object HomeRows {
    val all: List<Pair<String, String>> = listOf(
        "team" to "Tu equipo",
        "rec" to "Visto recientemente",
        "cont" to "Continuar viendo",
        "newEp" to "Episodios nuevos",
        "news" to "Series nuevas",
        "nextEp" to "Próximo episodio",
        "matches" to "Partidos de hoy",
        "favs" to "Favoritos",
        "parati" to "Para ti",
        "trm" to "Películas en tendencia",
        "trs" to "Series en tendencia",
        "mfav" to "Películas favoritas",
        "sfav" to "Series favoritas",
        "sports" to "Deportes en vivo",
        "most" to "Tus más vistos",
        "recs" to "Grabaciones",
    )
    private val keys = all.map { it.first }.toSet()

    fun label(key: String) = all.firstOrNull { it.first == key }?.second ?: key

    /** «Tu equipo» va siempre primero en Inicio (se puede ocultar, no bajar) */
    const val PINNED = "team"

    /**
     * (clave, visible) en el orden guardado; las filas nuevas que no estaban, al final y visibles.
     * «Episodios nuevos» y «Series nuevas» entran después de «Continuar viendo»: al final de Inicio no se vería.
     */
    fun parse(saved: String): List<Pair<String, Boolean>> {
        val out = saved.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            .map { if (it.startsWith("-")) it.drop(1) to false else it to true }
            .filter { it.first in keys }.distinctBy { it.first }.toMutableList()
        val cont = out.indexOfFirst { it.first == "cont" }
        if (cont >= 0 && out.none { it.first == "news" }) out.add(cont + 1, "news" to true)
        if (cont >= 0 && out.none { it.first == "newEp" }) out.add(cont + 1, "newEp" to true)
        val rows = out + all.map { it.first }.filter { k -> out.none { it.first == k } }.map { it to true }
        return rows.sortedBy { if (it.first == PINNED) 0 else 1 }
    }

    fun encode(rows: List<Pair<String, Boolean>>) = rows.joinToString(",") { (k, v) -> if (v) k else "-$k" }

    fun visible(saved: String): List<String> = parse(saved).filter { it.second }.map { it.first }

    fun toggle(rows: List<Pair<String, Boolean>>, key: String) = rows.map { if (it.first == key) it.first to !it.second else it }

    fun move(rows: List<Pair<String, Boolean>>, key: String, by: Int): List<Pair<String, Boolean>> {
        val i = rows.indexOfFirst { it.first == key }; val j = i + by
        if (i < 0 || j !in rows.indices || key == PINNED || rows[j].first == PINNED) return rows
        return rows.toMutableList().apply { add(j, removeAt(i)) }
    }
}

/** Lo justo de un título para recomendar (sin sinopsis): id, géneros, categoría y nota */
data class StreamLite(val streamId: String, val genre: String?, val categoryId: String, val rating: String?)

/**
 * "Para ti": títulos del catálogo de los mismos géneros que lo que viste o marcaste. Cada género pesa
 * cuántas veces aparece en lo visto; se ordena por ese peso y luego por nota. Sin género, cuenta la categoría.
 */
object ForYou {
    private fun tags(s: StreamLite): Set<String> {
        val g = s.genre?.split(',', '/', '|')?.map { it.trim().lowercase() }?.filter { it.isNotEmpty() }.orEmpty()
        return if (g.isEmpty()) setOf("cat:" + s.categoryId) else g.toSet()
    }

    fun pick(seeds: List<StreamLite>, all: List<StreamLite>, exclude: Set<String>, n: Int): List<String> {
        if (seeds.isEmpty()) return emptyList()
        val weight = HashMap<String, Int>()
        for (s in seeds) for (t in tags(s)) weight[t] = (weight[t] ?: 0) + 1
        val seedIds = seeds.mapTo(HashSet()) { it.streamId }
        return all.asSequence()
            .filter { it.streamId !in seedIds && it.streamId !in exclude }
            .map { it to tags(it).sumOf { t -> weight[t] ?: 0 } }
            .filter { it.second > 0 }
            .sortedWith(compareByDescending<Pair<StreamLite, Int>> { it.second }.thenByDescending { it.first.rating?.replace(',', '.')?.toDoubleOrNull() ?: 0.0 })
            .map { it.first.streamId }.distinct().take(n).toList()
    }
}
