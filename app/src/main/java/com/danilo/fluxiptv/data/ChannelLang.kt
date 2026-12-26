package com.danilo.fluxiptv.data

/** El idioma del relato de un canal, por su nombre, su categoría en la lista o su marca */
enum class ChannelLang(val label: String) {
    ES("Español"), PT("Portugués"), EN("Inglés");

    companion object {
        private val split = Regex("[^\\p{L}+]+")
        // el idioma dicho con todas sus letras manda
        private val said = mapOf(
            "ESPAÑOL" to ES, "ESPANOL" to ES, "SPANISH" to ES, "CASTELLANO" to ES, "LATINO" to ES, "LATINOS" to ES,
            "PORTUGUES" to PT, "PORTUGUÊS" to PT, "PORTUGUÉS" to PT, "PORTUGUESE" to PT, "ESPORTES" to PT, "ESPORTE" to PT,
            "ENGLISH" to EN, "INGLES" to EN, "INGLÉS" to EN, "ENG" to EN,
        )
        private val country = mapOf(
            "BR" to PT, "BRA" to PT, "BRASIL" to PT, "BRAZIL" to PT, "PT" to PT, "POR" to PT, "PORTUGAL" to PT,
            "US" to EN, "USA" to EN, "EEUU" to EN, "UK" to EN, "GB" to EN, "IE" to EN, "CAN" to EN, "CANADA" to EN, "AU" to EN, "AUSTRALIA" to EN,
            "CL" to ES, "CHI" to ES, "CHILE" to ES, "AR" to ES, "ARG" to ES, "ARGENTINA" to ES, "MX" to ES, "MEX" to ES, "MEXICO" to ES, "MÉXICO" to ES,
            "CO" to ES, "COL" to ES, "COLOMBIA" to ES, "PE" to ES, "PER" to ES, "PERU" to ES, "PERÚ" to ES, "UY" to ES, "URU" to ES, "URUGUAY" to ES,
            "EC" to ES, "ECUADOR" to ES, "VE" to ES, "VENEZUELA" to ES, "ES" to ES, "ESP" to ES, "ESPAÑA" to ES, "ESPANA" to ES, "SPAIN" to ES,
            "SUR" to ES, "NORTE" to ES, "LAT" to ES, "LATAM" to ES,
        )
        // canales de EE. UU. en español: antes que el país
        private val spanishRx = Regex("(?i)\\b(UNIVERSO|TELEMUNDO|UNIVISION|UNIMAS|TUDN|FOX DEPORTES|ESPN DEPORTES)\\b")
        private val portugueseRx = Regex("(?i)\\b(SPORTV|SPORT TV|PREMIERE|CAZ[EÉ] ?TV|BANDSPORTS|RECORD ?TV)\\b")
        private val englishRx = Regex("(?i)\\b(SKY SPORTS?|USA NETWORK|NBC|NBCSN|PEACOCK|CBS|GOLAZO|TSN|SPORTSNET|SUPERSPORT|OPTUS|ESPN ?U|BT SPORTS?|FS1|FS2|MSG|ABC)\\b")
        private val latinRx = Regex("(?i)\\b(ESPN|TNT SPORTS?|D[ .]?SPORTS?|DIRECTV|FOX SPORTS?|TYC|WIN SPORTS?|DISNEY|MOVISTAR|CLARO SPORTS?|GOLPERU|VIX|LALIGA)")

        private fun words(s: String) = s.uppercase().split(split)

        fun of(name: String, category: String): ChannelLang? {
            val n = words(name)
            n.firstNotNullOfOrNull { said[it] }?.let { return it }
            if (spanishRx.containsMatchIn(name)) return ES
            n.firstNotNullOfOrNull { country[it] }?.let { return it }
            if (portugueseRx.containsMatchIn(name)) return PT
            val c = words(category)
            val byCategory = c.firstNotNullOfOrNull { country[it] } ?: c.firstNotNullOfOrNull { said[it] }
            // «SKY SPORTS» de una categoría de México es en español
            if (byCategory != null) return byCategory
            if (englishRx.containsMatchIn(name)) return EN
            return if (latinRx.containsMatchIn(name)) ES else null
        }
    }
}
