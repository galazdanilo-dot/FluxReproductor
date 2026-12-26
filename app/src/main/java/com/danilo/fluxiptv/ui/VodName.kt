package com.danilo.fluxiptv.ui

/**
 * Nombre de una película o serie para mostrar: sin las marcas que le agrega la lista («[TRIAL AUDIO]», «(LAT)»,
 * «4K», «ES - »). Las marcas que quitó dicen el idioma. No toca el nombre guardado: con ese se busca y se cruza.
 */
data class VodName(val title: String, val lang: String?, private val marks: String) {
    companion object {
        private val PREFIX = Regex("^\\s*([A-Z]{2,3})\\s*[-|]\\s+(?=\\S)")
        private val GROUP_END = Regex("\\s*[\\[(]([^\\[\\]()]*)[\\])]\\s*$")
        // en minúsculas solo las que no pueden ser parte de un título
        private val WORD_END = Regex("[\\s|·-]+(LAT|SUB|SUBT|CAST|DUAL|MULTI|CAM|TS|HD|SD|(?i:4k|uhd|fhd|1080p|720p|hevc|x265|h264|latino|castellano|subtitulad[oa]|vose))\\s*$")

        fun of(raw: String): VodName {
            var s = raw.trim()
            val marks = StringBuilder()
            PREFIX.find(s)?.let { marks.append(it.groupValues[1]).append(' '); s = s.substring(it.range.last + 1) }
            while (true) {
                val m = GROUP_END.find(s) ?: WORD_END.find(s) ?: break
                if (m.range.first == 0) break   // «[REC]»: es el título
                marks.append(m.groupValues[1]).append(' ')
                s = s.substring(0, m.range.first)
            }
            s = s.trim().trimEnd('-', '|', '·').trim()
            val tags = marks.toString()
            return VodName(s.ifEmpty { raw.trim() }, CrossCatalog.langTags(tags).firstOrNull(), tags)
        }

        internal fun marksOf(raw: String) = of(raw).marks
    }
}
