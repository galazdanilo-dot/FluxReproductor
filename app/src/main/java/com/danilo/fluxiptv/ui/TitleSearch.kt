package com.danilo.fluxiptv.ui

import java.text.Normalizer

/**
 * Buscar títulos en memoria, sobre los nombres limpios ([matchKey]) que ya se guardan para cruzar las listas. Antes cada
 * letra recorría todos los títulos de todas las listas en la base de datos (26/12/2026: varios segundos en la Mi Box).
 */
object TitleSearch {
    private val yearRx = Regex("\\b((?:19|20)\\d{2})\\s*\\)?$")

    /** Lo que se escribió, como nombre limpio, y el año si lo trae: «Moana 2016» → («moana», 2016) */
    fun query(q: String): Pair<String, Int?> {
        val k = matchKey(q)
        return k to (if (k.isEmpty()) null else yearRx.find(q.trim())?.groupValues?.get(1)?.toInt())
    }

    /** 0 igual, 1 empieza así, 2 una palabra empieza así, 3 lo contiene, 4 están todas las palabras; -1 no calza */
    internal fun rank(key: String, q: String, words: List<String>): Int {
        val i = key.indexOf(q)
        if (i == 0) return if (key.length == q.length) 0 else 1
        if (i > 0) return if (key[i - 1] == ' ' || key.contains(" $q")) 2 else 3
        if (words.size < 2) return -1
        return if (words.all { w -> key.startsWith(w) || key.contains(" $w") }) 4 else -1
    }

    /** Los nombres que calzan, el mejor primero (a igual calce, el más corto) */
    fun pick(keys: Collection<String>, raw: String, max: Int): List<String> {
        val q = query(raw).first
        if (q.isEmpty()) return emptyList()
        val words = q.split(' ')
        val hits = ArrayList<Pair<Int, String>>()
        for (k in keys) { val r = rank(k, q, words); if (r >= 0) hits += r to k }
        return hits.sortedWith(compareBy({ it.first }, { it.second.length }, { it.second })).take(max).map { it.second }
    }

    private val marks = Regex("\\p{M}+")
    private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(marks, "").lowercase()

    /** Canales: el texto en cualquier parte del nombre, sin importar tildes */
    fun channelMatches(name: String, q: String): Boolean =
        name.contains(q, ignoreCase = true) || fold(name).contains(fold(q))
}
