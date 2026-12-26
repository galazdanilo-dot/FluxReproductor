package com.danilo.fluxiptv.data

import java.util.Calendar
import java.util.TimeZone

/**
 * Lee la hora y el partido del nombre de un canal-evento. Formatos vistos en las listas (14/12/2026):
 * «3:40 p. m. || Crystal Palace vs. Manchester United», «12/13 Soccer 7:30am Bochum vs Heidenheim = FOX SPORTS 2»,
 * «EPL 09ⓧ: Crystal Palace vs. Manchester United | Sunday, 13 December 2026 19:00», «(01) ⏰ 21:00 • A x B •»,
 * «08:00 SERIE A Inter vs Torino», «13/12 18:00 CDMX. LMP. A @ B».
 */
object EventName {
    /** [zoned]: el nombre dice su zona («20:00 CL», «18:00 CDMX»), así que la hora no se corrige */
    data class Parsed(val start: Long, val title: String, val zoned: Boolean = false, val dated: Boolean = true)

    private const val AMPM = """(?:\s*([ap])\.?\s*m\.?(?![a-zA-ZÀ-ÿ]))?"""
    private const val TIME = """(?<![\d:/.])(\d{1,2})[h:](\d{2})(?![\d:])$AMPM"""
    private const val DATE = """(?<![\d/.])(\d{1,2})[/.](\d{1,2})(?:[/.](\d{2,4}))?(?![\d/])"""
    private val months = listOf("january", "february", "march", "april", "may", "june", "july", "august",
        "september", "october", "november", "december")

    // fecha y hora juntas, en cualquier orden; entre la fecha y la hora puede ir el deporte («12/13 Soccer 7:30am»)
    private val dateTimeRx = Regex("(?i)$DATE\\s*[-|,·]?\\s*(?:[A-Za-z]{2,12}\\s+)?$TIME")
    private val timeDateRx = Regex("(?i)$TIME\\s*[-|,·]?\\s*$DATE")
    // «Sunday, 13 December 2026 19:00»
    private val longDateRx = Regex("(?i)(?:(?:mon|tues|wednes|thurs|fri|satur|sun)day,?\\s+)?(\\d{1,2})\\s+(" +
        months.joinToString("|") + ")\\s+(\\d{4})\\s+$TIME")
    private val timeRx = Regex("(?i)$TIME")
    // la zona escrita justo después de la hora («20:00 CL», «18:00 CDMX.», «7:00 PM ET»)
    private val tagRx = Regex("^\\s*(ET|EST|EDT|PT|PST|PDT|CET|CEST|UK|GMT|BST|UTC|CDMX|CL)\\b")
    // en cualquier parte del nombre (como antes): «CL» no, que también es el país al comienzo («CL | VIA X»)
    private val anyTagRx = Regex("\\b(ET|EST|EDT|PT|PST|PDT|CET|CEST|UK|GMT|BST|UTC|CDMX)\\b")
    private val zones = mapOf(
        "ET" to "America/New_York", "EST" to "America/New_York", "EDT" to "America/New_York",
        "PT" to "America/Los_Angeles", "PST" to "America/Los_Angeles", "PDT" to "America/Los_Angeles",
        "CET" to "Europe/Madrid", "CEST" to "Europe/Madrid", "UK" to "Europe/London", "GMT" to "Europe/London",
        "BST" to "Europe/London", "UTC" to "UTC", "CDMX" to "America/Mexico_City", "CL" to "America/Santiago",
    )
    // nombres con fecha escrita en palabras («Thu Oct 26th 7:00 PM ET»): la hora sola no basta, es un canal viejo
    private val wordDateRx = Regex("(?i)\\b(jan|feb|mar|apr|jun|jul|aug|sep|sept|oct|nov|dec|mon|tue|wed|thu|fri|sat|sun)\\b")

    private val vsRx = Regex("(?i)\\s(vs\\.?|v|x|@)\\s")
    private val vsTokenRx = Regex("(?i)^(vs\\.?|v|x|@)$")
    private fun hasVs(t: String) = vsRx.containsMatchIn(" $t ")

    private val segRx = Regex("\\|\\||[|º◘•=·]")
    private val dashRx = Regex("\\s[-–]\\s")
    private val bracketRx = Regex("\\[[^\\]]*]|\\([^)]*\\)")
    private val seasonRx = Regex("\\b\\d{4}/\\d{2,4}\\b")
    private val colonPrefixRx = Regex("^[^:]{1,30}:\\s+")
    private val sportRx = Regex("(?i)^(soccer|football|basketball|baseball|hockey|tennis|boxing|f[uú]tbol)\\s+")
    private val lastLetterRx = Regex("\\s+\\p{Lu}$")
    private val compWordRx = Regex("(?i)(serie|liga|ligue|league|leag|bundesliga|eredivisie|copa|cup|premier|super|torneo)")
    private val clubTags = setOf("FC", "CF", "AC", "SC", "CD", "CA", "AFC", "RC", "UD", "SD", "AS", "SS", "US", "PSV", "AZ", "SV")
    private val spacesRx = Regex("\\s+")

