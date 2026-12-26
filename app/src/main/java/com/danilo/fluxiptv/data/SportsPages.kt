package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Páginas de liga (tabla, próximos partidos y resultados) y de equipo. Salen de ESPN y, para lo chileno que ESPN no
 * trae (Primera B, Copa Chile), de 365Scores. Uso no oficial, como los marcadores: lo que no responde no se muestra.
 */
object SportsPages {
    /** [cells]: los números de la fila, en el orden de [Table.head]; el último es el que manda (puntos o %) */
    data class TableRow(val pos: Int, val teamId: String?, val team: String, val logo: String?, val cells: List<String>)
    data class Table(val name: String?, val head: List<String>, val rows: List<TableRow>)
    data class LeaguePage(val tables: List<Table>, val next: List<Leagues.Game>, val last: List<Leagues.Game>)

    /** [id]: «2688» en ESPN o «365:8541»; [path]: «soccer/all», «basketball/nba»… (365 no lo usa) */
    data class TeamRef(val id: String, val name: String, val logo: String?, val path: String)
    /** [league]: nombre de la liga de [table]; [row]: la fila del equipo en ella */
    data class TeamPage(val next: List<Leagues.Game>, val last: List<Leagues.Game>, val league: String?, val table: Table?, val row: TableRow?)

    // ---------------------------------------------------------------- lectura

    private fun objs(a: JSONArray?): List<JSONObject> = if (a == null) emptyList() else (0 until a.length()).mapNotNull { a.optJSONObject(it) }

    fun parseTables(json: String, sport: String): List<Table> {
        val groups = objs(JSONObject(json).optJSONArray("children"))
        val soccer = sport == "soccer"
        return groups.mapNotNull { g ->
            val rows = objs(g.optJSONObject("standings")?.optJSONArray("entries")).mapIndexed { i, e ->
                val st = objs(e.optJSONArray("stats")).associate { it.optString("name") to it.optString("displayValue") }
                val t = e.optJSONObject("team")
                TableRow(st[if (soccer) "rank" else "playoffSeed"]?.toIntOrNull()?.takeIf { it > 0 } ?: (i + 1), t?.optString("id")?.ifBlank { null },
                    t?.optString("displayName").orEmpty(), t?.optJSONArray("logos")?.optJSONObject(0)?.optString("href")?.takeIf { it.startsWith("http") },
                    (if (soccer) listOf("gamesPlayed", "pointDifferential", "points") else listOf("wins", "losses", "winPercent")).map { st[it] ?: "-" })
            }.sortedBy { it.pos }
            if (rows.isEmpty()) null
            else Table(g.optString("name").replace("Group ", "Grupo ").replace("League Phase", "Fase de liga").ifBlank { null },
                if (soccer) listOf("PJ", "DG", "Pts") else listOf("G", "P", "%"), rows)
        }.let { l -> if (l.size == 1) listOf(l[0].copy(name = null)) else l }
    }

    fun parseTables365(json: String): List<Table> = objs(JSONObject(json).optJSONArray("standings")).mapNotNull { s ->
        val rows = objs(s.optJSONArray("rows")).mapIndexed { i, r ->
            val c = r.optJSONObject("competitor")
            val dg = if (r.has("for") && r.has("against")) r.optInt("for") - r.optInt("against") else r.optDouble("ratio", 0.0).toInt()
            TableRow(r.optInt("position", i + 1), c?.optInt("id")?.let { "365:$it" }, c?.optString("name").orEmpty(), c?.let { Scores365.logoOf(it) },
                listOf("${r.optInt("gamePlayed")}", if (dg > 0) "+$dg" else "$dg", "${r.optDouble("points", 0.0).toInt()}"))
        }
        if (rows.isEmpty()) null else Table(null, listOf("PJ", "DG", "Pts"), rows)
    }

    /** La liga del equipo («esp.1»): la que más se repite en su calendario, sin contar copas */
    fun mainLeague(schedules: List<String>): String? = schedules.flatMap { objs(JSONObject(it).optJSONArray("events")) }
        .mapNotNull { it.optJSONObject("league") }.filter { !it.optBoolean("isTournament") && !it.optString("slug").contains("friendly") }
        .groupingBy { it.optString("slug") }.eachCount().filterKeys { it.isNotBlank() }.maxByOrNull { it.value }?.key

