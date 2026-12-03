package com.danilo.fluxiptv.data


/**
 * Marcadores para los partidos que ESPN no trae (la Primera B chilena sale de la página de partidos,
 * que solo dice la hora). Antes venían de FotMob; desde el 02/12/2026 FotMob pide una firma (401) y
 * vienen de 365Scores ([Scores365]). Si deja de responder, la tarjeta sigue mostrando la hora.
 */
object FotMobScores {
    data class Score(val home: String, val away: String, val start: Long, val scoreHome: Int, val scoreAway: Int,
                     val finished: Boolean, val minute: String, val status: String = "")

    /** Los partidos de 365Scores ya empezados, como marcadores para los de la página */
    fun fromGames(games: List<Leagues.Game>): List<Score> = games.filter { it.state != "pre" && it.scoreHome != null && it.scoreAway != null }
        .map { Score(it.home.first(), it.away.first(), it.start, it.scoreHome!!.toInt(), it.scoreAway!!.toInt(), it.done, it.detail, it.statusName) }

    /** Pone el marcador a los partidos de la página ("web:…"); los de ESPN ya traen el suyo */
    fun apply(games: List<Leagues.Game>, scores: List<Score>): List<Leagues.Game> = games.map { g ->
        if (!g.id.startsWith("web:")) return@map g
        val title = "${g.home.first()} vs ${g.away.first()}"
        val s = scores.firstOrNull { kotlin.math.abs(it.start - g.start) <= 3 * 3_600_000L && Agenda.sameTeams("${it.home} vs ${it.away}", title) }
            // cada fuente abrevia distinto («SM Arica» / «San Marcos»): a la misma hora basta un equipo igual
            ?: scores.filter { kotlin.math.abs(it.start - g.start) <= 15 * 60_000L && oneTeam(g, it) != 0 }.singleOrNull()
            ?: return@map g
        // los equipos pueden venir al revés en cada fuente
        val order = Agenda.teamsOrder(title, "${s.home} vs ${s.away}")
        val swapped = if (order != 0) order < 0 else oneTeam(g, s) < 0
        val (sh, sa) = if (swapped) s.scoreAway to s.scoreHome else s.scoreHome to s.scoreAway
        g.copy(state = if (s.finished) "post" else "in", scoreHome = "$sh", scoreAway = "$sa",
            detail = if (s.finished) g.detail else s.minute, statusName = s.status.ifEmpty { g.statusName },
            at = System.currentTimeMillis())
    }

    /** 1 = un equipo igual en el mismo lado, -1 = en el lado contrario, 0 = ninguno */
    private fun oneTeam(g: Leagues.Game, s: Score): Int {
        val h = Agenda.teamWordsOf(g.home.first()); val a = Agenda.teamWordsOf(g.away.first())
        val sh = Agenda.teamWordsOf(s.home); val sa = Agenda.teamWordsOf(s.away)
        fun hit(p: Set<String>, q: Set<String>) = p.any { it in q }
        return when {
            hit(h, sh) || hit(a, sa) -> 1
            hit(h, sa) || hit(a, sh) -> -1
            else -> 0
        }
    }

    /**
     * Los partidos de la página con marcador. Solo pregunta si alguno ya empezó; cada día de 365Scores
     * se guarda 2 min si hay uno en juego y 30 min si no.
     */
    suspend fun enrich(games: List<Leagues.Game>): List<Leagues.Game> {
        val now = System.currentTimeMillis()
        val started = games.filter { it.id.startsWith("web:") && it.start <= now }
        if (started.isEmpty()) return games
        val anyLive = started.any { now < it.start + WebAgenda.MATCH_LEN }
        val maxAge = if (anyLive) 2 * 60_000L else 30 * 60_000L
        val from = started.minOf { it.start } - 3 * 3_600_000L
        val to = started.maxOf { it.start } + 3 * 3_600_000L
        val scores = fromGames(Scores365.games(Scores365.FOOTBALL, from, to, maxAge))
        return apply(games, scores)
    }
}
