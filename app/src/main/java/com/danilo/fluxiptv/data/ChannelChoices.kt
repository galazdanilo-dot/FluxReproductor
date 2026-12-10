package com.danilo.fluxiptv.data

import android.content.Context
import org.json.JSONObject

/**
 * Canales que eliges tú en la ficha de un partido (10/12/2026). Se recuerdan dos cosas:
 * - el canal de ese partido;
 * - el nombre que usa la página para ese canal («Paramount+») → tu canal, para los partidos siguientes.
 */
object ChannelChoices {
    data class Pick(val playlistId: Long, val streamId: String, val start: Long)

    data class Data(val aliases: Map<String, String> = emptyMap(), val picks: Map<String, Pick> = emptyMap()) {
        /** Recuerda que lo que la página llama [pageChannels] es tu canal [chosenName] */
        fun learn(pageChannels: List<String>, chosenName: String): Data {
            val target = WebChannel.key(chosenName) ?: return this
            val add = pageChannels.mapNotNull { WebChannel.key(it) }.filter { it != target }.associateWith { target }
            return copy(aliases = aliases + add)
        }

        fun pick(gameId: String, p: Pick) = copy(picks = picks + (gameId to p))

        /** Nombres a buscar en la lista para el canal de la página: el suyo y el que elegiste */
        fun keysFor(pageChannel: String): List<String> {
            val k = WebChannel.key(pageChannel) ?: return emptyList()
            return listOfNotNull(k, aliases[k]).distinct()
        }

        /** Sin los partidos de hace más de 2 días */
        fun prune(now: Long = System.currentTimeMillis()) = copy(picks = picks.filterValues { now - it.start < 2 * 86_400_000L })

        fun encode(): String = JSONObject().apply {
            put("aliases", JSONObject(aliases))
            put("picks", JSONObject().apply {
                picks.forEach { (g, p) -> put(g, JSONObject().put("pid", p.playlistId).put("sid", p.streamId).put("start", p.start)) }
            })
        }.toString()

        companion object {
            fun decode(s: String): Data = runCatching {
                val o = JSONObject(s)
                val a = o.optJSONObject("aliases")
                val p = o.optJSONObject("picks")
                Data(
                    a?.keys()?.asSequence()?.associateWith { a.getString(it) }.orEmpty(),
                    p?.keys()?.asSequence()?.associateWith { k ->
                        val x = p.getJSONObject(k); Pick(x.getLong("pid"), x.getString("sid"), x.getLong("start"))
                    }.orEmpty(),
                )
            }.getOrDefault(Data())
        }
    }

    @Volatile private var memo: Data? = null

    fun get(ctx: Context): Data = memo ?: Data.decode(ctx.getSharedPreferences("user", Context.MODE_PRIVATE).getString("channelChoices", "").orEmpty())
        .also { memo = it }

    fun update(ctx: Context, f: (Data) -> Data) = synchronized(this) {
        val d = f(get(ctx)).prune()
        memo = d
        ctx.getSharedPreferences("user", Context.MODE_PRIVATE).edit().putString("channelChoices", d.encode()).apply()
    }
}