    /** [n] filas de la tabla con la del equipo al medio (si se puede); vacío si no está */
    fun around(rows: List<TableRow>, teamId: String, n: Int): List<TableRow> {
        val i = rows.indexOfFirst { it.teamId == teamId }
        if (i < 0) return emptyList()
        val from = (i - n / 2).coerceIn(0, (rows.size - n).coerceAtLeast(0))
        return rows.subList(from, minOf(rows.size, from + n))
    }

    /** En juego y por jugar, del más cercano al más lejano, y los terminados, del más nuevo al más viejo */
    fun split(games: List<Leagues.Game>, now: Long, n: Int): Pair<List<Leagues.Game>, List<Leagues.Game>> {
        val all = games.distinctBy { it.id }
        // «por jugar» con la hora ya pasada hace más de media hora: aplazado
        return all.filter { it.live || (it.state == "pre" && it.start >= now - 30 * 60_000L) }.sortedBy { it.start }.take(n) to
            all.filter { it.done && it.scoreHome != null && it.scoreAway != null }.sortedByDescending { it.start }.take(n)
    }

    private val crestRx = Regex("/teamlogos/(soccer|nba|nfl)/\\d+/([a-z0-9]+)\\.png")

    /** El equipo de ESPN por su escudo (la lista de escudos va dentro de la app) */
    fun idOfCrest(logo: String): Pair<String, String>? = crestRx.find(logo)?.let { m ->
        when (m.groupValues[1]) { "nba" -> "basketball/nba"; "nfl" -> "football/nfl"; else -> "soccer/all" } to m.groupValues[2]
    }

    /** El equipo de un partido, o null si no tiene página (tenis, F1, UFC o un nombre desconocido) */
    fun refOf(g: Leagues.Game, home: Boolean): TeamRef? {
        if (g.id.startsWith("ten:") || g.id.startsWith("ufc:") || g.id.startsWith("f1:")) return null
        val names = if (home) g.home else g.away
        val id = if (home) g.homeId else g.awayId
        val logo = if (home) g.homeLogo else g.awayLogo
        if (id != null) return TeamRef(id, names.first(), logo, when (g.league) { "46" -> "basketball/nba"; "28" -> "football/nfl"; else -> "soccer/all" })
        val pair = TeamCrests.index?.pair(g.home, g.away) ?: return null
        val t = (if (home) pair.first else pair.second) ?: return null
        return idOfCrest(t.logo)?.let { (path, i) -> TeamRef(i, names.first(), t.logo, path) }
    }

    /** Un equipo favorito escrito a mano («Colo-Colo») */
    fun refOf(name: String): TeamRef? {
        val names = listOf(name) + MyTeam.parse(name).flatMap { it.names }
        val t = names.firstNotNullOfOrNull { n -> TeamCrests.index?.pair(listOf(n), emptyList())?.first } ?: return null
        return idOfCrest(t.logo)?.let { (path, i) -> // escrito a mano: «real madrid» → «Real Madrid»
            TeamRef(i, name.split(' ').joinToString(" ") { w -> w.replaceFirstChar { c -> c.uppercase() } }, t.logo, path) }
    }

    /** ¿La liga tiene página? (F1, UFC, tenis y amistosos no tienen tabla) */
    fun hasPage(key: String?): Boolean {
        if (key == null) return false
        if (key.startsWith("365f:") || key.startsWith("365b:")) return true
        val id = Leagues.uidToId[key] ?: return false
        return id != "f1" && id != "ufc" && "friendly" !in id
    }

    // ---------------------------------------------------------------- red

    private const val S365 = "appTypeId=5&langId=29&timezoneName=America/Santiago&userCountryId=28"
    private const val UA = "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36"
    /** Primera División y Primera B de Chile en 365Scores */
    private const val CHILE_1 = 135
    private const val CHILE_2 = 622

    private val bodies = HashMap<String, Pair<Long, String>>()

