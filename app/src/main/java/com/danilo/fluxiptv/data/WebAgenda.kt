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
    /**
     * [source] = de dónde salió (se muestra en el detalle del partido); [chanSource] = la de los canales
     * sumados de otra fuente al juntar el mismo partido.
     */
    data class Match(val home: String, val away: String, val competition: String, val start: Long, val channels: List<String>,
                     val source: String = SRC_PAGE, val chanSource: Map<String, String> = emptyMap(),
                     /** canales del mismo partido en otros países, según FotMob de cada uno ("AR" -> ["TNT Sports Premium"]) */
                     val abroad: Map<String, List<String>> = emptyMap())

    const val SRC_PAGE = "futbolenvivochile.com"
    const val SRC_FOTMOB = "FotMob"
    const val SRC_PROBABLE = "canal probable"

    /** Países (además de Chile) cuyos canales se buscan en las listas */
    val COUNTRIES = listOf("AR", "BR", "MX", "US", "ES")

    fun countryName(code: String): String = when (code) {
        "AR" -> "Argentina"; "BR" -> "Brasil"; "MX" -> "México"; "US" -> "EE.UU."; "ES" -> "España"; "CL" -> "Chile"
        else -> code
    }

    /** De dónde salió el canal [ch] del partido */
    fun sourceOf(m: Match, ch: String): String = m.chanSource[ch] ?: m.source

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

    fun isStale(ctx: Context): Boolean = pageStale(ctx) || FotMob.isStale(ctx)

    private fun pageStale(ctx: Context): Boolean { cached(ctx); return System.currentTimeMillis() - memAt > MAX_AGE }

    /**
     * Para buscar canales: los partidos de la página y, además, los de la guía de FotMob para Chile
     * (Champions, ligas europeas, etc. con su canal chileno). El mismo partido en las dos queda uno
     * solo con los canales de ambas. Las ligas y la pantalla Deportes siguen usando solo [cached].
     */
    fun all(ctx: Context): List<Match> = merge(cached(ctx), FotMob.cached(ctx))

    /**
     * Para buscar canales en las listas: [all] más los canales de otros países. Incluye partidos que
     * en Chile no pasa nadie. Deportes y las repeticiones siguen usando [all].
     */
    fun forChannels(ctx: Context): List<Match> = mergeAbroad(all(ctx), FotMob.cachedAbroad(ctx))

    /** [abroad] sumado a [base]: mismo partido = mismos equipos a ±30 min (se juntan los países) */
    fun mergeAbroad(base: List<Match>, abroad: List<Match>): List<Match> {
        if (abroad.isEmpty()) return base
        val out = base.toMutableList()
        for (e in abroad) {
            val i = out.indexOfFirst { kotlin.math.abs(it.start - e.start) <= 30 * 60_000L && Agenda.sameTeams("${it.home} vs ${it.away}", "${e.home} vs ${e.away}") }
            if (i < 0) { out += e; continue }
            val o = out[i]
            val ab = o.abroad.toMutableMap()
            e.abroad.forEach { (c, l) -> ab[c] = (ab[c].orEmpty() + l).distinct() }
            out[i] = o.copy(abroad = ab)
        }
        return out
    }

    /** [extra] sumado a [page]: mismo partido = mismos equipos a ±30 min (se juntan los canales) */
    fun merge(page: List<Match>, extra: List<Match>): List<Match> {
        if (extra.isEmpty()) return page
        val out = page.toMutableList()
        for (e in extra) {
            val i = out.indexOfFirst { kotlin.math.abs(it.start - e.start) <= 30 * 60_000L && Agenda.sameTeams("${it.home} vs ${it.away}", "${e.home} vs ${e.away}") }
            if (i < 0) { out += e; continue }
            val o = out[i]
            val added = e.channels.filter { it !in o.channels }
            out[i] = o.copy(channels = o.channels + added, chanSource = o.chanSource + added.associateWith { sourceOf(e, it) })
        }
        return out
    }

    /** Lee la página y FotMob si lo guardado tiene más de 3 h. Devuelve true si alguna trajo datos nuevos. */
    suspend fun refresh(ctx: Context): Boolean {
        val fm = FotMob.refresh(ctx)
        return refreshPage(ctx) || fm
    }

    private suspend fun refreshPage(ctx: Context): Boolean = lock.withLock {
        if (!pageStale(ctx)) return false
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

    internal fun toJson(list: List<Match>) = JSONArray().apply {
        list.forEach { m ->
            put(JSONObject().put("h", m.home).put("a", m.away).put("c", m.competition).put("s", m.start)
                .put("ch", JSONArray(m.channels))
                .apply { if (m.abroad.isNotEmpty()) put("ab", JSONObject().apply { m.abroad.forEach { (c, l) -> put(c, JSONArray(l)) } }) })
        }
    }.toString()

    internal fun fromJson(s: String): List<Match> {
        val a = JSONArray(s)
        return (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val ch = o.getJSONArray("ch")
            val ab = o.optJSONObject("ab")?.let { j -> j.keys().asSequence().associateWith { c -> j.getJSONArray(c).let { a -> (0 until a.length()).map { a.getString(it) } } } }.orEmpty()
            Match(o.getString("h"), o.getString("a"), o.optString("c"), o.getLong("s"), (0 until ch.length()).map { ch.getString(it) }, abroad = ab)
        }
    }

    // ---------------------------------------------------------------- FotMob

    /**
     * Guía de TV de FotMob para Chile (lo que usa su página fotmob.com/tv-guide/cl): una semana de
     * partidos de fútbol con los canales chilenos ("ESPN 3", "Disney+ Premium", "DSports 2"). No es
     * un servicio oficial para otras apps: si deja de responder, queda lo último guardado y la página.
     * Sin "country=CL" responde según el país que adivina (dio canales del Reino Unido).
     */
    object FotMob {
        private fun url(country: String) = "https://www.fotmob.com/api/data/tvguide?country=$country"
        private const val URL = "https://www.fotmob.com/api/data/tvguide?country=CL"
        @Volatile private var abroadMem: List<Match>? = null
        @Volatile private var mem: List<Match>? = null
        @Volatile private var memAt = 0L
        private val lock = Mutex()

        private fun sp(ctx: Context) = ctx.getSharedPreferences("webagenda", Context.MODE_PRIVATE)

        fun cached(ctx: Context): List<Match> {
            mem?.let { return it }
            val s = sp(ctx)
            val list = try { fromJson(s.getString("fm_json", null) ?: return emptyList()).map { it.copy(source = SRC_FOTMOB) } } catch (_: Exception) { emptyList() }
            mem = list; memAt = s.getLong("fm_at", 0)
            return list
        }

        fun isStale(ctx: Context): Boolean { cached(ctx); return System.currentTimeMillis() - memAt > MAX_AGE || abroadStale(ctx) }

        private fun abroadStale(ctx: Context) = System.currentTimeMillis() - sp(ctx).getLong("fm_ab_at", 0) > MAX_AGE

        /** Lo guardado de los otros países ([COUNTRIES]), cada canal bajo su país */
        fun cachedAbroad(ctx: Context): List<Match> {
            abroadMem?.let { return it }
            val s = sp(ctx)
            val list = COUNTRIES.flatMap { c ->
                try { fromJson(s.getString("fm_json_$c", null) ?: return@flatMap emptyList()) } catch (_: Exception) { emptyList() }
            }
            abroadMem = list
            return list
        }

        /** Canales de [country]: los partidos quedan sin canales de Chile y con los de ese país en [Match.abroad] */
        fun parseAbroad(json: String, country: String): List<Match> =
            parse(json).map { it.copy(channels = emptyList(), abroad = mapOf(country to it.channels)) }

        private fun download(country: String): String? = try {
            val req = Request.Builder().url(url(country)).header("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36").build()
            Net.api.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
        } catch (_: Exception) { null }

        /** Baja los otros países uno por uno; el que falla se queda con lo último guardado */
        private suspend fun refreshAbroad(ctx: Context): Boolean = withContext(Dispatchers.IO) {
            val e = sp(ctx).edit()
            var got = 0
            for (c in COUNTRIES) {
                val list = withTimeoutOrNull(20_000) { download(c) }?.let { try { parseAbroad(it, c) } catch (_: Exception) { null } }
                android.util.Log.i("FluxWeb", "FotMob $c: ${list?.size ?: "sin respuesta"} partidos con canal")
                if (!list.isNullOrEmpty()) { e.putString("fm_json_$c", toJson(list)); got++ }
            }
            // sin red: se vuelve a probar en 20 min, no a cada rato
            val now = System.currentTimeMillis()
            e.putLong("fm_ab_at", if (got > 0) now else now - MAX_AGE + 20 * 60_000L).apply()
            abroadMem = null
            got > 0
        }

        suspend fun refresh(ctx: Context): Boolean = lock.withLock {
            if (!isStale(ctx)) return false
            // Chile al día: solo faltan los otros países
            if (System.currentTimeMillis() - memAt <= MAX_AGE) return refreshAbroad(ctx)
            val list = withContext(Dispatchers.IO) {
                withTimeoutOrNull(20_000) {
                    try {
                        val req = Request.Builder().url(URL).header("User-Agent", "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Safari/537.36").build()
                        Net.api.newCall(req).execute().use { r -> if (r.isSuccessful) r.body?.string() else null }
                    } catch (_: Exception) { null }
                }
            }?.let { body -> try { parse(body) } catch (_: Exception) { null } }
            val now = System.currentTimeMillis()
            if (list.isNullOrEmpty()) { memAt = now - MAX_AGE + 20 * 60_000L; return false }
            refreshAbroad(ctx)
            mem = list; memAt = now
            sp(ctx).edit().putString("fm_json", toJson(list)).putLong("fm_at", now).apply()
            true
        }

        private val utc = java.text.SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ss", java.util.Locale.US).apply { timeZone = TimeZone.getTimeZone("UTC") }

        /** {"20261125": [{"leagueName": …, "matches": [{"utcTime", "home": {"name"}, "away", "channels": [{"name"}]}]}], …} */
        fun parse(json: String): List<Match> {
            val root = JSONObject(json)
            val out = ArrayList<Match>()
            for (day in root.keys()) {
                val groups = root.optJSONArray(day) ?: continue
                for (g in 0 until groups.length()) {
                    val grp = groups.getJSONObject(g)
                    val ms = grp.optJSONArray("matches") ?: continue
                    for (i in 0 until ms.length()) {
                        val m = ms.getJSONObject(i)
                        val ch = m.optJSONArray("channels") ?: continue
                        val chans = (0 until ch.length()).mapNotNull { ch.optJSONObject(it)?.optString("name")?.trim()?.takeIf { n -> n.isNotEmpty() } }
                        if (chans.isEmpty()) continue
                        val start = synchronized(utc) { utc.parse(m.optString("utcTime").take(19)) }?.time ?: continue
                        val home = m.optJSONObject("home")?.optString("name")?.takeIf { it.isNotBlank() } ?: continue
                        val away = m.optJSONObject("away")?.optString("name")?.takeIf { it.isNotBlank() } ?: continue
                        out += Match(home, away, m.optString("leagueName", grp.optString("leagueName")), start, chans, SRC_FOTMOB)
                    }
                }
            }
            return out
        }
    }
}
