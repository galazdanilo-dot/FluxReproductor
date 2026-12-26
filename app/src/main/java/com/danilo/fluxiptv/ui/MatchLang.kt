package com.danilo.fluxiptv.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.danilo.fluxiptv.data.Agenda
import com.danilo.fluxiptv.data.ChannelLang
import com.danilo.fluxiptv.data.ProgramHit

/** El idioma en que prefieres los partidos: se elige en la ficha y vale también para las tarjetas de Inicio y Deportes */
object MatchLang {
    /** null = todos */
    var current by mutableStateOf<ChannelLang?>(null)

    // idioma de los canales ya vistos (lista + canal): sale de su categoría, que el resultado de la búsqueda no trae
    private val known = java.util.concurrent.ConcurrentHashMap<Pair<Long, String>, ChannelLang>()

    fun load(ctx: Context) { current = sp(ctx).getString("lang", null)?.let { s -> ChannelLang.entries.firstOrNull { it.name == s } } }
    fun choose(ctx: Context, l: ChannelLang?) { current = l; sp(ctx).edit().putString("lang", l?.name).apply() }
    private fun sp(ctx: Context) = ctx.getSharedPreferences("match_lang", Context.MODE_PRIVATE)

    fun learn(langs: Map<Pair<Long, String>, ChannelLang>) { if (known.size > 20_000) known.clear(); known.putAll(langs) }
    fun of(h: ProgramHit): ChannelLang? = known[h.program.playlistId to h.sStreamId] ?: ChannelLang.of(h.sName, "")

    /** Los canales en tu idioma (y el que elegiste a mano); si el partido no tiene ninguno, todos */
    fun prefer(hits: List<ProgramHit>): List<ProgramHit> {
        val l = current ?: return hits
        return hits.filter { it.program.channelEpgId == Agenda.PICK_EPG || of(it) == l }.ifEmpty { hits }
    }
}

/** El canal en la tarjeta: si no es en español, se dice («ESPN HD · Portugués») */
internal fun cardChannel(h: ProgramHit): String =
    MatchLang.of(h)?.takeIf { it != ChannelLang.ES }?.let { "${h.sName} · ${it.label}" } ?: h.sName
