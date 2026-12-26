package com.danilo.fluxiptv.data

import com.danilo.fluxiptv.player.CrossList
import java.text.Normalizer

/**
 * Guía pública de internet (epgshare01, un archivo por país) para los canales que ninguna lista trae con guía. Aquí solo
 * está el cruce de nombres, que se prueba aparte; la descarga la hace Repository. Comprobada el 26/12/2026 contra lo que
 * estaba al aire: «T13 finde» en Canal 13 y Aston Villa – Leeds en ESPN Chile. No trae ESPN Premium ni TNT Sports.
 */
object WebGuide {
    /** Países con archivo, en orden de preferencia */
    val COUNTRIES = listOf("CL", "AR", "MX", "CO", "PE", "ES", "BR", "UY")
    fun url(country: String) = "https://epgshare01.online/epgshare01/epg_ripper_${country}1.xml.gz"

    private val names = mapOf(
        "CHI" to "CL", "CHILE" to "CL", "ARG" to "AR", "ARGENTINA" to "AR", "MEX" to "MX", "MEXICO" to "MX", "COL" to "CO", "COLOMBIA" to "CO",
        "PER" to "PE", "PERU" to "PE", "ESP" to "ES", "SP" to "ES", "ESPANA" to "ES", "SPAIN" to "ES", "BRA" to "BR", "BRASIL" to "BR", "BRAZIL" to "BR",
        "URU" to "UY", "URUGUAY" to "UY", "BOLIVIA" to "BO", "PARAGUAY" to "PY", "TVE" to "ES",
    )
    private val marks = Regex("\\p{M}+")
    private fun fold(s: String) = Normalizer.normalize(s, Normalizer.Form.NFD).replace(marks, "").uppercase()
    private fun iso(c: String) = names[c] ?: c

    // «UK: », «TR | », «CH: » al principio: país de la señal (o una marca de la lista si no es un país: «DEP| »)
    private val codeTag = Regex("^\\s*([A-Z]{2,3})\\s*[:|]\\s*")
    private val notCountry = setOf("LA", "TV", "LAT")
    /** Todos los países del mundo por código y por nombre (en español y en inglés): para no darle a «TR: HISTORY» la guía de Chile */
    private val codes: Map<String, String> by lazy {
        val m = HashMap<String, String>()
        for (c in java.util.Locale.getISOCountries()) {
            m[c] = c
            runCatching { m[java.util.Locale("", c).isO3Country] = c }
        }
        (m + names + mapOf("UK" to "GB", "ENG" to "GB", "GER" to "DE", "CHI" to "CL", "EX" to "XX", "AF" to "XX")) - notCountry
    }
    private val worldNames: List<Pair<String, String>> by lazy {
        val out = java.util.Locale.getISOCountries().flatMap { c ->
            listOf("es", "en").map { l -> fold(java.util.Locale("", c).getDisplayCountry(java.util.Locale(l))) to c }
        }
        out.filter { it.first.length > 3 } + names.filterKeys { it.length > 3 }.toList() + listOf("USA" to "US", "EEUU" to "US", "UK" to "GB",
            "ENGLAND" to "GB", "INGLATERRA" to "GB", "ARAB" to "XX", "ARABIC" to "XX", "ARABE" to "XX", "AFRICA" to "XX", "KURD" to "XX", "KURDISH" to "XX",
            "TURKIYE" to "TR", "HOLLAND" to "NL", "HOLANDA" to "NL", "YU" to "XX", "BALKAN" to "XX", "NORDIC" to "XX", "DOMINICANA" to "DO", "ASIA" to "XX")
    }
    private val catMemo = java.util.concurrent.ConcurrentHashMap<String, String>()
    /** País escrito con todas sus letras: «ESPN2 COLOMBIA» */
    private fun spelled(text: String): String? {
        val padded = " " + fold(text).replace(Regex("[^A-Z0-9]+"), " ").trim() + " "
        return worldNames.firstOrNull { padded.contains(" ${it.first} ") }?.second ?: "XX".takeIf { " NORTE " in padded }
    }
    private fun ofCategory(category: String): String? = catMemo.getOrPut(category) {
        val c = fold(category)
        spelled(category)
            ?: Regex("^\\s*([A-Z]{2,3})\\s*[:|\\-]").find(c)?.let { codes[it.groupValues[1]] } ?: ""
    }.ifEmpty { null }

    /** País de un canal de la lista: el que dice su nombre o, si no, su categoría («Chile», «Argentina HD») */
    fun countryOf(name: String, category: String): String? {
        val tag = codeTag.find(name.uppercase())?.groupValues?.get(1)
        // «CH:» es Suiza en unas listas y Chile en otras: manda la categoría
        if (tag == "CH") return ofCategory(category) ?: "CH"
        return tag?.let { codes[it] } ?: CrossList.country(name)?.let { iso(it) } ?: spelled(name) ?: ofCategory(category)
    }

