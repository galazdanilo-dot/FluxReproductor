package com.danilo.fluxiptv.data

/**
 * Qué programas de la guía (y de la página) son de un partido. Cada canal pone otra hora: la previa,
 * el pitazo o más tarde (06/12/2026, Tottenham–Arsenal 13:30: TNT 13:00, ESPN Sur 14:20). Con ±45 min
 * se perdían ESPN Sur, ESPN AR y los DAZN; ahora entra desde 3 h antes hasta 90 min después.
 */
object MatchChannels {
    const val BEFORE_MS = 3 * 3_600_000L
    const val AFTER_MS = 90 * 60_000L
    /** los canales-evento traen una hora aproximada (a veces la de apertura de la transmisión) */
    private const val EVENT_MS = 3 * 3_600_000L

    /** Un renglón por canal (lista + canal): el programa más cercano al pitazo */
    fun pick(g: Leagues.Game, guideAndWeb: List<ProgramHit>, events: List<ProgramHit>): List<ProgramHit> {
        val titles = g.home.take(3).flatMap { h -> g.away.take(3).map { a -> "$h vs $a" } }
        fun belongs(title: String) = titles.any { Agenda.sameTeams(it, title) }
        val guide = guideAndWeb.filter { h ->
            h.program.start in (g.start - BEFORE_MS)..(g.start + AFTER_MS) && !Agenda.isReplay(h.program.title) && belongs(h.program.title)
        }
        val ev = events.filter { h -> kotlin.math.abs(h.program.start - g.start) <= EVENT_MS && belongs(h.program.title) }
        return (guide + ev).groupBy { it.program.playlistId to it.sStreamId }.values
            .map { same -> same.minBy { kotlin.math.abs(it.program.start - g.start) } }
    }
}
