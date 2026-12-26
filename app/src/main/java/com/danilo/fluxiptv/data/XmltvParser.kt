package com.danilo.fluxiptv.data

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.InputStream

/**
 * Parser XMLTV en streaming. Solo guarda programas de los canales que existen en la lista
 * y dentro de una ventana de tiempo, así una guía de 200 MB queda en unas pocas miles de filas.
 */
object XmltvParser {

    suspend fun parse(
        input: InputStream,
        playlistId: Long,
        gen: Long,
        wantedIds: Set<String>,
        fromMs: Long,
        toMs: Long,
        shiftMs: Long = 0L,          // corrección manual si la guía de la lista viene desfasada
        batchSize: Int = 3000,
        onBatch: suspend (List<Program>) -> Unit,
    ): Int {
        val parser = Xml.newPullParser()
        parser.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        parser.setInput(input, null)

        var batch = ArrayList<Program>(batchSize)
        var count = 0
        var inProgramme = false
        var channel = ""; var start = 0L; var stop = 0L
        var title: String? = null; var desc: String? = null
        var keep = false
        // para el registro: por qué una guía queda vacía (otros ids de canal, otra hora o archivo vacío)
        var seen = 0; var idOk = 0; var minStart = Long.MAX_VALUE; var maxStart = 0L
        val otherIds = LinkedHashSet<String>()

        var event = parser.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            when (event) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "programme" -> {
                        channel = parser.getAttributeValue(null, "channel")?.trim()?.lowercase() ?: ""
                        start = parseTime(parser.getAttributeValue(null, "start")).let { if (it > 0) it + shiftMs else 0 }
                        stop = parseTime(parser.getAttributeValue(null, "stop")).let { if (it > 0) it + shiftMs else 0 }
                        keep = channel in wantedIds && stop > fromMs && start < toMs && start > 0
                        seen++
                        if (channel in wantedIds) { idOk++; if (start > 0) { minStart = minOf(minStart, start); maxStart = maxOf(maxStart, start) } }
                        else if (otherIds.size < 4) otherIds += channel
                        inProgramme = true
                        title = null; desc = null
                    }
                    "title" -> if (inProgramme && keep && title == null) title = safeText(parser)
                    "desc" -> if (inProgramme && keep && desc == null) desc = safeText(parser)
                }
                XmlPullParser.END_TAG -> if (parser.name == "programme") {
                    if (keep) {
                        batch += Program(
                            playlistId = playlistId, channelEpgId = channel,
                            start = start, stop = if (stop > start) stop else start + 30 * 60_000,
                            title = title ?: "Sin información", desc = desc?.take(600), gen = gen,
                        )
                        count++
                        if (batch.size >= batchSize) { onBatch(batch); batch = ArrayList(batchSize) }
                    }
                    inProgramme = false
                }
            }
            event = parser.next()
        }
        if (batch.isNotEmpty()) onBatch(batch)
        try {
            val f = java.text.SimpleDateFormat("dd/MM HH:mm", java.util.Locale.US)
            android.util.Log.i("FluxEpg", "lista $playlistId: $seen programas en el archivo, $idOk de canales de la lista" +
                (if (idOk > 0) " (del ${f.format(java.util.Date(minStart))} al ${f.format(java.util.Date(maxStart))})" else "") +
                ", $count guardados; otros ids: $otherIds; ids de la lista: ${wantedIds.take(4)}")
        } catch (_: Throwable) {}
        return count
    }

    /**
     * Guía pública: [pick] recibe id y nombres de cada canal y dice con qué clave guardarlo (null = no interesa).
     * Devuelve los programas de cada clave, en memoria: son archivos por país y solo los canales que faltan.
     */
    fun parseByName(input: InputStream, fromMs: Long, toMs: Long, pick: (String) -> String?): Map<String, List<Program>> {
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(input, null)
        val keyOf = HashMap<String, String>()
        val out = HashMap<String, ArrayList<Program>>()   // id del canal -> programas
        var chan = ""; var start = 0L; var stop = 0L; var title: String? = null; var desc: String? = null; var keep = false
        var event = p.eventType
        while (event != XmlPullParser.END_DOCUMENT) {
            if (event == XmlPullParser.START_TAG) when (p.name) {
                "channel" -> { chan = p.getAttributeValue(null, "id").orEmpty(); keep = false }
                "display-name" -> if (chan !in keyOf) safeText(p)?.let { n -> pick(n)?.let { keyOf[chan] = it } }
                "programme" -> {
                    chan = p.getAttributeValue(null, "channel").orEmpty()
                    start = parseTime(p.getAttributeValue(null, "start")); stop = parseTime(p.getAttributeValue(null, "stop"))
                    keep = chan in keyOf && start in 1 until toMs && stop > fromMs
                    title = null; desc = null
                }
                "title" -> if (keep && title == null) title = safeText(p)
                "desc" -> if (keep && desc == null) desc = safeText(p)
            } else if (event == XmlPullParser.END_TAG && p.name == "programme" && keep) {
                out.getOrPut(chan) { ArrayList() } += Program(playlistId = 0, channelEpgId = "", start = start,
                    stop = if (stop > start) stop else start + 30 * 60_000, title = title.orEmpty(), desc = desc?.take(600), gen = 0)
                keep = false
            }
            event = p.next()
        }
        // el mismo canal puede venir dos veces («ESPN 2 HD» vacío y otro con guía): el que más trae
        return out.entries.groupBy { keyOf.getValue(it.key) }
            .mapValues { (_, l) -> l.map { WebGuide.real(it.value) { x -> x.title } }.maxByOrNull { it.size }.orEmpty() }
            .filterValues { it.isNotEmpty() }
    }

    private fun safeText(p: XmlPullParser): String? = try { p.nextText()?.trim() } catch (e: Exception) { null }

    /** "20261023203000 +0100" -> epoch ms (sin java.time para soportar API 23) */
    fun parseTime(s: String?): Long {
        if (s == null || s.length < 12) return 0
        return try {
            val y = s.substring(0, 4).toInt()
            val mo = s.substring(4, 6).toInt()
            val d = s.substring(6, 8).toInt()
            val h = s.substring(8, 10).toInt()
            val mi = s.substring(10, 12).toInt()
            val se = if (s.length >= 14 && s[12].isDigit()) s.substring(12, 14).toInt() else 0
            var offsetMin = 0
            val tz = s.substring(minOf(14, s.length)).trim()
            if (tz.length >= 5 && (tz[0] == '+' || tz[0] == '-')) {
                val oh = tz.substring(1, 3).toInt()
                val om = tz.substring(3, 5).toInt()
                offsetMin = (oh * 60 + om) * if (tz[0] == '-') -1 else 1
            }
            val days = daysFromCivil(y, mo, d)
            ((days * 86400L + h * 3600L + mi * 60L + se) - offsetMin * 60L) * 1000L
        } catch (e: Exception) { 0 }
    }

    private fun daysFromCivil(y0: Int, m: Int, d: Int): Long {
        val y = if (m <= 2) y0 - 1 else y0
        val era = (if (y >= 0) y else y - 399) / 400
        val yoe = y - era * 400
        val doy = (153 * (m + (if (m > 2) -3 else 9)) + 2) / 5 + d - 1
        val doe = yoe * 365 + yoe / 4 - yoe / 100 + doy
        return era * 146097L + doe - 719468L
    }
}
