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
                    val kind = when {
                        url.contains("/movie/") -> Kind.MOVIE
                        url.contains("/series/") -> Kind.MOVIE // episodios sueltos: se tratan como VOD
                        else -> Kind.LIVE
                    }
                    val kindCats = cats.getOrPut(kind) { LinkedHashMap() }
                    val catId = group.lowercase()
                    if (!kindCats.containsKey(catId)) kindCats[catId] = group
                    total++
                    val chno = attrs["tvg-chno"]?.toIntOrNull()
                    batch += Stream(
                        playlistId = playlistId, kind = kind, streamId = url, name = name.trim(),
                        logo = attrs["tvg-logo"]?.takeIf { it.startsWith("http") }, categoryId = catId, url = url,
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
