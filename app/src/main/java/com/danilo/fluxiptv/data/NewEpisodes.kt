package com.danilo.fluxiptv.data

import android.content.Context
import androidx.compose.runtime.mutableStateMapOf
import org.json.JSONObject

/**
 * Episodios que una serie que sigues sumó en la lista. Se guarda hasta qué episodio conocías; los de después son
 * nuevos hasta que abres la ficha. Es por perfil y por aparato.
 */
object NewEpisodes {
    /** [seen] = el último episodio que ya conocías (ver [code]); [fresh] = cuántos hay después; [at] = cuándo se miró */
    data class State(val seen: Int, val top: Int, val fresh: Int, val at: Long)

    /** T2 E5 → 20005: se compara temporada y número a la vez */
    fun code(season: Int, number: Int) = season * 10_000 + number

    /**
     * Lo guardado con los episodios que hay ahora. La primera vez solo se anota (si no, todos serían nuevos). Uno
     * antiguo que faltaba no es nuevo; si la lista contesta vacía, no cambia nada.
     */
    fun update(prev: State?, codes: List<Int>, now: Long): State? {
        val top = codes.maxOrNull() ?: return prev?.copy(at = now)
        val seen = prev?.seen ?: top
        return State(seen, top, codes.distinct().count { it > seen }, now)
    }

    fun opened(codes: List<Int>, prev: State?, now: Long): State? =
        maxOf(codes.maxOrNull() ?: 0, prev?.seen ?: 0).takeIf { it > 0 }?.let { State(it, it, 0, now) }

    /** «2 nuevos» en los pósters: "lista:serie" → cuántos (del perfil en uso) */
    val badges = mutableStateMapOf<String, Int>()

    private fun sp(ctx: Context) = ctx.getSharedPreferences("new_episodes", Context.MODE_PRIVATE)
    private fun key(prof: Long, pid: Long, sid: String) = "$prof|$pid:$sid"

    fun get(ctx: Context, prof: Long, pid: Long, sid: String): State? {
        val j = sp(ctx).getString(key(prof, pid, sid), null) ?: return null
        return try { JSONObject(j).let { State(it.getInt("s"), it.getInt("t"), it.getInt("n"), it.getLong("at")) } } catch (_: Exception) { null }
    }

    fun put(ctx: Context, prof: Long, pid: Long, sid: String, s: State) = sp(ctx).edit()
        .putString(key(prof, pid, sid), JSONObject().put("s", s.seen).put("t", s.top).put("n", s.fresh).put("at", s.at).toString()).apply()

    /** Prueba desde el computador: marca como nuevos los 2 últimos episodios de una serie (se ve al volver a abrir la app) */
    fun simulate(ctx: Context, prof: Long) {
        val k = sp(ctx).all.keys.filter { it.startsWith("$prof|") }.sorted().firstOrNull() ?: return
        val (pid, sid) = k.substringAfter('|').split(':', limit = 2)
        val s = get(ctx, prof, pid.toLong(), sid) ?: return
        put(ctx, prof, pid.toLong(), sid, s.copy(seen = s.top - 2, fresh = 2))
        android.util.Log.i("FluxHome", "episodios nuevos simulados en $pid:$sid (T${s.top / 10_000} E${s.top % 10_000})")
    }

    /** Quita las que ya no sigues (las abiertas hace poco se quedan: puede que la estés empezando) */
    fun prune(ctx: Context, prof: Long, followed: Set<String>, now: Long) {
        val e = sp(ctx).edit()
        for ((k, v) in sp(ctx).all) {
            if (!k.startsWith("$prof|") || k.substringAfter('|') in followed) continue
            val at = runCatching { JSONObject(v as String).getLong("at") }.getOrDefault(0L)
            if (now - at > 7 * 86_400_000L) e.remove(k)
        }
        e.apply()
    }
}
