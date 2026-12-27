package com.danilo.fluxiptv.data

/** Los filtros de Películas y Series. Se le preguntan a TMDB (las listas muchas veces no traen género, año ni nota) */
data class VodFilter(val series: Boolean, val genre: Int? = null, val years: IntRange? = null, val minVote: Int? = null) {
    /** Consulta de TMDB, sin idioma ni página. El mínimo de votos deja fuera las que tienen un 10 con tres votos */
    fun query(): String = buildString {
        append(if (series) "discover/tv" else "discover/movie").append("?sort_by=vote_count.desc")
        genre?.let { append("&with_genres=").append(it) }
        val date = if (series) "first_air_date" else "primary_release_date"
        years?.let {
            if (it.first > 0) append("&$date.gte=${it.first}-01-01")
            if (it.last < 9999) append("&$date.lte=${it.last}-12-31")
        }
        minVote?.let { append("&vote_average.gte=$it&vote_count.gte=50") }
    }

    companion object {
        val MOVIE_GENRES = listOf(28 to "Acción", 12 to "Aventura", 16 to "Animación", 35 to "Comedia", 80 to "Crimen", 99 to "Documental",
            18 to "Drama", 10751 to "Familia", 14 to "Fantasía", 36 to "Historia", 27 to "Terror", 10402 to "Música", 9648 to "Misterio",
            10749 to "Romance", 878 to "Ciencia ficción", 53 to "Suspenso", 10752 to "Bélica", 37 to "Western")
        val SERIES_GENRES = listOf(10759 to "Acción y aventura", 16 to "Animación", 35 to "Comedia", 80 to "Crimen", 99 to "Documental",
            18 to "Drama", 10751 to "Familia", 10762 to "Infantil", 9648 to "Misterio", 10765 to "Ciencia ficción y fantasía",
            10764 to "Reality", 10766 to "Telenovela", 10768 to "Bélica y política", 37 to "Western")
        val VOTES = listOf(6, 7, 8)

        fun years(now: Int): List<Pair<String, IntRange>> = listOf(
            "$now" to now..now, "${now - 1}" to (now - 1)..(now - 1), "Desde 2020" to 2020..9999, "2010–2019" to 2010..2019,
            "2000–2009" to 2000..2009, "Antes de 2000" to 0..1999)
    }
}

/** Junta varias listas de recomendaciones en una */
object Taste {
    /** Suma puntos por aparecer en más de una y por ir arriba; las listas van de lo más reciente a lo más antiguo */
    fun rank(lists: List<List<Tmdb.Trend>>, keep: (Tmdb.Trend) -> Boolean): List<Tmdb.Trend> {
        val score = LinkedHashMap<Tmdb.Trend, Double>()
        lists.forEachIndexed { n, l -> l.forEachIndexed { i, t -> score[t] = (score[t] ?: 0.0) + 1.0 / (i + 6) / (1 + n * 0.15) } }
        return score.entries.sortedByDescending { it.value }.map { it.key }.filter(keep)
    }
}
