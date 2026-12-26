package com.danilo.fluxiptv.data

/**
 * Arma la pantalla Deportes: junta los partidos de ESPN (escudos, liga, marcador) con los de la guía
 * (los canales) y los ordena en filas: tus equipos, una fila por liga y al final los que solo están en la guía.
 */
object SportsBoard {
    /** Un partido en pantalla: el de ESPN, el de la guía o ambos (si hay [item], hay canal) */
    /** [replayOf]: la guía da un partido ya jugado (cuándo se jugó, según ESPN): es repetición, no en vivo */
    data class Card(val game: Leagues.Game?, val item: AgendaItem?, val replayOf: Long? = null) {
        val title get() = item?.title ?: game?.title.orEmpty()
        val start get() = game?.start ?: item?.start ?: 0L
        val key get() = game?.id ?: ("g:" + item?.title + "|" + item?.start)
    }

    data class Row(val key: String, val title: String, val logo: String?, val cards: List<Card>)

    /** ¿Dice alguien confiable que este partido es de verdad a esa hora? La guía sola no: pasa repeticiones sin avisar */
    fun confirmed(i: AgendaItem?, game: Leagues.Game?): Boolean = game != null || i?.isWeb == true || i?.isEvent == true

    /** «EN DIRECTO»: manda ESPN/365; si no lo traen, la agenda de la página o un canal-evento, a su hora */
    fun liveNow(i: AgendaItem?, game: Leagues.Game?, now: Long): Boolean =
        game?.live ?: (i != null && confirmed(i, null) && i.start <= now && i.stop > now)

    private val yearRx = Regex("^\\d{4}(-\\d{2,4})?-")
    private val spacesRx = Regex("\\s+")
    private fun plain(t: String) = java.text.Normalizer.normalize(t, java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}"), "").lowercase()

    /** Nombre de la liga: el de las ligas fijas o, si no, el de la temporada de ESPN */
    fun leagueName(uid: String?, slug: String?): String {
        Leagues.uidToId[uid]?.let { id -> Leagues.fixed.firstOrNull { it.id == id }?.let { return it.name } }
        val s = slug?.replace(yearRx, "")?.replace('-', ' ')?.replace(spacesRx, " ")?.trim().orEmpty()
        if (s.isEmpty()) return "Otra liga"
        val name = s.replaceFirstChar { it.uppercase() }
        // el país delante («Honduras · Primera División»), salvo que el nombre ya lo diga («Liga Guatemala»)
        val country = LeagueCountry.of(uid)?.takeIf { c -> !plain(name).contains(plain(c)) }
        return if (country != null) "$country · $name" else name
    }

    /** Cada partido de ESPN con su programa de la guía (si hay); los de la guía sin ESPN quedan solos */
    fun pair(items: List<AgendaItem>, games: List<Leagues.Game>, past: List<Leagues.Game> = emptyList()): List<Card> {
        val free = items.toMutableList()
        val out = games.map { g ->
            val hit = free.firstOrNull { MatchArt.find(listOf(g), it.title, it.start) != null }
            if (hit != null) free.remove(hit)
            Card(g, hit)
        }
        // lo que queda de la guía con los equipos de un partido real del día, a otra hora, es repetición
        val replays = free.filter { i -> !i.isEvent && games.any { g -> kotlin.math.abs(g.start - i.start) > 30 * 60_000L && sameMatch(i.title, g.title) } }
        val rest = free.filter { (it.isMatch || it.isEvent) && it !in replays }
        return out + rest.map { Card(null, it, replayOf(it, past) ?: sameDayReplayOf(it, rest)) }
    }

    /**
     * Cuándo se jugó el partido que la guía está dando, si ESPN lo tiene en los días anteriores ([past]) a más
     * de 2 h del programa: la guía lo repite (Levante vs Alavés, jugado el 12/12, en ESPN 3 el 14/12 a las 17:30).
     * Los canales-evento y los partidos de la página no: esos dicen su propia hora.
     */
    fun replayOf(i: AgendaItem, past: List<Leagues.Game>): Long? {
        if (i.isEvent || i.isWeb) return null
        return past.filter { g -> i.start - g.start > 2 * 3_600_000L && g.home.any { h -> g.away.any { a -> sameMatch("$h vs $a", i.title) } } }
            .maxByOrNull { it.start }?.start
    }

    /**
     * El mismo partido más tarde el mismo día, sin ESPN que diga la hora real (Pto. Montt vs Valdivia, Primera B, a las
     * 19:30 y otra vez a las 21:30): es repetición del que va primero. El de la página o el canal-evento dicen la
     * hora real y mandan; si no hay, el primero. A menos de 90 min son el mismo en vivo en dos guías.
     */
    fun sameDayReplayOf(i: AgendaItem, all: List<AgendaItem>): Long? {
        if (i.isEvent || i.isWeb) return null
        val same = all.filter { it === i || (kotlin.math.abs(it.start - i.start) < 18 * 3_600_000L && sameMatch(it.title, i.title)) }
        if (same.size < 2) return null
        val real = same.filter { it.isWeb || it.isEvent }.minByOrNull { it.start } ?: same.minBy { it.start }
        return real.start.takeIf { real !== i && kotlin.math.abs(i.start - it) >= 90 * 60_000L }
    }

