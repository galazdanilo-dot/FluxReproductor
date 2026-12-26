package com.danilo.fluxiptv.data

import android.content.Context
import com.danilo.fluxiptv.player.Variants
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Los partidos de la agenda (futbolenvivochile.com y FotMob) como programación de su canal. ESPN Premium y
 * TNT Sports no tienen guía en ninguna fuente: en vez de «Sin guía» muestran «Boca vs River» a su hora.
 * Se calcula en memoria, no se guarda con la guía: así no cuenta como guía propia (la prestada y la de
 * internet siguen buscando) ni confunde a la corrección de hora.
 */
object MatchGuide {
    /**
     * «CL|ESPN PREMIUM»: el canal y el país cuyos partidos da. Sin país es de Chile (la agenda es de Chile); null si
     * dice uno que la agenda no cubre («PE | ESPN»): nada, antes que un partido equivocado.
     */
    fun channelKey(name: String, category: String): String? {
        val key = WebChannel.key(name) ?: return null
        val country = WebChannel.countryOf(name, category)
            ?: if (WebChannel.countryAnyRx.containsMatchIn(Variants.base(name))) return null else "CL"
        return "$country|$key"
    }

    /** Los canales que dan el partido, con su país («CL|TNT SPORTS PREMIUM») */
    fun channelKeys(m: WebAgenda.Match): Set<String> =
        (WebAgenda.tvChannels(m).map { "CL" to it } + m.abroad.flatMap { (c, l) -> l.map { c to it } })
            .mapNotNull { (c, ch) -> WebChannel.key(ch)?.let { "$c|$it" } }.toSet()

    class Index(matches: List<WebAgenda.Match>) {
        // «país|canal» -> sus partidos por hora
        private val byChannel: Map<String, List<WebAgenda.Match>> = HashMap<String, MutableList<WebAgenda.Match>>().also { map ->
            for (m in matches) for (k in channelKeys(m)) map.getOrPut(k) { mutableListOf() } += m
            map.values.forEach { l -> l.sortBy { it.start } }
        }

        /** Los partidos del canal [name] (de la categoría [category]) que caen entre [from] y [to] */
        fun programs(name: String, category: String, from: Long, to: Long): List<Program> {
            if (byChannel.isEmpty()) return emptyList()
            val mine = byChannel[channelKey(name, category) ?: return emptyList()] ?: return emptyList()
            val out = ArrayList<Program>()
            for (m in mine) {
                val stop = m.start + WebAgenda.MATCH_LEN
                if (stop <= from || m.start >= to) continue
                val title = "${m.home} vs ${m.away}"
                val last = out.lastOrNull()
                // dos a la misma hora en un canal: van juntos; si el segundo empieza antes de que termine, corta al primero
                if (last != null && m.start - last.start < 10 * 60_000L) { out[out.lastIndex] = last.copy(title = "${last.title} / $title"); continue }
                if (last != null && last.stop > m.start) out[out.lastIndex] = last.copy(stop = m.start)
                out += Program(playlistId = 0, channelEpgId = Agenda.WEB_EPG, start = m.start, stop = stop, title = title,
                    desc = m.competition.ifBlank { null }, gen = 0)
            }
            return out
        }

        /** El partido que da ahora */
        fun now(name: String, category: String, t: Long): Program? = programs(name, category, t, t + 1).firstOrNull()
    }

    val EMPTY = Index(emptyList())

    // se vuelve a armar solo si alguna fuente trajo algo nuevo (cada una guarda su lista en memoria)
    @Volatile private var last: Pair<List<Any>, Index>? = null

    suspend fun index(ctx: Context): Index = withContext(Dispatchers.Default) {
        val src = listOf<Any>(WebAgenda.cached(ctx), WebAgenda.FotMob.cached(ctx), WebAgenda.FotMob.cachedAbroad(ctx))
        last?.takeIf { (s, _) -> s.indices.all { s[it] === src[it] } }?.let { return@withContext it.second }
        Index(WebAgenda.forChannels(ctx)).also { last = src to it }
    }
}
