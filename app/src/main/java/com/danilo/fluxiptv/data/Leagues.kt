package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Partidos de una liga (calendario público de ESPN, el mismo de espn.cl). Con esto la pantalla
 * "Ligas" muestra todos los partidos de la liga elegida, y después se buscan sus canales en todas
 * las listas.
 */
object Leagues {
    /**
     * Una liga. Sus partidos salen de dos lados: el calendario de ESPN ([id], si no es "web:") y la
     * página de partidos de Chile ([web]: nombres de la competición en la página, en minúsculas; con
     * "=" delante tiene que ser el nombre exacto). ESPN no trae todo el fútbol chileno (el Ascenso, la
     * liguilla) y la página sí, con los canales de Chile: TNT Sports, HBO Max, ESPN…
     */
    data class League(val id: String, val name: String, val sport: String = "soccer", val web: List<String> = emptyList()) {
        val espn get() = !id.startsWith("web:")
        fun hasComp(comp: String): Boolean {
            val c = comp.lowercase().trim()
            return web.any { w -> if (w.startsWith("=")) c == w.drop(1) else c.contains(w) }
        }
    }

    val fixed = listOf(
        League("chi.1", "Chile · Primera División", web = listOf("liga de primera", "=primera división", "campeonato nacional")),
        League("chi.2", "Chile · Primera B (Ascenso)", web = listOf("campeonato ascenso", "liga de ascenso", "liguilla", "=primera b")),
        League("chi.copa_chi", "Copa Chile", web = listOf("copa chile", "supercopa")),
        League("conmebol.libertadores", "Copa Libertadores", web = listOf("libertadores")),
        League("conmebol.sudamericana", "Copa Sudamericana", web = listOf("sudamericana")),
        League("fifa.worldq.conmebol", "Eliminatorias Sudamericanas", web = listOf("eliminatorias")),
        // varias ligas de ESPN separadas por coma: selecciones y clubes
        League("fifa.friendly,club.friendly", "Amistosos", web = listOf("amistoso")),
        League("arg.1", "Argentina · Liga Profesional", web = listOf("liga profesional", "copa de la liga")),
        League("bra.1", "Brasil · Brasileirão", web = listOf("serie a brasil", "brasileir")),
        League("mex.1", "México · Liga MX", web = listOf("liga mx")),
        League("uefa.champions", "Champions League", web = listOf("=champions league", "=uefa champions league")),
        League("uefa.europa", "Europa League", web = listOf("=europa league", "=uefa europa league")),
        League("esp.1", "España · LaLiga", web = listOf("la liga ea", "laliga ea", "=laliga", "=la liga")),
        League("eng.1", "Inglaterra · Premier League", web = listOf("=premier league")),
        League("ita.1", "Italia · Serie A", web = listOf("serie a italiana")),
        League("ger.1", "Alemania · Bundesliga", web = listOf("=bundesliga")),
        League("fra.1", "Francia · Ligue 1", web = listOf("ligue 1")),
        League("usa.1", "Estados Unidos · MLS", web = listOf("=mls")),
        League("nba", "NBA", "basketball"),
        League("nfl", "NFL", "football"),
        League("f1", "Fórmula 1", "racing"),
        League("ufc", "UFC", "mma"),
    )

    /** Las ligas fijas y, al final, las otras competiciones que trae la página para estos días */
    fun available(web: List<WebAgenda.Match>): List<League> {
        val extra = web.map { it.competition.trim() }.filter { it.isNotEmpty() && fixed.none { l -> l.hasComp(it) } }
            .groupingBy { it }.eachCount().entries.sortedByDescending { it.value }.map { it.key }
        return fixed + extra.map { League("web:$it", it, "web", listOf("=" + it.lowercase())) }
    }

    /** Un partido de la liga. [home]/[away] = el equipo en varias formas de escribirlo */
    data class Game(
        val id: String, val home: List<String>, val away: List<String>, val start: Long,
        val state: String, val detail: String, val scoreHome: String?, val scoreAway: String?,
        // escudos y colores del equipo (hex sin #) y la liga de ESPN (número de su "uid"), para las tarjetas
        val homeLogo: String? = null, val awayLogo: String? = null,
        val homeColor: String? = null, val awayColor: String? = null,
        val homeAlt: String? = null, val awayAlt: String? = null,
        val league: String? = null,
        /** nombre de la temporada en ESPN ("2026-primera-division-de-chile"): da el nombre de ligas no conocidas */
        val leagueSlug: String? = null,
        /** quién lo transmite en EE.UU. según ESPN ("NBC", "ESPN", "DAZN MIN") */
        val broadcasts: List<String> = emptyList(),
        /** estado de ESPN ("STATUS_HALFTIME", "STATUS_FULL_TIME"…): distingue el entretiempo del minuto */
        val statusName: String = "",
        /** cuándo se consultó (ms): el minuto de la tarjeta avanza desde ahí hasta la próxima consulta */
        val at: Long = 0L,
        /** id de cada equipo en su fuente («2688» en ESPN, «365:8541» en 365Scores): abre la página del equipo */
        val homeId: String? = null, val awayId: String? = null,
    ) {
        val live get() = state == "in"
        val done get() = state == "post"
        val title get() = "${home.first()} vs ${away.first()}"
    }

