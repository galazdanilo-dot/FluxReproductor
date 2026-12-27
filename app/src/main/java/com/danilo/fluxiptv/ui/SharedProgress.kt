package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.WatchProgress
import com.danilo.fluxiptv.player.PlayerLook

/**
 * Por dónde vas en una película o episodio, sin importar en qué lista lo viste. Cada lista guarda lo suyo; aquí se
 * juntan por título (nombre limpio, temporada y número) y manda lo último que hiciste.
 */
object SharedProgress {
    /** El mismo título en cualquier lista; [year] separa las que se llaman igual */
    data class Id(val key: String, val year: Int?)

    data class Row(val pid: Long, val key: String, val id: Id?, val pos: Long, val dur: Long, val at: Long, val wp: WatchProgress) {
        /** null = sin empezar (o marcada como no vista), 1 = vista */
        val frac: Float? get() = when {
            pos <= 0 -> null
            dur <= 0 -> 0.05f
            else -> (pos.toFloat() / dur).coerceIn(0f, 1f).let { if (it >= 0.9f) 1f else it }
        }
    }

    /**
     * El mismo título con dos nombres: «Dexter: Resurrección» y «Dexter: Resurrection», según la lista. Los dice TMDB
     * al abrir la ficha y quedan guardados. Cada nombre conoce solo a sus pares directos: no se encadenan.
     */
    object Alias {
        private val m = java.util.concurrent.ConcurrentHashMap<String, Set<String>>()
        private var sp: android.content.SharedPreferences? = null

        fun load(ctx: android.content.Context) {
            sp = ctx.getSharedPreferences("aliases", android.content.Context.MODE_PRIVATE)
            sp!!.all.forEach { (k, v) -> (v as? String)?.let { m[k] = it.split('/').toSet() } }
        }

        /** [names]: cómo lo llama TMDB. Solo vale si [name], el de la lista, es uno de ellos; true si une nombres nuevos */
        fun link(series: Boolean, name: String, names: List<String>): Boolean {
            val keys = names.map { matchKey(it) }.filter { k -> k.length > 1 && k.any { it in 'a'..'z' } }.distinct()
            if (keys.size < 2 || matchKey(name) !in keys) return false
            val p = if (series) "e|" else "m|"
            var new = false
            for (k in keys) {
                val old = m[p + k].orEmpty()
                val all = old + (keys - k).map { p + it }
                if (all.size != old.size) { m[p + k] = all; sp?.edit()?.putString(p + k, all.joinToString("/"))?.apply(); new = true }
            }
            return new
        }

        /** «e|dexter resurreccion» y sus otros nombres */
        fun of(base: String): List<String> = listOf(base) + m[base].orEmpty()

        fun clear() = m.clear()
    }

    /** «e|serie|1|4» -> «e|serie» */
    private fun base(key: String) = key.split('|').let { it[0] + "|" + it[1] }

    /** El mismo para todos los nombres de un título */
    private fun canon(key: String) = base(key).let { b -> Alias.of(b).min() + key.substring(b.length) }

    private val memo = java.util.concurrent.ConcurrentHashMap<String, Id>()
    private val NONE = Id("", null)

    /** [key] = clave del avance sin el perfil («movie:12», «ep:34»); [title] = el título guardado con él */
    fun idOf(key: String, title: String): Id? = when {
        key.startsWith("movie:") -> movie(title)
        key.startsWith("ep:") -> memo.getOrPut("e$title") { PlayerLook.episodeOf(title)?.let { (show, s, n) -> episode(show, s, n) } ?: NONE }.takeIf { it !== NONE }
        else -> null
    }

    fun movie(name: String): Id? = memo.getOrPut("m$name") {
        matchKey(name).let { if (it.isEmpty()) NONE else Id("m|$it", CrossCatalog.yearOf(name)) }
    }.takeIf { it !== NONE }

    fun episode(show: String, season: Int, number: Int): Id? =
        matchKey(show).ifEmpty { null }?.let { Id("e|$it|$season|$number", CrossCatalog.yearOf(show)) }

    /**
     * ¿Es lo mismo? Con los dos años a la vista, por el año. Si no, por la duración: una lista que junta dos
     * episodios en uno, o la otra película que se llama igual, duran distinto. Marcado a mano no tiene duración.
     */
    fun same(yearA: Int?, durA: Long, yearB: Int?, durB: Long): Boolean {
        if (yearA != null && yearB != null && !CrossCatalog.sameYear(yearA, yearB)) return false
        if (durA < 60_000 || durB < 60_000) return true
        return kotlin.math.abs(durA - durB) <= maxOf(durA, durB) * 15 / 100
    }

    class View(rows: List<Row>) {
        private val byKey = rows.associateBy { "${it.pid}|${it.key}" }
        private val byTitle = rows.filter { it.id != null }.groupBy { it.id!!.key }
        val rows: Collection<Row> get() = byKey.values

        fun own(pid: Long, key: String): Row? = byKey["$pid|$key"]

        /** Lo último que hiciste con ese título, en esa lista o en otra. [dur]: cuánto dura aquí (0 = no se sabe) */
        fun last(pid: Long, key: String, id: Id?, dur: Long = 0): Row? {
            val own = own(pid, key)
            val d = dur.takeIf { it > 0 } ?: own?.dur ?: 0
            val others = id?.let { i -> base(i.key).let { b -> Alias.of(b).flatMap { n -> byTitle[n + i.key.substring(b.length)].orEmpty() } }.filter { it !== own && same(i.year, d, it.id?.year, it.dur) } }.orEmpty()
            return (others + listOfNotNull(own)).maxByOrNull { it.at }
        }
    }

    val EMPTY = View(emptyList())

    /** [unscoped]: la clave sin el perfil, o null si es de otro */
    fun view(all: List<WatchProgress>, unscoped: (String) -> String?): View = View(all.mapNotNull { w ->
        val k = unscoped(w.key) ?: return@mapNotNull null
        Row(w.playlistId, k, idOf(k, w.title), w.positionMs, w.durationMs, w.updatedAt, w)
    })

    /** «Continuar viendo» de todas las listas: lo que está a medias, lo último primero, una tarjeta por título y por serie */
    fun unfinished(v: View): List<Row> = v.rows.groupBy { it.id?.key?.let(::canon) ?: "${it.pid}|${it.key}" }.values
        .mapNotNull { l -> l.maxByOrNull { it.at }?.takeIf { r -> r.frac.let { it != null && it < 1f } } }
        .sortedByDescending { it.at }
        .distinctBy { r -> r.id?.key?.takeIf { it.startsWith("e|") }?.let { base(canon(it)) } ?: "${r.pid}|${r.key}" }

    /** «00:44:00» → milisegundos; 0 si no se entiende */
    fun durationMs(text: String?): Long {
        val p = text?.trim()?.split(':')?.map { it.toLongOrNull() ?: return 0 } ?: return 0
        return if (p.size in 2..3) p.fold(0L) { a, b -> a * 60 + b } * (if (p.size == 2) 60 else 1) * 1000 else 0
    }
}
