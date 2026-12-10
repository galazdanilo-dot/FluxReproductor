package com.danilo.fluxiptv.player

/**
 * Reconoce versiones del mismo canal en distinta calidad:
 * "TNT SPORTS PREMIUM CHILE *4K", "TNT SPORTS PREMIUM CHILE *FHD", "TNT SPORTS PREMIUM CHILE HD"…
 */
object Variants {
    // "op2", "op3", "OPC 2", "Opción 2": otra fuente del mismo canal. Armadas una sola vez: base() se
    // llama para cada canal de la lista al buscar el respaldo (miles), y armarlas cada vez era lento
    private val qualityRx = Regex("(?i)\\b(4k|uhd|fhd|hd|sd|hq|lq|lite|h265|hevc|1080p?|720p?|50fps|60fps|backup|alt|op\\d+|ⓢ|ʰᵈ)\\b")
    private val optionRx = Regex("(?i)\\b(opc?|opci[oóÓ]n|option|se[ñnÑ]al)\\s*\\d+\\b")
    private val punctRx = Regex("[*|\\[\\]()_.:-]")
    private val spacesRx = Regex("\\s+")
    private val rx4k = Regex("\\b(4K|UHD)\\b")
    private val rxFhd = Regex("\\b(FHD|1080P?)\\b")
    // «2MB»: versión liviana (2 megas) — 10/12/2026
    private val rxSd = Regex("\\b(SD|LQ|LITE|\\d+ ?MB)\\b")

    /** Nombre sin marcas de calidad ni de opción, para comparar */
    fun base(name: String): String = baseMemo(name)!!

    private val baseMemo = com.danilo.fluxiptv.data.StrMemo { computeBase(it) }

    private fun computeBase(name: String): String = name.uppercase()
        .replace(punctRx, " ")
        .replace(optionRx, " ")
        .replace(qualityRx, " ")
        .replace(spacesRx, " ").trim()

    /** 4 = 4K, 3 = FHD, 2 = HD, 1 = SD/LITE */
    fun rank(name: String): Int {
        val n = name.uppercase()
        return when {
            rx4k.containsMatchIn(n) -> 4
            rxFhd.containsMatchIn(n) -> 3
            rxSd.containsMatchIn(n) -> 1
            else -> 2
        }
    }

    /** Orden de preferencia para el respaldo: primero la calidad inmediatamente menor (más liviana) */
    fun preference(current: String, candidate: String): Int {
        val c = rank(current); val r = rank(candidate)
        return if (r < c) c - r else 10 + (r - c)
    }
}
