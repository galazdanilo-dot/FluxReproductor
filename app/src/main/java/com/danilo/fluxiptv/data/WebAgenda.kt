package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.Request
import org.json.JSONArray
import org.json.JSONObject
import java.util.Calendar
import java.util.TimeZone

/**
 * Partidos de fútbol con sus canales de TV en Chile, leídos de futbolenvivochile.com (la página
 * trae hoy y los próximos días). La guía de muchas listas no trae los partidos o los trae mal;
 * aquí sale qué canal pasa cada uno y la app lo busca en la lista.
 */
object WebAgenda {
    data class Match(val home: String, val away: String, val competition: String, val start: Long, val channels: List<String>)

    private const val URL = "https://www.futbolenvivochile.com/"
    /** cada cuánto se vuelve a leer (cambian canales y horarios durante la semana) */
    private const val MAX_AGE = 3 * 3_600_000L
    /** duración supuesta de un partido (la página solo trae la hora de inicio) */
    const val MATCH_LEN = 2 * 3_600_000L

    @Volatile private var mem: List<Match>? = null
    @Volatile private var memAt = 0L
    private val lock = Mutex()

    private fun sp(ctx: Context) = ctx.getSharedPreferences("webagenda", Context.MODE_PRIVATE)

    /** Lo guardado, aunque esté viejo (no espera la red) */
    fun cached(ctx: Context): List<Match> {
        mem?.let { return it }
        val s = sp(ctx)
        val list = try { fromJson(s.getString("json", null) ?: return emptyList()) } catch (_: Exception) { emptyList() }
        // lo guardado antes de la versión 2 traía vacía la competición de muchos partidos: se relee la página
        mem = list; memAt = if (s.getInt("v", 0) >= 2) s.getLong("at", 0) else 0
        return list
    }

    fun isStale(ctx: Context): Boolean { cached(ctx); return System.currentTimeMillis() - memAt > MAX_AGE }

    /** Lee la página si lo guardado tiene más de 3 h. Devuelve true si trajo datos nuevos. */
    suspend fun refresh(ctx: Context): Boolean = lock.withLock {
        if (!isStale(ctx)) return false
        val list = withContext(Dispatchers.IO) {
            withTimeoutOrNull(25_000) {
                try {
                    val req = Request.Builder().url(URL)
                        .header("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36")
                        .build()
                    Net.api.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
                } catch (_: Exception) { null }
            }
        }?.let { html -> withContext(Dispatchers.Default) { parse(html) } }
        val now = System.currentTimeMillis()
        if (list.isNullOrEmpty()) {
            // sin red o la página cambió: no reintentar a cada rato (se vuelve a probar en 20 min)
            memAt = now - MAX_AGE + 20 * 60_000L
            return false
        }
        mem = list; memAt = now
        sp(ctx).edit().putString("json", toJson(list)).putLong("at", now).putInt("v", 2).apply()
        true
    }

    // ---------------------------------------------------------------- lectura de la página

    private val markRx = Regex("cabeceraTabla|cabeceraCompericion|<td class=\"hora")
    private val dateRx = Regex("(\\d{2})-(\\d{2})-(\\d{4})")
    private val titleRx = Regex("title=\"([^\"]*)\"")
    private val compRx = Regex("<td colspan=\"\\d+\">(.*?)</td>", RegexOption.DOT_MATCHES_ALL)
    private val tagRx = Regex("<[^>]*>")
    private val hourRx = Regex("^<td class=\"hora[^>]*>\\s*(\\d{1,2}):(\\d{2})")
    private val homeRx = Regex("class=\"local\".*?<span title=\"([^\"]*)\"", RegexOption.DOT_MATCHES_ALL)
    private val awayRx = Regex("class=\"visitante\".*?<span title=\"([^\"]*)\"", RegexOption.DOT_MATCHES_ALL)
    private val chanRx = Regex("class=\"listaCanales\">(.*?)</ul>", RegexOption.DOT_MATCHES_ALL)