    // «12:00 - Everton - Sunderland (TNT MX)»: hora, dos equipos separados por guion y, si acaso, el canal
    private val dashedRx = Regex("(?i)^(\\W*(?:$DATE\\s*[-|,·]?\\s*)?$TIME)\\s*[-|·]?\\s+([^-–|]*[^-–|\\s])\\s+[-–]\\s+([^-–|(]*[^-–|(\\s])(\\s*[(|].*)?$")

    /**
     * El nombre con «vs» en vez del guion, o null si no tiene esa forma. Solo para buscar un partido conocido: suelto,
     * «20:00 | AEW Collision - Holiday Bash» también la tiene y no es un partido.
     */
    fun dashed(name: String): String? {
        // barato primero: son miles de nombres por lista y casi ninguno la tiene
        if ((!name.contains(" - ") && !name.contains(" – ")) || name.none { it.isDigit() } || hasVs(name)) return null
        val g = dashedRx.find(name.replace('\u00A0', ' '))?.groupValues ?: return null
        val n = g.size
        return "${g[1].trim()} | ${g[n - 3].trim()} vs ${g[n - 2].trim()}${g[n - 1]}"
    }

    fun parse(name: String, now: Long, listZone: String = ""): Parsed? {
        val n = name.replace('\u00A0', ' ')
        val long = longDateRx.find(n)
        val dt1 = if (long == null) dateTimeRx.find(n) else null
        val dt2 = if (long == null && dt1 == null) timeDateRx.find(n) else null
        val time = if (long == null && dt1 == null && dt2 == null && !wordDateRx.containsMatchIn(n)) timeRx.find(n) else null
        val m = long ?: dt1 ?: dt2 ?: time ?: return null
        val g = m.groupValues

        // hora, minuto, am/pm y fecha (si hay) según qué expresión calzó
        var day: Int? = null; var month: Int? = null; var year: Int? = null
        val h: Int; val mi: Int; val ap: String
        var formatZone: String? = null
        if (long != null) {
            day = g[1].toInt(); month = months.indexOf(g[2].lowercase()) + 1; year = g[3].toInt()
            h = g[4].toInt(); mi = g[5].toInt(); ap = g[6]
            formatZone = "Europe/London"
        } else if (dt1 != null || dt2 != null) {
            val a: Int; val b: Int
            if (dt1 != null) { a = g[1].toInt(); b = g[2].toInt(); year = yearOf(g[3]); h = g[4].toInt(); mi = g[5].toInt(); ap = g[6] }
            else { h = g[1].toInt(); mi = g[2].toInt(); ap = g[3]; a = g[4].toInt(); b = g[5].toInt(); year = yearOf(g[6]) }
            // mes/día («12/13»): si el segundo número no puede ser mes, o con reloj de 12 h (estilo EE.UU.)
            val us = b > 12 || (ap.isNotEmpty() && a <= 12)
            if (us) { month = a; day = b; formatZone = "America/New_York" } else { day = a; month = b }
        } else { h = g[1].toInt(); mi = g[2].toInt(); ap = g[3] }
        val hour = when {
            ap.equals("p", true) && h in 1..11 -> h + 12
            ap.equals("a", true) && h == 12 -> 0
            else -> h
        }
        if (hour > 23 || mi > 59 || (month != null && month !in 1..12) || (day != null && day !in 1..31)) return null

        // la zona escrita tras la hora (o en el nombre), la de la lista, la del formato o la de la app
        val after = n.substring(m.range.last + 1)
        val tag = tagRx.find(after)
        val tagZone = tag?.groupValues?.get(1)?.let { zones[it] } ?: anyTagRx.find(n)?.value?.let { zones[it] }
        val zone = TimeZone.getTimeZone(tagZone ?: listZone.ifBlank { null } ?: formatZone ?: TimeZone.getDefault().id)

        val start = if (day == null) nearestDay(now, zone, hour, mi) else dated(now, zone, year, month!!, day, hour, mi)

        // el título: el lado de la hora que tiene el partido, sin adornos
        val before = n.substring(0, m.range.first)
        val rest = (if (tag != null) after.substring(tag.range.last + 1) else after).replace(anyTagRx, " ")
        val raw = when {
            hasVs(rest) && !hasVs(before) -> rest
            hasVs(before) && !hasVs(rest) -> before
            else -> "$before $rest"
        }
        val title = clean(raw)
        if (title.length < 3) return null
        if (day == null && !hasVs(title)) return null
        return Parsed(start, title, zoned = tagZone != null, dated = day != null)
    }

