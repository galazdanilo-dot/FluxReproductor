package com.danilo.fluxiptv.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * Últimos partidos de «Tu equipo» guardados: al abrir la app se muestran al tiro mientras se buscan de
 * nuevo (cruzar la página con los canales de 3 listas tarda unos segundos). Sin pantalla, se prueba aparte.
 */
object TeamCache {
    fun encode(items: List<AgendaItem>): String = JSONArray().apply {
        items.forEach { m ->
            put(JSONObject().put("t", m.title).put("s", m.start).put("e", m.stop).put("m", m.isMatch)
                .put("sp", m.sport.name).put("ev", m.isEvent).put("w", m.isWeb)
                .put("ch", JSONArray().apply {
                    m.channels.forEach { c ->
                        val p = c.program
                        put(JSONObject().put("pid", p.playlistId).put("epg", p.channelEpgId).put("ps", p.start).put("pe", p.stop)
                            .put("pt", p.title).put("pd", p.desc ?: JSONObject.NULL)
                            .put("id", c.sStreamId).put("n", c.sName).put("l", c.sLogo ?: JSONObject.NULL)
                            .put("num", c.sNum).put("cat", c.sCategoryId).put("ar", c.sArchiveDays))
                    }
                }))
        }
    }.toString()

    fun decode(s: String): List<AgendaItem> = try {
        val a = JSONArray(s)
        (0 until a.length()).map { i ->
            val o = a.getJSONObject(i)
            val ch = o.getJSONArray("ch")
            AgendaItem(
                title = o.getString("t"), start = o.getLong("s"), stop = o.getLong("e"),
                channels = (0 until ch.length()).map { j ->
                    val c = ch.getJSONObject(j)
                    ProgramHit(
                        Program(playlistId = c.getLong("pid"), channelEpgId = c.getString("epg"), start = c.getLong("ps"), stop = c.getLong("pe"),
                            title = c.getString("pt"), desc = c.optString("pd").takeIf { !c.isNull("pd") }, gen = 0),
                        sStreamId = c.getString("id"), sName = c.getString("n"), sLogo = c.optString("l").takeIf { !c.isNull("l") },
                        sNum = c.getInt("num"), sCategoryId = c.getString("cat"), sArchiveDays = c.getInt("ar"),
                    )
                },
                isMatch = o.getBoolean("m"), sport = runCatching { Sport.valueOf(o.getString("sp")) }.getOrDefault(Sport.OTRO),
                isEvent = o.getBoolean("ev"), isWeb = o.getBoolean("w"),
            )
        }
    } catch (_: Exception) { emptyList() }
}
