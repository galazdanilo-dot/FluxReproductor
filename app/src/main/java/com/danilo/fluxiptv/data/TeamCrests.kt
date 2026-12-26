package com.danilo.fluxiptv.data

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Escudo y colores de equipos que el partido no trae (los que salen solo de la guía o de la página). La lista va
 * dentro de la app (assets/equipos.txt, hecha con tools/escudos.py): no se consulta nada, solo se baja la imagen.
 */
object TeamCrests {
    data class Team(val league: String, val logo: String, val color: String?, val alt: String?)

    class Index(lines: List<String>) {
        private val byName = HashMap<String, ArrayList<Team>>()

        init {
            for (l in lines) {
                val p = l.split(';')
                if (p.size < 5) continue
                val t = Team(p[0], p[1].replaceFirst("~", "https://a.espncdn.com/i/teamlogos/"), p[2].ifEmpty { null }, p[3].ifEmpty { null })
                p[4].split('|').mapTo(HashSet()) { key(it) }.forEach { k -> if (k.isNotEmpty()) byName.getOrPut(k) { ArrayList(1) }.add(t) }
            }
        }

        private fun find(names: List<String>): List<Team> = names.firstNotNullOfOrNull { byName[key(it)] }.orEmpty()
        private fun single(l: List<Team>): Team? = l.firstOrNull()?.takeIf { f -> l.all { it.logo == f.logo } }

        /**
         * Los dos equipos de un partido. Hay nombres repetidos (Everton de Chile y de Inglaterra): vale el de la liga
         * que comparten los dos; si no comparten ninguna y el nombre es de varios, no se adivina.
         */
        fun pair(home: List<String>, away: List<String>): Pair<Team?, Team?> {
            val h = find(home); val a = find(away)
            for (lg in h.mapTo(LinkedHashSet()) { it.league }) {
                val x = single(h.filter { it.league == lg }); val y = single(a.filter { it.league == lg })
                if (x != null && y != null) return x to y
            }
            return single(h) to single(a)
        }
    }

    private val drop = setOf("fc", "cf", "cd", "sc", "ac", "afc", "ud", "sd", "rc", "club", "femenino", "femenina", "fem", "women")
    private val inParens = Regex("\\([^)]*\\)")
    private val marks = Regex("\\p{M}+")
    private val other = Regex("[^a-z0-9]+")

    private fun key(name: String): String =
        java.text.Normalizer.normalize(name.replace(inParens, " "), java.text.Normalizer.Form.NFD).replace(marks, "").lowercase()
            .replace(other, " ").trim().split(' ').filter { it !in drop }.joinToString(" ")

    /** null mientras se lee la lista */
    var index by mutableStateOf<Index?>(null)
        private set

    suspend fun load(ctx: Context) {
        if (index != null) return
        val i = withContext(Dispatchers.IO) {
            runCatching { ctx.assets.open("equipos.txt").bufferedReader().useLines { Index(it.toList()) } }.getOrNull()
        }
        if (index == null) index = i
    }
}