    /** Un pedido (guardado 5 min: volver a la página no la baja de nuevo); si falla, lo último que hubo */
    private suspend fun fetch(url: String): String? = withContext(Dispatchers.IO) {
        synchronized(bodies) { bodies[url] }?.takeIf { System.currentTimeMillis() - it.first < 5 * 60_000L }?.let { return@withContext it.second }
        val body = try {
            Net.api.newCall(Request.Builder().url(url).header("User-Agent", UA).build())
                .apply { timeout().timeout(15, java.util.concurrent.TimeUnit.SECONDS) }.execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        } catch (_: Exception) { null }
        synchronized(bodies) {
            if (body != null) { bodies[url] = System.currentTimeMillis() to body; if (bodies.size > 24) bodies.minByOrNull { it.value.first }?.let { bodies.remove(it.key) } }
            body ?: bodies[url]?.second
        }
    }

    private suspend fun tables(sport: String, id: String): List<Table> =
        fetch("https://site.web.api.espn.com/apis/v2/sports/$sport/$id/standings?lang=es&region=cl")?.let { runCatching { parseTables(it, sport) }.getOrNull() }.orEmpty()

    private suspend fun tables365(comp: Int): List<Table> =
        fetch("https://webws.365scores.com/web/standings/?$S365&competitions=$comp")?.let { runCatching { parseTables365(it) }.getOrNull() }.orEmpty()

    /** Resultados y próximos de 365Scores; [who]: «competitors=8541» o «competitions=622» */
    private suspend fun games365(who: String): List<Leagues.Game> = coroutineScope {
        listOf("results", "fixtures").map { k -> async { fetch("https://webws.365scores.com/web/games/$k/?$S365&$who") } }.mapNotNull { it.await() }
            .flatMap { b -> runCatching { Scores365.parse(b, all = true) }.getOrDefault(emptyList()) }
    }

    /** null si no respondió nada */
    suspend fun league(key: String, n: Int, now: Long = System.currentTimeMillis()): LeaguePage? = coroutineScope {
        val id = Leagues.uidToId[key]?.split(',')?.first()
        val comp = key.takeIf { it.startsWith("365") }?.substringAfter(':')?.toIntOrNull() ?: if (id == "chi.2") CHILE_2 else null
        val page = if (comp != null) {
            val t = async { tables365(comp) }
            val (next, last) = split(games365("competitions=$comp"), now, n)
            LeaguePage(t.await(), next, last)
        } else {
            if (id == null) return@coroutineScope null
            val sport = when (id) { "nba" -> "basketball"; "nfl" -> "football"; else -> "soccer" }
            val t = async { tables(sport, id) }
            val games = if (sport != "soccer") Leagues.byDay(id, sport, now - (if (id == "nfl") 7 else 2) * 86_400_000L, now + (if (id == "nfl") 8 else 2) * 86_400_000L) else {
                fun month(by: Int) = SimpleDateFormat("yyyyMM", Locale.US).format(java.util.Calendar.getInstance().apply { timeInMillis = now; set(java.util.Calendar.DAY_OF_MONTH, 15); add(java.util.Calendar.MONTH, by) }.time)
                val cur = Leagues.month(id, month(0))
                // el mes vecino solo si en este faltan partidos (fin de mes, receso)
                val (a, b) = split(cur, now, n)
                val more = listOfNotNull((-1).takeIf { b.size < n }, 1.takeIf { a.size < n }).map { d -> async { Leagues.month(id, month(d)) } }
                cur + more.flatMap { it.await() }
            }
            val (next, last) = split(games, now, n)
            LeaguePage(t.await(), next, last)
        }
        android.util.Log.i("FluxWeb", "liga $key: ${page.tables.sumOf { it.rows.size }} en la tabla, ${page.next.size} próximos, ${page.last.size} resultados")
        page.takeIf { it.tables.isNotEmpty() || it.next.isNotEmpty() || it.last.isNotEmpty() }
    }

