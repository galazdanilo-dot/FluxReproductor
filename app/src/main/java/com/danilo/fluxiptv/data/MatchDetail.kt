package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject

/**
 * Lo que muestra la ficha del partido además de los canales: récord y racha de cada equipo, alineación,
 * estadísticas y tabla. Sale de ESPN (`summary`) o, para lo chileno que ESPN no trae (id "365:…"), de
 * 365Scores. Uso no oficial, como los marcadores: si no responde, la ficha queda con cabecera y canales.
 */
object MatchDetail {
    data class Side(val record: String?, val form: List<Char>, val formation: String?, val lineup: List<Player>)
    /** [line]: 'G' arquero, 'D' defensa, 'M' medio, 'F' delantero */
    data class Player(val number: String?, val name: String, val line: Char)
    /** [homeShare]: cuánto de la barra es del local (0..1) */
    data class Stat(val label: String, val home: String, val away: String, val homeShare: Float)
    data class Row(
        val pos: Int, val team: String, val logo: String?, val pj: Int, val g: Int, val e: Int, val p: Int,
        val dg: Int, val pts: Int, val zone: Int?, val highlight: Boolean,
    )
    enum class EventKind { GOAL, PENALTY, OWN_GOAL, YELLOW, RED, CHANGE }
    /**
     * Un gol, tarjeta o cambio. [home]: del local (un autogol va al equipo que lo recibe a favor); [other]: quien dio
     * el pase o, en un cambio, quien sale; [score]: cómo quedó el partido tras el gol.
     */
    data class Event(val minute: String, val kind: EventKind, val home: Boolean, val player: String, val other: String?, val score: String?)
    /** [scoreHome]/[scoreAway]/[clock]: el marcador al momento de la consulta (la ficha lo refresca en vivo) */
    data class Detail(
        val home: Side, val away: Side, val stats: List<Stat>, val table: List<Row>, val tableName: String?,
        val scoreHome: String? = null, val scoreAway: String? = null, val clock: String? = null,
        val events: List<Event> = emptyList(),
    )

    private val noSide = Side(null, emptyList(), null, emptyList())

    // ---------------------------------------------------------------- ESPN

    // nombre de ESPN -> el que se muestra (en este orden)
    private val espnStats = linkedMapOf(
        "possessionPct" to "Posesión", "totalShots" to "Remates", "shotsOnTarget" to "Remates al arco",
        "wonCorners" to "Córners", "foulsCommitted" to "Faltas", "offsides" to "Fueras de juego",
        "yellowCards" to "Amarillas", "redCards" to "Rojas", "saves" to "Atajadas",
    )

