package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap

/**
 * Fichas de películas y series desde TMDB (themoviedb.org): sinopsis en español, póster y fondo
 * en alta calidad, puntuación, reparto y tráiler. Necesita una clave gratuita (Ajustes).
 */
object Tmdb {
    data class Meta(
        val title: String,
        val year: String?,
        val overview: String?,
        val rating: Double?,
        val poster: String?,
        val backdrop: String?,
        val genres: List<String>,
        val cast: List<String>,
        val trailerKey: String?,
        val runtime: Int?,
    )

    private const val IMG = "https://image.tmdb.org/t/p/"
    private val mem = ConcurrentHashMap<String, Meta>()
    private val misses = ConcurrentHashMap.newKeySet<String>()

    /** "ES - Avengers: Endgame (2019) [4K]" -> ("Avengers: Endgame", 2019) */
    fun cleanName(raw: String): Pair<String, Int?> {
        var s = raw
        val year = Regex("[(\\[]?((19|20)\\d{2})[)\\]]?").findAll(s).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
        s = s.replace(Regex("^\\s*[A-Z]{2,3}\\s*[-|]\\s+"), "")                 // prefijo de idioma/país "ES - "
        s = s.replace(Regex("[\\[(][^\\])]*[\\])]"), " ")                           // (2019) [4K] (Latino)
        s = s.replace(Regex("(?i)\\b(4k|uhd|fhd|hd|sd|1080p|720p|hevc|x265|h264|latino|castellano|subtitulad[oa]|dual|multi|vose|cam|ts)\\b"), " ")
        s = s.replace(Regex("\\b(19|20)\\d{2}\\b"), " ")
        s = s.replace(Regex("[_.]"), " ").replace(Regex("\\s+"), " ").trim().trim('-', '|', ':').trim()
        return (if (s.isBlank()) raw else s) to year
    }

    fun cached(rawName: String, series: Boolean): Meta? = mem["${if (series) "tv" else "mv"}:$rawName"]

    suspend fun lookup(ctx: Context, apiKey: String, rawName: String, series: Boolean): Meta? = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext null
        val cacheKey = "${if (series) "tv" else "mv"}:$rawName"
        mem[cacheKey]?.let { return@withContext it }
        if (cacheKey in misses) return@withContext null
        // caché en disco: no repetir búsquedas entre sesiones
        val sp = ctx.getSharedPreferences("tmdb", Context.MODE_PRIVATE)
        sp.getString(cacheKey, null)?.let { j -> parseCached(j)?.let { mem[cacheKey] = it; return@withContext it } }
        try {
            val (name, year) = cleanName(rawName)
            val type = if (series) "tv" else "movie"
            val yearParam = if (year == null) "" else if (series) "&first_air_date_year=$year" else "&year=$year"
            val search = get(apiKey, "search/$type?query=${URLEncoder.encode(name, "UTF-8")}&language=es-ES$yearParam")
            val first = search.optJSONArray("results")?.optJSONObject(0)
                ?: run { misses += cacheKey; return@withContext null }
            val id = first.getLong("id")
            val d = get(apiKey, "$type/$id?language=es-ES&append_to_response=videos,credits&include_video_language=es,en")
            val trailer = d.optJSONObject("videos")?.optJSONArray("results")?.let { arr ->
                (0 until arr.length()).map { arr.getJSONObject(it) }
                    .filter { it.optString("site") == "YouTube" && it.optString("type") in listOf("Trailer", "Teaser") }
                    .sortedBy { if (it.optString("iso_639_1") == "es") 0 else 1 }
                    .firstOrNull()?.optString("key")
            }
            val cast = d.optJSONObject("credits")?.optJSONArray("cast")?.let { arr ->
                (0 until minOf(arr.length(), 6)).map { arr.getJSONObject(it).optString("name") }
            }.orEmpty()
            val genres = d.optJSONArray("genres")?.let { arr -> (0 until arr.length()).map { arr.getJSONObject(it).optString("name") } }.orEmpty()
            val date = d.optString(if (series) "first_air_date" else "release_date")
            val runtime = if (series) d.optJSONArray("episode_run_time")?.optInt(0) else d.optInt("runtime")
            val meta = Meta(
                title = d.optString(if (series) "name" else "title", name),
                year = date.take(4).ifBlank { null },
                overview = d.optString("overview").ifBlank { null },
                rating = d.optDouble("vote_average").takeIf { !it.isNaN() && it > 0 },
                poster = d.optString("poster_path").ifBlank { null }?.let { IMG + "w500" + it },
                backdrop = d.optString("backdrop_path").ifBlank { null }?.let { IMG + "w1280" + it },
                genres = genres, cast = cast, trailerKey = trailer,
                runtime = runtime?.takeIf { it > 0 },
            )
            mem[cacheKey] = meta
            sp.edit().putString(cacheKey, toCache(meta)).apply()
            meta
        } catch (_: Exception) {
            null
        }
    }

    private fun get(apiKey: String, path: String): JSONObject {
        // acepta la "API Key" (v3) o el "token de lectura" largo (v4)
        val v4 = apiKey.length > 60
        val url = "https://api.themoviedb.org/3/$path" + if (v4) "" else "&api_key=$apiKey"
        val req = Request.Builder().url(url).apply { if (v4) header("Authorization", "Bearer $apiKey") }.build()
        return Net.api.newCall(req).execute().use { r ->
            if (r.code == 401) throw IllegalStateException("Clave de TMDB inválida")
            JSONObject(r.body!!.string())
        }
    }

    /** Prueba la clave; devuelve null si funciona o el error */
    suspend fun test(apiKey: String): String? = withContext(Dispatchers.IO) {
        try { get(apiKey, "configuration?x=1"); null } catch (e: Exception) { e.message ?: "No se pudo conectar" }
    }

    private fun toCache(m: Meta): String = JSONObject().apply {
        put("t", m.title); put("y", m.year); put("o", m.overview); put("r", m.rating ?: 0.0)
        put("p", m.poster); put("b", m.backdrop); put("g", m.genres.joinToString("|")); put("c", m.cast.joinToString("|"))
        put("k", m.trailerKey); put("rt", m.runtime ?: 0)
    }.toString()

    private fun parseCached(j: String): Meta? = try {
        val o = JSONObject(j)
        Meta(
            o.getString("t"), o.optString("y").ifBlank { null }, o.optString("o").ifBlank { null },
            o.optDouble("r").takeIf { it > 0 }, o.optString("p").ifBlank { null }, o.optString("b").ifBlank { null },
            o.optString("g").split('|').filter { it.isNotBlank() }, o.optString("c").split('|').filter { it.isNotBlank() },
            o.optString("k").ifBlank { null }, o.optInt("rt").takeIf { it > 0 },
        )
    } catch (_: Exception) { null }
}
