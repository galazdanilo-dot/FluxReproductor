package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONObject
import java.util.TimeZone

/**
 * Marcadores de 365Scores para lo chileno que ESPN no trae: la Primera B (Liga de Ascenso) y el
 * básquetbol (Liga Nacional). Reemplaza a FotMob, que desde el 02/12/2026 pide una firma (401).
 * Uso no oficial: si deja de responder, las tarjetas siguen mostrando la hora como antes.
 */
object Scores365 {
    const val FOOTBALL = 1
    const val BASKETBALL = 2
    private const val CHILE = 28

    private val iso = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", java.util.Locale.US)

    /** Partidos chilenos del día (de cualquier estado), como partidos de las tarjetas, con id "365:…" */
    fun parse(json: String, all: Boolean = false): List<Leagues.Game> {
        val root = JSONObject(json)
        val chileComps = HashSet<Int>()
        val compName = HashMap<Int, String>()
        root.optJSONArray("competitions")?.let { cs ->
            for (i in 0 until cs.length()) cs.getJSONObject(i).let {
                if (it.optInt("countryId") == CHILE) chileComps += it.optInt("id")
                compName[it.optInt("id")] = it.optString("name")
            }
        }
        // la liga del partido: la fija de ESPN si el nombre calza (Copa Chile, Primera B…); si no, una propia
        // («365f:» fútbol, «365b:» básquetbol) con su nombre, para que Deportes la ponga en su fila
        fun leagueOf(compId: Int, sportId: Int): Pair<String?, String?> {
            val name = compName[compId].orEmpty()
            val fixed = if (sportId == 1) Leagues.fixed.firstOrNull { it.hasComp(name) } else null
            fixed?.let { f -> Leagues.uidToId.entries.firstOrNull { it.value == f.id }?.key?.let { return it to null } }
            return "365${if (sportId == 1) "f" else "b"}:$compId" to (if (name.isBlank()) null else "Chile · $name")
        }
        val games = root.optJSONArray("games") ?: return emptyList()
        val out = ArrayList<Leagues.Game>()
        for (i in 0 until games.length()) {
            val g = games.getJSONObject(i)
            val h = g.optJSONObject("homeCompetitor") ?: continue
            val a = g.optJSONObject("awayCompetitor") ?: continue
            val chilean = g.optInt("competitionId") in chileComps ||
                (h.optInt("countryId") == CHILE && a.optInt("countryId") == CHILE)
            // [all]: el calendario de un equipo chileno también trae los de copas de afuera
            if (!chilean && !all) continue
            val start = synchronized(iso) { runCatching { iso.parse(g.optString("startTime")) }.getOrNull() }?.time ?: continue
            val state = when (g.optInt("statusGroup")) { 3 -> "in"; 4 -> "post"; else -> "pre" }
            // aplazado o suspendido: sin marcador
            val short = g.optString("shortStatusText")
            if (state == "post" && (short.startsWith("Aplaz", true) || short.startsWith("Susp", true) || short.startsWith("Cancel", true))) continue
            val scored = state != "pre" && h.has("score") && a.has("score") && h.optDouble("score") >= 0
            fun names(c: JSONObject) = listOf(c.optString("name"), c.optString("longName"), c.optString("shortName")).filter { it.isNotBlank() }.distinct()
            fun logo(c: JSONObject) = logoOf(c)
            fun color(c: JSONObject) = c.optString("color").removePrefix("#").takeIf { it.length == 6 }
            out += Leagues.Game(
                id = "365:${g.optLong("id")}", home = names(h), away = names(a), start = start, state = state,
                detail = detail(g.optInt("sportId"), state, short, g.optString("gameTimeDisplay"), g.optDouble("gameTime", -1.0)),
                scoreHome = if (scored) "${h.optDouble("score").toInt()}" else null,
                scoreAway = if (scored) "${a.optDouble("score").toInt()}" else null,
                homeLogo = logo(h), awayLogo = logo(a), homeColor = color(h), awayColor = color(a),
                statusName = statusName(g.optInt("sportId"), state, short), at = System.currentTimeMillis(),
                homeId = "365:${h.optInt("id")}", awayId = "365:${a.optInt("id")}",
            ).let { x -> val (lg, slug) = leagueOf(g.optInt("competitionId"), g.optInt("sportId")); x.copy(league = lg, leagueSlug = slug) }
        }
        return out
    }

