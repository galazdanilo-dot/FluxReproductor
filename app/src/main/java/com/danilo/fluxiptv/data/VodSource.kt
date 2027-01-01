package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow

/**
 * De qué lista salen Películas y Series cuando la lista en uso no trae (un portal MAC es solo TV en vivo): la que
 * elegiste o, si no elegiste, la que mejor anda.
 */
object VodSource {
    /** [count] = títulos de ese tipo; [failing] = falló seguido esta semana (ver [ListHealth]) */
    data class Option(val id: Long, val xtream: Boolean, val count: Int, val failing: Boolean)

    /** «película o serie» → lista elegida a mano; 0 o nada = automática */
    val chosen = MutableStateFlow<Map<String, Long>>(emptyMap())

    private fun sp(ctx: Context) = ctx.getSharedPreferences("vod_source", Context.MODE_PRIVATE)
    fun load(ctx: Context) { chosen.value = listOf(Kind.MOVIE, Kind.SERIES).associateWith { sp(ctx).getLong(it, 0L) } }
    fun choose(ctx: Context, kind: String, id: Long) { sp(ctx).edit().putLong(kind, id).apply(); chosen.value = chosen.value + (kind to id) }

    /** ¿La lista en uso de verdad no trae? Una que todavía no se ha cargado nunca no cuenta: ya vendrán */
    fun lacks(type: String, lastUpdated: Long, count: Int): Boolean = count == 0 && (type == PlaylistType.STALKER || lastUpdated > 0)

    /** La lista que se usa; null = ninguna trae. Las Xtream van primero: traen ficha y se actualizan mejor */
    fun pick(options: List<Option>, chosen: Long?): Long? {
        val have = options.filter { it.count > 0 }
        return (have.firstOrNull { it.id == chosen } ?: have.maxWithOrNull(compareBy({ !it.failing }, { it.xtream }, { it.count })))?.id
    }
}
