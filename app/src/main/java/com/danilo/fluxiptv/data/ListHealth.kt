package com.danilo.fluxiptv.data

import android.content.Context

/** Cómo anda cada lista: lo que pasó al ver cosas esta semana y lo que mide «Salud de tus listas» */
object ListHealth {
    private const val WEEK = 7 * 86_400_000L
    private const val KEEP = 80

    private fun sp(ctx: Context) = ctx.getSharedPreferences("list_health", Context.MODE_PRIVATE)

    /** Se abrió algo de esa lista: ¿anduvo? */
    fun note(ctx: Context, pid: Long, ok: Boolean, now: Long = System.currentTimeMillis()) {
        val s = sp(ctx)
        s.edit().putString("$pid", add(s.getString("$pid", null), ok, now)).apply()
    }

    fun week(ctx: Context, pid: Long, now: Long = System.currentTimeMillis()): Pair<Int, Int> = count(sp(ctx).getString("$pid", null), now)

    internal fun add(old: String?, ok: Boolean, now: Long): String =
        (old.orEmpty().split(',').filter { it.isNotEmpty() } + "${now / 1000}:${if (ok) 1 else 0}").takeLast(KEEP).joinToString(",")

    /** (veces que se abrió algo, veces que falló) en los últimos 7 días */
    internal fun count(raw: String?, now: Long): Pair<Int, Int> {
        val l = raw.orEmpty().split(',').mapNotNull { e -> e.split(':').takeIf { it.size == 2 }?.let { (it[0].toLongOrNull() ?: return@mapNotNull null) * 1000 to it[1] } }
            .filter { now - it.first in 0..WEEK }
        return l.size to l.count { it.second == "0" }
    }

    /** Lo que pide esa película para verse sin cortes (Mbps); null si no se sabe cuánto dura o pesa */
    fun need(bytes: Long, minutes: Int?): Double? = if (bytes <= 0 || minutes == null || minutes < 5) null else bytes * 8 / 1e6 / (minutes * 60)

    /** Si no se sabe cuánto pide la película: lo de una en HD */
    private const val USUAL_NEED = 3.0

    /** null en [live] o [movie] = no se probó ([busy]: la cuenta estaba en uso; o la lista no tiene) */
    data class Check(
        val answered: Boolean, val ms: Long?, val accountError: String?, val expires: Long?,
        val busy: Boolean, val live: Test?, val movie: Test?, val opened: Int, val failed: Int,
        /** tu internet en ese momento: si anda bajo, la velocidad de la película no es culpa de la lista */
        val net: Double? = null,
    )

    /** [ok] = llegó video; [startMs] = cuánto tardó en empezar; [mbps] = velocidad de bajada y [need] = la que pide (solo películas) */
    data class Test(val ok: Boolean, val startMs: Long = 0, val mbps: Double = 0.0, val need: Double? = null)

    /** UNTESTED = responde, pero no se pudo probar el video: no se dice que anda bien */
    enum class Level { GOOD, UNTESTED, FAIR, BAD }

    /** [advice]: si conviene renovarla, solo cuando vence pronto */
    data class Verdict(val level: Level, val title: String, val notes: List<String>, val advice: String?, val daysLeft: Int?)

    fun daysLeft(expires: Long?, now: Long): Int? =
        expires?.takeIf { it > 0 }?.let { Math.floorDiv(it * 1000 - now, 86_400_000L).toInt() }

    fun verdict(c: Check, now: Long): Verdict {
        val days = daysLeft(c.expires, now)
        val expired = days != null && days < 0
        val noVideo = listOfNotNull(c.live, c.movie).let { l -> l.isNotEmpty() && l.none { it.ok } }
        val often = c.failed >= 3 && c.failed * 3 >= c.opened
        val slowNotes = buildList {
            if ((c.ms ?: 0) > 2_500) add("El servidor tarda en responder")
            if ((c.live?.takeIf { it.ok }?.startMs ?: 0) > 4_000) add("Los canales tardan en partir")
            c.movie?.takeIf { it.ok }?.let {
                if (it.startMs > 4_000) add("Las películas tardan en partir")
                if (it.mbps < (it.need ?: USUAL_NEED) * 1.1 && c.net != null && c.net > it.mbps * 2) add("Las películas bajan lento: pueden cortarse")
            }
        }
        val slow = slowNotes.isNotEmpty()
        val notes = buildList {
            if (c.live?.ok == false) add("Los canales de prueba no cargaron")
            if (c.movie?.ok == false) add("Las películas de prueba no cargaron")
            if (often) add("Falló ${c.failed} de las ${c.opened} veces que la usaste esta semana")
            addAll(slowNotes)
            if (c.busy) add("Todas sus conexiones están en uso: pruébala cuando nadie la esté viendo")
        }
        val partial = c.live?.ok == false || c.movie?.ok == false
        val (level, title) = when {
            expired -> Level.BAD to "Vencida"
            c.accountError != null -> Level.BAD to c.accountError
            !c.answered -> Level.BAD to "El servidor no responde"
            noVideo -> Level.BAD to "Responde, pero no entrega video"
            partial || often -> Level.FAIR to "Con fallas"
            slow -> Level.FAIR to "Lenta"
            c.live == null && c.movie == null -> Level.UNTESTED to "Responde, falta probar el video"
            else -> Level.GOOD to "Funciona bien"
        }
        val advice = if (days == null || days > 30) null else when (level) {
            Level.GOOD -> "Anda bien: vale la pena renovarla"
            Level.UNTESTED -> "Pruébala antes de renovarla"
            Level.FAIR -> "Tiene problemas: revísala otra vez antes de renovarla"
            Level.BAD -> if (expired) null else "Hoy no funciona: no la renueves sin hablar con tu proveedor"
        }
        return Verdict(level, title, notes, advice, days)
    }

    /** La mejor primero: la que anda bien, falla menos y es más rápida */
    fun <T> ranked(l: List<Triple<T, Check, Verdict>>): List<Triple<T, Check, Verdict>> =
        l.sortedWith(compareBy({ it.third.level.ordinal }, { if (it.second.opened == 0) 0.0 else it.second.failed.toDouble() / it.second.opened },
            { -(it.second.movie?.mbps ?: 0.0) }, { it.second.ms ?: Long.MAX_VALUE }))

    fun expiryText(days: Int): String = when {
        days < 0 -> "Venció"
        days == 0 -> "Vence hoy"
        days == 1 -> "Vence mañana"
        else -> "Vence en $days días"
    }
}
