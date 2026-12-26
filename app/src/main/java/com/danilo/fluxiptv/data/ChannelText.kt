package com.danilo.fluxiptv.data

/** Letras chicas de las listas: «CANAL 13Cᴴᴰ» → «CANAL 13C HD». Solo las que son calidad («Disney²» queda igual) */
object ChannelText {
    private val smallRx = Regex("\\s*[ʰ-ʸᴬ-ᵪᶛ-ᶿ⁰-ⁿ]{2,}")
    private val QUALITY = setOf("HD", "FHD", "UHD", "4K", "8K", "SD", "HQ", "LQ", "HEVC", "RAW")

    fun plainMarks(name: String): String {
        if (name.none { it in 'ʰ'..'ʸ' || it in 'ᴬ'..'ᶿ' || it in '⁰'..'ⁿ' }) return name
        return smallRx.replace(name) { m ->
            val q = java.text.Normalizer.normalize(m.value.trim(), java.text.Normalizer.Form.NFKC).uppercase()
            if (q in QUALITY) " $q" else m.value
        }
    }
}