    /**
     * El nombre del canal con la hora de la app en vez de la que escribió la lista: «14/12 18:00 | U. Católica vs
     * Everton» → «14/12 20:00 | U. Católica vs Everton» ([start] = la hora corregida o la del partido). La zona
     * escrita tras la hora se va («18:00 ET · Chile» → «20:00 · Chile»). null si el nombre no es de un evento.
     */
    fun relabel(name: String, start: Long): String? {
        val n = name.replace('\u00A0', ' ')
        val p = parse(n, start) ?: return null
        val m = longDateRx.find(n) ?: dateTimeRx.find(n) ?: timeDateRx.find(n) ?: timeRx.find(n) ?: return null
        val tag = tagRx.find(n.substring(m.range.last + 1))
        val end = if (tag != null) m.range.last + 1 + tag.range.last else m.range.last
        val fmt = java.text.SimpleDateFormat(if (p.dated) "dd/MM HH:mm" else "HH:mm", java.util.Locale.US)
        return n.replaceRange(m.range.first, end + 1, fmt.format(java.util.Date(start)))
    }

    private fun yearOf(s: String): Int? = s.toIntOrNull()?.let { if (it < 100) 2000 + it else it }

    private fun nearestDay(now: Long, zone: TimeZone, hour: Int, min: Int): Long {
        val c = Calendar.getInstance(zone).apply {
            timeInMillis = now; set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, min); set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
        }
        return (-1..1).map { d -> (c.clone() as Calendar).apply { add(Calendar.DAY_OF_YEAR, d) }.timeInMillis }
            .minBy { kotlin.math.abs(it - now) }
    }

    private fun dated(now: Long, zone: TimeZone, year: Int?, month: Int, day: Int, hour: Int, min: Int): Long {
        val c = Calendar.getInstance(zone).apply { timeInMillis = now }
        c.set(year ?: c.get(Calendar.YEAR), month - 1, day, hour, min, 0)
        c.set(Calendar.MILLISECOND, 0)
        // sin año: el más cercano a hoy (un "02/01" visto en diciembre es de enero próximo)
        if (year == null) {
            if (c.timeInMillis < now - 180L * 86_400_000L) c.add(Calendar.YEAR, 1)
            else if (c.timeInMillis > now + 180L * 86_400_000L) c.add(Calendar.YEAR, -1)
        }
        return c.timeInMillis
    }

    /** Deja solo el partido: «• Atlanta Hawks x Los Angeles Lakers •» → «Atlanta Hawks x Los Angeles Lakers» */
    internal fun clean(raw: String): String {
        // los tramos («◘», «•», «||»…) se separan antes de borrar símbolos: «◘» también es un símbolo
        val segs = raw.split(segRx)
        // ⓧ, ⏰, emojis y letras voladas («ᴵᵀᴬᴸᴵ») fuera
        fun strip(x: String) = buildString {
            for (ch in x) {
                val type = Character.getType(ch)
                if (type == Character.OTHER_SYMBOL.toInt() || type == Character.MODIFIER_LETTER.toInt() ||
                    type == Character.SURROGATE.toInt() || ch in '\uFE00'..'\uFE0F') append(' ') else append(ch)
            }
        }
        val vsSeg = segs.firstOrNull { hasVs(it) }
        var t = strip(vsSeg ?: raw)
        if (vsSeg != null) {
            // «Holanda - Eredivisie de Países Bajos - 2026/2027 FC Groningen vs Feyenoord»: el tramo del partido
            val parts = t.split(dashRx)
            if (parts.size > 1) parts.firstOrNull { hasVs(it) }?.let { t = it }
            t = t.replace(bracketRx, " ").replace(seasonRx, " ").replace(spacesRx, " ").trim()
            colonPrefixRx.find(t)?.let { p -> if (!hasVs(p.value) && hasVs(t.substring(p.range.last + 1))) t = t.substring(p.range.last + 1) }
            t = t.replace(sportRx, "")
            // «76ers vs Bucks P»: la letra suelta al final sobra; en «A vs B» es el equipo
            if (t.split(vsRx).lastOrNull()?.trim()?.contains(' ') == true) t = t.replace(lastLetterRx, "")
            t = dropCompetition(t)
        }
        return t.replace(spacesRx, " ").trim(' ', '|', '-', '–', ':', '·', ',', '/', '.', '*').replace(Rx.leadPunct, "")
    }

    /** «SERIE A Inter vs Torino» → «Inter vs Torino»; «LIGA MX. AMERICA VS TOLUCA» y «COPA DEL REY. FC Cartagena» quedan */
    private fun dropCompetition(t: String): String {
        val tokens = t.split(' ').filter { it.isNotEmpty() }
        var i = 0
        while (i < tokens.size && tokens[i].none { it.isLowerCase() } && !tokens[i].endsWith('.') && !vsTokenRx.matches(tokens[i])) i++
        if (i == 0 || i >= tokens.size || tokens[i].none { it.isLowerCase() }) return t
        var j = i
        if (tokens[j - 1] in clubTags) j--
        if (j == 0) return t
        if (!compWordRx.containsMatchIn(tokens.subList(0, j).joinToString(" "))) return t
        return tokens.subList(j, tokens.size).joinToString(" ")
    }
}
