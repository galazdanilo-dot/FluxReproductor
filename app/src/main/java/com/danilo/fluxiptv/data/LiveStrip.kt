package com.danilo.fluxiptv.data

/** Los marcadores que se ven sobre el video: qué partidos y en qué orden (sin pantalla, se prueba aparte) */
object LiveStrip {
    private const val NEXT = 3 * 3_600_000L
    private const val MAX = 30

    /**
     * En juego: los de tus equipos, los que tienen canal en tus listas ([withChannel]) y el resto, cada grupo en el
     * orden de Deportes. Después, los que empiezan en las próximas 3 horas. Las ligas ocultas no salen, salvo tu equipo.
     */
    fun pick(games: List<Leagues.Game>, order: List<String>, hidden: Set<String>, mine: (String) -> Boolean,
             withChannel: Set<String>, now: Long): List<Leagues.Game> {
        val shown = games.distinctBy { it.id }.filter { (it.league ?: "?") !in hidden || mine(it.title) }
        val live = shown.filter { it.live }.sortedWith(compareBy({ !mine(it.title) }, { it.id !in withChannel },
            { SportsBoard.leagueRank(it.league, order) }, { it.start }))
        val next = shown.filter { it.state == "pre" && it.start > now && it.start - now <= NEXT }
            .sortedWith(compareBy({ it.start }, { SportsBoard.leagueRank(it.league, order) }))
        return (live + next).take(MAX)
    }

    /** El canal de [streams] que da cada partido, según la agenda (el de mejor calidad). [names]: categoría -> nombre */
    fun channels(games: List<Leagues.Game>, matches: List<WebAgenda.Match>, streams: List<Stream>, names: Map<String, String>): Map<String, Stream> {
        val keys = games.associate { g ->
            g.id to matches.filter { kotlin.math.abs(it.start - g.start) <= 90 * 60_000L && SportsBoard.sameMatch("${it.home} vs ${it.away}", g.title) }
                .flatMap { MatchGuide.channelKeys(it) }.toSet()
        }.filterValues { it.isNotEmpty() }
        if (keys.isEmpty()) return emptyMap()
        val wanted = keys.values.flatten().toSet()
        val best = HashMap<String, Stream>()
        for (s in streams) {
            val k = MatchGuide.channelKey(s.name, names[s.categoryId].orEmpty())?.takeIf { it in wanted } ?: continue
            val old = best[k]
            if (old == null || com.danilo.fluxiptv.player.Variants.rank(s.name) > com.danilo.fluxiptv.player.Variants.rank(old.name)) best[k] = s
        }
        // el de Chile antes que el de otro país
        return keys.mapNotNull { (id, ks) -> ks.sortedByDescending { it.startsWith("CL|") }.firstNotNullOfOrNull { best[it] }?.let { id to it } }.toMap()
    }
}