    // liga+días -> (cuándo, partidos): 5 min (los marcadores cambian), sin internet se usa lo último
    private val cache = HashMap<String, Pair<Long, List<Game>>>()

    /** Partidos de [league] que empiezan entre [from] y [to] */
    suspend fun games(league: League, from: Long, to: Long, web: List<WebAgenda.Match>): List<Game> {
        val espn = if (league.espn) espnGames(league, from, to) else emptyList()
        // los de la página que ESPN no trae (mismo partido = mismos equipos a ±1 h)
        val page = web.filter { league.hasComp(it.competition) && it.start in from until to }.map { m ->
            val now = System.currentTimeMillis()
            val state = when { now < m.start -> "pre"; now < m.start + WebAgenda.MATCH_LEN -> "in"; else -> "post" }
            Game("web:${m.home}|${m.away}|${m.start}", listOf(m.home), listOf(m.away), m.start, state, "", null, null)
        }.filter { p -> espn.none { e -> kotlin.math.abs(e.start - p.start) <= 3_600_000L && Agenda.sameTeams(e.title, p.title) } }
        return (espn + page).sortedBy { it.start }
    }

    /**
     * Partidos de la página (futbolenvivochile/FotMob) de las ligas fijas que ESPN no trae, como partidos
     * con la liga puesta, para que Deportes les dé su propia fila. ESPN no tiene la Primera B chilena
     * («Campeonato Ascenso» en la página): solo salía en «Otros partidos», y solo si tenía canal (27/11).
     */
    /** [extra] (p. ej. los chilenos de 365, con la Copa Chile que ESPN no trae) que no estén ya en [base] */
    fun addMissing(base: List<Game>, extra: List<Game>): List<Game> = base + extra.filter { x ->
        val title = "${x.home.firstOrNull().orEmpty()} vs ${x.away.firstOrNull().orEmpty()}"
        base.none { e -> kotlin.math.abs(e.start - x.start) <= 3_600_000L &&
            e.home.any { h -> e.away.any { a -> SportsBoard.sameMatch("$h vs $a", title) } } }
    }.distinctBy { it.id }

    /** Partidos chilenos de 365 (fútbol y básquetbol); si 365 no responde, ninguno */
    suspend fun chileGames(from: Long, to: Long): List<Game> = try {
        val S = Scores365
        S.games(S.FOOTBALL, from, to, 2 * 60_000L) + S.games(S.BASKETBALL, from, to, 2 * 60_000L)
    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }

    fun webGames(web: List<WebAgenda.Match>, from: Long, to: Long, espn: List<Game>): List<Game> {
        val now = System.currentTimeMillis()
        return web.filter { it.start in from until to }.mapNotNull { m ->
            val league = fixed.firstOrNull { it.hasComp(m.competition) } ?: return@mapNotNull null
            val uid = uidToId.entries.firstOrNull { it.value == league.id }?.key ?: return@mapNotNull null
            val title = "${m.home} vs ${m.away}"
            // ESPN trae varios nombres por equipo («Internazionale», «Inter»; «Génova», «Genoa») y la página otro
            if (espn.any { e -> kotlin.math.abs(e.start - m.start) <= 3_600_000L &&
                    e.home.any { h -> e.away.any { a -> SportsBoard.sameMatch("$h vs $a", title) } } }) return@mapNotNull null
            val state = when { now < m.start -> "pre"; now < m.start + WebAgenda.MATCH_LEN -> "in"; else -> "post" }
            Game("web:${m.home}|${m.away}|${m.start}", listOf(m.home), listOf(m.away), m.start, state, "", null, null, league = uid)
        }.distinctBy { it.id }
    }