    fun parseEspn(json: String, homeId: String?, awayId: String?): Detail {
        val d = runCatching { JSONObject(json) }.getOrNull() ?: return Detail(noSide, noSide, emptyList(), emptyList(), null)
        val comps = d.optJSONObject("header")?.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("competitors")
        fun record(id: String?): String? = objs(comps).firstOrNull { it.optJSONObject("team")?.optString("id") == id }
            ?.optJSONArray("record").let { objs(it) }.firstOrNull { it.optString("type") == "total" }?.optString("summary")?.ifBlank { null }
        fun form(id: String?): List<Char> = objs(d.optJSONArray("lastFiveGames")).firstOrNull { it.optJSONObject("team")?.optString("id") == id }
            ?.optJSONArray("events").let { objs(it) }.mapNotNull { result(it.optString("gameResult")) }
        fun side(id: String?): Side {
            val r = objs(d.optJSONArray("rosters")).firstOrNull { it.optJSONObject("team")?.optString("id") == id }
            val starters = objs(r?.optJSONArray("roster")).filter { it.optBoolean("starter") }
            val lineup = starters.mapIndexed { i, p ->
                Player(p.optString("jersey").ifBlank { null }, p.optJSONObject("athlete")?.optString("displayName").orEmpty(),
                    espnLine(i, p.optJSONObject("position")?.optString("abbreviation").orEmpty()))
            }
            return Side(record(id), form(id), r?.optString("formation")?.ifBlank { null }, lineup)
        }
        // estadísticas: los dos equipos en el orden del boxscore, cada uno con su id
        val teams = objs(d.optJSONObject("boxscore")?.optJSONArray("teams"))
        fun statsOf(id: String?) = teams.firstOrNull { it.optJSONObject("team")?.optString("id") == id }
            ?.optJSONArray("statistics").let { objs(it) }.associate { it.optString("name") to it.optString("displayValue") }
        val hs = statsOf(homeId); val aws = statsOf(awayId)
        val stats = espnStats.mapNotNull { (k, label) ->
            val h = hs[k] ?: return@mapNotNull null
            val a = aws[k] ?: return@mapNotNull null
            if (k == "possessionPct") stat(label, "$h%", "$a%") else stat(label, h, a)
        }
        val group = objs(d.optJSONObject("standings")?.optJSONArray("groups")).firstOrNull()
        val table = objs(group?.optJSONObject("standings")?.optJSONArray("entries")).mapIndexed { i, e ->
            val s = objs(e.optJSONArray("stats")).associate { it.optString("name") to it.optDouble("value", 0.0).toInt() }
            val logo = e.optJSONArray("logo")?.optJSONObject(0)?.optString("href") ?: e.optString("logo").takeIf { it.startsWith("http") }
            Row(s["rank"]?.takeIf { it > 0 } ?: (i + 1), e.optString("team"), logo, s["gamesPlayed"] ?: 0, s["wins"] ?: 0,
                s["ties"] ?: 0, s["losses"] ?: 0, s["pointDifferential"] ?: 0, s["points"] ?: 0, null,
                e.optString("id").let { it.isNotEmpty() && (it == homeId || it == awayId) })
        }
        fun score(id: String?) = objs(comps).firstOrNull { it.optJSONObject("team")?.optString("id") == id }?.optString("score")?.ifBlank { null }
        val status = d.optJSONObject("header")?.optJSONArray("competitions")?.optJSONObject(0)?.optJSONObject("status")?.optJSONObject("type")
        return Detail(side(homeId), side(awayId), stats, table, group?.optString("header")?.ifBlank { null },
            score(homeId), score(awayId), status?.optString("shortDetail")?.ifBlank { null },
            espnEvents(d, homeId))
    }

    private fun espnEvents(d: JSONObject, homeId: String?): List<Event> = withScore(objs(d.optJSONArray("keyEvents")).mapNotNull { e ->
        if (e.optBoolean("shootout")) return@mapNotNull null
        val type = e.optJSONObject("type")?.optString("type").orEmpty()
        val kind = when {
            type.startsWith("own-goal") -> EventKind.OWN_GOAL
            e.optBoolean("scoringPlay") -> if ("penalty" in type) EventKind.PENALTY else EventKind.GOAL
            "red-card" in type -> EventKind.RED
            type == "yellow-card" -> EventKind.YELLOW
            type == "substitution" -> EventKind.CHANGE
            else -> return@mapNotNull null
        }
        val who = objs(e.optJSONArray("participants")).mapNotNull { it.optJSONObject("athlete")?.optString("displayName")?.ifBlank { null } }
        val team = e.optJSONObject("team")?.optString("id")
        Event(e.optJSONObject("clock")?.optString("displayValue").orEmpty(), kind, team == homeId, who.firstOrNull() ?: return@mapNotNull null,
            who.getOrNull(1)?.takeIf { kind == EventKind.GOAL || kind == EventKind.CHANGE }, null)
    })

    /** Cada gol con el marcador que dejó */
    private fun withScore(list: List<Event>): List<Event> {
        var h = 0; var a = 0
        return list.map { e ->
            if (!isGoal(e.kind)) return@map e
            if (e.home) h++ else a++
            e.copy(score = "$h–$a")
        }
    }

    fun isGoal(k: EventKind) = k == EventKind.GOAL || k == EventKind.PENALTY || k == EventKind.OWN_GOAL

