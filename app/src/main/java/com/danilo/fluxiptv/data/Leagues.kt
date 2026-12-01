package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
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
        League("chi.2", "Chile · Primera B (Ascenso)", web = listOf("campeonato ascenso", "liguilla", "=primera b")),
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

    private suspend fun espnGames(league: League, from: Long, to: Long): List<Game> {
        val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        // ESPN agrupa por fecha de EE.UU. y no acepta rangos en fútbol: un pedido por día, uno más a cada lado
        val days = generateSequence(from - 86_400_000L) { it + 86_400_000L }.takeWhile { it <= to + 86_400_000L }
            .map { dayFmt.format(it) }.distinct().toList()
        val all = ArrayList<Game>()
        for (id in league.id.split(',')) for (d in days) {
            val key = "$id|$d"
            val hit = synchronized(cache) { cache[key]?.takeIf { System.currentTimeMillis() - it.first < cacheAge(it.second) }?.second }
            if (hit != null) { all += hit; continue }
            val body = withContext(Dispatchers.IO) {
                withTimeoutOrNull(12_000) {
                    try {
                        val req = Request.Builder()
                            .url("https://site.api.espn.com/apis/site/v2/sports/${league.sport}/$id/scoreboard?dates=$d&limit=200&lang=es&region=cl")
                            .header("User-Agent", "Mozilla/5.0 (Linux; Android 11) FluxIPTV")
                            .build()
                        Net.api.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
                    } catch (_: Exception) { null }
                }
            }
            val list = body?.let { withContext(Dispatchers.Default) { try { parse(it) } catch (_: Exception) { null } } }
            if (list == null) { all += synchronized(cache) { cache[key]?.second.orEmpty() }; continue }
            synchronized(cache) { cache[key] = System.currentTimeMillis() to list }
            all += list
        }
        return pick(all.distinctBy { it.id }, from, to)
    }

    /** Cuánto sirve lo guardado: 90 s si hay partidos en juego (los marcadores llegan en ~2 min), si no 5 min */
    internal fun cacheAge(games: List<Game>): Long = if (games.any { it.live }) 90_000L else 5 * 60_000L

    private fun pick(l: List<Game>, from: Long, to: Long) = l.filter { it.start in from until to }.sortedBy { it.start }

    private val noSecondsRx = Regex("T\\d{2}:\\d{2}Z$")

    /** Logos de las ligas conocidas, por el número de liga del "uid" de ESPN (el marcador general no los trae) */
    private val logos = mapOf(
        "640" to "https://a.espncdn.com/i/leaguelogos/soccer/500/86.png", // chi.1
        "8312" to "https://a.espncdn.com/i/leaguelogos/soccer/500/2331.png", // chi.copa_chi
        "783" to "https://a.espncdn.com/i/leaguelogos/soccer/500/58.png", // libertadores
        "5454" to "https://a.espncdn.com/i/leaguelogos/soccer/500/1208.png", // sudamericana
        "787" to "https://a.espncdn.com/i/leaguelogos/soccer/500/65.png", // eliminatorias
        "3922" to "https://a.espncdn.com/i/leaguelogos/soccer/500/53.png", // amistosos
        "745" to "https://a.espncdn.com/i/leaguelogos/soccer/500/1.png", // arg.1
        "630" to "https://a.espncdn.com/i/leaguelogos/soccer/500/85.png", // bra.1
        "760" to "https://a.espncdn.com/i/leaguelogos/soccer/500/22.png", // mex.1
        "775" to "https://a.espncdn.com/i/leaguelogos/soccer/500/2.png", // champions
        "776" to "https://a.espncdn.com/i/leaguelogos/soccer/500/2310.png", // europa
        "740" to "https://a.espncdn.com/i/leaguelogos/soccer/500/15.png", // esp.1
        "700" to "https://a.espncdn.com/i/leaguelogos/soccer/500/23.png", // eng.1
        "730" to "https://a.espncdn.com/i/leaguelogos/soccer/500/12.png", // ita.1
        "720" to "https://a.espncdn.com/i/leaguelogos/soccer/500/10.png", // ger.1
        "710" to "https://a.espncdn.com/i/leaguelogos/soccer/500/9.png", // fra.1
        "770" to "https://a.espncdn.com/i/leaguelogos/soccer/500/19.png", // usa.1
        "606" to "https://a.espncdn.com/i/leaguelogos/soccer/500/4.png", // mundial
        "46" to "https://a.espncdn.com/i/teamlogos/leagues/500/nba.png",
        "28" to "https://a.espncdn.com/i/teamlogos/leagues/500/nfl.png",
    )

    /** Número de liga de ESPN → id de la liga fija (para usar su nombre) */
    val uidToId = mapOf(
        "640" to "chi.1", "3909" to "chi.2", "8312" to "chi.copa_chi", "783" to "conmebol.libertadores",
        "5454" to "conmebol.sudamericana", "787" to "fifa.worldq.conmebol", "3922" to "fifa.friendly,club.friendly",
        "19834" to "fifa.friendly,club.friendly", "745" to "arg.1", "630" to "bra.1", "760" to "mex.1",
        "775" to "uefa.champions", "776" to "uefa.europa", "740" to "esp.1", "700" to "eng.1", "730" to "ita.1",
        "720" to "ger.1", "710" to "fra.1", "770" to "usa.1", "46" to "nba", "28" to "nfl",
    )
    // los que trae cada pedido por liga (pantalla Ligas): se suman a los conocidos
    private val seenLogos = java.util.concurrent.ConcurrentHashMap<String, String>()

    fun leagueLogo(id: String?): String? = id?.let { logos[it] ?: seenLogos[it] }

    /** Todos los partidos de fútbol, NBA y NFL entre [from] y [to] (tres pedidos por día; caché 5 min) */
    suspend fun allGames(from: Long, to: Long): List<Game> =
        listOf(League("all", "", "soccer"), League("nba", "", "basketball"), League("nfl", "", "football"))
            .flatMap { espnGames(it, from, to) }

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
                e.optJSONObject("season")?.optString("slug")?.takeIf { it.isNotBlank() && it != "null" },
                comp.optJSONArray("broadcasts")?.let { b ->
                    (0 until b.length()).flatMap { j -> b.optJSONObject(j)?.optJSONArray("names")?.let { n -> (0 until n.length()).map { n.optString(it) } }.orEmpty() }
                }.orEmpty().filter { it.isNotBlank() },
                type?.optString("name").orEmpty(),
                System.currentTimeMillis(),
            )
        }
        return out
    }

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
