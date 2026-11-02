package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

/**
 * "Plugins" de Flux: fuentes de canales gratuitas y legales que se agregan con un toque,
 * más plugins propios desde una URL (un archivo JSON).
 *
 * Formato de un plugin (plugin.json):
 * {
 *   "name": "Mi plugin",
 *   "description": "Opcional",
 *   "sources": [
 *     { "name": "Canales X", "url": "https://.../lista.m3u", "epg": "https://.../guia.xml.gz", "userAgent": "" }
 *   ]
 * }
 */
object Plugins {

    data class Source(
        val name: String,
        val url: String,
        val epg: String = "",
        val userAgent: String = "",
        val description: String = "",
        val icon: String = "📡",
    )

    data class Plugin(val name: String, val description: String, val sources: List<Source>)

    /** Catálogo incluido: canales abiertos y servicios gratuitos con publicidad (FAST). */
    val catalog: List<Source> = listOf(
        Source(
            "TV abierta de Chile", "https://iptv-org.github.io/iptv/countries/cl.m3u",
            description = "Canales chilenos de señal abierta y regionales (lista pública iptv-org).", icon = "🇨🇱",
        ),
        Source(
            "Pluto TV Chile", "https://i.mjh.nz/PlutoTV/cl.m3u8", epg = "https://i.mjh.nz/PlutoTV/cl.xml.gz",
            description = "Canales gratis de Pluto TV con guía: películas, series, realities, anime.", icon = "🪐",
        ),
        Source(
            "Pluto TV México", "https://i.mjh.nz/PlutoTV/mx.m3u8", epg = "https://i.mjh.nz/PlutoTV/mx.xml.gz",
            description = "Más canales de Pluto TV en español.", icon = "🪐",
        ),
        Source(
            "Canales en español", "https://iptv-org.github.io/iptv/languages/spa.m3u",
            description = "Canales públicos de toda Latinoamérica y España (iptv-org). Lista grande.", icon = "🌎",
        ),
        Source(
            "Noticias", "https://iptv-org.github.io/iptv/categories/news.m3u",
            description = "Canales de noticias públicos del mundo (iptv-org).", icon = "📰",
        ),
    )

    /** Descarga y lee un plugin desde una URL. Lanza excepción con mensaje claro si falla. */
    suspend fun fetch(url: String): Plugin = withContext(Dispatchers.IO) {
        val text = Net.get(url.trim(), Settings.DEFAULT_UA).use { it.body!!.string() }.trim()
        // si alguien pega directo una lista M3U, la tratamos como plugin de una sola fuente
        if (text.startsWith("#EXTM3U")) {
            return@withContext Plugin(
                "Lista M3U", "Lista agregada desde URL",
                listOf(Source(url.substringAfterLast('/').substringBefore('?').ifBlank { "Lista M3U" }, url.trim())),
            )
        }
        val o = try { JSONObject(text) } catch (e: Exception) {
            throw IllegalStateException("El archivo no es un plugin válido (debe ser JSON o M3U)")
        }
        val arr = o.optJSONArray("sources") ?: throw IllegalStateException("El plugin no trae fuentes (\"sources\")")
        val sources = (0 until arr.length()).mapNotNull { i ->
            val s = arr.optJSONObject(i) ?: return@mapNotNull null
            val u = s.optString("url").trim()
            if (!u.startsWith("http")) return@mapNotNull null
            Source(
                name = s.optString("name").ifBlank { "Fuente ${i + 1}" },
                url = u,
                epg = s.optString("epg").trim(),
                userAgent = s.optString("userAgent").trim(),
                description = s.optString("description"),
            )
        }
        if (sources.isEmpty()) throw IllegalStateException("El plugin no tiene ninguna fuente válida")
        Plugin(o.optString("name").ifBlank { "Plugin" }, o.optString("description"), sources)
    }

    fun toPlaylist(s: Source) = Playlist(
        name = s.name, type = PlaylistType.M3U, url = s.url, epgUrl = s.epg, userAgent = s.userAgent,
    )
}
