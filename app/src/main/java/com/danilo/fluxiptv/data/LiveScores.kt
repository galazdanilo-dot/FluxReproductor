package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale
import java.util.TimeZone

/**
 * Marcadores y horarios de ESPN (su marcador público, el mismo de espn.cl). Sirve para mostrar el
 * resultado en la agenda y para reconocer repeticiones en otros deportes: si ESPN tiene el partido a
 * otra hora, lo que da la guía es una repetición.
 */
object LiveScores {
    /** Un partido de ESPN. [a]/[b] = los dos equipos (varias formas de escribirlos) */
    data class Game(
        val id: String,
        val a: List<String>, val b: List<String>, val scoreA: String?, val scoreB: String?,
        val start: Long, val state: String, val detail: String, val sport: Sport,
    ) {
        val live get() = state == "in"
        val done get() = state == "post"
    }

    // fútbol de todas las ligas que sigue ESPN; el resto por liga (sin liga, ESPN no devuelve nada)
    private val feeds = listOf(
        "sport=soccer" to Sport.FUTBOL,
        "sport=basketball&league=nba" to Sport.BASKET,
        "sport=football&league=nfl" to Sport.AMERICANO,
        "sport=football&league=college-football" to Sport.AMERICANO,
        "sport=baseball" to Sport.OTRO,
        "sport=hockey" to Sport.OTRO,
        "sport=mma" to Sport.COMBATE,
        "sport=tennis" to Sport.TENIS,
    )

    /** por fuente: cuándo se trajo y sus partidos (el aviso de gol pide solo fútbol, la agenda todo) */
    private val byFeed = HashMap<String, Pair<Long, List<Game>>>()
    @Volatile private var games: List<Game> = emptyList()
    private val lock = Mutex()

    /** Lo último que se trajo (no espera la red) */
    fun cached(): List<Game> = games

    /**
     * Pide los marcadores de las fuentes cuyos datos tienen más de [maxAge] ms ([only] = solo ese
     * deporte). Devuelve true si se trajo algo.
     */
    suspend fun refresh(maxAge: Long, only: Sport? = null): Boolean = lock.withLock {
        val now0 = System.currentTimeMillis()
        val due = feeds.filter { (q, sp) -> (only == null || sp == only) && now0 - (byFeed[q]?.first ?: 0L) >= maxAge }
        if (due.isEmpty()) return false
        val list = withContext(Dispatchers.IO) {
            coroutineScope {
                due.map { (q, sport) ->
                    async {
                        withTimeoutOrNull(12_000) {
                            try {
                                val req = Request.Builder()
                                    .url("https://site.web.api.espn.com/apis/v2/scoreboard/header?$q&lang=es&region=cl")
                                    .header("User-Agent", "Mozilla/5.0 (Linux; Android 11) FluxIPTV")
                                    .build()
                                Net.api.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
                            } catch (_: Exception) { null }
                        }?.let { body -> withContext(Dispatchers.Default) { try { parse(body, sport) } catch (_: Exception) { null } } }
                    }
                }.awaitAll()
            }
        }
        val now = System.currentTimeMillis()
        var any = false
        due.forEachIndexed { i, (q, _) ->
            val l = list[i]
            // si falló (sin internet) se queda con lo anterior, y no se reintenta hasta el próximo turno
            byFeed[q] = now to (l ?: byFeed[q]?.second.orEmpty())
            if (l != null) any = true
        }
        games = byFeed.values.flatMap { it.second }
        any
    }

    private fun isoFmt() = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss'Z'", Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }
    private val noSecondsRx = Regex("T\\d{2}:\\d{2}Z$")

    private fun parse(body: String, sport: Sport): List<Game> {
        val out = ArrayList<Game>()
        val fmt = isoFmt()
        val sports = JSONObject(body).optJSONArray("sports") ?: return out
        for (i in 0 until sports.length()) {
            val leagues = sports.getJSONObject(i).optJSONArray("leagues") ?: continue
            for (j in 0 until leagues.length()) {
                val events = leagues.getJSONObject(j).optJSONArray("events") ?: continue
                for (k in 0 until events.length()) {
                    val e = events.getJSONObject(k)
                    val comps = e.optJSONArray("competitors") ?: continue
                    if (comps.length() != 2) continue
                    // "2026-11-08T00:30:00Z" o sin segundos "2026-11-08T00:30Z"
                    val d = e.optString("date").let { if (noSecondsRx.containsMatchIn(it)) it.dropLast(1) + ":00Z" else it }
                    val start = try { fmt.parse(d)?.time } catch (_: Exception) { null } ?: continue
                    fun names(c: JSONObject) = listOf("displayName", "shortDisplayName", "name", "location")
                        .mapNotNull { c.optString(it).takeIf { s -> s.isNotBlank() && s != "null" } }.distinct()
                    fun score(c: JSONObject) = c.optString("score").takeIf { it.isNotBlank() && it != "null" }
                    // ESPN pone primero al local: se guarda local primero
                    val c0 = comps.getJSONObject(0); val c1 = comps.getJSONObject(1)
                    val (home, away) = if (c0.optString("homeAway") == "away") c1 to c0 else c0 to c1
                    val type = e.optJSONObject("fullStatus")?.optJSONObject("type")
                    val state = type?.optString("state") ?: e.optString("status")
                    out += Game(
                        e.optString("id"), names(home), names(away), score(home), score(away), start, state,
                        type?.optString("shortDetail").orEmpty(), sport,
                    )
                }
            }
        }
        return out
    }
}