    /** ESPN usa «A» para el arquero y para el delantero: el primero de los titulares es el arquero */
    private fun espnLine(i: Int, ab: String): Char {
        val a = ab.uppercase()
        return when {
            i == 0 || a == "G" || a == "GK" || a == "POR" -> 'G'
            a.startsWith("D") || a in setOf("LI", "LD", "LB", "RB", "CB", "LWB", "RWB", "SW") -> 'D'
            a.startsWith("M") || a in setOf("CM", "DM", "AM", "LM", "RM", "MO") -> 'M'
            else -> 'F'
        }
    }

    // ---------------------------------------------------------------- 365Scores

    // nombre de 365 (en minúsculas) -> el que se muestra, en este orden
    private val s365Stats = linkedMapOf(
        "posesión" to "Posesión", "total remates" to "Remates", "remates al arco" to "Remates al arco",
        "saques de esquina" to "Córners", "faltas" to "Faltas", "fueras de juego" to "Fueras de juego",
        "tarjetas amarillas" to "Amarillas", "tarjetas rojas" to "Rojas",
    )

    fun parse365(game: String, stats: String?, table: String?): Detail {
        val g = runCatching { JSONObject(game).optJSONObject("game") }.getOrNull()
        val homeC = g?.optJSONObject("homeCompetitor"); val awayC = g?.optJSONObject("awayCompetitor")
        val homeId = homeC?.optInt("id"); val awayId = awayC?.optInt("id")
        val members = objs(g?.optJSONArray("members")).associateBy { it.optLong("id") }
        val st = runCatching { table?.let { JSONObject(it).optJSONArray("standings")?.optJSONObject(0) } }.getOrNull()
        val rows = objs(st?.optJSONArray("rows"))
        fun rowOf(id: Int?) = rows.firstOrNull { it.optJSONObject("competitor")?.optInt("id") == id }
        fun side(c: JSONObject?): Side {
            if (c == null) return noSide
            val lu = c.optJSONObject("lineups")
            val lineup = objs(lu?.optJSONArray("members")).filter { it.optInt("status") == 1 }.map { m ->
                val who = members[m.optLong("id")]
                Player(who?.optInt("jerseyNumber", -1)?.takeIf { it >= 0 }?.toString(), who?.optString("name").orEmpty(),
                    when (m.optJSONObject("position")?.optString("shortName")) {
                        "Goalkeeper" -> 'G'; "Defender" -> 'D'; "Midfielder" -> 'M'; else -> 'F'
                    })
            }
            val r = rowOf(c.optInt("id"))
            val record = r?.let { "${it.optInt("gamesWon")}-${it.optInt("gamesEven")}-${it.optInt("gamesLost")}" }
            val form = r?.optJSONArray("recentForm").let { a -> (0 until (a?.length() ?: 0)).mapNotNull {
                when (a!!.optInt(it, -1)) { 1 -> 'G'; 0 -> 'E'; 2 -> 'P'; else -> null } } }
            return Side(record, form, lu?.optString("formation")?.ifBlank { null }, lineup)
        }
        val all = objs(runCatching { stats?.let { JSONObject(it).optJSONArray("statistics") } }.getOrNull())
        fun valuesOf(id: Int?) = all.filter { it.optInt("competitorId") == id }.associate { it.optString("name").lowercase() to it.optString("value") }
        val hs = valuesOf(homeId); val aws = valuesOf(awayId)
        val statList = s365Stats.mapNotNull { (k, label) -> stat(label, hs[k] ?: return@mapNotNull null, aws[k] ?: return@mapNotNull null) }
        val tableRows = rows.mapIndexed { i, r ->
            val c = r.optJSONObject("competitor")
            val dg = if (r.has("for") && r.has("against")) r.optInt("for") - r.optInt("against") else r.optDouble("ratio", 0.0).toInt()
            Row(r.optInt("position", i + 1), c?.optString("name").orEmpty(), c?.let { Scores365.logoOf(it) }, r.optInt("gamePlayed"),
                r.optInt("gamesWon"), r.optInt("gamesEven"), r.optInt("gamesLost"), dg, r.optDouble("points", 0.0).toInt(),
                r.optInt("destinationNum", 0).takeIf { it > 0 }, c?.optInt("id").let { it != null && (it == homeId || it == awayId) })
        }
        fun score(c: JSONObject?) = c?.optDouble("score", -1.0)?.takeIf { it >= 0 && (g?.optInt("statusGroup") ?: 0) >= 3 }?.toInt()?.toString()
        val clock = g?.optString("gameTimeDisplay")?.ifBlank { null } ?: g?.optString("shortStatusText")?.ifBlank { null }
        return Detail(side(homeC), side(awayC), statList, tableRows, st?.optString("displayName")?.ifBlank { null },
            score(homeC), score(awayC), clock,
            events365(g, members, homeId, score(homeC)?.toIntOrNull(), score(awayC)?.toIntOrNull()))
    }

