package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Locale

/**
 * Quién da un partido que no está en ninguna lista («Sky Sports+ (Reino Unido) y Paramount+ (EE.UU.)»). Solo informa:
 * no busca canales. A las páginas que ya lee [WebAgenda] suma la del Reino Unido y la de EE.UU., que se bajan recién
 * cuando una ficha queda sin canal (pesan ~2 MB entre las dos).
 */
object Broadcasts {
    private const val UK_URL = "https://www.wheresthematch.com/live-football-on-tv/"
    private const val US_URL = "https://www.futbolenvivousa.com/"
    private const val MAX_AGE = 3 * 3_600_000L
    private const val RETRY = 20 * 60_000L
    private val ORDER = listOf("CL", "GB", "US", "ES", "AR", "MX", "BR", "CO", "PE")

    private val lock = Mutex()
    @Volatile private var mem: List<WebAgenda.Match>? = null
    private fun sp(ctx: Context) = ctx.getSharedPreferences("broadcasts", Context.MODE_PRIVATE)

    /** El texto para la ficha, o null si ninguna página dice quién lo da */
    suspend fun textFor(ctx: Context, title: String, start: Long): String? = withContext(Dispatchers.IO) {
        refresh(ctx)
        text(find(WebAgenda.forChannels(ctx) + cached(ctx), title, start))
    }

    /** País -> canales del partido (mismos equipos a ±30 min), en el orden de [ORDER] */
    fun find(all: List<WebAgenda.Match>, title: String, start: Long): Map<String, List<String>> {
        val by = HashMap<String, List<String>>()
        fun add(c: String, l: List<String>) { if (l.isNotEmpty()) by[c] = (by[c].orEmpty() + l).distinct() }
        all.filter { kotlin.math.abs(it.start - start) <= 30 * 60_000L && Agenda.sameTeams("${it.home} vs ${it.away}", title) }.forEach { m ->
            add("CL", WebAgenda.tvChannels(m)); m.abroad.forEach { (c, l) -> add(c, l) }
        }
        return ORDER.mapNotNull { c -> by[c]?.let { c to it } }.toMap()
    }

    /** «Lo dan Sky Sports+ (Reino Unido) y Paramount+ (EE.UU.)»: hasta 4 países y 2 canales de cada uno */
    fun text(by: Map<String, List<String>>): String? {
        if (by.isEmpty()) return null
        val parts = by.entries.take(4).map { (c, l) -> "${l.take(2).joinToString(" / ")} (${WebAgenda.countryName(c)})" }
        val list = if (parts.size == 1) parts[0] else parts.dropLast(1).joinToString(", ") + " y " + parts.last()
        return (if (parts.size == 1) "Lo da " else "Lo dan ") + list
    }

    private fun cached(ctx: Context): List<WebAgenda.Match> = mem ?: listOf("GB", "US").flatMap { c ->
        try { WebAgenda.fromJson(sp(ctx).getString(c, null) ?: return@flatMap emptyList()) } catch (_: Exception) { emptyList() }
    }.also { mem = it }

    private suspend fun refresh(ctx: Context) = lock.withLock {
        val now = System.currentTimeMillis()
        if (now - sp(ctx).getLong("at", 0) in 0..MAX_AGE) return@withLock
        val (uk, us) = coroutineScope {
            val a = async { page(UK_URL, ::parseUk) }
            val b = async { page(US_URL, ::parseUs) }
            a.await() to b.await()
        }
        android.util.Log.i("FluxWeb", "quién lo da: Reino Unido ${uk.size}, EE.UU. ${us.size} partidos")
        val e = sp(ctx).edit()
        if (uk.isNotEmpty()) e.putString("GB", WebAgenda.toJson(uk))
        if (us.isNotEmpty()) e.putString("US", WebAgenda.toJson(us))
        // si falta alguna se vuelve a probar en 20 min, no a cada rato
        e.putLong("at", if (uk.isNotEmpty() && us.isNotEmpty()) now else now - MAX_AGE + RETRY).apply()
        mem = null
    }

    private suspend fun page(url: String, parse: (String) -> List<WebAgenda.Match>): List<WebAgenda.Match> =
        withTimeoutOrNull(25_000) { WebAgenda.download(url) }?.let { runCatching { parse(it) }.getOrNull() }.orEmpty()

    /** Trozos de [html] que empiezan en [mark]: sin expresiones regulares sobre la página entera (ver [WebAgenda.parse]) */
    private fun pieces(html: String, mark: String, end: String): Sequence<String> = sequence {
        var i = html.indexOf(mark)
        while (i >= 0) {
            val next = html.indexOf(mark, i + mark.length)
            val stop = html.indexOf(end, i).takeIf { it >= 0 && (next < 0 || it < next) } ?: if (next >= 0) next else html.length
            yield(html.substring(i, stop))
            i = next
        }
    }

    private fun time(iso: String): Long? = try {
        SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssXXX", Locale.US).parse(iso)?.time
    } catch (_: Exception) { null }

    private val ukTitleRx = Regex("title=\"([^\"]+?) v ([^\"]+?) TV Viewing Options\"")
    private val ukTimeRx = Regex("datetime=\"([^\"]+)\"")
    private val ukChanRx = Regex("Broadcast on ([^\"]+)\"")

    internal fun parseUk(html: String): List<WebAgenda.Match> = pieces(html, "<td class=\"home-team\">", "</tr>").mapNotNull { s ->
        val (home, away) = ukTitleRx.find(s)?.destructured ?: return@mapNotNull null
        val at = ukTimeRx.find(s)?.groupValues?.get(1)?.let(::time) ?: return@mapNotNull null
        val ch = ukChanRx.findAll(s).map { WebAgenda.unescape(it.groupValues[1]).trim() }.filter { it.isNotEmpty() }.distinct().toList()
        if (ch.isEmpty()) null
        else WebAgenda.Match(WebAgenda.unescape(home).trim(), WebAgenda.unescape(away).trim(), "", at, emptyList(), abroad = mapOf("GB" to ch))
    }.toList()

    internal fun parseUs(html: String): List<WebAgenda.Match> =
        pieces(html, "{\"@context\":\"https://schema.org\",\"@type\":\"BroadcastEvent\"", "</script>").mapNotNull { s ->
            runCatching {
                val o = JSONObject(s); val ev = o.getJSONObject("broadcastOfEvent")
                val on = o.getJSONArray("publishedOn")
                val ch = (0 until on.length()).map { on.getJSONObject(it).getString("name").trim() }.filter { it.isNotEmpty() }.distinct()
                if (ch.isEmpty()) null
                else WebAgenda.Match(ev.getJSONObject("homeTeam").getString("name"), ev.getJSONObject("awayTeam").getString("name"), "",
                    time(o.getString("startDate"))!!, emptyList(), abroad = mapOf("US" to ch))
            }.getOrNull()
        }.toList()
}
