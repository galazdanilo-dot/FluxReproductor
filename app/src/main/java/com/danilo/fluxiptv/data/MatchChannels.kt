package com.danilo.fluxiptv.data

/**
 * Qué programas de la guía (y de la página) son de un partido. Cada canal pone otra hora: la previa,
 * el pitazo o más tarde (06/12/2026, Tottenham–Arsenal 13:30: TNT 13:00, ESPN Sur 14:20). Con ±45 min
 * se perdían ESPN Sur, ESPN AR y los DAZN; ahora entra desde 3 h antes hasta 90 min después.
 */
object MatchChannels {
    const val BEFORE_MS = 3 * 3_600_000L
    const val AFTER_MS = 90 * 60_000L
    /** los canales-evento traen una hora aproximada (a veces la de apertura de la transmisión) */
    private const val EVENT_MS = 3 * 3_600_000L

    /** Un renglón por canal (lista + canal): el programa más cercano al pitazo */
    fun pick(g: Leagues.Game, guideAndWeb: List<ProgramHit>, events: List<ProgramHit>): List<ProgramHit> {
        // los equipos de cada forma del partido una sola vez; del programa, una búsqueda en la memoria
        val teams = gameTeams(g)
        fun belongs(title: String): Boolean {
            val t = Agenda.teamsOf(title) ?: return false
            return teams.any { Agenda.sameTeams(it, t) }
        }
        val guide = guideAndWeb.filter { h ->
            // la expresión de repeticiones al final: es lo más caro y casi nada pasa los equipos
            h.program.start in (g.start - BEFORE_MS)..(g.start + AFTER_MS) && belongs(h.program.title) && !Agenda.isReplay(h.program.title)
        }
        val ev = events.filter { h -> kotlin.math.abs(h.program.start - g.start) <= EVENT_MS && belongs(h.program.title) }
        return (guide + ev).groupBy { it.program.playlistId to it.sStreamId }.values
            .map { same -> same.minBy { kotlin.math.abs(it.program.start - g.start) } }
    }

    /** Las palabras de los equipos de cada forma de escribir el partido ("Tottenham Hotspur vs Arsenal", "Tottenham vs Arsenal") */
    fun gameTeams(g: Leagues.Game): List<Pair<Set<String>, Set<String>>> =
        g.home.take(3).flatMap { h -> g.away.take(3).map { a -> "$h vs $a" } }.mapNotNull { Agenda.teamsOf(it) }

    /**
     * Qué canales-evento sin hora ("⭐️ SANTA CRUZ VS RANGERS ⭐️") son de cada partido. Son ~1300 por lista:
     * contra 90 partidos eran un millón de comparaciones. Para calzar, [Agenda.sameTeams] pide al menos una
     * palabra igual, así que un índice palabra → partidos deja solo los candidatos y da lo mismo.
     */
    fun <T> bareMatches(teams: Map<Leagues.Game, List<Pair<Set<String>, Set<String>>>>, bare: List<Pair<T, Pair<Set<String>, Set<String>>>>):
        Map<Leagues.Game, List<T>> {
        val byWord = HashMap<String, MutableSet<Leagues.Game>>()
        for ((g, ts) in teams) for (t in ts) for (w in t.first + t.second) byWord.getOrPut(w) { HashSet() } += g
        val out = HashMap<Leagues.Game, MutableList<T>>()
        for ((s, st) in bare) {
            val cands = (st.first + st.second).flatMapTo(HashSet()) { byWord[it].orEmpty() }
            for (g in cands) if (teams.getValue(g).any { Agenda.sameTeams(it, st) }) out.getOrPut(g) { ArrayList() } += s
        }
        return out
    }

    /**
     * Los LIKE de cada equipo, uno por forma del nombre ("Tottenham Hotspur", "Tottenham"), vocales como
     * comodín (tildes y "ü"). Un nombre de menos de 3 letras no sirve (traería cualquier cosa).
     */
    fun teamPatterns(g: Leagues.Game): Pair<List<String>, List<String>> {
        fun pats(names: List<String>) = names.take(3).map { MyTeam.norm(it) }.filter { it.replace(" ", "").length >= 3 }.distinct()
            .map { "%" + it.replace(Rx.vowels, "_").replace(Regex(" +"), "%") + "%" }
        return pats(g.home) to pats(g.away)
    }

    /**
     * La consulta de la guía de una lista para muchos partidos, en un solo recorrido: por partido
     * (algún nombre del local) Y (algún nombre de la visita). Con un equipo solo, «Roma» (%r_m_%) traía
     * «Programa pagado» y Xdplayer llenaba las 5000 filas en 10 s. Mismas columnas que `EpgDao.titleLike`;
     * la ventana empieza justo en [from] (el que llama ya resta las 3 h antes del pitazo). Cada partido
     * lleva además su propia ventana (la de [pick]) antes de los LIKE: así solo corren los de los partidos
     * cercanos a la hora del programa (Xdplayer: 89 partidos sobre toda la guía del día = 9 s).
     */
    fun guideQuery(pid: Long, from: Long, to: Long, games: List<Leagues.Game>): Pair<String, Array<Any>> {
        val args = ArrayList<Any>(listOf(pid, from, to, from))
        val clauses = games.mapNotNull { g ->
            val (h, a) = teamPatterns(g)
            if (h.isEmpty() || a.isEmpty()) return@mapNotNull null
            args.add(g.start - BEFORE_MS); args.add(g.start + AFTER_MS); args.addAll(h); args.addAll(a)
            "(p.start BETWEEN ? AND ? AND (" + h.joinToString(" OR ") { "p.title LIKE ?" } + ") AND (" + a.joinToString(" OR ") { "p.title LIKE ?" } + "))"
        }
        val sql = """SELECT p.*, s.streamId AS sStreamId, s.name AS sName, s.logo AS sLogo, s.num AS sNum,
                  s.categoryId AS sCategoryId, s.archiveDays AS sArchiveDays
           FROM programs p INNER JOIN streams s
             ON s.playlistId = p.playlistId AND s.kind = 'live' AND s.epgId = p.channelEpgId
           WHERE p.playlistId = ? AND p.start >= ? AND p.start < ? AND p.stop > ? AND (${clauses.joinToString(" OR ").ifEmpty { "0" }})
           GROUP BY p.id ORDER BY p.start LIMIT 5000"""
        return sql to args.toTypedArray()
    }

    fun guideQueryOrNull(pid: Long, from: Long, to: Long, games: List<Leagues.Game>): Pair<String, Array<Any>>? =
        if (games.none { g -> teamPatterns(g).let { it.first.isNotEmpty() && it.second.isNotEmpty() } }) null else guideQuery(pid, from, to, games)
}
