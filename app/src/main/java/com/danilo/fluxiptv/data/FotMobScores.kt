package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONObject
import java.util.TimeZone

/**
 * Marcadores de FotMob para los partidos que ESPN no trae (la Primera B chilena sale de la página
 * de partidos, que solo dice la hora). Mismo uso no oficial que la guía de TV de FotMob: si deja de
 * responder, la tarjeta sigue mostrando la hora como antes.
 */
object FotMobScores {
    data class Score(val home: String, val away: String, val start: Long, val scoreHome: Int, val scoreAway: Int,
                     val finished: Boolean, val minute: String)

    private val utc = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    /** Partidos de Chile que ya empezaron, con su marcador. {"leagues":[{"ccode","matches":[{home,away,status}]}]} */
    fun parse(json: String): List<Score> {
        val out = ArrayList<Score>()
        val leagues = JSONObject(json).optJSONArray("leagues") ?: return out
        for (i in 0 until leagues.length()) {
            val l = leagues.getJSONObject(i)
            if (l.optString("ccode") != "CHI") continue
            val ms = l.optJSONArray("matches") ?: continue
            for (j in 0 until ms.length()) {
                val m = ms.getJSONObject(j)
                val st = m.optJSONObject("status") ?: continue
                if (!st.optBoolean("started") || st.optBoolean("cancelled")) continue
                val h = m.optJSONObject("home") ?: continue
                val a = m.optJSONObject("away") ?: continue
                if (!h.has("score") || !a.has("score")) continue
                val start = synchronized(utc) { runCatching { utc.parse(st.optString("utcTime").take(19)) }.getOrNull() }?.time ?: continue
                out += Score(h.optString("name"), a.optString("name"), start, h.optInt("score"), a.optInt("score"),
                    st.optBoolean("finished"), st.optJSONObject("liveTime")?.optString("short").orEmpty())
            }
        }
        return out
    }

    /** Pone el marcador a los partidos de la página ("web:…"); los de ESPN ya traen el suyo */
    fun apply(games: List<Leagues.Game>, scores: List<Score>): List<Leagues.Game> = games.map { g ->
        if (!g.id.startsWith("web:")) return@map g
        val title = "${g.home.first()} vs ${g.away.first()}"
        val s = scores.firstOrNull { kotlin.math.abs(it.start - g.start) <= 3 * 3_600_000L && Agenda.sameTeams("${it.home} vs ${it.away}", title) }
            // cada fuente abrevia distinto («SM Arica» / «San Marcos»): a la misma hora basta un equipo igual
            ?: scores.filter { kotlin.math.abs(it.start - g.start) <= 15 * 60_000L && oneTeam(g, it) != 0 }.singleOrNull()
            ?: return@map g
        // los equipos pueden venir al revés en cada fuente
        val order = Agenda.teamsOrder(title, "${s.home} vs ${s.away}")
        val swapped = if (order != 0) order < 0 else oneTeam(g, s) < 0
        val (sh, sa) = if (swapped) s.scoreAway to s.scoreHome else s.scoreHome to s.scoreAway
        g.copy(state = if (s.finished) "post" else "in", scoreHome = "$sh", scoreAway = "$sa",
            detail = if (s.finished) g.detail else s.minute, at = System.currentTimeMillis())
    }

    /** 1 = un equipo igual en el mismo lado, -1 = en el lado contrario, 0 = ninguno */
    private fun oneTeam(g: Leagues.Game, s: Score): Int {
        val h = Agenda.teamWordsOf(g.home.first()); val a = Agenda.teamWordsOf(g.away.first())
        val sh = Agenda.teamWordsOf(s.home); val sa = Agenda.teamWordsOf(s.away)
        fun hit(p: Set<String>, q: Set<String>) = p.any { it in q }
        return when {
            hit(h, sh) || hit(a, sa) -> 1
            hit(h, sa) || hit(a, sh) -> -1
            else -> 0
        }
    }

    private val cache = HashMap<String, Pair<Long, List<Score>>>()
    private val dayFmt = java.text.SimpleDateFormat("yyyyMMdd", java.util.Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

    /**
     * Los partidos de la página con marcador. Solo pregunta si alguno ya empezó; cada día de FotMob
     * (~350 KB) se guarda 2 min si hay uno en juego y 30 min si no.
     */
    suspend fun enrich(games: List<Leagues.Game>): List<Leagues.Game> {
        val now = System.currentTimeMillis()
        val started = games.filter { it.id.startsWith("web:") && it.start <= now }
        if (started.isEmpty()) return games
        val days = started.map { synchronized(dayFmt) { dayFmt.format(it.start) } }.distinct()
        val anyLive = started.any { now < it.start + WebAgenda.MATCH_LEN }
        val maxAge = if (anyLive) 2 * 60_000L else 30 * 60_000L
        val scores = days.flatMap { d -> day(d, maxAge) }
        return apply(games, scores)
    }

    private suspend fun day(d: String, maxAge: Long): List<Score> {
        synchronized(cache) { cache[d]?.takeIf { System.currentTimeMillis() - it.first < maxAge }?.let { return it.second } }
        val list = withContext(Dispatchers.IO) {
            withTimeoutOrNull(15_000) {
                try {
                    val req = Request.Builder().url("https://www.fotmob.com/api/data/matches?date=$d")
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36").build()
                    Net.api.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }?.let { parse(it) }
                } catch (_: Exception) { null }
            }
        }
        // si falla, se queda con lo anterior (o nada) y se reintenta en el próximo ciclo
        val keep = list ?: synchronized(cache) { cache[d]?.second } ?: emptyList()
        if (list != null) synchronized(cache) { cache[d] = System.currentTimeMillis() to list }
        android.util.Log.i("FluxWeb", "FotMob marcadores $d: ${list?.size ?: "sin respuesta"} partidos de Chile")
        return keep
    }
}
