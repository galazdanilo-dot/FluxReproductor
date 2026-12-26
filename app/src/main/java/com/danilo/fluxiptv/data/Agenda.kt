package com.danilo.fluxiptv.data

import java.text.Normalizer
import java.util.Calendar
import java.util.TimeZone

/** Deporte de un evento de la agenda (para los filtros) */
enum class Sport(val label: String) {
    FUTBOL("⚽ Fútbol"), BASKET("🏀 Básquet"), AMERICANO("🏈 NFL"), TENIS("🎾 Tenis"),
    MOTOR("🏎 Motor"), COMBATE("🥊 Combate"), OTRO("🏟 Otros"),
}

/** Un partido/evento de la agenda, con todos los canales que lo transmiten */
data class AgendaItem(
    val title: String,
    val start: Long,
    val stop: Long,
    val channels: List<ProgramHit>,
    /** true si el título tiene forma de partido ("A vs B", "A @ B", "A - B") */
    val isMatch: Boolean,
    val sport: Sport = Sport.OTRO,
    /** viene de un canal-evento (el partido está en el nombre del canal, no en la guía) */
    val isEvent: Boolean = false,
    /** está en la agenda de la página (futbolenvivochile.com): es en vivo, no repetición */
    val isWeb: Boolean = false,
)

object Agenda {
    /** marca de los programas armados desde el nombre de un canal-evento */
    const val EVENT_EPG = "__evento__"
    /** marca de los partidos que vienen de la página de partidos */
    const val WEB_EPG = "__web__"
    /** el mismo canal de otra lista, donde la guía sí dice que da el partido */
    const val TWIN_EPG = "__gemelo__"
    /** canal que eligió el usuario en la ficha del partido */
    const val PICK_EPG = "__elegido__"
    /** duración supuesta de un canal-evento (el nombre solo trae la hora de inicio) */
    private const val EVENT_LEN = 3 * 3_600_000L

    private val vsRx = Regex("(?i)\\s(vs\\.?|v|x|@)\\s")
    private val dashRx = Regex("\\s[-–]\\s")
    /** Canal (o categoría) de deportes, por el nombre */
    fun isSportsChannel(name: String) = sportsChannelRx.containsMatchIn(name)

    private val sportsChannelRx = Regex("(?i)(deport|sport|f[uú]tbol|espn|tnt|fox ?sports|dsports|directv|gol|tyc|win|liga|bein|dazn|eurosport|nba|nfl|f1|ufc|tudn|claro sports|movistar)")
    // palabras completas: "liga" no debe calzar con "ligado" ni "sport" con "transporte"
    private val sportCueRx = Regex("(?i)\\b(partidos?|f[uú]tbol|soccer|football|liga|league|copa|cup|champions|nba|nfl|mlb|nhl|ncaa|" +
        "tenis|tennis|boxeo|boxing|ufc|mma|rugby|b[eé]isbol|baseball|basketball|b[aá]squetbol|hockey|deportes?|deportivo|sports?|torneo|tournament|jornada|matchday)\\b")
    private val replayRx = Regex("(?i)(\\(r\\)|repetici[oó]n|resumen|lo mejor de|highlights|magazine|previa)")
    /** Repetición, resumen o previa (no es el partido en vivo) */
    fun isReplay(title: String): Boolean = replayRx.containsMatchIn(title)
    // "A - B" solo es partido si ningún lado es un nombre de programa/torneo
    private val notTeamRx = Regex("(?i)(liga|copa|torneo|f[uú]tbol|resumen|programa|en vivo|jornada|fecha|temporada|cap[ií]tulo|episodio|\\d|" +
        "\\bcountdown\\b|\\bplays\\b|\\bhighlights\\b|\\bpreview\\b|\\bshow\\b|\\bnews\\b|\\bnoticias\\b|\\bmagazine\\b|\\bespecial\\b|\\bspecial\\b|\\bof the month\\b|\\bof the week\\b)")