    private val junk = Regex("[^A-Z0-9&!]+")
    // mismo canal con otro nombre
    private val alias = mapOf("ESPN1" to "ESPN", "CHV" to "CHILEVISION", "ELTRECE" to "13", "CANAL13" to "13", "TRECE" to "13",
        "CANAL24HORAS" to "24HORAS", "DISCOVERYCHANNEL" to "DISCOVERY", "WARNERCHANNEL" to "WARNERTV", "WARNER" to "WARNERTV",
        "NATGEO" to "NATIONALGEOGRAPHIC", "HISTORYCHANNEL" to "HISTORY", "SONYCHANNEL" to "SONY", "PARAMOUNT" to "PARAMOUNTCHANNEL",
        "PARAMOUNTNETWORK" to "PARAMOUNTCHANNEL", "E!" to "E!ENTERTAINMENTTELEVISION", "E!ENTERTAINMENT" to "E!ENTERTAINMENTTELEVISION",
        "ID" to "INVESTIGATIONDISCOVERY", "HISTORY2" to "H2", "LASESTRELLAS" to "ESTRELLAS", "NU9VE" to "CANAL9")

    // WebChannel quita «LA» creyendo que es Latinoamérica: «Canal Red» (España) quedaba igual que «La Red» (Chile)
    private val laRx = Regex("(?i)(^|[•|:])\\s*LA\\s+(?=[\\p{L}\\d])")

    /** Nombre para comparar: sin calidad, país, tildes ni espacios («TNT SÉRIES» = «TNT Series», «ESPN2» = «ESPN 2») */
    fun key(name: String): String? = WebChannel.key(name.uppercase().replace(codeTag, ""))?.let { squash(if (laRx.containsMatchIn(name) && !it.startsWith("LA ")) "LA $it" else it) }
    private fun squash(s: String): String? {
        val k = fold(s).replace("+", "PLUS").replace(junk, "")
        val a = alias[k] ?: k.removePrefix("CANAL").let { c -> if (c.length >= 3 && c != k) alias[c] ?: c else k }
        return a.takeIf { it.length >= 3 || it == "13" || it == "H2" }
    }

    private val codeRx = Regex("^\\s*\\[[^\\]]*\\]\\s*")
    private val cityRx = Regex("^[^/()]{3,30}/[A-Z]{2}\\s+")
    private val parenRx = Regex("\\(([^)]*)\\)")
    private val ofRx = Regex("(?i)\\s+de\\s+(chile|argentina|m[eé]xico|colombia|per[uú])\\b")
    private val startRx = Regex("(?i)^canal\\s+(?=.*\\p{L}|13\\b)")

    /** Canal de la guía: (nombre para comparar, país). «Canal ESPN 2 (Bolivia)» del archivo de Argentina es de Bolivia */
    fun channel(name: String, file: String): Pair<String, String>? {
        val n = name.replace(codeRx, "").replace(cityRx, "")
        val said = (parenRx.findAll(n).map { it.groupValues[1] } + ofRx.findAll(n).map { it.groupValues[1] })
            .map { fold(it).trim() }.firstNotNullOfOrNull { names[it] }
        val clean = n.replace(parenRx, " ").replace(ofRx, " ").replace("³", "").replace(startRx, "").trim()
        val k = (if (clean == "13") "13" else key(clean)) ?: return null
        return k to (said ?: file)
    }

    /** Qué busca un canal de la lista: su nombre en su país; si no dice país, en Chile (igual que al cambiar de lista) */
    fun wanted(name: String, category: String): Pair<String, String>? {
        val k = key(name) ?: return null
        // un canal de evento («19:00 - MLS - …») o de 24/7 no tiene guía
        if (k.length > 40) return null
        return k to (countryOf(name, category) ?: "CL")
    }

    val FILLER = setOf("to be announced", "tba", "sera anunciado", "a confirmar", "sin informacion", "no information", "no information available",
        "no data", "programa", "programacion", "")
    /** Los programas de verdad; vacío si la guía del canal es de relleno (el mismo título todo el día) */
    fun <T> real(l: List<T>, title: (T) -> String): List<T> {
        val ok = l.filter { fold(title(it)).lowercase().trim() !in FILLER }
        return if (ok.size * 2 >= l.size && ok.distinctBy { title(it) }.size > 1) ok else emptyList()
    }

    /** Id de guía para los canales que la lista trae sin uno (se conserva al actualizar, ver GuideBorrow.keepLent) */
    fun lentId(w: Pair<String, String>) = "${GuideBorrow.LENT}web:${w.second.lowercase()}:${w.first.lowercase()}"
}