    private suspend fun espnGames(league: League, from: Long, to: Long, maxAge: Long? = null): List<Game> {
        val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        // ESPN agrupa por fecha de EE.UU. y no acepta rangos en fútbol: un pedido por día, uno más a cada lado
        val days = generateSequence(from - 86_400_000L) { it + 86_400_000L }.takeWhile { it <= to + 86_400_000L }
            .map { dayFmt.format(it) }.distinct().toList()
        val all = ArrayList<Game>()
        for (id in league.id.split(',')) for (d in days) {
            val key = "$id|$d"
            val hit = synchronized(cache) { cache[key]?.takeIf { System.currentTimeMillis() - it.first < (maxAge ?: cacheAge(it.second)) }?.second }
            if (hit != null) { all += hit; continue }
            // «site.web.api»: la misma respuesta que «site.api», pero ~1 min más al día (medido el 26/12/2026)
            val body = fetch("https://site.web.api.espn.com/apis/site/v2/sports/${league.sport}/$id/scoreboard?dates=$d&limit=200&lang=es&region=cl", key)
            val list = body?.let { withContext(Dispatchers.Default) { try { parse(it) } catch (_: Exception) { null } } }
            if (list == null) { all += synchronized(cache) { cache[key]?.second.orEmpty() }; continue }
            val now = if (id == "all" && league.sport == "soccer") withLeagueScores(list, d) else list
            synchronized(cache) { cache[key] = System.currentTimeMillis() to now }
            all += now
        }
        return pick(all.distinctBy { it.id }, from, to)
    }

    /**
     * El marcador general de ESPN en español va 1-3 min atrás del de cada liga (26/12/2026: Aston Villa seguía 0-0 con
     * el gol ya en el otro). Para los partidos en juego de las ligas conocidas se pide además el de la liga (~7 KB).
     */
    private suspend fun withLeagueScores(list: List<Game>, day: String): List<Game> = kotlinx.coroutines.coroutineScope {
        val now = System.currentTimeMillis()
        val ids = list.filter { it.live || (!it.done && now - it.start in 0..30 * 60_000L) }
            .mapNotNull { uidToId[it.league] }.distinct().filter { ',' !in it }.take(6)
        val fresh = ids.map { id ->
            async {
                val body = fetch("https://site.api.espn.com/apis/site/v2/sports/soccer/$id/scoreboard?dates=$day&limit=100", "$id|$day vivo")
                body?.let { withContext(Dispatchers.Default) { runCatching { parse(it) }.getOrNull() } }.orEmpty()
            }
        }.flatMap { it.await() }
        freshest(list, fresh)
    }

    /** [base] con el marcador, el minuto y el estado de [fresh] (mismo partido), sin volver nunca atrás */
    internal fun freshest(base: List<Game>, fresh: List<Game>): List<Game> {
        if (fresh.isEmpty()) return base
        val byId = fresh.associateBy { it.id }
        fun step(g: Game) = when { g.done -> 2; g.live -> 1; else -> 0 }
        return base.map { g ->
            val f = byId[g.id]
            if (f == null || step(f) == 0 || step(f) < step(g)) g
            else g.copy(state = f.state, detail = f.detail, scoreHome = f.scoreHome, scoreAway = f.scoreAway, statusName = f.statusName, at = f.at)
        }
    }

    /**
     * Un pedido a ESPN. Antes se cortaba a los 12 s con withTimeoutOrNull, que no corta un execute() en curso:
     * la respuesta que llegaba tarde (Mi Box ocupada revisando las listas) se botaba y quedaba lo guardado,
     * de horas antes (14/12/2026: Espanyol vs Celta sin terminar a las 19:15). Ahora espera hasta 25 s y la usa.
     */
    private suspend fun fetch(url: String, key: String): String? = withContext(Dispatchers.IO) {
        val t0 = System.currentTimeMillis()
        val body = try {
            val req = Request.Builder().url(url).header("User-Agent", "Mozilla/5.0 (Linux; Android 11) FluxIPTV").build()
            scoresClient.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null.also { android.util.Log.w("FluxWeb", "ESPN $key: HTTP ${r.code}") } }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (e: Exception) { android.util.Log.w("FluxWeb", "ESPN $key: ${e.javaClass.simpleName} en ${System.currentTimeMillis() - t0} ms"); null }
        if (body == null) {
            lastFailAt = System.currentTimeMillis()
            val age = synchronized(cache) { cache[key]?.first }?.let { (System.currentTimeMillis() - it) / 60_000L }
            android.util.Log.w("FluxWeb", "ESPN $key sin respuesta: se usa lo guardado ${age?.let { "de hace $it min" } ?: "(nada)"}")
        }
        body
    }

    private val scoresClient by lazy { Net.api.newBuilder().callTimeout(25, java.util.concurrent.TimeUnit.SECONDS).build() }

    /** Cuándo falló el último pedido a ESPN (Deportes reintenta pronto) */
    @Volatile var lastFailAt = 0L

    /** Cada cuánto Deportes vuelve a pedir: 2 min si hay partidos en juego o si un pedido falló desde [since]; si no, 10 */
    fun refreshDelay(anyLive: Boolean, failedAt: Long, since: Long): Long =
        if (anyLive || failedAt >= since) 2 * 60_000L else 10 * 60_000L

