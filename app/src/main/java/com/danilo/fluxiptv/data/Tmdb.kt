package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withPermit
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
    // armadas una sola vez (antes se armaban en cada llamada: con 17 mil títulos, segundos de CPU)
    private val RX_YEAR = Regex("[(\\[]?((19|20)\\d{2})[)\\]]?")
    private val RX_PREFIX = Regex("^\\s*[A-Z]{2,3}\\s*[-|]\\s+")
    private val RX_BRACKETS = Regex("[\\[(][^\\])]*[\\])]")
    private val RX_TAGS = Regex("(?i)\\b(4k|uhd|fhd|hd|sd|1080p|720p|hevc|x265|h264|latino|castellano|subtitulad[oa]|dual|multi|vose|cam|ts)\\b")
    private val RX_YEAR_WORD = Regex("\\b(19|20)\\d{2}\\b")
    private val RX_SEP = Regex("[_.]")
    private val RX_SPACES = Regex("\\s+")

    fun cleanName(raw: String): Pair<String, Int?> {
        var s = raw
        val year = RX_YEAR.findAll(s).lastOrNull()?.groupValues?.get(1)?.toIntOrNull()
        s = s.replace(RX_PREFIX, "")                 // prefijo de idioma/país "ES - "
        s = s.replace(RX_BRACKETS, " ")              // (2019) [4K] (Latino)
        s = s.replace(RX_TAGS, " ")
        s = s.replace(RX_YEAR_WORD, " ")
        s = s.replace(RX_SEP, " ").replace(RX_SPACES, " ").trim().trim('-', '|', ':').trim()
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

    // tendencias: nombres (en español y originales) en orden, guardados unas horas
    private val trendMem = ConcurrentHashMap<String, Pair<Long, List<List<String>>>>()

    /**
     * Lo más visto de la semana en TMDB (unos 100 títulos, en orden). Cada uno con su nombre en
     * español y el original, para buscarlo en el catálogo. Se pide cada 6 h como máximo.
     */
    suspend fun trending(ctx: Context, apiKey: String, series: Boolean): List<List<String>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext emptyList()
        val k = if (series) "tv" else "movie"
        val now = System.currentTimeMillis()
        trendMem[k]?.let { if (now - it.first < 6 * 3_600_000L) return@withContext it.second }
        val sp = ctx.getSharedPreferences("tmdbtrend", Context.MODE_PRIVATE)
        val saved = sp.getString(k, null)?.let { j ->
            try {
                val o = JSONObject(j); val arr = o.getJSONArray("l")
                o.getLong("at") to (0 until arr.length()).map { i -> arr.getString(i).split('|') }
            } catch (_: Exception) { null }
        }
        if (saved != null && now - saved.first < 6 * 3_600_000L) { trendMem[k] = saved; return@withContext saved.second }
        try {
            val out = ArrayList<List<String>>()
            for (page in 1..5) {
                val res = get(apiKey, "trending/$k/week?language=es-ES&page=$page").optJSONArray("results") ?: break
                for (i in 0 until res.length()) {
                    val o = res.getJSONObject(i)
                    val names = listOf(o.optString(if (series) "name" else "title"), o.optString(if (series) "original_name" else "original_title"))
                        .filter { it.isNotBlank() }.distinct()
                    if (names.isNotEmpty()) out += names
                }
            }
            trendMem[k] = now to out
            sp.edit().putString(k, JSONObject().put("at", now)
                .put("l", org.json.JSONArray(out.map { it.joinToString("|") })).toString()).apply()
            out
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { saved?.second ?: emptyList() }   // sin internet: las últimas que se tenían
    }

    private fun get(apiKey: String, path: String): JSONObject {
        // acepta la "API Key" (v3) o el "token de lectura" largo (v4)
        val v4 = apiKey.length > 60
        val url = "https://api.themoviedb.org/3/$path" + if (v4) "" else "&api_key=$apiKey"
        val req = Request.Builder().url(url).apply { if (v4) header("Authorization", "Bearer $apiKey") }.build()
        return Net.api.newCall(req).execute().use { r ->
            if (r.code == 401) throw IllegalStateException("Clave de TMDB inválida")
            // demasiadas consultas (429) u otro error: no es "sin resultados"
            if (!r.isSuccessful) throw java.io.IOException("TMDB respondió ${r.code}")
            JSONObject(r.body!!.string())
        }
    }

    /** Clave de TMDB vigente (la pone el ViewModel), para las carátulas de las tarjetas */
    @Volatile var key: String = ""

    // carátulas para tarjetas sin imagen propia: "" = TMDB no la tiene
    private val posterMem = ConcurrentHashMap<String, String>()
    private val posterGate = kotlinx.coroutines.sync.Semaphore(3)

    /** Carátula ya conocida (memoria), sin red */
    fun posterCached(rawName: String, series: Boolean): String? {
        val k = "${if (series) "tv" else "mv"}:$rawName"
        return mem[k]?.poster ?: posterMem[k]?.ifEmpty { null }
    }

    /**
     * Carátula de TMDB para una tarjeta cuya lista no trae imagen (o la trae rota). Solo hace la
     * búsqueda (1 consulta, no la ficha completa), máximo 3 a la vez, y queda guardada en disco.
     */
    suspend fun poster(ctx: Context, rawName: String, series: Boolean): String? = withContext(Dispatchers.IO) {
        val apiKey = key
        if (apiKey.isBlank()) return@withContext null
        val k = "${if (series) "tv" else "mv"}:$rawName"
        mem[k]?.poster?.let { return@withContext it }
        posterMem[k]?.let { return@withContext it.ifEmpty { null } }
        val sp = ctx.getSharedPreferences("tmdbposter", Context.MODE_PRIVATE)
        sp.getString(k, null)?.let { posterMem[k] = it; return@withContext it.ifEmpty { null } }
        posterGate.withPermit {
            posterMem[k]?.let { return@withContext it.ifEmpty { null } }
            try {
                val (name, year) = cleanName(rawName)
                val type = if (series) "tv" else "movie"
                val yearParam = if (year == null) "" else if (series) "&first_air_date_year=$year" else "&year=$year"
                val first = get(apiKey, "search/$type?query=${URLEncoder.encode(name, "UTF-8")}&language=es-ES$yearParam")
                    .optJSONArray("results")?.optJSONObject(0)
                val url = first?.optString("poster_path")?.ifBlank { null }?.let { IMG + "w342" + it } ?: ""
                posterMem[k] = url
                sp.edit().putString(k, url).apply()
                url.ifEmpty { null }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (_: Exception) { null }   // sin internet / límite de consultas: se reintenta otro día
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
