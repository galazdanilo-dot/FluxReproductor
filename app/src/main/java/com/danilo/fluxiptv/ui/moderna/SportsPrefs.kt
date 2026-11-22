package com.danilo.fluxiptv.ui.moderna

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.danilo.fluxiptv.data.Leagues

/** Orden y ligas ocultas de Deportes (se guardan en el equipo; las dos pantallas leen lo mismo) */
object SportsPrefs {
    /** Orden por defecto: el de las ligas fijas (Chile primero) */
    val defaultOrder: List<String> = Leagues.fixed.flatMap { l -> Leagues.uidToId.filterValues { it == l.id }.keys }.distinct()

    var order by mutableStateOf(defaultOrder)
        private set
    var hidden by mutableStateOf(emptySet<String>())
        private set
    var onlyMine by mutableStateOf(false)
        private set
    private var loaded = false

    private fun sp(ctx: Context) = ctx.getSharedPreferences("sports", Context.MODE_PRIVATE)

    fun load(ctx: Context) {
        if (loaded) return
        loaded = true
        val p = sp(ctx)
        val saved = p.getString("order", null)?.split(',')?.filter { it.isNotBlank() }
        // las ligas fijas nuevas (que no estaban al guardar) van al final
        if (saved != null) order = saved + defaultOrder.filter { it !in saved }
        hidden = p.getString("hidden", "")!!.split(',').filter { it.isNotBlank() }.toSet()
        onlyMine = p.getBoolean("onlyMine", false)
    }

    fun setOrder(ctx: Context, o: List<String>) { order = o; sp(ctx).edit().putString("order", o.joinToString(",")).apply() }
    fun toggleHidden(ctx: Context, key: String) {
        hidden = if (key in hidden) hidden - key else hidden + key
        sp(ctx).edit().putString("hidden", hidden.joinToString(",")).apply()
    }
    fun setOnlyMine(ctx: Context, v: Boolean) { onlyMine = v; sp(ctx).edit().putBoolean("onlyMine", v).apply() }
}