    /**
     * Arma la agenda desde la guía y los canales-evento: deja los programas que parecen partidos o
     * que van en canales de deportes, quita repeticiones/resúmenes y junta el mismo partido aunque
     * cada canal lo escriba distinto.
     */
    fun build(hits: List<ProgramHit>, categoryNames: Map<String, String>, blocked: Set<String>): List<AgendaItem> {
        val groups = LinkedHashMap<String, MutableList<ProgramHit>>()
        for (h in hits) {
            if (h.sCategoryId in blocked) continue
            val t = h.program.title
            if (replayRx.containsMatchIn(t)) continue
            val event = h.program.channelEpgId == EVENT_EPG
            val sportsChannel = sportsChannelRx.containsMatchIn(h.sName) ||
                sportsChannelRx.containsMatchIn(categoryNames[h.sCategoryId].orEmpty())
            if (!event && !isMatch(t, sportsChannel) && !sportsChannel) continue
            // "A vs B" / "A x B" en un canal que no es de deportes: solo si la ficha habla de deporte
            // (si no, entran películas y programas: "Godzilla vs. Kong" en HBO, "Disney x LEGO" en ABC)
            if (!event && !sportsChannel &&
                !sportCueRx.containsMatchIn(t + " " + h.program.desc.orEmpty() + " " + categoryNames[h.sCategoryId].orEmpty())
            ) continue
            // mismo partido = mismo título normalizado y hora de inicio parecida (±15 min)
            val key = normalize(t) + "|" + (h.program.start / (15 * 60_000L))
            groups.getOrPut(key) { ArrayList() } += h
        }
        val items = groups.values.map { list ->
            val first = list.minBy { it.program.start }
            val event = list.all { it.program.channelEpgId == EVENT_EPG }
            val sportsChannel = list.any { sportsChannelRx.containsMatchIn(it.sName) }
            val context = list.joinToString(" ") { it.sName + " " + categoryNames[it.sCategoryId].orEmpty() + " " + it.program.desc.orEmpty() }
            AgendaItem(
                title = first.program.title, start = first.program.start, stop = list.maxOf { it.program.stop },
                channels = list.distinctBy { it.sStreamId }.sortedBy { it.sNum },
                isMatch = isMatch(first.program.title, sportsChannel || event),
                // lo que está en la página de partidos es fútbol; un canal-evento solo dice su deporte en el título
                sport = if (list.any { it.program.channelEpgId == WEB_EPG }) Sport.FUTBOL
                    else sportOf(first.program.title, if (event) "" else context, event),
                isEvent = event,
                isWeb = list.any { it.program.channelEpgId == WEB_EPG },
            )
        }
        return mergeSameMatch(items).sortedWith(compareBy<AgendaItem> { it.start }.thenByDescending { it.channels.size })
    }

    /**
     * Canales cuyo nombre trae el partido y la hora ("02/11 20:15 | Bears @ Seahawks"): las listas
     * los publican para eventos sueltos y casi nunca tienen guía. Se arman como programas de 3 h.
     */
    /**
     * [shift]: el horario aprendido de cada categoría de la lista ([EventShift]); no toca los nombres que dicen su zona.
     * [keepTimeOnly]: con la hora sola (sin fecha) el evento puede ser un canal viejo ([EventSeen]); recibe «id|nombre».
     */
    fun events(streams: List<Stream>, from: Long, dayStart: Long, dayEnd: Long, listZone: String = "",
               shift: Map<String, Int> = emptyMap(), keepTimeOnly: ((String) -> Boolean)? = null): List<ProgramHit> {
        val out = ArrayList<ProgramHit>()
        val now = System.currentTimeMillis()
        for (s in streams) {
            // hora sola o con fecha, reloj de 12 o 24 h, en la zona que diga el nombre o la de la lista (ver EventName)
            if (!s.name.any { it.isDigit() }) continue
            val e = EventName.parse(s.name, now, listZone) ?: continue
            if (!e.dated && keepTimeOnly != null && !keepTimeOnly(s.streamId + "|" + s.name)) continue
            val start = if (e.zoned || listZone.isNotBlank()) e.start else e.start + (shift[s.categoryId] ?: 0) * 3_600_000L
            val stop = start + EVENT_LEN
            if (stop <= from || start >= dayEnd || (start < dayStart && from == dayStart)) continue
            out += ProgramHit(
                Program(playlistId = s.playlistId, channelEpgId = EVENT_EPG, start = start, stop = stop, title = e.title, desc = null, gen = 0),
                // el nombre con la hora de la app: cada lista escribe la suya («14/12 18:00 | U. Católica vs Everton»)
                sStreamId = s.streamId, sName = EventName.relabel(s.name, start) ?: localName(s.name), sLogo = s.logo, sNum = s.num,
                sCategoryId = s.categoryId, sArchiveDays = s.archiveDays,
            )
        }
        return out
    }

