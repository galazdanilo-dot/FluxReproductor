package com.danilo.fluxiptv.player

/**
 * Reconoce versiones del mismo canal en distinta calidad:
 * "TNT SPORTS PREMIUM CHILE *4K", "TNT SPORTS PREMIUM CHILE *FHD", "TNT SPORTS PREMIUM CHILE HD"…
 */
object Variants {
    // "op2", "op3": otra fuente del mismo canal
    private val qualityRx = Regex("(?i)\\b(4k|uhd|fhd|hd|sd|hq|lq|lite|h265|hevc|1080p?|720p?|50fps|60fps|backup|alt|op\\d+|ⓢ|ʰᵈ)\\b")

    /** Nombre sin marcas de calidad, para comparar */
    fun base(name: String): String = name.uppercase()
        .replace(Regex("[*|\\[\\]()_.:-]"), " ")
        .replace(qualityRx, " ")
        .replace(Regex("\\s+"), " ").trim()

    /** 4 = 4K, 3 = FHD, 2 = HD, 1 = SD/LITE */
    fun rank(name: String): Int {
        val n = name.uppercase()
        return when {
            Regex("\\b(4K|UHD)\\b").containsMatchIn(n) -> 4
            Regex("\\b(FHD|1080P?)\\b").containsMatchIn(n) -> 3
            Regex("\\b(SD|LQ|LITE)\\b").containsMatchIn(n) -> 1
            else -> 2
        }
    }

    /** Orden de preferencia para el respaldo: primero la calidad inmediatamente menor (más liviana) */
    fun preference(current: String, candidate: String): Int {
        val c = rank(current); val r = rank(candidate)
        return if (r < c) c - r else 10 + (r - c)
    }
}