    /** La página: un encabezado por día ("07-11-2026"), uno por torneo y una fila por partido */
    fun parse(html: String): List<Match> {
        val zone = TimeZone.getTimeZone("America/Santiago")
        // UN solo Matcher para toda la página. Regex.findAll de Kotlin crea un Matcher nuevo por cada
        // resultado y en Android cada uno copia la página ENTERA a memoria nativa (ICU): con miles de
        // filas eran ~1 GB en segundos y el sistema cerraba la app (Mi Box y TCL, 14/11).
        val marks = ArrayList<Pair<Int, String>>()
        val mm = markRx.toPattern().matcher(html)
        while (mm.find()) marks += mm.start() to mm.group()
        val out = ArrayList<Match>()
        var day: Triple<Int, Int, Int>? = null
        var comp = ""
        for ((i, m) in marks.withIndex()) {
            val end = if (i + 1 < marks.size) marks[i + 1].first else html.length
            val seg = html.substring(m.first, end)
            when (m.second) {
                "cabeceraTabla" -> day = dateRx.find(seg.take(400))?.groupValues?.let { Triple(it[1].toInt(), it[2].toInt(), it[3].toInt()) }
                // el nombre viene suelto ("<td colspan=5> UEFA Nations League") o como enlace
                // ("<a href=/competicion/primera-b-chile> Campeonato Ascenso </a>"), sin title: antes quedaba vacío
                "cabeceraCompericion" -> comp = (compRx.find(seg)?.groupValues?.get(1)?.replace(tagRx, " ")?.trim()?.takeIf { it.isNotEmpty() }
                    ?: titleRx.find(seg)?.groupValues?.get(1))?.let(::unescape)?.replace(com.danilo.fluxiptv.data.Rx.spaces, " ").orEmpty()
                else -> {
                    val d = day ?: continue
                    val h = hourRx.find(seg) ?: continue
                    val home = homeRx.find(seg)?.groupValues?.get(1)?.let(::unescape) ?: continue
                    val away = awayRx.find(seg)?.groupValues?.get(1)?.let(::unescape) ?: continue
                    val chans = chanRx.find(seg)?.groupValues?.get(1)?.let { ul ->
                        titleRx.findAll(ul).map { unescape(it.groupValues[1]).trim() }.filter { it.isNotEmpty() }.toList()
                    }.orEmpty()
                    if (chans.isEmpty()) continue
                    val cal = Calendar.getInstance(zone).apply {
                        clear(); set(d.third, d.second - 1, d.first, h.groupValues[1].toInt(), h.groupValues[2].toInt(), 0)
                    }
                    out += Match(home, away, comp, cal.timeInMillis, chans)
                }
            }
        }
        return out
    }

    private fun unescape(s: String) = s.replace("&amp;", "&").replace("&#39;", "'").replace("&quot;", "\"")
        .replace("&aacute;", "á").replace("&eacute;", "é").replace("&iacute;", "í").replace("&oacute;", "ó")
        .replace("&uacute;", "ú").replace("&ntilde;", "ñ").replace("&lt;", "<").replace("&gt;", ">")

    // textos de la página que no son parte del nombre: "Amazon Prime Video (Ver en vivo)", "DSports (610/1610)"
    private val extraRx = Regex("\\(.*?\\)")

    /** Canales de la página, limpios para buscarlos en la lista (también las apps: hay listas que las traen) */
    fun tvChannels(m: Match): List<String> = m.channels
        .map { it.replace(extraRx, " ").replace(com.danilo.fluxiptv.data.Rx.spaces, " ").trim() }
        .filter { it.length >= 2 }
        .distinct()

    // ---------------------------------------------------------------- guardado

    private fun toJson(list: List<Match>) = JSONArray().apply {
        list.forEach { m ->
            put(JSONObject().put("h", m.home).put("a", m.away).put("c", m.competition).put("s", m.start)
                .put("ch", JSONArray(m.channels)))
        }
    }.toString()

    private fun fromJson(s: String): List<Match> {
        val a = JSONArray(s)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val ch = o.getJSONArray("ch")
            Match(o.getString("h"), o.getString("a"), o.optString("c"), o.getLong("s"), (0 until ch.length()).map { ch.getString(it) })
        }
    }
}