    // ---------------------------------------------------------------- canales-evento: fecha y hora

    // día/mes(/año) y hora, en cualquier orden: "02/11 20:15", "2.11.2025 - 20:15", "20:15 02/11"
    private val dateTimeRx = Regex(
        "(\\d{1,2})[/.](\\d{1,2})(?:[/.](\\d{2,4}))?\\s*[-|,·]?\\s*(\\d{1,2})[:h](\\d{2})" +
            "|(\\d{1,2})[:h](\\d{2})\\s*[-|,·]?\\s*(\\d{1,2})[/.](\\d{1,2})(?:[/.](\\d{2,4}))?"
    )
    // «CDMX» = hora de Ciudad de México (Latinostream: «01/12 14:00 CDMX. COPA DEL REY. …», 01/12/2026)
    private val tzRx = Regex("\\b(ET|EST|EDT|PT|PST|PDT|CET|CEST|UK|GMT|BST|UTC|CDMX)\\b")

    /**
     * El nombre de un canal-evento con la hora pasada a la de la app cuando dice su zona:
     * «01/12 14:00 CDMX. COPA DEL REY. …» → «01/12 17:00. COPA DEL REY. …». Sin zona escrita no cambia.
     */
    fun localName(name: String): String {
        val tag = tzRx.find(name) ?: return name
        val m = dateTimeRx.find(name) ?: return name
        val start = parseStart(m, name) ?: return name
        val local = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US).format(java.util.Date(start))
        val withTime = name.replaceRange(m.range, local)
        // la etiqueta está después de la fecha: su posición se corre lo que cambió el largo
        val shift = local.length - (m.range.last - m.range.first + 1)
        val r = if (tag.range.first > m.range.last) IntRange(tag.range.first + shift, tag.range.last + shift) else tag.range
        return withTime.removeRange(r).replace(Regex("\\s+([.,|·])"), "$1").replace(com.danilo.fluxiptv.data.Rx.spaces, " ").trim()
    }

    private fun parseStart(m: MatchResult, name: String): Long? {
        val g = m.groupValues
        val (d, mo, y, h, mi) = if (g[1].isNotEmpty()) listOf(g[1], g[2], g[3], g[4], g[5]) else listOf(g[8], g[9], g[10], g[6], g[7])
        val day = d.toInt(); val month = mo.toInt(); val hour = h.toInt(); val min = mi.toInt()
        if (day !in 1..31 || month !in 1..12 || hour > 23 || min > 59) return null
        // la hora del nombre está en la zona que indique ("20:00 ET") o, si no dice, en la del equipo
        val zone = when (tzRx.find(name)?.value) {
            "ET", "EST", "EDT" -> "America/New_York"
            "PT", "PST", "PDT" -> "America/Los_Angeles"
            "CET", "CEST" -> "Europe/Madrid"
            "UK", "GMT", "BST" -> "Europe/London"
            "UTC" -> "UTC"
            "CDMX" -> "America/Mexico_City"
            else -> null
        }
        val cal = Calendar.getInstance(zone?.let { TimeZone.getTimeZone(it) } ?: TimeZone.getDefault())
        val now = System.currentTimeMillis()
        cal.timeInMillis = now
        val year = y.toIntOrNull()?.let { if (it < 100) 2000 + it else it }
        cal.set(year ?: cal.get(Calendar.YEAR), month - 1, day, hour, min, 0)
        cal.set(Calendar.MILLISECOND, 0)
        // sin año: el más cercano a hoy (un "02/01" visto en diciembre es de enero próximo)
        if (year == null) {
            if (cal.timeInMillis < now - 180L * 86_400_000L) cal.add(Calendar.YEAR, 1)
            else if (cal.timeInMillis > now + 180L * 86_400_000L) cal.add(Calendar.YEAR, -1)
        }
        return cal.timeInMillis
    }

    // ---------------------------------------------------------------- partidos y equipos

    /** «A vs B», «A @ B» (no «A - B», que también usan los programas) */
    fun isVsTitle(title: String): Boolean = vsRx.containsMatchIn(title)

    private fun isMatch(title: String, sportsChannel: Boolean): Boolean {
        if (vsRx.containsMatchIn(title)) return true
        // "Colo-Colo - U. de Chile": común en la guía, pero ambiguo; solo en canales de deportes
        if (!sportsChannel) return false
        val parts = matchPart(title).split(dashRx)
        return parts.size == 2 && parts.all { it.trim().length in 3..32 && !notTeamRx.containsMatchIn(it) }
    }

    /** La parte del título con el partido: "Fútbol: A vs B" -> "A vs B" */
    private fun matchPart(title: String): String {
        val t = title.replace(com.danilo.fluxiptv.data.Rx.brackets2, " ")
        val parts = t.split(':', '|').map { it.trim() }
        // «Fudbal - Engleska liga: Tottenham - Arsenal»: el tramo con guion que es torneo no es el partido
        val part = parts.firstOrNull { vsRx.containsMatchIn(" $it ") }
            ?: parts.firstOrNull { p -> dashRx.containsMatchIn(p) && p.split(dashRx).none { notTeamRx.containsMatchIn(it) } }
            ?: parts.firstOrNull { dashRx.containsMatchIn(it) } ?: t
        // competición en mayúsculas delante, separada con punto: «NCAA BASKETBALL. A @ B», «COPA DEL REY. A vs B»
        val rest = part.replaceFirst(compPrefixRx, "")
        return if (rest != part && vsRx.containsMatchIn(" $rest ")) rest else part
    }

    // uno o más tramos de 3+ caracteres sin minúsculas terminados en ". " (no toma «U. de Chile» ni «St. Louis»)
    private val compPrefixRx = Regex("^(?:[\\p{Lu}\\d][\\p{Lu}\\d &'+/-]{2,}\\.\\s+)+")

    // palabras que no identifican a un equipo (las comparten muchos)
    private val stopWords = setOf(
        "fc", "cf", "cd", "sc", "ac", "afc", "club", "de", "del", "la", "el", "los", "las", "the", "and", "y",
        "real", "atletico", "athletic", "deportivo", "deportes", "union", "sporting", "city", "united", "universidad",
        "san", "santa", "racing", "independiente", "nacional", "fem", "femenino", "women", "sub", "spanish", "broadcast",
        "espanol", "english", "vivo", "live",
    )

    /**
     * Ciudades que FotMob (inglés/idioma local) y ESPN o la página (español) escriben distinto:
     * "Club Brugge" / "Club Brujas", "1. FC Köln" / "FC Colonia". Se lleva todo a una sola forma.
     */
    private val cityAlias = mapOf(
        "brugge" to "brujas", "bruges" to "brujas", "koln" to "colonia", "cologne" to "colonia",
        "munchen" to "munich", "marseille" to "marsella", "prague" to "praga", "praha" to "praga",
        "lisbon" to "lisboa", "athens" to "atenas", "belgrade" to "belgrado", "copenhagen" to "copenhague",
        "kobenhavn" to "copenhague", "moscow" to "moscu", "seville" to "sevilla", "rome" to "roma",
        "turin" to "torino", "naples" to "napoli", "geneva" to "ginebra", "warsaw" to "varsovia",
        // selecciones: ESPN las da en inglés y la página en español ("Spain vs Chile" / "España vs Chile",
        // salían dos veces en Inicio el 27/11). Se lleva todo al español sin tildes.
        "spain" to "espana", "germany" to "alemania", "england" to "inglaterra", "france" to "francia",
        "italy" to "italia", "brazil" to "brasil", "netherlands" to "holanda", "bajos" to "holanda",
        "holland" to "holanda", "belgium" to "belgica", "switzerland" to "suiza", "sweden" to "suecia",
        "norway" to "noruega", "denmark" to "dinamarca", "croatia" to "croacia", "poland" to "polonia",
        "japan" to "japon", "korea" to "corea", "states" to "estados", "usa" to "estados", "eeuu" to "estados",
        "morocco" to "marruecos", "egypt" to "egipto", "turkey" to "turquia", "turkiye" to "turquia",
        "greece" to "grecia", "scotland" to "escocia", "wales" to "gales", "ireland" to "irlanda",
        "czechia" to "chequia", "czech" to "chequia", "checa" to "chequia", "ukraine" to "ucrania",
        "russia" to "rusia", "hungary" to "hungria", "romania" to "rumania", "zealand" to "zelanda",
        "cameroon" to "camerun", "tunisia" to "tunez", "algeria" to "argelia", "iraq" to "irak",
        "qatar" to "catar", "saudi" to "saudita", "slovakia" to "eslovaquia", "slovenia" to "eslovenia",
        "finland" to "finlandia", "iceland" to "islandia", "jordan" to "jordania", "uzbekistan" to "uzbekistan",
    )

    private fun teamWords(s: String): Set<String> {
        val all = Normalizer.normalize(s.lowercase(), Normalizer.Form.NFD)
            .replace(com.danilo.fluxiptv.data.Rx.marks, "")
            .split(com.danilo.fluxiptv.data.Rx.notAz09)
            .filter { it.length >= 3 }
            .map { cityAlias[it] ?: it }
        // "Athletic Club" son puras palabras comunes: entonces se usan igual
        return all.filter { it !in stopWords }.ifEmpty { all }.toSet()
    }

    /** Los dos lados de un partido ("Fútbol: A vs B" -> [A, B]), o null si el título no tiene esa forma */
    fun matchSides(title: String): List<String>? {
        val part = matchPart(title)
        return part.split(vsRx, limit = 2).takeIf { it.size == 2 } ?: part.split(dashRx, limit = 2).takeIf { it.size == 2 }
    }

    private fun teams(title: String): Pair<Set<String>, Set<String>>? {
        val sides = matchSides(title) ?: return null
        val a = teamWords(sides[0]); val b = teamWords(sides[1])
        return if (a.isEmpty() || b.isEmpty()) null else a to b
    }

    private fun sameMatch(x: AgendaItem, y: AgendaItem, teamsOf: (String) -> Pair<Set<String>, Set<String>>?): Boolean {
        // los canales-evento traen una hora aproximada (a veces la de apertura de la transmisión)
        val window = if (x.isEvent || y.isEvent) 90 * 60_000L else 30 * 60_000L
        if (!x.isMatch || !y.isMatch || kotlin.math.abs(x.start - y.start) > window) return false
        val (a1, a2) = teamsOf(x.title) ?: return false
        val (b1, b2) = teamsOf(y.title) ?: return false
        fun hit(p: Set<String>, q: Set<String>) = p.any { it in q }
        // abreviado: "Ath. Bilbao" / "Athletic Club" ("ath" es el comienzo de "athletic")
        fun near(p: Set<String>, q: Set<String>) = hit(p, q) || p.any { x -> q.any { y -> x.startsWith(y) || y.startsWith(x) } }
        // a la misma hora (±15 min) basta un equipo igual y el otro parecido
        val close = kotlin.math.abs(x.start - y.start) <= 15 * 60_000L
        return (hit(a1, b1) && hit(a2, b2)) || (hit(a1, b2) && hit(a2, b1)) ||
            (close && ((hit(a1, b1) && near(a2, b2)) || (near(a1, b1) && hit(a2, b2)) ||
                (hit(a1, b2) && near(a2, b1)) || (near(a1, b2) && hit(a2, b1))))
    }

    /** Los mismos dos equipos, a cualquier hora (para reconocer repeticiones de un partido) */
    // los equipos de cada título se calculan una vez (se compara cada partido contra todos los de la página)
    private val teamMemo = object : LinkedHashMap<String, Pair<Set<String>, Set<String>>?>(512, 0.75f, true) {
        override fun removeEldestEntry(e: MutableMap.MutableEntry<String, Pair<Set<String>, Set<String>>?>) = size > 4000
    }
    private fun teamsCached(t: String): Pair<Set<String>, Set<String>>? = synchronized(teamMemo) {
        if (teamMemo.containsKey(t)) teamMemo[t] else teams(t).also { teamMemo[t] = it }
    }

    fun sameTeams(x: String, y: String): Boolean = teamsOrder(x, y) != 0

    // palabras que comparten equipos distintos («Murray State» / «Ohio State»): no bastan para decir que es el mismo
    private val looseWords = setOf("state", "saint", "university", "college", "north", "south", "east", "west",
        "central", "northern", "southern", "eastern", "western")
    private fun strictHit(p: Set<String>, q: Set<String>) = p.any { it in q && it !in looseWords }

    /**
     * Mismo partido, sin parecidos: cada lado comparte una palabra propia del equipo. Para ocultar un canal
     * ([playedEarlier]) no sirve [sameTeams], que junta «Murray State vs Indiana State» con «Ohio State vs Indiana».
     */
    fun sameTeamsStrict(x: String, y: String): Boolean {
        val (a1, a2) = teamsCached(x) ?: return false
        val (b1, b2) = teamsCached(y) ?: return false
        return (strictHit(a1, b1) && strictHit(a2, b2)) || (strictHit(a1, b2) && strictHit(a2, b1))
    }

    /**
     * Un canal-evento con la hora sola es de un partido que esos equipos ya jugaron otro día (antes de
     * [dayStart], terminado según ESPN) y ese día no vuelven a jugar: la lista no lo borró y la hora sola lo hacía parecer de hoy (Xdgo 18/12/2026:
     * «⚽ 2:00 PM | Real Ávila vs Real Madrid», jugado el 17/12).
     */
    fun playedEarlier(name: String, now: Long, games: List<Leagues.Game>, dayStart: Long): Boolean {
        val title = EventName.parse(name, now)?.title ?: name
        fun same(g: Leagues.Game) = g.home.any { h -> g.away.any { a -> sameTeamsStrict("$h vs $a", title) } }
        // vuelven a jugar ese día (NBA 18/12/2026: Lakers y Timberwolves el 16 y el 18): el canal es de hoy
        if (games.any { it.start >= dayStart && it.start < dayStart + 86_400_000L && same(it) }) return false
        return games.any { it.start < dayStart && it.done && same(it) }
    }

    /**
     * Junta los partidos de varias listas (la primera es la que está en uso): el mismo partido queda una
     * sola vez con los canales de todas. Mismo partido = mismos equipos a ±3 h: la guía de una lista puede
     * empezar el bloque mucho antes del pitazo (Colo Colo: 19:10 en la guía, 20:30 en la página) y los
     * canales-evento traen una hora aproximada. Manda el título de la primera lista donde aparece y la
     * hora de la página de partidos (es la del pitazo) si alguna la trae.
     */
    private const val SAME_MATCH_MS = 3 * 3_600_000L

    fun mergeLists(lists: List<List<AgendaItem>>): List<AgendaItem> {
        val out = ArrayList<AgendaItem>()
        for (l in lists) for (a in l) {
            val i = out.indexOfFirst { o ->
                kotlin.math.abs(o.start - a.start) <= SAME_MATCH_MS && (o.title == a.title || sameTeams(o.title, a.title))
            }
            if (i < 0) { out += a; continue }
            val o = out[i]
            val channels = (o.channels + a.channels).distinctBy { it.program.playlistId to it.sStreamId }
            out[i] = if (a.isWeb && !o.isWeb) o.copy(start = a.start, stop = maxOf(o.stop, a.stop), channels = channels, isWeb = true)
                else o.copy(stop = maxOf(o.stop, a.stop), channels = channels)
        }
        return out.sortedBy { it.start }
    }

    /**
     * 1 = los mismos dos equipos en el mismo orden, -1 = invertidos ("A vs B" / "B @ A"), 0 = otro partido.
     * Basta un equipo igual y el otro igual o abreviado ("Ath. Bilbao" / "Athletic Club").
     */
    fun teamsOrder(x: String, y: String): Int {
        val a = teamsCached(x) ?: return 0
        val b = teamsCached(y) ?: return 0
        return order(a, b)
    }

    /** [sameTeams] con los equipos ya separados ([teamsOf]): para comparar un título contra muchos sin volver a buscarlo */
    fun sameTeams(a: Pair<Set<String>, Set<String>>, b: Pair<Set<String>, Set<String>>): Boolean = order(a, b) != 0

    private fun order(a: Pair<Set<String>, Set<String>>, b: Pair<Set<String>, Set<String>>): Int {
        val (a1, a2) = a
        val (b1, b2) = b
        return when {
            (hit(a1, b1) && near(a2, b2)) || (near(a1, b1) && hit(a2, b2)) -> 1
            (hit(a1, b2) && near(a2, b1)) || (near(a1, b2) && hit(a2, b1)) -> -1
            else -> 0
        }
    }

    /** Uno de los equipos de [x] calza con [name] (para "Lakers" contra "Los Angeles Lakers") */
    fun teamsOf(x: String): Pair<Set<String>, Set<String>>? = teamsCached(x)
    fun teamWordsOf(name: String): Set<String> = teamWords(name)
    private fun hit(p: Set<String>, q: Set<String>) = p.any { it in q }
    fun near(p: Set<String>, q: Set<String>) = hit(p, q) || p.any { a -> q.any { b -> a.startsWith(b) || b.startsWith(a) } }

    /** Une el mismo partido escrito distinto en cada canal ("Colo-Colo vs U. de Chile" / "Colo Colo - Universidad de Chile") */
    private fun mergeSameMatch(items: List<AgendaItem>): List<AgendaItem> {
        val out = ArrayList<AgendaItem>()
        // cada título se analiza una sola vez (se compara contra todos los demás)
        val cache = HashMap<String, Pair<Set<String>, Set<String>>?>()
        val teamsOf = { t: String -> if (t in cache) cache[t] else teams(t).also { cache[t] = it } }
        for (n in items) {
            val i = out.indexOfFirst { o -> sameMatch(o, n, teamsOf) }
            if (i < 0) { out += n; continue }
            val o = out[i]
            // el título de la guía suele ser más limpio que el del canal-evento
            val keep = if (o.isEvent && !n.isEvent) n else if (!o.isEvent && n.isEvent) o else if (n.channels.size > o.channels.size) n else o
            out[i] = keep.copy(
                // la página de partidos trae la hora del pitazo; la guía y los canales-evento suelen ser antes
                start = when {
                    o.isWeb && !n.isWeb -> o.start
                    n.isWeb && !o.isWeb -> n.start
                    else -> minOf(o.start, n.start)
                },
                stop = maxOf(o.stop, n.stop),
                channels = (o.channels + n.channels).distinctBy { it.sStreamId }.sortedBy { it.sNum },
                sport = if (o.isWeb || n.isWeb) Sport.FUTBOL
                    else if (keep.sport == Sport.OTRO) (if (o.sport != Sport.OTRO) o.sport else n.sport) else keep.sport,
                isEvent = o.isEvent && n.isEvent,
                isWeb = o.isWeb || n.isWeb,
            )
        }
        return out
    }

    // ---------------------------------------------------------------- deporte

    // «fighting» suelto contaba «Notre Dame Fighting Irish» (básquetbol universitario) como pelea: solo «fighting champ…»
    private val sportRx = listOf(
        Sport.BASKET to Regex("(?i)(\\bnba\\b|wnba|basket|b[aá]squet|baloncesto|euroliga|euroleague|\\bacb\\b|ncaab|liga nacional de b)"),
        Sport.AMERICANO to Regex("(?i)(\\bnfl\\b|ncaaf|college football|cfb\\b|super ?bowl|f[uú]tbol americano|american football|redzone)"),
        Sport.TENIS to Regex("(?i)(tenis|tennis|\\batp\\b|\\bwta\\b|roland|wimbledon|us open|copa davis|davis cup|abierto de)"),
        Sport.MOTOR to Regex("(?i)(\\bf1\\b|f[oó]rmula|motogp|nascar|indycar|rally|dakar|gran premio|\\bgp\\b|superbike|turismo carretera)"),
        Sport.COMBATE to Regex("(?i)(\\bufc\\b|boxeo|boxing|\\bwwe\\b|lucha libre|\\bmma\\b|bellator|\\bpfl\\b|velada|fighting champ|kickboxing|\\blfa\\b|one championship|" +
            "oktagon|\\bbkfc\\b|bare knuckle|\\bglory\\b|petrosyan|fight night|\\bpelea|\\bk-?1\\b|\\bksw\\b|\\bcage\\b|\\bpbc\\b|matchroom|top rank|golden boy)"),
        // deportes sin chip propio: antes del fútbol, si no "PGA Tour - The Cut" contaba como partido de fútbol
        Sport.OTRO to Regex("(?i)(\\bgolf\\b|\\bpga\\b|\\blpga\\b|curling|medicine hat|grand slam of curling|\\bnhrl\\b|robot|ciclismo|cycling|tour de france|atletismo|athletics|nataci[oó]n|swimming|" +
            "v[oó]ley|volleyball|handball|balonmano|hockey|\\bnhl\\b|b[eé]isbol|baseball|\\bmlb\\b|cricket|darts|dardos|snooker|e-?sports)"),
        Sport.FUTBOL to Regex("(?i)(f[uú]tbol|soccer|\\bliga\\b|laliga|copa|champions|premier|libertadores|sudamericana|serie a|bundesliga|primera divisi|ligue 1|eredivisie|\\bmls\\b|liga mx|uefa|fifa|europa league|conference league|campeonato|torneo)"),
    )

    // apodos de los equipos de NBA y NFL: "Thunder vs. Cavaliers" no dice de qué liga es
    private val nba = setOf(
        "hawks", "celtics", "nets", "hornets", "bulls", "cavaliers", "cavs", "pistons", "pacers", "heat", "bucks",
        "knicks", "magic", "76ers", "sixers", "raptors", "wizards", "mavericks", "mavs", "nuggets", "warriors", "rockets",
        "clippers", "lakers", "grizzlies", "timberwolves", "wolves", "pelicans", "thunder", "suns", "blazers", "kings",
        "spurs", "jazz",
    )
    private val nfl = setOf(
        "cardinals", "falcons", "ravens", "bills", "panthers", "bears", "bengals", "browns", "cowboys", "broncos", "lions",
        "packers", "texans", "colts", "jaguars", "chiefs", "raiders", "chargers", "rams", "dolphins", "vikings", "patriots",
        "saints", "giants", "jets", "eagles", "steelers", "49ers", "niners", "seahawks", "buccaneers", "bucs", "titans",
        "commanders",
    )

    /** Por el título primero (es lo más fiable); si no dice, por canal, categoría y descripción */
    internal fun sportOf(title: String, context: String, event: Boolean = false): Sport {
        sportRx.firstOrNull { it.second.containsMatchIn(title) }?.let { return it.first }
        // los dos equipos son de la NBA / NFL (los dos: un solo apodo como "Heat" o "Magic" no basta)
        teams(title)?.let { (a, b) ->
            if (a.any { it in nba } && b.any { it in nba }) return Sport.BASKET
            if (a.any { it in nfl } && b.any { it in nfl }) return Sport.AMERICANO
        }
        // "A vs B" sin más datos en Latinoamérica es casi siempre fútbol; "A @ B" es de EE.UU.
        val usStyle = Regex("\\s@\\s").containsMatchIn(title)
        sportRx.firstOrNull { it.second.containsMatchIn(context) && !(usStyle && it.first == Sport.FUTBOL) }?.let { return it.first }
        // en un canal-evento "A - B" puede ser cualquier deporte (béisbol sub-23, básquet portugués): no se adivina
        if (event) return Sport.OTRO
        return if (!usStyle && (vsRx.containsMatchIn(title) || dashRx.containsMatchIn(title))) Sport.FUTBOL else Sport.OTRO
    }

    private fun normalize(t: String) = t.lowercase()
        .replace(com.danilo.fluxiptv.data.Rx.brackets2, "")
        .replace(com.danilo.fluxiptv.data.Rx.liveTags, "")
        .replace(com.danilo.fluxiptv.data.Rx.notAzEs, " ").trim()
}
