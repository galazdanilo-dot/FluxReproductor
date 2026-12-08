package com.danilo.fluxiptv.data

import java.text.Normalizer

/**
 * Reconoce los partidos de "Mi equipo".
 *
 * Antes se buscaba el texto dentro del título y eso fallaba para los dos lados: "Chile" marcaba
 * también "U. de Chile", y "Universidad de Chile" no marcaba "U. de Chile". Ahora se compara con
 * cada equipo del partido, por palabras completas y con los nombres alternativos conocidos.
 */
object MyTeam {
    /** Un equipo favorito: todas las formas en que puede aparecer escrito (ya normalizadas) */
    data class Fav(val names: Set<String>)

    // Nombres alternativos de clubes. También sirven para no confundir equipos cuyo nombre contiene
    // a otro: "U. de Chile" no es "Chile", "Espanyol de Barcelona" no es "Barcelona".
    private val clubs: List<Set<String>> = listOf(
        setOf("colo colo", "colocolo", "cacique"),
        setOf("universidad de chile", "u de chile", "la u", "u chile"),
        setOf("universidad catolica", "u catolica", "catolica", "uc"),
        setOf("universidad de concepcion", "u de concepcion", "udec"),
        setOf("deportes concepcion", "d concepcion"),
        setOf("union espanola", "u espanola"),
        setOf("audax italiano", "audax"),
        setOf("everton de vina del mar", "everton de vina"),
        setOf("santiago wanderers", "wanderers"),
        setOf("deportes la serena", "la serena"),
        setOf("cobreloa"), setOf("palestino"), setOf("huachipato"), setOf("o higgins", "ohiggins"),
        setOf("boca juniors", "boca"),
        setOf("river plate", "river"),
        setOf("real madrid"),
        setOf("atletico de madrid", "atletico madrid", "atleti"),
        setOf("barcelona", "fc barcelona", "barca"),
        setOf("espanyol", "rcd espanyol", "espanyol de barcelona"),
        setOf("barcelona sc", "barcelona de guayaquil"),
        setOf("manchester united", "man united", "man utd"),
        setOf("manchester city", "man city"),
        setOf("inter", "inter de milan", "inter milan", "internazionale"),
        setOf("inter miami"),
        setOf("internacional", "sc internacional"),
        setOf("ac milan", "milan"),
        setOf("paris saint germain", "psg", "paris sg"),
        setOf("bayern munich", "bayern munchen", "bayern"),
    )

    fun norm(s: String): String = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
        .replace(com.danilo.fluxiptv.data.Rx.marks, "")
        .replace(com.danilo.fluxiptv.data.Rx.notAz09, " ")
        .trim()

    /** "Colo-Colo, Chile" -> dos favoritos, cada uno con sus nombres alternativos */
    fun parse(text: String): List<Fav> = text.split(',').map { norm(it) }.filter { it.length >= 2 }.map { n ->
        Fav(clubs.firstOrNull { n in it } ?: setOf(n))
    }.filter { f -> f.names.any { it.length >= 3 } || f.names.first() in clubs.flatten() }

    /** ¿El título es un partido (o evento) de alguno de los equipos? */
    fun matches(title: String, favs: List<Fav>): Boolean {
        if (favs.isEmpty()) return false
        // otros deportes y repeticiones que nombran al país o al club sin ser su partido
        // ("RallyTV 04 - Rally Chile Bio Bío", "Resumen: Colo Colo")
        if (notTeamEventRx.containsMatchIn(title)) return false
        // cada lado del partido por separado; si no tiene forma de partido, el título entero
        val sides = (Agenda.matchSides(title) ?: listOf(title)).map { " ${norm(it)} " }
        return favs.any { f -> sides.any { side -> sideIs(side, f) } }
    }

    private val notTeamEventRx = Regex("(?i)\\b(rally|wrc|dakar|f[oó]rmula|f1|motogp|nascar|indycar|grand prix|gran premio|" +
        "ciclismo|vuelta|tour de|golf|pga|atp|wta|marat[oó]n|surf|triatl[oó]n|resumen|highlights|repetici[oó]n|replay|documental)\\b")

    private fun sideIs(side: String, f: Fav): Boolean {
        val hit = f.names.filter { side.contains(" $it ") }.maxByOrNull { it.length } ?: return false
        // el lado nombra a OTRO club cuyo nombre contiene al favorito ("u de chile" contiene "chile")
        return clubs.none { c -> c != f.names && c.any { it.length > hit.length && it.contains(hit) && side.contains(" $it ") } }
    }

    /**
     * El próximo partido de mis equipos en los calendarios (ESPN/365), aunque las listas todavía no
     * tengan canal: para que «Tu equipo» no quede vacía si hoy no juega (07/12/2026: Colo Colo jugaba
     * el jueves la Copa Chile y el Inicio no mostraba nada).
     */
    fun nextGame(games: List<Leagues.Game>, favs: List<Fav>, now: Long): Leagues.Game? {
        if (favs.isEmpty()) return null
        return games.filter { !it.done && (it.live || it.start >= now) && matches(it.title, favs) }.minByOrNull { it.start }
    }
}