    /**
     * Cuánto sirve lo guardado: 55 s si hay partidos en juego (la ficha pregunta cada minuto), si no 5 min.
     * A la hora del pitazo también 55 s: 26/12/2026, Aston Villa–Leeds iba en el 4' y salía «Por empezar».
     */
    internal fun cacheAge(games: List<Game>, now: Long = System.currentTimeMillis()): Long =
        if (games.any { it.live || (!it.done && now - it.start in 0..30 * 60_000L) }) 55_000L else 5 * 60_000L

    private fun pick(l: List<Game>, from: Long, to: Long) = l.filter { it.start in from until to }.sortedBy { it.start }

    private val noSecondsRx = Regex("T\\d{2}:\\d{2}Z$")

    /** Logos de las ligas conocidas, por el número de liga del "uid" de ESPN (el marcador general no los trae) */
    private val logos = mapOf(
        "640" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/86.png", // chi.1
        "8312" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2331.png", // chi.copa_chi
        "783" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/58.png", // libertadores
        "5454" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/1208.png", // sudamericana
        "787" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/65.png", // eliminatorias
        "3922" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/53.png", // amistosos
        "745" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/1.png", // arg.1
        "630" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/85.png", // bra.1
        "760" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/22.png", // mex.1
        "775" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2.png", // champions
        "776" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/2310.png", // europa
        "740" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/15.png", // esp.1
        "700" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/23.png", // eng.1
        "730" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/12.png", // ita.1
        "720" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/10.png", // ger.1
        "710" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/9.png", // fra.1
        "770" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/19.png", // usa.1
        "606" to "https://a.espncdn.com/i/leaguelogos/soccer/500-dark/4.png", // mundial
        "46" to "https://a.espncdn.com/i/teamlogos/leagues/500/nba.png",
        "28" to "https://a.espncdn.com/i/teamlogos/leagues/500/nfl.png",
    )

    /** Número de liga de ESPN → id de la liga fija (para usar su nombre) */
    val uidToId = mapOf(
        "640" to "chi.1", "3909" to "chi.2", "8312" to "chi.copa_chi", "783" to "conmebol.libertadores",
        "5454" to "conmebol.sudamericana", "787" to "fifa.worldq.conmebol", "3922" to "fifa.friendly,club.friendly",
        "19834" to "fifa.friendly,club.friendly", "745" to "arg.1", "630" to "bra.1", "760" to "mex.1",
        "775" to "uefa.champions", "776" to "uefa.europa", "740" to "esp.1", "700" to "eng.1", "730" to "ita.1",
        "720" to "ger.1", "710" to "fra.1", "770" to "usa.1", "46" to "nba", "28" to "nfl", "2030" to "f1", "3321" to "ufc",
    )
    // los que trae cada pedido por liga (pantalla Ligas): se suman a los conocidos
    private val seenLogos = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun leagueLogo(id: String?): String? = id?.let { logos[it] ?: seenLogos[it] }

    /**
     * Fútbol, NBA y NFL ya jugados entre [from] y [to], para reconocer repeticiones en la guía. Lo de días
     * pasados no cambia: se guarda 1 h (un pedido por día y deporte, no cada 10 min).
     */
    suspend fun recentGames(from: Long, to: Long): List<Game> = kotlinx.coroutines.coroutineScope {
        listOf(League("all", "", "soccer"), League("nba", "", "basketball"), League("nfl", "", "football"))
            .map { l -> async { espnGames(l, from, to, maxAge = 3_600_000L) } }.flatMap { it.await() }.filter { it.done }
    }

    /** Todos los partidos de fútbol, NBA y NFL entre [from] y [to] (tres pedidos por día; caché 5 min) */
    // los 7 pedidos a la vez (antes uno tras otro: Próximamente esperaba 7 × 6 días)
    suspend fun allGames(from: Long, to: Long): List<Game> = kotlinx.coroutines.coroutineScope {
        val day = listOf(League("all", "", "soccer"), League("nba", "", "basketball"), League("nfl", "", "football"))
            .map { l -> async { espnGames(l, from, to) } }
        val range = listOf("racing" to "f1", "mma" to "ufc", "tennis" to "atp", "tennis" to "wta")
            .map { (s, id) -> async { rangeGames(s, id, from, to) } }
        (day + range).flatMap { it.await() }
    }