    suspend fun team(ref: TeamRef, n: Int, now: Long = System.currentTimeMillis()): TeamPage? = coroutineScope {
        val page = if (ref.id.startsWith("365:")) {
            val games = games365("competitors=" + ref.id.removePrefix("365:"))
            val (next, last) = split(games, now, n)
            // de sus torneos, el de más partidos que tenga tabla con el equipo
            val comps = games.groupingBy { it.league }.eachCount().entries.sortedByDescending { it.value }.mapNotNull { it.key }.take(3)
            val hit = comps.firstNotNullOfOrNull { k ->
                val c = k.takeIf { it.startsWith("365") }?.substringAfter(':')?.toIntOrNull() ?: when (Leagues.uidToId[k]) { "chi.1" -> CHILE_1; "chi.2" -> CHILE_2; else -> null }
                c?.let { tables365(it).firstOrNull { t -> t.rows.any { r -> r.teamId == ref.id } } }?.let { k to it }
            }
            val name = hit?.let { (k, _) -> SportsBoard.leagueName(k, games.firstOrNull { it.league == k }?.leagueSlug) }
            TeamPage(next, last, name, hit?.second, hit?.second?.rows?.firstOrNull { it.teamId == ref.id })
        } else {
            val base = "https://site.web.api.espn.com/apis/site/v2/sports/${ref.path}/teams/${ref.id}/schedule?lang=es&region=cl"
            val soccer = ref.path.startsWith("soccer")
            // en fútbol los próximos son otro pedido; la NBA y la NFL traen la temporada entera
            val sched = listOfNotNull(base, (base + "&fixture=true").takeIf { soccer }).map { async { fetch(it) } }.mapNotNull { it.await() }
            var games = sched.flatMap { b -> runCatching { Leagues.parseSchedule(b) }.getOrDefault(emptyList()) }
            if (!soccer) games = games.map { it.copy(league = if (ref.path.endsWith("nba")) "46" else "28") }
            val slug = if (soccer) runCatching { mainLeague(sched) }.getOrNull() else ref.path.substringAfter('/')
            val t = async { slug?.let { tables(ref.path.substringBefore('/'), it) }.orEmpty() }
            // ESPN no trae toda la Copa Chile: se completa con 365
            if (slug == "chi.1") {
                val fav = MyTeam.parse(ref.name)
                val id = tables365(CHILE_1).flatMap { it.rows }.firstOrNull { MyTeam.matches("${it.team} vs ·", fav) }?.teamId
                if (id != null) games = Leagues.addMissing(games, games365("competitors=" + id.removePrefix("365:")))
            }
            val (next, last) = split(games, now, n)
            val key = Leagues.uidToId.entries.firstOrNull { it.value == slug }?.key
            // en la NBA el escudo da la sigla («cle») y la tabla el número
            val own = games.firstNotNullOfOrNull { g -> if (sameName(g.home, ref.name)) g.homeId else if (sameName(g.away, ref.name)) g.awayId else null }
            val table = t.await().firstOrNull { tb -> tb.rows.any { it.teamId == ref.id || it.teamId == own } }
            val slugName = games.firstOrNull { it.leagueSlug != null && key == null && it.league != null }?.leagueSlug
            TeamPage(next, last, if (slug == null) null else SportsBoard.leagueName(key, if (key == null) slugName else null), table,
                table?.rows?.firstOrNull { it.teamId == ref.id || it.teamId == own })
        }
        android.util.Log.i("FluxWeb", "equipo ${ref.name}: ${page.next.size} próximos, ${page.last.size} resultados, ${page.row?.pos ?: "sin"} en ${page.league}")
        page.takeIf { it.next.isNotEmpty() || it.last.isNotEmpty() || it.table != null }
    }

    private fun sameName(names: List<String>, name: String) = names.any { MyTeam.norm(it) == MyTeam.norm(name) }

    /** ¿Juega de local? (por id; si el partido vino de otra fuente, por nombre) */
    fun isHome(g: Leagues.Game, ref: TeamRef): Boolean = when {
        g.homeId == ref.id -> true
        g.awayId == ref.id -> false
        sameName(g.home, ref.name) -> true
        sameName(g.away, ref.name) -> false
        else -> MyTeam.matches("${g.home.first()} vs ·", MyTeam.parse(ref.name))
    }

    suspend fun loadCrests(ctx: Context) = TeamCrests.load(ctx)
}
