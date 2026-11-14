package com.danilo.fluxiptv.data

/**
 * Expresiones regulares compiladas UNA vez.
 *
 * En Android cada Regex usa memoria nativa (ICU) que solo se libera cuando pasa el recolector. Crearlas
 * dentro de funciones que corren por cada canal (limpiar nombres, agenda, «Tu equipo»…) llenaba ~1 GB
 * en segundos al cargar una lista grande y el sistema cerraba la app (Mi Box y TCL, 14/11).
 * Regla: nunca escribir Regex(...) dentro de una función que se llame por cada canal o programa.
 */
object Rx {
    val spaces = Regex("\\s+")
    val vowels = Regex("[aeiou]")
    val q4k = Regex("\\b(4K|UHD|2160P?)\\b")
    val q1080 = Regex("\\b(1080P?|FHD|FULL ?HD)\\b")
    val q720 = Regex("\\b(720P?|HD)\\b")
    val qSd = Regex("\\b(480P?|SD|CAM|TS)\\b")
    val countryPrefix = Regex("^\\s*[A-Za-z]{2}\\s*[:·|\\-]\\s*")
    val notLetterNumSpace = Regex("[^\\p{L}\\p{N} ]")
    val categoryAdorn = Regex("^[\\s→←»«▶◀►◄•·|*~\\-=>]+|[\\s→←»«▶◀►◄•·|*~\\-=<]+$")
    val channelAdorn = Regex("^[^\\p{L}\\p{N}]+|[^\\p{L}\\p{N})\\]]+$")
    val versionSplit = Regex("[^A-Z0-9Ⓢʰᵈ]+")
    val marks = Regex("\\p{M}+")
    val notAz09 = Regex("[^a-z0-9]+")
    val brackets = Regex("\\[.*?]|\\(.*?\\)")
    val releaseTags = Regex("(?i)\\b(LAT|SUB|ESP|CAST|DUAL|4K|FHD|HD|SD|1080p|720p|HDR|MULTI)\\b")
    val langPrefix = Regex("^[A-Z]{2,3}\\s*[|:-]\\s*")
    val yearParen = Regex("\\((\\d{4})\\)")
    val episode = Regex("(?i)\\b[ST](\\d{1,2})\\s*E(\\d{1,3})\\b|\\b(\\d{1,2})x(\\d{1,3})\\b")
    val leadPunct = Regex("^[|:·-]+\\s*")
    val brackets2 = Regex("\\(.*?\\)|\\[.*?]")
    val liveTags = Regex("(?i)en vivo|live|hd|fhd|4k|:")
    val notAzEs = Regex("[^a-z0-9áéíóúñü]+")
}
