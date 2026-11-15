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

    private suspend fun espnGames(league: League, from: Long, to: Long): List<Game> {
        val dayFmt = SimpleDateFormat("yyyyMMdd", Locale.US)
        // ESPN agrupa por fecha de EE.UU. y no acepta rangos en fútbol: un pedido por día, uno más a cada lado
        val days = generateSequence(from - 86_400_000L) { it + 86_400_000L }.takeWhile { it <= to + 86_400_000L }
            .map { dayFmt.format(it) }.distinct().toList()
        val all = ArrayList<Game>()
        for (id in league.id.split(',')) for (d in days) {
            val key = "$id|$d"
            val hit = synchronized(cache) { cache[key]?.takeIf { System.currentTimeMillis() - it.first < 5 * 60_000L }?.second }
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

    private fun pick(l: List<Game>, from: Long, to: Long) = l.filter { it.start in from until to }.sortedBy { it.start }

    private val noSecondsRx = Regex("T\\d{2}:\\d{2}Z$")

    private fun parse(body: String): List<Game> {
        val fmt = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
        val events = JSONObject(body).optJSONArray("events") ?: return emptyList()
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
            val c0 = comps.getJSONObject(0); val c1 = comps.getJSONObject(1)
            val (home, away) = if (c0.optString("homeAway") == "away") c1 to c0 else c0 to c1
            val hn = names(home); val an = names(away)
            if (hn.isEmpty() || an.isEmpty()) continue
            val type = (comp.optJSONObject("status") ?: e.optJSONObject("status"))?.optJSONObject("type")
            out += Game(
                e.optString("id"), hn, an, start, type?.optString("state").orEmpty(),
                type?.optString("shortDetail").orEmpty(), score(home), score(away),
            )
        }
        return out
    }
}
