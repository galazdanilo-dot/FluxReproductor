package com.danilo.fluxiptv.data

import com.danilo.fluxiptv.player.Variants

/** Nombres de canal de la página de partidos cruzados con los de las listas (sin pantalla, se prueba aparte) */
object WebChannel {
    // país al principio o al final del nombre: "CL ESPN 4", "ESPN 4 CL", "ESPN 5 SUR"
    val countryAnyRx = Regex("^(CL|AR|MX|US|USA|ES|CO|PE|UY|PY|BO|EC|VE|BR|UK|CA|LAT|LATAM|LA|CHI|ARG|MEX|COL|PER|URU|ESP|SUR|NORTE)\\s+|\\s+(CL|AR|MX|US|USA|ES|CO|PE|UY|PY|BO|EC|VE|BR|UK|CA|LAT|LATAM|CHI|ARG|MEX|COL|PER|URU|ESP|SUR|NORTE|CHILE|ARGENTINA|MEXICO|COLOMBIA)$")
    private val dsportsRx = Regex("^(DIRECTV SPORTS?|D ?SPORTS?)\\b")
    // «DSPORTS+ Plus» de la página: el «+» pasa a PLUS y quedaba «PLUS PLUS», que no calzaba con ningún canal
    private val brazilRx = Regex("\\b(BRASIL|BRAZIL|BRA|BR)\\b")
    private val repeatedRx = Regex("\\b(\\w+)( \\1\\b)+")
    // etiqueta de la lista delante del nombre: «CL• CANAL 13», «FCL• TNT SPORTS PREMIUM»
    // también con «|»: «DEP| TNT SPORTS EN MAX (Eventos)»
    private val tagRx = Regex("^\\s*[A-Za-z]{1,5}\\s*[•|]\\s*")
    // «(Eventos)», «(SOLO EVENTOS)», «2MB» al final: es el mismo canal
    private val eventsRx = Regex("(\\s+(SOLO\\s+)?EVENTOS)?(\\s+\\d+\\s*MB)?$")
    // la página dice «HBO MAX»; en las listas es «TNT SPORTS EN MAX» (Copa Chile, 10/12/2026). No «MAX» a secas:
    // «CA | MAX» de otra lista salía primero y no se sabe si es ese
    private val maxRx = Regex("^HBO MAX$")
    // número de opción al final: «»1«», «»3«»
    private val optionMarkRx = Regex("»\\s*\\d+\\s*«")

    private val countryWords = mapOf(
        "CL" to "CL", "CHI" to "CL", "CHILE" to "CL",
        "AR" to "AR", "ARG" to "AR", "ARGENTINA" to "AR",
        "BR" to "BR", "BRA" to "BR", "BRASIL" to "BR", "BRAZIL" to "BR",
        "MX" to "MX", "MEX" to "MX", "MEXICO" to "MX", "MÉXICO" to "MX",
        "US" to "US", "USA" to "US", "EEUU" to "US",
        "ES" to "ES", "ESP" to "ES", "ESPAÑA" to "ES", "ESPANA" to "ES", "SPAIN" to "ES",
        "CO" to "CO", "COL" to "CO", "COLOMBIA" to "CO", "PE" to "PE", "PER" to "PE", "PERU" to "PE", "PERÚ" to "PE",
    )
    private val wordSplit = Regex("[^\\p{L}]+")

    private fun countryIn(s: String): String? =
        s.uppercase().split(wordSplit).firstNotNullOfOrNull { countryWords[it] }

    /** País del canal (CL/AR/BR/MX/US/ES/CO/PE) por su nombre o, si no dice, por su categoría; null si ninguno lo dice */
    fun countryOf(name: String, category: String): String? = countryIn(name) ?: countryIn(category)

    // para reconocer el mismo canal en otra lista cuentan más países y las señales «Sur» y «Norte» («DE» no: es una palabra)
    private val placeWords = countryWords + mapOf(
        "UY" to "UY", "URU" to "UY", "URUGUAY" to "UY", "EC" to "EC", "ECUADOR" to "EC", "VE" to "VE", "VENEZUELA" to "VE",
        "UK" to "UK", "PT" to "PT", "PORTUGAL" to "PT", "CA" to "CA", "CANADA" to "CA", "IT" to "IT", "ITALIA" to "IT", "FR" to "FR", "FRANCIA" to "FR",
        "SUR" to "SUR", "NORTE" to "NORTE",
    )
    private fun placeIn(s: String): String? = s.uppercase().split(wordSplit).firstNotNullOfOrNull { placeWords[it] }
    private val placeMemo = StrMemo { placeIn(it) }
    fun placeOf(name: String): String? = placeMemo(name)

