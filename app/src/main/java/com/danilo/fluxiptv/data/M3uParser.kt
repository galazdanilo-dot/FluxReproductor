package com.danilo.fluxiptv.data

import java.io.BufferedReader
import java.io.InputStream
import java.io.InputStreamReader

/** Parser M3U/M3U8 en streaming (línea a línea), apto para listas de cientos de miles de entradas. */
object M3uParser {

    data class Result(
        val epgUrl: String?,
        val categories: Map<String, List<Pair<String, String>>>, // kind -> [(id, name)]
        val total: Int,
    )

    private val attrRegex = Regex("""([\w-]+)="([^"]*)"""")

    suspend fun parse(
        input: InputStream,
        playlistId: Long,
        gen: Long,
        batchSize: Int = 2000,
        onBatch: suspend (List<Stream>) -> Unit,
    ): Result {
        val br = BufferedReader(InputStreamReader(input, Charsets.UTF_8), 128 * 1024)
        var epgUrl: String? = null
        val cats = LinkedHashMap<String, LinkedHashMap<String, String>>() // kind -> (id->name)
        var batch = ArrayList<Stream>(batchSize)
        var total = 0
        var pendingInfo: String? = null
        var pendingGroup: String? = null
        var pendingUa: String? = null
        val seriesSeen = HashSet<String>()

        while (true) {
            val raw = br.readLine() ?: break
            val line = raw.trim()
            if (line.isEmpty()) continue
            when {
                line.startsWith("#EXTM3U") -> {
                    val attrs = attrs(line)
                    epgUrl = attrs["url-tvg"] ?: attrs["x-tvg-url"]
                    epgUrl = epgUrl?.split(',')?.firstOrNull()?.trim()?.ifEmpty { null }
                }
                line.startsWith("#EXTINF") -> { pendingInfo = line; pendingGroup = null; pendingUa = null }
                line.startsWith("#EXTGRP:") -> pendingGroup = line.substringAfter(':').trim()
                line.startsWith("#EXTVLCOPT:http-user-agent=") -> pendingUa = line.substringAfter('=').trim()
                line.startsWith("#") -> Unit
                else -> {
                    val info = pendingInfo ?: continue
                    pendingInfo = null
                    val attrs = attrs(info)
                    // El nombre va después de la última coma que está fuera de comillas
                    val name = displayName(info).ifBlank { attrs["tvg-name"] ?: "Sin nombre" }
                    val group = (attrs["group-title"] ?: pendingGroup)?.trim()?.ifEmpty { null } ?: "Sin categoría"
                    val url = line
                    val kind = kindOf(url, name, group)
                    val kindCats = cats.getOrPut(kind) { LinkedHashMap() }
                    val catId = group.lowercase()
                    if (!kindCats.containsKey(catId)) kindCats[catId] = group
                    total++
                    val logo = attrs["tvg-logo"]?.takeIf { it.startsWith("http") }
                    if (kind == Kind.SERIES) {
                        // episodio: se agrupa en su serie ("Show S01E02" -> serie "Show", temporada 1, episodio 2)
                        val ep = episodeOf(name.trim())
                        val show = ep.show.ifBlank { group }
                        val seriesId = "m3us:$catId|${show.lowercase()}"
                        if (seriesSeen.add(seriesId)) batch += Stream(
                            playlistId = playlistId, kind = Kind.SERIES, streamId = seriesId, name = show,
                            logo = logo, categoryId = catId, url = null, epgId = null, num = total, sortOrder = total,
                            ext = null, plot = null, rating = null, userAgent = null, gen = gen,
                        )
                        batch += Stream(
                            playlistId = playlistId, kind = Kind.EPISODE, streamId = url, name = ep.title,
                            logo = logo, categoryId = seriesId, url = url, epgId = null, num = 0, sortOrder = total,
                            ext = "${ep.season}:${ep.number ?: total}", plot = null, rating = null,
                            userAgent = pendingUa ?: attrs["user-agent"], gen = gen,
                        )
                        if (batch.size >= batchSize) { onBatch(batch); batch = ArrayList(batchSize) }
                        continue
                    }
                    val chno = attrs["tvg-chno"]?.toIntOrNull()
                    batch += Stream(
                        playlistId = playlistId, kind = kind, streamId = url, name = name.trim(),
                        logo = logo, categoryId = catId, url = url,
                        epgId = attrs["tvg-id"]?.trim()?.lowercase()?.ifEmpty { null },
                        num = chno ?: total, sortOrder = total, ext = null, plot = null, rating = null,
                        userAgent = pendingUa ?: attrs["user-agent"], gen = gen,
                    )
                    if (batch.size >= batchSize) { onBatch(batch); batch = ArrayList(batchSize) }
                }
            }
        }
        if (batch.isNotEmpty()) onBatch(batch)
        return Result(
            epgUrl,
            cats.mapValues { (_, m) -> m.entries.map { it.key to it.value } },
            total,
        )
    }

    private val VIDEO_EXT = setOf("mkv", "mp4", "avi", "mov", "m4v", "wmv", "flv", "webm", "mpg", "mpeg")
    private val RX_SERIES_GROUP = Regex("""(?i)serie|temporada|season|novela""")

    /**
     * Decide si una entrada es canal en vivo, película o episodio.
     * Las listas Xtream usan /movie/ y /series/; otras listas solo enlazan el archivo (.mkv, .mp4…),
     * y eso nunca es un canal en vivo.
     */
    fun kindOf(url: String, name: String, group: String): String {
        if (url.contains("/movie/")) return Kind.MOVIE
        if (url.contains("/series/")) return Kind.SERIES
        val path = url.substringBefore('?').substringBefore('#')
        val ext = path.substringAfterLast('/').substringAfterLast('.', "").lowercase()
        if (ext !in VIDEO_EXT) return Kind.LIVE
        val looksEpisode = RX_SE.containsMatchIn(name) || RX_X.containsMatchIn(name)
        return if (looksEpisode || RX_SERIES_GROUP.containsMatchIn(group)) Kind.SERIES else Kind.MOVIE
    }

    data class Ep(val show: String, val season: Int, val number: Int?, val title: String)

    // "Show S01E02 …", "Show - S1 E2", "Show 1x02"
    private val RX_SE = Regex("""^(.*?)[\s._\-|:(\[]*\b[Ss](\d{1,3})[\s._-]*[Ee][Pp]?(\d{1,4})\b[\s._\-|:)\]]*(.*)$""")
    private val RX_X = Regex("""^(.*?)[\s._\-|:]*\b(\d{1,2})[xX](\d{1,3})\b[\s._\-|:]*(.*)$""")

    /** Separa el nombre de un episodio en serie, temporada, número y título */
    fun episodeOf(name: String): Ep {
        val m = RX_SE.find(name) ?: RX_X.find(name)
            ?: return Ep(name, 1, null, name)
        val show = m.groupValues[1].trim().trimEnd('-', '|', ':', '.', '(', '[').trim()
        val season = m.groupValues[2].toInt()
        val number = m.groupValues[3].toInt()
        val rest = m.groupValues[4].trim()
        return Ep(show, season, number, rest.ifBlank { "Episodio $number" })
    }

    private fun attrs(line: String): Map<String, String> {
        val m = HashMap<String, String>(8)
        attrRegex.findAll(line).forEach { m[it.groupValues[1].lowercase()] = it.groupValues[2] }
        return m
    }

    private fun displayName(info: String): String {
        var inQuotes = false
        var lastComma = -1
        for (i in info.indices) {
            val c = info[i]
            if (c == '"') inQuotes = !inQuotes
            else if (c == ',' && !inQuotes) lastComma = i
        }
        return if (lastComma >= 0) info.substring(lastComma + 1).trim() else ""
    }
}