    private fun events365(g: JSONObject?, members: Map<Long, JSONObject>, homeId: Int?, sh: Int?, sa: Int?): List<Event> {
        fun name(id: Long) = members[id]?.optString("name")?.ifBlank { null }
        val list = objs(g?.optJSONArray("events")).mapNotNull { e ->
            val t = e.optJSONObject("eventType")
            val name = t?.optString("name").orEmpty().lowercase(); val sub = t?.optString("subTypeName").orEmpty().lowercase()
            val kind = when {
                t?.optInt("id") == 1 -> when {
                    "autogol" in sub || "contra" in sub || "propia" in sub -> EventKind.OWN_GOAL
                    "penal" in sub -> EventKind.PENALTY
                    else -> EventKind.GOAL
                }
                "roja" in name || "segunda" in name -> EventKind.RED
                "amarilla" in name -> EventKind.YELLOW
                t?.optInt("id") == 1000 -> EventKind.CHANGE
                else -> return@mapNotNull null
            }
            val added = e.optInt("addedTime")
            val other = e.optJSONArray("extraPlayers")?.takeIf { it.length() > 0 }?.let { name(it.optLong(0)) }
            Event(e.optString("gameTimeDisplay") + if (added > 0) "+$added'" else "", kind, e.optInt("competitorId") == homeId,
                name(e.optLong("playerId")) ?: return@mapNotNull null, other?.takeIf { kind == EventKind.GOAL || kind == EventKind.CHANGE }, null)
        }
        // de quién es un autogol según 365 no es seguro: manda el marcador
        val flipped = list.map { if (it.kind == EventKind.OWN_GOAL) it.copy(home = !it.home) else it }
        fun fits(l: List<Event>) = l.count { isGoal(it.kind) && it.home } == sh && l.count { isGoal(it.kind) && !it.home } == sa
        return withScore(if (!fits(list) && fits(flipped)) flipped else list)
    }

    // ---------------------------------------------------------------- comunes

    private fun objs(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }

    private fun result(s: String): Char? = when (s.uppercase().firstOrNull()) {
        'G', 'W' -> 'G'; 'E', 'D' -> 'E'; 'P', 'L' -> 'P'; else -> null
    }

    private fun num(s: String): Float = Regex("[-0-9.]+").find(s.replace(',', '.'))?.value?.toFloatOrNull() ?: 0f

    private fun stat(label: String, h: String, a: String): Stat {
        val x = num(h); val y = num(a)
        return Stat(label, h, a, if (x + y <= 0f) 0.5f else x / (x + y))
    }

    // ---------------------------------------------------------------- red

    private val cache = HashMap<String, Pair<Long, Detail?>>()
    private const val UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36"
    private const val S365 = "appTypeId=5&langId=29&timezoneName=America/Santiago&userCountryId=28"

    /** Los partidos de la página (web:…) no están en ESPN ni en 365: se pedía su summary en cada apertura */
    fun hasSource(g: Leagues.Game): Boolean = !g.id.startsWith("web:")

    /** La ficha abierta se refresca desde 15 min antes del pitazo hasta que termina */
    fun keepRefreshing(g: Leagues.Game, now: Long = System.currentTimeMillis()): Boolean =
        !g.done && (g.live || g.start - now <= 15 * 60_000L)

    /** Las pestañas que tienen datos, en orden */
    fun tabsOf(d: Detail): List<String> = buildList {
        if (d.events.isNotEmpty()) add("Resumen")
        if (d.stats.isNotEmpty()) add("Estadísticas")
        if (d.home.lineup.isNotEmpty() || d.away.lineup.isNotEmpty()) add("Alineación")
        if (d.table.isNotEmpty()) add("Tabla")
    }

