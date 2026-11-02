package com.danilo.fluxiptv.data

/** Un partido/evento de la agenda, con todos los canales que lo transmiten */
data class AgendaItem(
    val title: String,
    val start: Long,
    val stop: Long,
    val channels: List<ProgramHit>,
    /** true si el título tiene forma de partido ("A vs B") */
    val isMatch: Boolean,
)

object Agenda {
    private val vsRx = Regex("(?i)\\s(vs\\.?|v|x)\\s")
    private val sportsChannelRx = Regex("(?i)(deport|sport|f[uú]tbol|espn|tnt|fox ?sports|dsports|directv|gol|tyc|win|liga|bein|dazn|eurosport|nba|nfl|f1|ufc|tudn|claro sports|movistar)")
    private val replayRx = Regex("(?i)(\\(r\\)|repetici[oó]n|resumen|lo mejor de|highlights|magazine|previa)")

    /**
     * Arma la agenda desde la guía: deja los programas que parecen partidos o que van en canales de
     * deportes, quita repeticiones/resúmenes y junta el mismo partido en varios canales.
     */
    fun build(hits: List<ProgramHit>, categoryNames: Map<String, String>, blocked: Set<String>): List<AgendaItem> {
        val groups = LinkedHashMap<String, MutableList<ProgramHit>>()
        for (h in hits) {
            if (h.sCategoryId in blocked) continue
            val t = h.program.title
            if (replayRx.containsMatchIn(t)) continue
            val match = vsRx.containsMatchIn(t)
            val sportsChannel = sportsChannelRx.containsMatchIn(h.sName) ||
                sportsChannelRx.containsMatchIn(categoryNames[h.sCategoryId].orEmpty())
            if (!match && !sportsChannel) continue
            // mismo partido = mismo título normalizado y hora de inicio parecida (±15 min)
            val key = normalize(t) + "|" + (h.program.start / (15 * 60_000L))
            groups.getOrPut(key) { ArrayList() } += h
        }
        return groups.values.map { list ->
            val first = list.minBy { it.program.start }
            AgendaItem(
                title = first.program.title, start = first.program.start, stop = list.maxOf { it.program.stop },
                channels = list.distinctBy { it.sStreamId }.sortedBy { it.sNum },
                isMatch = vsRx.containsMatchIn(first.program.title),
            )
        }.sortedWith(compareBy<AgendaItem> { it.start }.thenByDescending { it.channels.size })
    }

    private fun normalize(t: String) = t.lowercase()
        .replace(Regex("\\(.*?\\)|\\[.*?]"), "")
        .replace(Regex("(?i)en vivo|live|hd|fhd|4k|:"), "")
        .replace(Regex("[^a-z0-9áéíóúñü]+"), " ").trim()
}
