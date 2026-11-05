package com.danilo.fluxiptv.data

import java.text.Normalizer

/**
 * Filas automáticas por género para Películas y Series: el panel informa el género de cada título
 * ("Drama, Crimen" o "Action & Adventure"); aquí se separa, se pasa a español y se agrupa.
 */
object Genres {
    /** id de categoría de una fila automática: "__g:" + nombre normalizado */
    const val PREFIX = "__g:"

    data class Genre(val key: String, val label: String, val count: Int)

    private val ES = mapOf(
        "action" to "Acción", "adventure" to "Aventura", "action & adventure" to "Acción y aventura",
        "animation" to "Animación", "comedy" to "Comedia", "crime" to "Crimen", "documentary" to "Documental",
        "drama" to "Drama", "family" to "Familia", "kids" to "Infantil", "mystery" to "Misterio",
        "news" to "Noticias", "reality" to "Reality", "sci-fi & fantasy" to "Ciencia ficción y fantasía",
        "science fiction" to "Ciencia ficción", "sci-fi" to "Ciencia ficción", "soap" to "Telenovela",
        "talk" to "Entrevistas", "war & politics" to "Bélica y política", "western" to "Western",
        "horror" to "Terror", "thriller" to "Suspenso", "romance" to "Romance", "fantasy" to "Fantasía",
        "history" to "Historia", "music" to "Música", "war" to "Bélica", "tv movie" to "Película de TV",
        "suspense" to "Suspenso", "anime" to "Anime",
    )

    /** Separa "Drama, Crimen / Misterio" en géneros sueltos, ya en español */
    // los textos de género se repiten miles de veces ("Drama, Crimen"): se traducen una vez
    private val splitMemo = java.util.concurrent.ConcurrentHashMap<String, List<String>>()
    private val keyMemo = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun split(raw: String?): List<String> = if (raw.isNullOrEmpty()) emptyList() else splitMemo.getOrPut(raw) { splitRaw(raw) }

    private fun splitRaw(raw: String?): List<String> =
        raw.orEmpty().split(',', '/', '|', ';').mapNotNull { t ->
            val clean = t.trim().trim('.', '-').trim()
            if (clean.length < 3 || clean.length > 40) return@mapNotNull null
            ES[clean.lowercase()]
                ?: clean.replace(" & ", " y ").replaceFirstChar { it.uppercase() }
        }

    /** Clave para agrupar: sin tildes ni mayúsculas ("Acción" = "accion") */
    fun key(label: String): String = keyMemo.getOrPut(label) {
        Normalizer.normalize(label.lowercase(), Normalizer.Form.NFD).replace(RX_MARKS, "").trim()
    }
    private val RX_MARKS = Regex("\\p{Mn}+")

    /**
     * Agrupa los títulos por género: los que tienen al menos [min] títulos, de más a menos
     * (máximo [max] filas). Cada lista conserva el orden del panel.
     */
    fun group(streams: List<StreamGenre>, min: Int = 5, max: Int = 18): List<Pair<Genre, List<StreamGenre>>> {
        val lists = HashMap<String, ArrayList<StreamGenre>>(); val label = HashMap<String, String>()
        for (s in streams) for (g in split(s.genre)) {
            val k = key(g)
            val l = lists.getOrPut(k) { ArrayList() }
            if (l.lastOrNull() !== s) l += s        // "Drama, drama" no lo repite
            label.putIfAbsent(k, g)
        }
        return lists.entries.filter { it.value.size >= min }.sortedByDescending { it.value.size }.take(max)
            .map { Genre(it.key, label.getValue(it.key), it.value.size) to it.value }
    }
}