    // marcas con una señal distinta en cada país: sin saber el país no se puede decir que es la misma
    private val manyCountriesRx = Regex("^(ESPN|FOX|TNT|SKY|DAZN|BEIN|CANAL|STAR|ELEVEN|CLARO|D ?SPORT|SPORT|TUDN|HBO|MAX|DISNEY|PARAMOUNT|PRIME|EVENTO|LIVE|TV)\\b")

    /** ¿Los dos nombres son la misma señal? (otra lista u otra calidad): mismo nombre limpio y mismo país */
    fun sameSignal(a: String, categoryA: String, b: String, categoryB: String): Boolean {
        val k = matchKey(a) ?: return false
        if (matchKey(b) != k) return false
        // «SKY SPORTS MAIN EVENT» solo existe en un país; «SKY SPORTS» no
        val known = !manyCountriesRx.containsMatchIn(k) || oneCountryRx.containsMatchIn(k)
        val x = placeMemo(a) ?: placeMemo(categoryA); val y = placeMemo(b) ?: placeMemo(categoryB)
        return if (known) x == null || y == null || x == y else x != null && x == y
    }
    private val oneCountryRx = Regex("^SKY SPORTS (MAIN EVENT|PREMIER LEAGUE|FOOTBALL|PLUS|ARENA)\\b")

    /** ¿[current] es el mismo canal que alguno de [channels]? (otra lista u otra versión cuentan) */
    fun isAnyOf(current: String?, channels: List<String>): Boolean {
        val k = current?.let { key(it) } ?: return false
        return channels.any { key(it) == k }
    }

    /** Nombre para cruzar con la página: sin calidad ni país, "+" como "PLUS" ("Disney+ Premium" = "DISNEY PLUS PREMIUM") */
    fun key(name: String): String? = keyMemo(name)

    // la página dice «ESPN» y «FOX Sports»; en las listas son «ESPN 1» y «FOX SPORTS 1»
    private val firstRx = Regex("^(ESPN|FOX SPORTS?) 1$")

    /** [key] para buscar por qué canal va un partido: el número 1 es el canal sin número */
    fun matchKey(name: String): String? = key(name)?.replace(firstRx, "$1")

    /** Una señal que vale para la página de Chile: la de Chile, la que no dice país o la Sur («ESPN 5 SUR *FHD») */
    fun isLocal(name: String, category: String): Boolean {
        val c = countryOf(name, category)
        if (c != null) return c == "CL"
        val said = countryAnyRx.findAll(Variants.base(name)).map { it.value.trim() }.toList()
        return said.all { it == "SUR" }
    }

    private val keyMemo = StrMemo { compute(it) }

    /** Los nombres limpios quedan guardados entre aperturas de la app (calcularlos para miles de canales cuesta) */
    fun loadCache(file: java.io.File, tag: String) = keyMemo.load(file, tag)
    fun saveCache(file: java.io.File, tag: String) = keyMemo.save(file, tag)

    private fun compute(name: String): String? {
        val clean = ChannelText.plainMarks(name).replace(tagRx, "").replace(optionMarkRx, " ")
        var b = Variants.base(clean.replace("+", " PLUS ")).replace("/", " ")
        repeat(2) { b = b.replace(countryAnyRx, "").trim() }
        // «ESPN BRASIL 2», «ESPN 5 BRA»: el país se mira aparte (countryOf)
        if (b.startsWith("ESPN")) b = b.replace(brazilRx, " ").replace(Rx.spaces, " ").trim()
        // DSports se escribe de mil formas: "DSPORT", "D SPORTS", "DIRECTV SPORTS"
        b = b.replace(eventsRx, "").trim()
        b = b.replace(maxRx, "TNT SPORTS EN MAX")
        b = b.replace(dsportsRx, "DSPORT")
        // "DSports (610)" de la página es el 1: en las listas sale "D.SPORTS 1"
        if (b == "DSPORT") b = "DSPORT 1"
        return b.replace(Rx.spaces, " ").replace(repeatedRx, "$1").takeIf { it.length >= 2 }
    }
}
