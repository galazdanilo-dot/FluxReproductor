package com.danilo.fluxiptv.data

/**
 * Lo que necesita la tarjeta de partido al estilo de Flux 2: el color de cada equipo (que se lea sobre
 * texto blanco), las iniciales cuando no hay escudo y el partido de ESPN que corresponde a un título.
 */
object MatchArt {
    /** Luminancia relativa (0 = negro, 1 = blanco) de un color ARGB */
    fun luminance(argb: Int): Double {
        fun ch(v: Int): Double { val c = v / 255.0; return if (c <= 0.03928) c / 12.92 else Math.pow((c + 0.055) / 1.055, 2.4) }
        return 0.2126 * ch((argb shr 16) and 0xFF) + 0.7152 * ch((argb shr 8) and 0xFF) + 0.0722 * ch(argb and 0xFF)
    }

    private fun parse(hex: String?): Int? {
        val h = hex?.trim()?.removePrefix("#") ?: return null
        if (h.length != 6) return null
        return h.toLongOrNull(16)?.let { (0xFF000000 or it).toInt() }
    }

    private fun mix(argb: Int, to: Int, f: Double): Int {
        fun m(sh: Int) = ((((argb shr sh) and 0xFF) * (1 - f)) + (((to shr sh) and 0xFF) * f)).toInt().coerceIn(0, 255)
        return (0xFF shl 24) or (m(16) shl 16) or (m(8) shl 8) or m(0)
    }

    private fun ok(c: Int) = luminance(c) in 0.04..0.45

    /**
     * Color de fondo del equipo: el principal si se ve; si no (casi negro o casi blanco) el alternativo;
     * y si tampoco, el principal aclarado u oscurecido. Así Colo Colo no queda negro ni un equipo blanco
     * deja el marcador ilegible. null si ESPN no trae colores.
     */
    fun cardColor(color: String?, alt: String?): Int? {
        val main = parse(color); val second = parse(alt)
        if (main != null && ok(main)) return main
        if (second != null && ok(second)) return second
        val base = main ?: second ?: return null
        var c = base
        val toWhite = luminance(base) < 0.04
        repeat(20) { if (!ok(c)) c = mix(c, if (toWhite) 0xFFFFFFFF.toInt() else 0xFF000000.toInt(), 0.08) }
        return c
    }

    /** Color propio para un equipo sin colores conocidos: siempre el mismo para el mismo nombre, oscuro (el texto va en blanco) */
    fun nameColor(name: String): Int {
        val hue = Math.floorMod(name.trim().lowercase().hashCode() * 31, 360) / 60.0
        val v = 0.42; val c = v * 0.55; val m = v - c
        val x = c * (1 - kotlin.math.abs(hue % 2 - 1))
        val (r, g, b) = when (hue.toInt()) {
            0 -> Triple(c, x, 0.0); 1 -> Triple(x, c, 0.0); 2 -> Triple(0.0, c, x)
            3 -> Triple(0.0, x, c); 4 -> Triple(x, 0.0, c); else -> Triple(c, 0.0, x)
        }
        fun ch(q: Double) = ((q + m) * 255).toInt()
        return (0xFF shl 24) or (ch(r) shl 16) or (ch(g) shl 8) or ch(b)
    }

    /** "Colo Colo" → "CC", "Huachipato" → "HU" */
    fun initials(name: String): String {
        val w = name.trim().split(Regex("\\s+")).filter { it.isNotEmpty() && it.first().isLetterOrDigit() }
        return when {
            w.isEmpty() -> "?"
            w.size == 1 -> w[0].take(2).uppercase()
            else -> (w[0].take(1) + w[1].take(1)).uppercase()
        }
    }

    /** El partido de [games] con los mismos equipos que [title] y que empieza a ±3 h de [start] */
    private val halftimeRx = Regex("(?i)^(ht|halftime|half time|medio tiempo|entretiempo|descanso|mt)$")

    /** La línea bajo el marcador: «Finalizado», el minuto («56'») o «Entretiempo»; null si no ha empezado */
    fun statusLine(g: Leagues.Game, now: Long = System.currentTimeMillis()): String? {
        val d = g.detail.trim()
        return when {
            g.statusName == "STATUS_CANCELED" -> "Cancelado"
            g.statusName == "STATUS_POSTPONED" -> "Postergado"
            g.done -> if (g.statusName == "STATUS_FINAL_PEN") "Finalizado (penales)" else "Finalizado"
            !g.live -> null
            g.statusName == "STATUS_HALFTIME" || halftimeRx.matches(d) -> "Entretiempo"
            d.isEmpty() || d.equals("Scheduled", true) -> null
            else -> advance(d, g, now)
        }
    }

    private val minuteRx = Regex("^(\\d{1,3})'$")

    /** «57'» consultado hace 2 min → «59'»; no pasa del 45' en el primer tiempo ni del 90' en el segundo */
    private fun advance(d: String, g: Leagues.Game, now: Long): String {
        val m = minuteRx.find(d)?.groupValues?.get(1)?.toIntOrNull() ?: return d
        if (g.at <= 0L || now <= g.at) return d
        val cap = when (g.statusName) {
            "STATUS_FIRST_HALF" -> 45
            "STATUS_SECOND_HALF", "" -> 90
            else -> return d   // alargue, penales u otros: como vino
        }
        if (m >= cap) return d
        return "${minOf(cap, m + ((now - g.at) / 60_000L).toInt())}'"
    }

    fun find(games: List<Leagues.Game>, title: String, start: Long): Leagues.Game? =
        games.filter { kotlin.math.abs(it.start - start) <= 3 * 3_600_000L }
            .firstOrNull { g -> g.home.take(3).any { h -> g.away.take(3).any { a -> Agenda.sameTeams("$h vs $a", title) } } }
}