    /** Escudo de un equipo de 365Scores (también los de la tabla de la ficha) */
    fun logoOf(c: JSONObject) = "https://imagecache.365scores.com/image/upload/f_png,w_96,h_96,c_limit,q_auto:eco,d_Competitors:default1.png/v${c.optInt("imageVersion", 1)}/Competitors/${c.optInt("id")}"

    /** Lo que va bajo el marcador: fútbol «67'» o «HT»; básquetbol «04:21 - 4°» (como la NBA de ESPN) */
    internal fun detail(sport: Int, state: String, short: String, clock: String, minute: Double): String = when {
        state == "post" -> if (short.contains("penal", true)) "Penales" else "F"
        state != "in" -> ""
        short == "ET" || short.contains("entretiempo", true) -> "HT"
        sport == BASKETBALL -> {
            val q = Regex("^(\\d)C$").find(short)?.groupValues?.get(1)?.let { "$it°" }
                ?: if (short.startsWith("TE") || short.contains("alarg", true)) "TE" else short
            if (clock.isNotBlank()) "$clock - $q" else q
        }
        clock.endsWith("'") -> clock
        minute > 0 -> "${minute.toInt()}'"
        else -> ""
    }

    /** El estado al estilo ESPN: así la tarjeta sabe si avanzar el minuto y hasta dónde (45' o 90') */
    internal fun statusName(sport: Int, state: String, short: String): String = when {
        state == "post" -> if (short.contains("penal", true)) "STATUS_FINAL_PEN" else "STATUS_FULL_TIME"
        state != "in" -> "STATUS_SCHEDULED"
        short == "ET" -> "STATUS_HALFTIME"
        sport != FOOTBALL -> "STATUS_IN_PROGRESS"
        short == "1°" -> "STATUS_FIRST_HALF"
        short == "2°" -> "STATUS_SECOND_HALF"
        else -> "STATUS_OVERTIME"
    }

    private val cache = HashMap<String, Pair<Long, List<Leagues.Game>>>()
    private val dayFmt = java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.US)
        .apply { timeZone = TimeZone.getTimeZone("America/Santiago") }

    /** Partidos chilenos de [sport] que empiezan entre [from] y [to] (una consulta, por días de Chile, ~8 KB) */
    suspend fun games(sport: Int, from: Long, to: Long, maxAge: Long): List<Leagues.Game> {
        val (d1, d2) = synchronized(dayFmt) { dayFmt.format(from) to dayFmt.format(to - 1) }
        return days(sport, d1, d2, maxAge).filter { it.start in from until to }
    }

    private suspend fun days(sport: Int, d1: String, d2: String, maxAge: Long): List<Leagues.Game> {
        val key = "$sport|$d1|$d2"
        synchronized(cache) { cache[key]?.takeIf { System.currentTimeMillis() - it.first < maxAge }?.let { return it.second } }
        val list = withContext(Dispatchers.IO) {
            withTimeoutOrNull(15_000) {
                try {
                    val url = "https://webws.365scores.com/web/games/allscores/?appTypeId=5&langId=29&timezoneName=America/Santiago" +
                        "&userCountryId=$CHILE&countries=$CHILE&sports=$sport&startDate=$d1&endDate=$d2&showOdds=false"
                    val req = Request.Builder().url(url)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36").build()
                    Net.api.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }?.let { parse(it) }
                } catch (_: Exception) { null }
            }
        }
        // si falla, se queda con lo anterior (o nada) y se reintenta en el próximo ciclo
        val keep = list ?: synchronized(cache) { cache[key]?.second } ?: emptyList()
        if (list != null) synchronized(cache) { cache[key] = System.currentTimeMillis() to list }
        android.util.Log.i("FluxWeb", "365Scores ${if (sport == BASKETBALL) "básquetbol" else "fútbol"} $d1–$d2: ${list?.size ?: "sin respuesta"} partidos de Chile")
        return keep
    }
}