    /** «Jugado sáb 12/12», o «Jugado hoy 19:30» si fue hoy: cuándo se jugó el partido que la guía repite */
    fun playedLine(start: Long, now: Long = System.currentTimeMillis()): String {
        val es = java.util.Locale.forLanguageTag("es")
        val day = java.text.SimpleDateFormat("yyyyMMdd", es)
        return if (day.format(java.util.Date(start)) == day.format(java.util.Date(now)))
            "Jugado hoy " + java.text.SimpleDateFormat("HH:mm", es).format(java.util.Date(start))
        else "Jugado " + java.text.SimpleDateFormat("EEE dd/MM", es).format(java.util.Date(start)).replace(".", "")
    }

    /** Los mismos dos equipos, aunque cada fuente los escriba algo distinto («Espanha» / «España») */
    internal fun sameMatch(x: String, y: String): Boolean {
        if (Agenda.sameTeams(x, y)) return true
        val (a1, a2) = Agenda.teamsOf(x) ?: return false
        val (b1, b2) = Agenda.teamsOf(y) ?: return false
        fun like(p: Set<String>, q: Set<String>) = p.any { u -> q.any { v -> u == v || (u.length >= 4 && v.length >= 4 && u.take(4) == v.take(4)) } }
        return (like(a1, b1) && like(a2, b2)) || (like(a1, b2) && like(a2, b1))
    }

    /**
     * Filas: "Tus equipos" ([mine]) primero, luego una por liga en el orden de [order] (las que no están,
     * después por cantidad de partidos), sin las de [hidden], y "De tus listas" al final. [onlyMine]:
     * solo la fila de tus equipos.
     */
    /**
     * Posición de una liga en Deportes: primero todo el fútbol chileno (Primera, Primera B, Copa Chile y las
     * ligas chilenas de 365), después la Champions y después el resto; dentro de cada grupo, el orden guardado.
     */
    fun leagueRank(key: String?, order: List<String>): Int {
        val id = Leagues.uidToId[key]
        val group = when {
            id?.startsWith("chi.") == true || key?.startsWith("365f:") == true -> 0
            id == "uefa.champions" -> 1
            else -> 2
        }
        val i = order.indexOf(key).let { if (it < 0) 9_999 else it }
        return group * 10_000 + i
    }

    /** Hoy con pocas filas deja la pantalla medio vacía: cuántos de los próximos días agregar debajo */
    fun roomForNext(today: List<Row>): Int = when (today.size) { 0 -> 2; 1, 2 -> 1; else -> 0 }

    /** Lo que va bajo un partido terminado: en tenis, los games de cada set; en lo demás, «Finalizado» */
    fun doneLine(g: Leagues.Game): String =
        if (g.league?.startsWith("ten:") == true && g.detail.isNotBlank()) g.detail else "Finalizado"

    /**
     * ¿Va la tarjeta en esta pestaña? En UFC, F1 y Tenis lo que viene solo de la guía tiene que ser «A vs B»:
     * «UFC - The Walk» es un programa, no una pelea.
     */
    private val sidesRx = Regex("(?i)\\s(?:vs\\.?|v|x|@|-|–)\\s")
    fun fitsTab(c: Card, kind: SportKind): Boolean {
        if (kindOf(c) != kind) return false
        val it = c.item
        if (c.game != null || it == null) return true
        // «Luke vs Luke»: un programa, no un partido
        val sides = it.title.split(sidesRx).map { s -> s.trim().lowercase() }
        if (sides.size == 2 && sides[0] == sides[1]) return false
        // F1: las carreras no son «A vs B»; lo de la guía son programas (MotoGP, Sky F1)
        if (kind == SportKind.F1) return false
        if (kind == SportKind.FUTBOL || kind == SportKind.NBA || kind == SportKind.NFL) return true
        return Agenda.isVsTitle(it.title)
    }

    /** Pestaña de Deportes de cada tarjeta */
    fun kindOf(c: Card): SportKind? {
        val lg = c.game?.league
        if (c.game != null) return when {
            lg == "46" || lg?.startsWith("365b:") == true -> SportKind.NBA
            lg == "2030" -> SportKind.F1
            lg == "3321" -> SportKind.UFC
            lg?.startsWith("ten:") == true -> SportKind.TENIS
            lg == "28" -> SportKind.NFL
            else -> SportKind.FUTBOL
        }
        return when (c.item?.sport) {
            Sport.BASKET -> SportKind.NBA
            Sport.MOTOR -> SportKind.F1
            Sport.COMBATE -> SportKind.UFC
            Sport.TENIS -> SportKind.TENIS
            Sport.AMERICANO -> SportKind.NFL
            else -> SportKind.FUTBOL
        }
    }