    /**
     * Fórmula 1 y UFC: ESPN no los trae pidiendo un día (09/12/2026: vacío), sí pidiendo un rango.
     * Un pedido por semana, cubriendo hasta 5 semanas adelante (así el Inicio y Deportes comparten caché).
     */
    private suspend fun rangeGames(sport: String, id: String, from: Long, to: Long): List<Game> {
        val week = 7 * 86_400_000L
        val bucket = (from / week) * week
        val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        val range = dayFmt.format(bucket - 86_400_000L) + "-" + dayFmt.format(bucket + 5 * week)
        val key = "$id|$range"
        val hit = synchronized(cache) { cache[key]?.takeIf { System.currentTimeMillis() - it.first < cacheAge(it.second) }?.second }
        val list = hit ?: run {
            val body = fetch("https://site.api.espn.com/apis/site/v2/sports/$sport/$id/scoreboard?dates=$range&limit=200&lang=es&region=cl", key)
            val parsed = body?.let { b -> withContext(Dispatchers.Default) { runCatching { when (sport) { "racing" -> parseRaces(b); "tennis" -> parseTennis(b); else -> parseFights(b) } }.getOrNull() } }
            if (parsed == null) synchronized(cache) { cache[key]?.second.orEmpty() }
            else { synchronized(cache) { cache[key] = System.currentTimeMillis() to parsed }; parsed }
        }
        return pick(list, from, to)
    }

    /** «La próxima carrera es el GP Bahréin, el domingo 14/03 a las 12:00.» (null si no hay carrera después de [now]) */
    internal fun nextRaceLine(games: List<Game>, now: Long, tz: TimeZone = TimeZone.getDefault()): String? {
        val r = games.filter { it.league == "2030" && it.away.firstOrNull() == "Carrera" && it.start > now }.minByOrNull { it.start } ?: return null
        val day = SimpleDateFormat("EEEE dd/MM", Locale.forLanguageTag("es-CL")).apply { timeZone = tz }.format(r.start)
        val hour = SimpleDateFormat("HH:mm", Locale.US).apply { timeZone = tz }.format(r.start)
        return "La próxima carrera es el ${r.home.first()}, el $day a las $hour."
    }

