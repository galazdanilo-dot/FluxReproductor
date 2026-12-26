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

    /** Un partido entero: los resúmenes y las previas duran menos */
    const val MATCH_MIN_MS = 80 * 60_000L

    // títulos que no dicen los equipos: «Fútbol Premier League», «Live: Saturday Night Football», «Premier League Soccer»
    private val genericWords = listOf("f_tbol", "futebol", "football", "soccer", "premier", "liga", "league", "copa", "cup", "champions", "serie a",
        "bundesliga", "ligue", "eredivisie", "libertadores", "sudamericana", "campeonato", "nba", "nfl", "basket", "b_squet", "snf", "mnf")
    private val genericRx = Regex(genericWords.joinToString("|") { it.replace("_", ".") }, RegexOption.IGNORE_CASE)
    private val notLiveRx = Regex("(?i)repetici|diferido|highlights|resumen|\\breplay|lo mejor|re-?live|magazine|preview|\\bprevia\\b")
    fun isGeneric(title: String) = genericRx.containsMatchIn(title)

    /**
     * El título dice solo el torneo y la descripción, los dos equipos («Everton se enfrenta a Sunderland»): 26/12/2026,
     * así salían ESPN Sur, ESPN 6, Universo, USA Network y Sky Sports, y ninguno aparecía en la ficha. Aquí se pide el
     * nombre escrito igual (no por palabras: «Manchester City» no es «Manchester United») y que cubra el partido.
     */
    fun inDescription(g: Leagues.Game, p: Program): Boolean = p.desc != null && covers(g, p) && describes(g, p, descText(p))

    /** El programa va a la hora del partido (barato: antes de leer la descripción) */
    fun covers(g: Leagues.Game, p: Program): Boolean =
        p.stop - p.start >= MATCH_MIN_MS && p.start >= g.start - BEFORE_MS && p.start <= g.start + 30 * 60_000L && p.stop >= g.start + 45 * 60_000L

    /** La descripción lista para buscar equipos, o "" si es una repetición o un resumen (una vez por programa) */
    fun descText(p: Program): String {
        val d = p.desc ?: return ""
        if (notLiveRx.containsMatchIn(p.title) || notLiveRx.containsMatchIn(d) || Agenda.isReplay(p.title)) return ""
        return " ${MyTeam.norm(d)} "
    }

    fun describes(g: Leagues.Game, p: Program, text: String): Boolean {
        if (text.isEmpty()) return false
        fun named(names: List<String>) = names.take(4).any { n -> MyTeam.norm(n).let { it.length >= 4 && text.contains(" $it ") } }
        return named(g.home) && named(g.away)
    }

    private val spanishRx = Regex("(?i)\\b(se enfrenta|de la|del|desde el|jornada)\\b")

    /**
     * Los canales de una misma guía a los que se les puede creer. Hay listas que ponen una sola guía a todos los ESPN
     * (26/12/2026: «espn hdtv» en 28 canales, del ESPN 2 al ESPN 3 y los de NBA) o la de Sudamérica a los de EE. UU.:
     * esos dan otra cosa. «ESPN» y «ESPN 1» son el mismo.
     */
    fun trusted(same: List<ProgramHit>): List<ProgramHit> {
        val keys = same.associateWith { (WebChannel.key(it.sName) ?: it.sName).removeSuffix(" 1") }
        if (keys.values.distinct().size > 2) return emptyList()
        val spanish = same.firstOrNull()?.program?.desc?.let { spanishRx.containsMatchIn(it) } == true
        return if (!spanish) same else same.filterNot { h ->
            val k = keys.getValue(h)
            k == "ESPN U" || (k.startsWith("ESPN") && WebChannel.placeOf(h.sName) == "US")
        }
    }

    private fun espnKey(name: String): String? = WebChannel.key(name)?.removeSuffix(" 1")?.takeIf { it.startsWith("ESPN") }

    /**
     * La página (la de cualquier país) dice por qué ESPN va el partido: otro número no se acepta solo porque la
     * descripción de la guía lo diga. 26/12/2026: casi todas las listas ponían Everton en ESPN 6 y ESPN 6 daba Moto2.
     */
    fun pageAgrees(name: String, page: List<String>): Boolean {
        val k = espnKey(name) ?: return true
        val said = page.mapNotNull { espnKey(it) }.filterNot { it.contains("YOUTUBE") }
        return said.isEmpty() || k in said
    }

    // «Fulham se enfrenta a Brighton», «Fulham play host to Brighton»: la descripción nombra un partido
    private val otherMatchRx = Regex("(?i)se enfrenta|\\bplay host\\b|\\bhosts?\\b|\\bv(s\\.?)?\\s|\\bcontra\\b|\\bface\\b")

    /** La guía de ese canal dice otra cosa a la hora del partido: aunque se llame igual, no es la misma señal */
    fun contradicts(g: Leagues.Game, p: Program): Boolean {
        val t = Agenda.teamsOf(p.title)
        if (t != null) return gameTeams(g).none { Agenda.sameTeams(it, t) }
        if (!isGeneric(p.title)) return true
        return p.desc?.let { otherMatchRx.containsMatchIn(it) } == true && !describes(g, p, descText(p))
    }

    /** Los programas largos con título de torneo y descripción entre [from] y [to] (después los filtra [inDescription]) */
    fun genericQuery(pid: Long, from: Long, to: Long): Pair<String, Array<Any>> =
        """SELECT p.*, s.streamId AS sStreamId, s.name AS sName, s.logo AS sLogo, s.num AS sNum,
                  s.categoryId AS sCategoryId, s.archiveDays AS sArchiveDays
           FROM programs p INNER JOIN streams s
             ON s.playlistId = p.playlistId AND s.kind = 'live' AND s.epgId = p.channelEpgId
           WHERE p.playlistId = ? AND p.start >= ? AND p.start <= ? AND p.stop - p.start >= $MATCH_MIN_MS AND length(p.`desc`) > 8
             AND (${genericWords.joinToString(" OR ") { "p.title LIKE '%$it%'" }})
           GROUP BY p.id, s.streamId LIMIT $LIMIT""" to arrayOf(pid, from, to)

    /** Lo que dan esos canales a la hora [at], para no ofrecer un canal cuya guía dice otra cosa */
    fun airingQuery(pid: Long, epgIds: List<String>, at: Long): Pair<String, Array<Any>> =
        "SELECT p.*, '' AS sStreamId, '' AS sName, NULL AS sLogo, 0 AS sNum, '' AS sCategoryId, 0 AS sArchiveDays FROM programs p " +
            "WHERE p.playlistId = ? AND p.channelEpgId IN (${epgIds.joinToString(",") { "?" }}) AND p.start <= ? AND p.stop > ?" to
            (listOf<Any>(pid) + epgIds + listOf(at, at)).toTypedArray()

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
     * Los LIKE de un partido, uno por forma del nombre ("Tottenham Hotspur", "Tottenham"). Se arman del
     * nombre tal cual en minúsculas: consonantes y números quedan, las vocales y toda letra no ASCII son
     * comodín de un carácter (la guía guarda «Peñarol», «Fenerbahçe», «Beşiktaş» con sus letras, y el LIKE
     * de SQLite no iguala ñ con n), lo demás separa palabras. Un nombre de menos de 3 letras no sirve.
     * [Patterns.solo]: los nombres largos (7+ letras) también entran solos, porque [pick] acepta un equipo
     * exacto y el otro abreviado («Man Utd vs Chelsea»); «Roma» (corto) no, que traía «Programa pagado».
     */
    data class Patterns(val home: List<String>, val away: List<String>, val solo: List<String>)

    private fun likeOf(name: String): String? {
        val b = StringBuilder("%")
        var letters = 0
        for (c in name.lowercase()) {
            when {
                c in "aeiou" -> { b.append('_'); letters++ }
                c in 'a'..'z' || c in '0'..'9' -> { b.append(c); letters++ }
                c.isLetter() -> { b.append('_'); letters++ }
                b.last() != '%' -> b.append('%')
            }
        }
        if (b.last() != '%') b.append('%')
        return if (letters >= 3) b.toString() else null
    }

    private const val SOLO_LETTERS = 7

    fun teamPatterns(g: Leagues.Game): Patterns {
        fun pats(names: List<String>) = names.take(3).mapNotNull { likeOf(it) }.distinct()
        // solo uno por equipo: el más corto de 7+ letras («Tottenham» también calza «Tottenham Hotspur»,
        // «U. Católica» es como lo escribe la guía); cada LIKE de más corre sobre toda la guía cercana
        fun long(names: List<String>) = names.take(3).filter { n -> n.count { it.isLetter() } >= SOLO_LETTERS }
            .minByOrNull { n -> n.count { it.isLetter() } }?.let { likeOf(it) }.let { listOfNotNull(it) }
        return Patterns(pats(g.home), pats(g.away), (long(g.home) + long(g.away)).distinct())
    }

    /**
     * La consulta de la guía de una lista para muchos partidos, en un solo recorrido: por partido
     * (algún nombre del local) Y (algún nombre de la visita). Con un equipo solo, «Roma» (%r_m_%) traía
     * «Programa pagado» y Xdplayer llenaba las 5000 filas en 10 s. Mismas columnas que `EpgDao.titleLike`, pero un renglón por canal (FHD, HD y SAT
     * comparten guía: con GROUP BY p.id salía un solo botón);
     * la ventana empieza justo en [from] (el que llama ya resta las 3 h antes del pitazo). Cada partido
     * lleva además su propia ventana (la de [pick]) antes de los LIKE: así solo corren los de los partidos
     * cercanos a la hora del programa (Xdplayer: 89 partidos sobre toda la guía del día = 9 s).
     */
    fun guideQuery(pid: Long, from: Long, to: Long, games: List<Leagues.Game>): Pair<String, Array<Any>> {
        // el tope: la medianoche o el último partido + 90 min (uno a las 23:30 tiene guía a las 00:10)
        val top = maxOf(to, (games.maxOfOrNull { it.start } ?: to) + AFTER_MS)
        val args = ArrayList<Any>(listOf(pid, from, top, from))
        val clauses = games.mapNotNull { g ->
            val (h, a, solo) = teamPatterns(g)
            if (h.isEmpty() || a.isEmpty()) return@mapNotNull null
            args.add(g.start - BEFORE_MS); args.add(g.start + AFTER_MS); args.addAll(h); args.addAll(a); args.addAll(solo)
            fun any(n: Int) = List(n) { "p.title LIKE ?" }.joinToString(" OR ")
            "(p.start BETWEEN ? AND ? AND ((" + any(h.size) + ") AND (" + any(a.size) + ")" +
                (if (solo.isEmpty()) "" else " OR " + any(solo.size)) + "))"
        }
        val sql = """SELECT p.*, s.streamId AS sStreamId, s.name AS sName, s.logo AS sLogo, s.num AS sNum,
                  s.categoryId AS sCategoryId, s.archiveDays AS sArchiveDays
           FROM programs p INNER JOIN streams s
             ON s.playlistId = p.playlistId AND s.kind = 'live' AND s.epgId = p.channelEpgId
           WHERE p.playlistId = ? AND p.start >= ? AND p.start < ? AND p.stop > ? AND (${clauses.joinToString(" OR ").ifEmpty { "0" }})
           GROUP BY p.id, s.streamId ORDER BY p.start LIMIT $LIMIT"""
        return sql to args.toTypedArray()
    }

    /** Tope de filas; si se llena, el que llama lo anota (los partidos más tarde de la tanda quedarían fuera) */
    const val LIMIT = 5000

    fun guideQueryOrNull(pid: Long, from: Long, to: Long, games: List<Leagues.Game>): Pair<String, Array<Any>>? =
        if (games.none { g -> teamPatterns(g).let { it.home.isNotEmpty() && it.away.isNotEmpty() } }) null else guideQuery(pid, from, to, games)
}