    /**
     * Un refresco en vivo sobre lo que ya había: en 365 las estadísticas y la tabla son pedidos aparte y
     * si uno falla vendría vacío; se queda lo anterior para que la pestaña no desaparezca ni salte el foco.
     */
    fun keep(old: Detail?, new: Detail): Detail {
        if (old == null) return new
        fun side(o: Side, n: Side) = n.copy(
            record = n.record ?: o.record, form = n.form.ifEmpty { o.form }, formation = n.formation ?: o.formation,
            lineup = n.lineup.ifEmpty { o.lineup })
        return new.copy(home = side(old.home, new.home), away = side(old.away, new.away),
            stats = new.stats.ifEmpty { old.stats }, table = new.table.ifEmpty { old.table },
            events = new.events.ifEmpty { old.events },
            tableName = if (new.table.isEmpty()) old.tableName else new.tableName)
    }

    /** Los datos del partido, o null si no hay fuente o no respondió (caché: 60 s en vivo, 10 min si no) */
    suspend fun load(g: Leagues.Game, homeId: String? = null, awayId: String? = null): Detail? {
        if (!hasSource(g)) return null
        val maxAge = if (g.live) 60_000L else 10 * 60_000L
        synchronized(cache) { cache[g.id]?.takeIf { System.currentTimeMillis() - it.first < maxAge }?.let { return it.second } }
        val got = withContext(Dispatchers.IO) {
            withTimeoutOrNull(12_000) {
                try {
                    if (g.id.startsWith("365:")) load365(g.id.removePrefix("365:")) else loadEspn(g, homeId, awayId)
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            }
        }
        if (got != null) synchronized(cache) { cache[g.id] = System.currentTimeMillis() to got }
        android.util.Log.i("FluxWeb", "ficha ${g.title}: ${if (got == null) "sin datos" else "${got.stats.size} estadísticas, ${got.table.size} en la tabla"}")
        return got
    }

    private fun fetch(url: String): String? =
        // tope de 10 s por pedido: withTimeoutOrNull no corta un execute() bloqueado (y Net.api espera 180 s)
        Net.api.newCall(Request.Builder().url(url).header("User-Agent", UA).build())
            .apply { timeout().timeout(10, java.util.concurrent.TimeUnit.SECONDS) }.execute().use { r -> if (r.isSuccessful) r.body?.string() else null }

    private fun loadEspn(g: Leagues.Game, homeId: String?, awayId: String?): Detail? {
        val id = Leagues.uidToId[g.league]?.split(',')?.first() ?: return null
        val sport = Leagues.fixed.firstOrNull { it.id.split(',').contains(id) }?.sport
            ?: when (id) { "nba" -> "basketball"; "nfl" -> "football"; else -> "soccer" }
        val path = if (sport == "basketball" || sport == "football") "$sport/$id" else "soccer/$id"
        val body = fetch("https://site.api.espn.com/apis/site/v2/sports/$path/summary?event=${g.id}&lang=es&region=cl") ?: return null
        // los ids de los equipos: los de la cabecera (local / visita)
        val comps = JSONObject(body).optJSONObject("header")?.optJSONArray("competitions")?.optJSONObject(0)?.optJSONArray("competitors")
        fun idOf(side: String) = objs(comps).firstOrNull { it.optString("homeAway") == side }?.optJSONObject("team")?.optString("id")
        return parseEspn(body, homeId ?: idOf("home"), awayId ?: idOf("away"))
    }

    private fun load365(gameId: String): Detail? {
        val game = fetch("https://webws.365scores.com/web/game/?$S365&gameId=$gameId") ?: return null
        val comp = JSONObject(game).optJSONObject("game")?.optInt("competitionId") ?: 0
        val stats = runCatching { fetch("https://webws.365scores.com/web/game/stats/?$S365&games=$gameId") }.getOrNull()
        val table = if (comp > 0) runCatching { fetch("https://webws.365scores.com/web/standings/?$S365&competitions=$comp") }.getOrNull() else null
        return parse365(game, stats, table)
    }
}