    fun rows(cards: List<Card>, order: List<String>, hidden: Set<String>, mine: (String) -> Boolean, onlyMine: Boolean): List<Row> {
        val sorted = cards.sortedBy { it.start }
        val out = ArrayList<Row>()
        val mineCards = sorted.filter { c -> mine(c.title) || c.game?.let { g -> mine("${g.home.first()} vs ${g.away.first()}") } == true }
        if (mineCards.isNotEmpty()) out += Row("mine", "Tus equipos", null, mineCards)
        if (onlyMine) return out
        val byLeague = sorted.filter { it.game != null }.groupBy { it.game!!.league ?: "?" }.filterKeys { it !in hidden }
        val keys = byLeague.keys.sortedWith(compareBy<String>({ k -> leagueRank(k, order) }, { k -> -byLeague.getValue(k).size }))
        for (k in keys) {
            val list = byLeague.getValue(k)
            val g = list.first().game!!
            out += Row(k, leagueName(g.league, g.leagueSlug), Leagues.leagueLogo(g.league), list)
        }
        // las repeticiones al final: primero lo que se puede ver en vivo
        val others = sorted.filter { it.game == null }.sortedBy { it.replayOf != null }
        if (others.isNotEmpty()) out += Row("otros", "De tus listas", null, others)
        return out
    }

    /**
     * Partidos sin canal en la lista en uso: se les pone el que se encontró en las otras listas o en un
     * canal-evento ([found]: id del partido de ESPN -> canales). Los que ya tenían canal no se tocan.
     */
    fun fill(cards: List<Card>, found: Map<String, List<ProgramHit>>): List<Card> = cards.map { c ->
        val g = c.game
        val hits = g?.let { found[it.id] }
        if (c.item != null || g == null || hits.isNullOrEmpty()) c
        else c.copy(item = AgendaItem(g.title, g.start, g.start + 2 * 3_600_000L, hits, isMatch = true,
            isEvent = hits.all { it.program.channelEpgId == Agenda.EVENT_EPG }, isWeb = hits.any { it.program.channelEpgId == Agenda.WEB_EPG }))
    }

    /**
     * Como [fill], pero también suma lo encontrado a las tarjetas que ya tenían canal (la guía de todas
     * las listas): la tarjeta y la ficha muestran los mismos canales. Sin repetir lista + canal.
     */
    fun merge(cards: List<Card>, found: Map<String, List<ProgramHit>>): List<Card> = fill(cards, found).map { c ->
        val g = c.game ?: return@map c
        val item = c.item ?: return@map c
        val more = found[g.id].orEmpty()
        val all = (item.channels + more).distinctBy { it.program.playlistId to it.sStreamId }
        if (all.size == item.channels.size) c else c.copy(item = item.copy(channels = all))
    }

    /**
     * Canales encontrados en las otras listas para los partidos sin canal (id del partido -> canales).
     * Se recuerdan mientras la app está abierta: al volver a Deportes salen al tiro, en vez de «sin canal»
     * hasta que la búsqueda termina otra vez; y una búsqueda que falla no borra lo que ya se sabía.
     */
    /** El de toda la app: lo que encontró Deportes o Inicio lo usa también el reproductor (marcadores sobre el video) */
    val channels = ChannelMemo()

    class ChannelMemo {
        private val map = java.util.concurrent.ConcurrentHashMap<String, Pair<Long, List<ProgramHit>>>()
        /** [found]: lo que trajo una búsqueda; [starts]: la hora de cada partido. Lo vacío no reemplaza nada. */
        private val searched = java.util.concurrent.ConcurrentHashMap<String, Long>()
        /** Si alguien (Inicio, Deportes, la ficha) buscó este partido hace menos de [ms], tenga o no canal */
        fun searchedWithin(id: String, ms: Long, now: Long = System.currentTimeMillis()): Boolean =
            searched[id]?.let { now - it < ms } == true
        fun put(found: Map<String, List<ProgramHit>>, starts: Map<String, Long>, now: Long = System.currentTimeMillis()) {
            for (id in starts.keys) searched[id] = now
            for ((id, hits) in found) if (hits.isNotEmpty()) map[id] = (starts[id] ?: System.currentTimeMillis()) to hits
        }
        /** Lo recordado, sin los partidos que empezaron hace más de un día */
        fun get(now: Long = System.currentTimeMillis()): Map<String, List<ProgramHit>> {
            map.entries.removeIf { now - it.value.first > 86_400_000L }
            return map.mapValues { it.value.second }
        }
    }

    /** Sube ([by] = -1) o baja (+1) una liga en el orden */
    fun move(order: List<String>, key: String, by: Int): List<String> {
        val i = order.indexOf(key); val j = i + by
        if (i < 0 || j !in order.indices) return order
        return order.toMutableList().apply { add(j, removeAt(i)) }
    }

    /**
     * Qué escribir en Buscar para un partido sin canal: el nombre corto del local ("Magic" calza con
     * "Orlando Magic" y con "Magic vs Pistons"); si el corto es una sigla ("PSG"), el nombre completo.
     */
    fun searchTerm(g: Leagues.Game): String {
        val short = g.home.getOrNull(1)?.trim()
        return if (short != null && short.length >= 4 && short != short.uppercase()) short else g.home.first().trim()
    }
}

/** Pestañas de Deportes */
enum class SportKind { FUTBOL, NBA, F1, UFC, TENIS, NFL }
