package com.danilo.fluxiptv.player

import android.content.Context

/**
 * «Saltar intro» que aprende: cuánto dura la intro de cada serie según adónde llegas tú (el salto del botón con tus
 * correcciones, o adelantar a mano al comienzo). Todo en milisegundos.
 */
object IntroLearn {
    /** De dónde a dónde se saltó */
    data class Obs(val start: Long, val end: Long) { val len get() = end - start }

    const val DEFAULT = 85_000L
    private const val KEEP = 4

    fun valid(o: Obs) = o.start in 0..360_000L && o.len in 15_000L..240_000L

    /** La intro termina siempre en el mismo minuto (los últimos saltos llegaron al mismo punto): ese punto, si no null */
    fun fixedEnd(obs: List<Obs>): Long? = obs.takeLast(3).takeIf { it.size >= 2 }?.map { it.end }
        ?.takeIf { e -> e.max() - e.min() <= 8_000 }?.let { it.sorted()[it.size / 2] }

    /** Adónde saltar desde [pos] */
    fun target(obs: List<Obs>, pos: Long): Long {
        fixedEnd(obs)?.let { if (pos < it - 5_000) return it }
        return pos + if (obs.isEmpty()) DEFAULT else obs.map { it.len }.sorted()[obs.size / 2]
    }

    /** ¿Se ofrece el botón en [pos]? */
    fun offered(obs: List<Obs>, pos: Long): Boolean {
        val end = fixedEnd(obs)
        if (end != null) return pos in (obs.takeLast(3).minOf { it.start } - 6_000).coerceIn(3_000L, 8_000L.coerceAtLeast(obs.takeLast(3).minOf { it.start } - 6_000))..(end - 8_000)
        return pos in 8_000L..maxOf(200_000L, obs.maxOfOrNull { it.start + 30_000 } ?: 0L)
    }

    fun add(obs: List<Obs>, o: Obs): List<Obs> = (obs + o).takeLast(KEEP)

    fun encode(l: List<Obs>) = l.joinToString(",") { "${it.start}-${it.end}" }
    fun decode(s: String?): List<Obs> = s.orEmpty().split(',').mapNotNull { p ->
        p.split('-').mapNotNull { it.toLongOrNull() }.takeIf { it.size == 2 }?.let { Obs(it[0], it[1]) }
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("intros", Context.MODE_PRIVATE)
    /** Lo de esa temporada; si es nueva, lo último que se aprendió de la serie */
    fun load(ctx: Context, show: String, season: Int): List<Obs> = decode(sp(ctx).getString("$show|$season", null) ?: sp(ctx).getString("$show|*", null))
    fun save(ctx: Context, show: String, season: Int, l: List<Obs>) = encode(l).let { sp(ctx).edit().putString("$show|$season", it).putString("$show|*", it).apply() }

    /** Junta los saltos seguidos del comienzo de un episodio en uno: de donde partiste a donde te quedaste viendo */
    class Watch {
        private var start = -1L
        private var end = 0L
        private var last = 0L
        private var done = false

        fun reset() { start = -1; done = false }

        fun seek(from: Long, to: Long, now: Long) {
            if (done) return
            if (start < 0) { if (from > 360_000 || to <= from) return; start = from }
            end = to; last = now
        }

        /** Pasados 15 s sin otro salto, lo aprendido (una vez por episodio) */
        fun settled(now: Long): Obs? {
            if (start < 0 || now - last < 15_000) return null
            val o = Obs(start, end); start = -1
            return o.takeIf(::valid)?.also { done = true }
        }
    }
}
