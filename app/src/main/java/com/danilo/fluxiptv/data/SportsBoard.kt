package com.danilo.fluxiptv.data

/**
 * Arma la pantalla Deportes: junta los partidos de ESPN (escudos, liga, marcador) con los de la guía
 * (los canales) y los ordena en filas: tus equipos, una fila por liga y al final los que solo están en la guía.
 */
object SportsBoard {
    /** Un partido en pantalla: el de ESPN, el de la guía o ambos (si hay [item], hay canal) */
    data class Card(val game: Leagues.Game?, val item: AgendaItem?) {
        val title get() = item?.title ?: game?.title.orEmpty()
        val start get() = game?.start ?: item?.start ?: 0L
        val key get() = game?.id ?: ("g:" + item?.title + "|" + item?.start)
    }

    data class Row(val key: String, val title: String, val logo: String?, val cards: List<Card>)

    private val yearRx = Regex("^\\d{4}(-\\d{2,4})?-")

    /** Nombre de la liga: el de las ligas fijas o, si no, el de la temporada de ESPN */
    fun leagueName(uid: String?, slug: String?): String {
        Leagues.uidToId[uid]?.let { id -> Leagues.fixed.firstOrNull { it.id == id }?.let { return it.name } }
        val s = slug?.replace(yearRx, "")?.replace('-', ' ')?.trim().orEmpty()
        return if (s.isEmpty()) "Otra liga" else s.replaceFirstChar { it.uppercase() }
    }

    /** Cada partido de ESPN con su programa de la guía (si hay); los de la guía sin ESPN quedan solos */
    fun pair(items: List<AgendaItem>, games: List<Leagues.Game>): List<Card> {
        val free = items.toMutableList()
        val out = games.map { g ->
            val hit = free.firstOrNull { MatchArt.find(listOf(g), it.title, it.start) != null }
            if (hit != null) free.remove(hit)
            Card(g, hit)
        }
        return out + free.filter { it.isMatch || it.isEvent }.map { Card(null, it) }
    }

    /**
     * Filas: "Tus equipos" ([mine]) primero, luego una por liga en el orden de [order] (las que no están,
     * después por cantidad de partidos), sin las de [hidden], y "Otros partidos" al final. [onlyMine]:
     * solo la fila de tus equipos.
     */
    fun rows(cards: List<Card>, order: List<String>, hidden: Set<String>, mine: (String) -> Boolean, onlyMine: Boolean): List<Row> {
        val sorted = cards.sortedBy { it.start }
        val out = ArrayList<Row>()
        val mineCards = sorted.filter { c -> mine(c.title) || c.game?.let { g -> mine("${g.home.first()} vs ${g.away.first()}") } == true }
        if (mineCards.isNotEmpty()) out += Row("mine", "Tus equipos", null, mineCards)
        if (onlyMine) return out
        val byLeague = sorted.filter { it.game != null }.groupBy { it.game!!.league ?: "?" }.filterKeys { it !in hidden }
        val keys = byLeague.keys.sortedWith(compareBy<String>({ k -> order.indexOf(k).let { if (it < 0) Int.MAX_VALUE else it } }, { k -> -byLeague.getValue(k).size }))
        for (k in keys) {
            val list = byLeague.getValue(k)
            val g = list.first().game!!
            out += Row(k, leagueName(g.league, g.leagueSlug), Leagues.leagueLogo(g.league), list)
        }
        val others = sorted.filter { it.game == null }
        if (others.isNotEmpty()) out += Row("otros", "Otros partidos", null, others)
        return out
    }

    /** Sube ([by] = -1) o baja (+1) una liga en el orden */
    fun move(order: List<String>, key: String, by: Int): List<String> {
        val i = order.indexOf(key); val j = i + by
        if (i < 0 || j !in order.indices) return order
        return order.toMutableList().apply { add(j, removeAt(i)) }
    }
}