    /** La próxima carrera de F1 aunque falten meses (fuera de temporada); caché de 6 h */
    @Volatile private var nextRaceCache: Pair<Long, String?>? = null
    suspend fun nextRaceText(): String? {
        val now = System.currentTimeMillis()
        nextRaceCache?.takeIf { now - it.first < 6 * 3_600_000L && it.second != null }?.let { return it.second }
        val f = SimpleDateFormat("yyyyMMdd", Locale.US)
        val body = withContext(Dispatchers.IO) {
            withTimeoutOrNull(12_000) {
                try {
                    val req = Request.Builder()
                        .url("https://site.api.espn.com/apis/site/v2/sports/racing/f1/scoreboard?dates=${f.format(now)}-${f.format(now + 200 * 86_400_000L)}&limit=200&lang=es&region=cl")
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 11) FluxIPTV").build()
                    Net.api.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
                } catch (_: Exception) { null }
            }
        } ?: return null
        val line = runCatching { nextRaceLine(parseRaces(body), now) }.getOrNull()
        nextRaceCache = now to line
        return line
    }

    private val isoMin = ThreadLocal.withInitial { SimpleDateFormat("yyyy-MM-dd'T'HH:mm'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") } }
    /** «2026-12-13T02:00Z» (o con segundos) → ms */
    private fun espnTime(s: String): Long? = runCatching { isoMin.get()!!.parse(s.replace(secondsRx, "$1Z"))?.time }.getOrNull()
    private val secondsRx = Regex("(T\\d{2}:\\d{2}):\\d{2}Z$")

    private fun plain(x: String) = java.text.Normalizer.normalize(x, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "").lowercase()

    /** «Etihad Airways Abu Dhabi Grand Prix» → «Abu Dhabi» (sin el auspiciador: desde la ciudad o el país) */
    internal fun gpPlace(name: String, city: String?, country: String?): String {
        val base = name.replace(Regex("\\s+(Grand Prix|GP|Gran Premio)$", RegexOption.IGNORE_CASE), "").trim()
        val pb = plain(base)
        for (c in listOfNotNull(city, country).filter { it.isNotBlank() }) {
            val i = pb.indexOf(plain(c))
            if (i >= 0) return base.substring(i)
        }
        // el país viene en castellano («Bahréin») y el nombre en inglés («Gulf Air Bahrain»): mejor el país
        // (solo si se parece a una palabra del nombre: «USA» no reemplaza a «Las Vegas»)
        country?.takeIf { c -> c.length >= 4 && pb.split(' ').any { w -> w.length >= 4 && w.take(4) == plain(c).take(4) } }?.let { return it }
        val words = base.split(' ')
        return if (words.size >= 3) words.drop(1).joinToString(" ") else base
    }

    /** Fórmula 1: la clasificación, el sprint y la carrera de cada Gran Premio (sin las prácticas) */
    internal fun parseRaces(body: String): List<Game> {
        val events = JSONObject(body).optJSONArray("events") ?: return emptyList()
        val out = ArrayList<Game>()
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val addr = e.optJSONObject("circuit")?.optJSONObject("address")
            val place = "GP " + gpPlace(e.optString("name"), addr?.optString("city"), addr?.optString("country"))
            val comps = e.optJSONArray("competitions") ?: continue
            for (j in 0 until comps.length()) {
                val c = comps.getJSONObject(j)
                val session = when (c.optJSONObject("type")?.optString("abbreviation")) {
                    "Qual" -> "Clasificación"; "Race" -> "Carrera"; "Sprint" -> "Sprint"; "SS", "SQ" -> "Clasif. sprint"
                    else -> null
                } ?: continue
                val start = espnTime(c.optString("date")) ?: continue
                val type = c.optJSONObject("status")?.optJSONObject("type")
                out += Game("f1:" + c.optString("id"), listOf(place), listOf(session), start, type?.optString("state").orEmpty(),
                    type?.optString("shortDetail").orEmpty(), null, null, league = "2030",
                    statusName = type?.optString("name").orEmpty(), at = System.currentTimeMillis())
            }
        }
        return out
    }

    /** Tenis (ATP o WTA): cada partido con sus dos jugadores; la liga es el torneo («ten:» + id) */
    internal fun parseTennis(body: String): List<Game> {
        val events = JSONObject(body).optJSONArray("events") ?: return emptyList()
        val out = ArrayList<Game>()
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val groups = e.optJSONArray("groupings") ?: continue
            for (j in 0 until groups.length()) {
                val comps = groups.getJSONObject(j).optJSONArray("competitions") ?: continue
                for (k in 0 until comps.length()) {
                    val c = comps.getJSONObject(k)
                    val ps = c.optJSONArray("competitors") ?: continue
                    if (ps.length() != 2) continue
                    fun names(p: JSONObject): List<String> {
                        val full = p.optJSONObject("athlete")?.optString("displayName").orEmpty()
                        if (full.isBlank() || full == "null") return emptyList()
                        return listOf(full, full.substringAfterLast(' ')).distinct()
                    }
                    val p0 = ps.getJSONObject(0); val p1 = ps.getJSONObject(1)
                    val hn = names(p0); val an = names(p1)
                    if (hn.isEmpty() || an.isEmpty()) continue
                    fun flag(p: JSONObject) = p.optJSONObject("athlete")?.optJSONObject("flag")?.optString("href")?.takeIf { it.startsWith("http") }
                    val start = espnTime(c.optString("date")) ?: continue
                    val type = c.optJSONObject("status")?.optJSONObject("type")
                    // resultado: sets ganados (marcador grande) y los games de cada set («2-4 2-4 4-1 4-3 4-3»)
                    val l0 = p0.optJSONArray("linescores"); val l1 = p1.optJSONArray("linescores")
                    val n = minOf(l0?.length() ?: 0, l1?.length() ?: 0)
                    val sets = (0 until n).map { l0!!.getJSONObject(it) to l1!!.getJSONObject(it) }
                    val state = type?.optString("state").orEmpty()
                    val scored = state != "pre" && sets.isNotEmpty()
                    fun games(x: JSONObject) = x.optDouble("value", 0.0).toInt()
                    val detail = if (scored) sets.joinToString(" ") { (a, b) -> "${games(a)}-${games(b)}" } else type?.optString("shortDetail").orEmpty()
                    out += Game("ten:" + c.optString("id"), hn, an, start, state,
                        detail, if (scored) sets.count { it.first.optBoolean("winner") }.toString() else null,
                        if (scored) sets.count { it.second.optBoolean("winner") }.toString() else null,
                        homeLogo = flag(p0), awayLogo = flag(p1),
                        league = "ten:" + e.optString("id"), leagueSlug = e.optString("name").takeIf { it.isNotBlank() },
                        statusName = type?.optString("name").orEmpty(), at = System.currentTimeMillis())
                }
            }
        }
        return out
    }

    /** UFC: una tarjeta por evento, con la pelea estelar (la última de la cartelera) y las banderas */
    internal fun parseFights(body: String): List<Game> {
        val events = JSONObject(body).optJSONArray("events") ?: return emptyList()
        val out = ArrayList<Game>()
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val comps = e.optJSONArray("competitions") ?: continue
            val main = (comps.length() - 1 downTo 0).map { comps.getJSONObject(it) }
                .firstOrNull { (it.optJSONArray("competitors")?.length() ?: 0) == 2 } ?: continue
            val fs = main.getJSONArray("competitors").let { a -> (0 until 2).map { a.getJSONObject(it) }.sortedBy { it.optInt("order", 9) } }
            fun names(f: JSONObject): List<String> {
                val a = f.optJSONObject("athlete") ?: return emptyList()
                val full = a.optString("displayName")
                return listOf(full, full.substringAfterLast(' '), a.optString("shortName")).filter { it.isNotBlank() && it != "null" }.distinct()
            }
            val hn = names(fs[0]); val an = names(fs[1])
            if (hn.isEmpty() || an.isEmpty()) continue
            fun flag(f: JSONObject) = f.optJSONObject("athlete")?.optJSONObject("flag")?.optString("href")?.takeIf { it.startsWith("http") }
            val start = espnTime(main.optString("date")) ?: continue
            val type = main.optJSONObject("status")?.optJSONObject("type")
            out += Game("ufc:" + e.optString("id"), hn, an, start, type?.optString("state").orEmpty(),
                type?.optString("shortDetail").orEmpty(), null, null, homeLogo = flag(fs[0]), awayLogo = flag(fs[1]),
                league = "3321",
                broadcasts = main.optJSONArray("broadcasts")?.let { b ->
                    (0 until b.length()).flatMap { j -> b.optJSONObject(j)?.optJSONArray("names")?.let { n -> (0 until n.length()).map { n.optString(it) } }.orEmpty() }
                }.orEmpty().filter { it.isNotBlank() },
                statusName = type?.optString("name").orEmpty(), at = System.currentTimeMillis())
        }
        return out
    }

    internal fun parse(body: String): List<Game> {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val root = JSONObject(body)
        root.optJSONArray("leagues")?.optJSONObject(0)?.let { l ->
            val id = l.optString("uid").substringAfter("l:", "")
            val logo = l.optJSONArray("logos")?.optJSONObject(0)?.optString("href").orEmpty()
            if (id.isNotEmpty() && logo.startsWith("http") && "default-team" !in logo) seenLogos[id] = logo
        }
        val events = root.optJSONArray("events") ?: return emptyList()
        val out = ArrayList<Game>()
        for (i in 0 until events.length()) {
            val e = events.getJSONObject(i)
            val comp = e.optJSONArray("competitions")?.optJSONObject(0) ?: continue
            val comps = comp.optJSONArray("competitors") ?: continue
            if (comps.length() != 2) continue
            val d = e.optString("date").let { if (noSecondsRx.containsMatchIn(it)) it.dropLast(1) + ":00Z" else it }
            val start = try { fmt.parse(d)?.time } catch (_: Exception) { null } ?: continue
            fun names(c: JSONObject): List<String> {
                val t = c.optJSONObject("team") ?: return emptyList()
                return listOf("displayName", "shortDisplayName", "name", "location")
                    .mapNotNull { t.optString(it).takeIf { s -> s.isNotBlank() && s != "null" } }.distinct()
            }
            fun score(c: JSONObject) = c.optString("score").takeIf { it.isNotBlank() && it != "null" }
            fun team(c: JSONObject, k: String) = c.optJSONObject("team")?.optString(k)?.takeIf { it.isNotBlank() && it != "null" }
            val c0 = comps.getJSONObject(0); val c1 = comps.getJSONObject(1)
            val (home, away) = if (c0.optString("homeAway") == "away") c1 to c0 else c0 to c1
            val hn = names(home); val an = names(away)
            if (hn.isEmpty() || an.isEmpty()) continue
            val type = (comp.optJSONObject("status") ?: e.optJSONObject("status"))?.optJSONObject("type")
            out += Game(
                e.optString("id"), hn, an, start, type?.optString("state").orEmpty(),
                type?.optString("shortDetail").orEmpty(), score(home), score(away),
                team(home, "logo"), team(away, "logo"), team(home, "color"), team(away, "color"),
                team(home, "alternateColor"), team(away, "alternateColor"),
                e.optString("uid").substringAfter("~l:", "").substringBefore('~').ifEmpty { null },
                // el nombre de la competición en español («Primera División, Semifinals - Ida» → «Primera División»);
                // la temporada («apertura-playoffs---semifinals») era la fase y no decía qué liga era
                comp.optString("altGameNote").substringBefore(',').trim().takeIf { it.isNotBlank() && it != "null" }
                    ?: e.optJSONObject("season")?.optString("slug")?.takeIf { it.isNotBlank() && it != "null" },
                comp.optJSONArray("broadcasts")?.let { b ->
                    (0 until b.length()).flatMap { j -> b.optJSONObject(j)?.optJSONArray("names")?.let { n -> (0 until n.length()).map { n.optString(it) } }.orEmpty() }
                }.orEmpty().filter { it.isNotBlank() },
                type?.optString("name").orEmpty(),
                System.currentTimeMillis(),
                team(home, "id"), team(away, "id"),
            )
        }
        return out
    }

    /**
     * El calendario de un equipo: los mismos partidos de [parse], pero ESPN los escribe distinto (el marcador es un
     * objeto, el escudo una lista y la liga va aparte). Sin hora confirmada, el estado queda «STATUS_TBD».
     */
    internal fun parseSchedule(body: String): List<Game> {
        val root = JSONObject(body)
        val events = root.optJSONArray("events") ?: return emptyList()
        for (i in 0 until events.length()) {
            val e = events.optJSONObject(i) ?: continue
            val comp = e.optJSONArray("competitions")?.optJSONObject(0) ?: continue
            e.optJSONObject("league")?.let { l ->
                e.put("uid", "~l:" + l.optString("id"))
                comp.put("altGameNote", l.optString("name"))
            }
            if (!e.optBoolean("timeValid", true)) comp.optJSONObject("status")?.optJSONObject("type")?.put("name", "STATUS_TBD")
            val cs = comp.optJSONArray("competitors") ?: continue
            for (j in 0 until cs.length()) {
                val c = cs.optJSONObject(j) ?: continue
                c.optJSONObject("score")?.let { c.put("score", it.optString("displayValue")) }
                c.optJSONObject("team")?.let { t -> t.optJSONArray("logos")?.optJSONObject(0)?.optString("href")?.let { t.put("logo", it) } }
            }
        }
        return parse(root.toString())
    }

    /** Los partidos de una liga en un mes («202612»), en un solo pedido (~200 KB). Solo fútbol: el mes de la NBA pesa 4 MB */
    internal suspend fun month(id: String, month: String): List<Game> {
        val key = "$id|$month"
        synchronized(cache) { cache[key]?.takeIf { System.currentTimeMillis() - it.first < cacheAge(it.second) }?.let { return it.second } }
        val body = fetch("https://site.web.api.espn.com/apis/site/v2/sports/soccer/$id/scoreboard?dates=$month&limit=200&lang=es&region=cl", key)
        val list = body?.let { withContext(Dispatchers.Default) { runCatching { parse(it) }.getOrNull() } }
            ?: return synchronized(cache) { cache[key]?.second.orEmpty() }
        synchronized(cache) { cache[key] = System.currentTimeMillis() to list }
        return list
    }

    /** NBA y NFL entre [from] y [to], por día (los mismos pedidos de Deportes) */
    internal suspend fun byDay(id: String, sport: String, from: Long, to: Long) = espnGames(League(id, "", sport), from, to)

    private val nbcRx = Regex("^(NBC|NBCSN|Peacock)$", RegexOption.IGNORE_CASE)

    /**
     * Canal chileno probable de un partido que ninguna página trae con canal. NBA: TNT Sports Premium
     * da en Chile los partidos que en EE.UU. van por NBC (semana del 23/11/2026: Nets-Wolves por NBCSN,
     * Celtics-Wizards y Mavericks-Nuggets por NBC, los tres por TNT Sports Premium). Es una regla, no
     * un dato: si TNT cambia de paquete deja de servir.
     */
    fun probableChannels(g: Game): List<String> = when {
        g.league == "46" && g.broadcasts.any { nbcRx.matches(it.trim()) } -> listOf("TNT Sports Premium")
        g.league in dsportsCups -> listOf("DSports", "DSports 2", "DSports+")
        else -> emptyList()
    }

    /**
     * Mundiales Sub-17, Sub-20 y femenino de la FIFA: los da DSports en Chile (futbolenvivochile lleva
     * 198 partidos del Sub-17 y 192 del Sub-20 por DSports). Ninguna fuente que se pueda leer trae su
     * canal en Chile: directvsports.com bloquea las consultas y FotMob no los lista.
     */
    private val dsportsCups = mapOf("5697" to "Mundial Sub-17", "5694" to "Mundial Sub-20", "795" to "Mundial Femenino")
    private const val DSPORTS_CUP_IDS = "fifa.world.u17,fifa.world.u20,fifa.wwc"

    /** El partido con su canal probable, como si viniera de la página; null si no hay regla */
    fun probableMatch(g: Game): WebAgenda.Match? = probableChannels(g).takeIf { it.isNotEmpty() }?.let {
        WebAgenda.Match(g.home.first(), g.away.first(), dsportsCups[g.league] ?: "NBA", g.start, it, WebAgenda.SRC_PROBABLE)
    }

    /** Por qué se supone ese canal (va en el detalle del canal) */
    fun probableWhy(competition: String): String =
        if (competition == "NBA") "canal probable: TNT da en Chile los partidos que en EE.UU. van por NBC"
        else "canal probable: DSports da en Chile los mundiales juveniles y femeninos"

    /** Partidos de los mundiales que da DSports entre [from] y [to] (ESPN, caché 5 min por día) */
    suspend fun dsportsCupGames(from: Long, to: Long): List<Game> =
        espnGames(League(DSPORTS_CUP_IDS, ""), from, to).filter { it.league in dsportsCups }
}
