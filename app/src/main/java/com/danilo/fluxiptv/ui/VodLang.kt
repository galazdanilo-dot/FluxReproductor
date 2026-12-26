package com.danilo.fluxiptv.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue

/** El idioma en que prefieres películas y series: se elige en la ficha y Flux propone primero esa versión */
enum class VodLang(val label: String) {
    LAT("Latino"), CAST("Castellano"), SUB("Subtitulada");

    companion object {
        /** null = todos */
        var current by mutableStateOf<VodLang?>(null)
            private set

        private fun sp(ctx: Context) = ctx.getSharedPreferences("vod_lang", Context.MODE_PRIVATE)
        fun load(ctx: Context) { current = sp(ctx).getString("lang", null)?.let { s -> entries.firstOrNull { it.name == s } } }
        fun choose(ctx: Context, l: VodLang?) { current = l; sp(ctx).edit().putString("lang", l?.name).apply() }

        private val catWords = mapOf("LATINO" to LAT, "LATINAS" to LAT, "LATINOS" to LAT, "LATINA" to LAT, "LATAM" to LAT, "LAT" to LAT,
            "CASTELLANO" to CAST, "CASTELLANAS" to CAST, "CAST" to CAST,
            "SUBTITULADA" to SUB, "SUBTITULADAS" to SUB, "SUBTITULADO" to SUB, "SUBTITULADOS" to SUB, "SUB" to SUB, "SUBS" to SUB, "VOSE" to SUB)
        private val split = Regex("[^\\p{L}]+")

        /** Lo que dice la categoría («PELICULAS SUBTITULADAS»); si nombra varios idiomas no se sabe cuál es */
        fun ofCategory(name: String): String? =
            name.uppercase().split(split).mapNotNull { catWords[it] }.distinct().singleOrNull()?.label

        /** Qué tan bien calza una versión con [want]: 0 = es esa, 1 = dual, 2 = no se sabe, 3 = es otro idioma */
        fun rank(tags: List<String>, want: VodLang?): Int = when {
            want == null -> 0
            want.label in tags -> 0
            "Dual" in tags && want != SUB -> 1
            tags.isEmpty() -> 2
            else -> 3
        }
    }
}
