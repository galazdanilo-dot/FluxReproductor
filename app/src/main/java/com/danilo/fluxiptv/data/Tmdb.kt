package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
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
        /** id de TMDB (para pedir las temporadas de una serie); null en lo guardado por versiones viejas */
        val tmdbId: Long? = null,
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
        sp.getString(cacheKey, null)?.takeUnless { stale(it, rawName) }?.let { j -> parseCached(j)?.let { mem[cacheKey] = it; return@withContext it } }
        try {
            val (name, year) = cleanName(rawName)
            val type = if (series) "tv" else "movie"
            val yearParam = if (year == null) "" else if (series) "&first_air_date_year=$year" else "&year=$year"
            val search = get(apiKey, "search/$type?query=${URLEncoder.encode(name, "UTF-8")}&language=es-ES$yearParam")
            val first = search.optJSONArray("results")?.let { best(it, name, series) }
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
                tmdbId = id,
            )
            mem[cacheKey] = meta
            sp.edit().putString(cacheKey, toCache(meta)).apply()
            meta
        } catch (_: Exception) {
            null
        }
    }

    /** El resultado que se llama igual; si ninguno, el primero. «Dexter» no es «Dexter: Resurrección», aunque hoy sea más popular */
    internal fun best(results: org.json.JSONArray, name: String, series: Boolean): JSONObject? {
        val k = com.danilo.fluxiptv.ui.matchKey(name)
        val all = (0 until results.length()).mapNotNull { results.optJSONObject(it) }
        return all.firstOrNull { o ->
            k.isNotEmpty() && (com.danilo.fluxiptv.ui.matchKey(o.optString(if (series) "name" else "title")) == k ||
                com.danilo.fluxiptv.ui.matchKey(o.optString(if (series) "original_name" else "original_title")) == k)
        } ?: all.firstOrNull()
    }

    /** Guardada antes de [best] y con un título más largo que el de la lista: pudo ser la secuela, se pide de nuevo */
    internal fun stale(cached: String, rawName: String): Boolean = try {
        val o = JSONObject(cached)
        val k = com.danilo.fluxiptv.ui.matchKey(cleanName(rawName).first)
        o.optInt("v") < 2 && k.isNotEmpty() && com.danilo.fluxiptv.ui.matchKey(o.optString("t")).startsWith("$k ")
    } catch (_: Exception) { false }

    /** Un título de las tendencias: su nombre en español y el original, y el año (hay varias películas con el mismo nombre) */
    data class Trend(val names: List<String>, val year: Int?) {
        fun encode() = "${year ?: ""}|" + names.joinToString("|")
        companion object { fun parse(s: String) = s.split('|').let { Trend(it.drop(1), it[0].toIntOrNull()) } }
    }

    fun parseTrending(json: String, series: Boolean): List<Trend> {
        val res = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until res.length()).mapNotNull { i ->
            val o = res.getJSONObject(i)
            val names = listOf(o.optString(if (series) "name" else "title"), o.optString(if (series) "original_name" else "original_title"))
                .filter { it.isNotBlank() }.distinct()
            if (names.isEmpty()) null else Trend(names, o.optString(if (series) "first_air_date" else "release_date").take(4).toIntOrNull())
        }
    }

    /** Resultados de buscar un nombre: (¿serie?, sus nombres y año), en el orden de TMDB */
    fun parseNames(json: String): List<Pair<Boolean, Trend>> {
        val res = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until res.length()).mapNotNull { i ->
            val o = res.getJSONObject(i)
            val tv = when (o.optString("media_type")) { "tv" -> true; "movie" -> false; else -> return@mapNotNull null }
            val names = listOf(o.optString(if (tv) "name" else "title"), o.optString(if (tv) "original_name" else "original_title"))
                .filter { it.isNotBlank() }.distinct()
            if (names.isEmpty()) null
            else tv to Trend(names, o.optString(if (tv) "first_air_date" else "release_date").take(4).toIntOrNull())
        }
    }

    private val namesMem = ConcurrentHashMap<String, List<Pair<Boolean, Trend>>>()

    /** Con qué otros nombres se conoce lo que se busca («Vaiana» = «Moana»); vacío sin clave o sin internet */
    suspend fun otherNames(apiKey: String, q: String): List<Pair<Boolean, Trend>> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext emptyList()
        val k = q.trim().lowercase()
        namesMem[k]?.let { return@withContext it }
        try {
            parseNames(get(apiKey, "search/multi?query=${URLEncoder.encode(k, "UTF-8")}&language=es-ES").toString()).take(8).also { namesMem[k] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { emptyList() }
    }

    // tendencias en orden, guardadas unas horas
    private val trendMem = ConcurrentHashMap<String, Pair<Long, List<Trend>>>()

    /**
     * Lo más visto de la semana en TMDB (unos 100 títulos, en orden). Cada uno con su nombre en
     * español y el original, para buscarlo en el catálogo. Se pide cada 6 h como máximo.
     */
    suspend fun trending(ctx: Context, apiKey: String, series: Boolean): List<Trend> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext emptyList()
        val k = if (series) "tv" else "movie"
        val now = System.currentTimeMillis()
        trendMem[k]?.let { if (now - it.first < 6 * 3_600_000L) return@withContext it.second }
        val sp = ctx.getSharedPreferences("tmdbtrend", Context.MODE_PRIVATE)
        val sk = "$k.y"   // con año (lo guardado por versiones anteriores no lo trae)
        val saved = sp.getString(sk, null)?.let { j ->
            try {
                val o = JSONObject(j); val arr = o.getJSONArray("l")
                o.getLong("at") to (0 until arr.length()).map { i -> Trend.parse(arr.getString(i)) }
            } catch (_: Exception) { null }
        }
        if (saved != null && now - saved.first < 6 * 3_600_000L) { trendMem[k] = saved; return@withContext saved.second }
        try {
            val out = ArrayList<Trend>()
            for (page in 1..5) {
                val l = parseTrending(get(apiKey, "trending/$k/week?language=es-ES&page=$page").toString(), series)
                if (l.isEmpty()) break
                out += l
            }
            trendMem[k] = now to out
            sp.edit().remove(k).putString(sk, JSONObject().put("at", now)
                .put("l", org.json.JSONArray(out.map { it.encode() })).toString()).apply()
            out
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { saved?.second ?: emptyList() }   // sin internet: las últimas que se tenían
    }

    /** Una serie recién estrenada: su nombre en español y el original, y el día del estreno (segundos, UTC) */
    data class Premiere(val names: List<String>, val air: Long)

    // noticieros y programas de conversación: no son «series nuevas»
    private val NOT_SERIES = setOf(10763, 10767)

    private fun dayFormat() = java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US)
        .apply { timeZone = java.util.TimeZone.getTimeZone("UTC"); isLenient = false }

    fun parsePremieres(json: String): List<Premiere> {
        val res = JSONObject(json).optJSONArray("results") ?: return emptyList()
        val f = dayFormat()
        return (0 until res.length()).mapNotNull { i ->
            val o = res.getJSONObject(i)
            val genres = o.optJSONArray("genre_ids")
            if (genres != null && (0 until genres.length()).any { genres.optInt(it) in NOT_SERIES }) return@mapNotNull null
            val air = try { f.parse(o.optString("first_air_date"))?.time } catch (_: Exception) { null } ?: return@mapNotNull null
            val names = listOf(o.optString("name"), o.optString("original_name")).filter { it.isNotBlank() }.distinct()
            if (names.isEmpty()) null else Premiere(names, air / 1000)
        }
    }

    @Volatile private var premieresMem: Pair<Long, List<Premiere>>? = null

    /** Las series más vistas entre las estrenadas en los últimos [days] días (unas 200). Se piden cada 6 h como máximo. */
    suspend fun premieres(ctx: Context, apiKey: String, days: Int = 90): List<Premiere> = withContext(Dispatchers.IO) {
        if (apiKey.isBlank()) return@withContext emptyList()
        val now = System.currentTimeMillis()
        fun fresh(at: Long) = now - at in 0 until 6 * 3_600_000L
        premieresMem?.let { if (fresh(it.first)) return@withContext it.second }
        val sp = ctx.getSharedPreferences("tmdbtrend", Context.MODE_PRIVATE)
        val saved = sp.getString("premieres", null)?.let { j ->
            try {
                val o = JSONObject(j); val l = o.getJSONArray("l")
                o.getLong("at") to (0 until l.length()).map { i ->
                    val e = l.getJSONObject(i); val n = e.getJSONArray("n")
                    Premiere((0 until n.length()).map { n.getString(it) }, e.getLong("a"))
                }
            } catch (_: Exception) { null }
        }
        if (saved != null && fresh(saved.first)) { premieresMem = saved; return@withContext saved.second }
        try {
            val f = dayFormat()
            val from = f.format(java.util.Date(now - days * 86_400_000L)); val to = f.format(java.util.Date(now))
            val out = (1..10).flatMap { page ->
                parsePremieres(get(apiKey, "discover/tv?language=es-ES&sort_by=popularity.desc&first_air_date.gte=$from&first_air_date.lte=$to&page=$page").toString())
            }.distinct()
            premieresMem = now to out
            sp.edit().putString("premieres", JSONObject().put("at", now).put("l", org.json.JSONArray(out.map {
                JSONObject().put("n", org.json.JSONArray(it.names)).put("a", it.air)
            })).toString()).apply()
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

    /** Alguien del reparto; [role] = personaje */
    data class Person(val name: String, val role: String?, val photo: String?, val id: Long? = null)

    private val castMem = ConcurrentHashMap<String, List<Person>>()

    fun parseCast(json: String): List<Person> {
        val arr = JSONObject(json).optJSONArray("cast") ?: return emptyList()
        fun JSONObject.str(k: String) = if (isNull(k)) null else optString(k).ifBlank { null }
        return (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            o.str("name")?.let { Person(it, o.str("character"), o.str("profile_path")?.let { p -> IMG + "w185" + p }, o.optLong("id").takeIf { n -> n > 0 }) }
        }.take(8)
    }

    /** Reparto con fotos (una consulta por título, guardada mientras la app está abierta); vacío si no se pudo */
    suspend fun cast(id: Long, series: Boolean): List<Person> = withContext(Dispatchers.IO) {
        val k = "${if (series) "tv" else "movie"}/$id"
        castMem[k]?.let { return@withContext it }
        if (key.isBlank()) return@withContext emptyList()
        try { parseCast(get(key, "$k/credits?language=es-ES").toString()).also { castMem[k] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { emptyList() }
    }

    // programas de conversación y noticieros: ahí va de invitado
    private val GUEST_GENRES = setOf(10767, 10763)

    /** Lo que hizo alguien como actor: (¿serie?, nombres y año), lo más votado primero */
    fun parseCredits(json: String): List<Pair<Boolean, Trend>> {
        val arr = JSONObject(json).optJSONArray("cast") ?: return emptyList()
        return (0 until arr.length()).map { arr.getJSONObject(it) }
            .filter { o -> o.optJSONArray("genre_ids")?.let { g -> (0 until g.length()).none { g.optInt(it) in GUEST_GENRES } } ?: true }
            .sortedByDescending { it.optInt("vote_count") }
            .distinctBy { it.optString("media_type") + it.optLong("id") }
            .mapNotNull { o ->
                val tv = when (o.optString("media_type")) { "tv" -> true; "movie" -> false; else -> return@mapNotNull null }
                val names = listOf(o.optString(if (tv) "name" else "title"), o.optString(if (tv) "original_name" else "original_title"))
                    .filter { it.isNotBlank() }.distinct()
                if (names.isEmpty()) null else tv to Trend(names, o.optString(if (tv) "first_air_date" else "release_date").take(4).toIntOrNull())
            }
    }

    private val personMem = ConcurrentHashMap<Long, List<Pair<Boolean, Trend>>>()

    suspend fun titlesOf(person: Long): List<Pair<Boolean, Trend>> = withContext(Dispatchers.IO) {
        personMem[person]?.let { return@withContext it }
        if (key.isBlank() || person <= 0) return@withContext emptyList()
        try { parseCredits(get(key, "person/$person/combined_credits?language=es-ES").toString()).also { personMem[person] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { emptyList() }
    }

    /** Una película de la saga: sus nombres y año, cuándo se estrenó y su póster */
    data class SagaPart(val title: Trend, val date: String, val poster: String?)
    data class Saga(val name: String, val parts: List<SagaPart>)

    /** Las ya estrenadas hasta [today] («2026-12-27»), en el orden en que salieron */
    fun parseSaga(json: String, today: String): Saga? {
        val o = JSONObject(json)
        val arr = o.optJSONArray("parts") ?: return null
        val parts = (0 until arr.length()).map { arr.getJSONObject(it) }.mapNotNull { p ->
            val date = p.optString("release_date")
            val names = listOf(p.optString("title"), p.optString("original_title")).filter { it.isNotBlank() }.distinct()
            if (date.isBlank() || date > today || names.isEmpty()) null
            else SagaPart(Trend(names, date.take(4).toIntOrNull()), date, p.optString("poster_path").takeIf { it.isNotBlank() && it != "null" }?.let { IMG + "w342" + it })
        }.sortedBy { it.date }
        return if (parts.size < 2) null else Saga(o.optString("name").removeSuffix(" - Colección").removePrefix("Colección ").trim(), parts)
    }

    private val sagaMem = ConcurrentHashMap<Long, java.util.Optional<Saga>>()

    /** La saga de una película; null si no es de ninguna */
    suspend fun saga(movie: Long): Saga? = withContext(Dispatchers.IO) {
        sagaMem[movie]?.let { return@withContext it.orElse(null) }
        if (key.isBlank()) return@withContext null
        try {
            val c = get(key, "movie/$movie?language=es-ES").optJSONObject("belongs_to_collection")?.optLong("id") ?: 0L
            val s = if (c <= 0) null else parseSaga(get(key, "collection/$c?language=es-ES").toString(), dayFormat().format(java.util.Date()))
            sagaMem[movie] = java.util.Optional.ofNullable(s)
            s
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { null }
    }

    /** Resultados de un solo tipo (no traen media_type) */
    fun parseTitles(json: String, series: Boolean): List<Trend> {
        val res = JSONObject(json).optJSONArray("results") ?: return emptyList()
        return (0 until res.length()).map { res.getJSONObject(it) }.mapNotNull { o ->
            val names = listOf(o.optString(if (series) "name" else "title"), o.optString(if (series) "original_name" else "original_title")).filter { it.isNotBlank() }.distinct()
            if (names.isEmpty()) null else Trend(names, o.optString(if (series) "first_air_date" else "release_date").take(4).toIntOrNull())
        }
    }

    /** Cómo se llama en español y en su idioma; se guarda (no cambia) */
    suspend fun names(ctx: Context, id: Long, series: Boolean): List<String> = withContext(Dispatchers.IO) {
        val sp = ctx.getSharedPreferences("tmdb", Context.MODE_PRIVATE)
        val type = if (series) "tv" else "movie"
        sp.getString("names/$type/$id", null)?.let { return@withContext it.split('\n') }
        if (key.isBlank()) return@withContext emptyList()
        try {
            val d = get(key, "$type/$id?language=es-ES")
            listOf(d.optString(if (series) "name" else "title"), d.optString(if (series) "original_name" else "original_title")).filter { it.isNotBlank() }.distinct()
                .also { l -> if (l.isNotEmpty()) sp.edit().putString("names/$type/$id", l.joinToString("\n")).apply() }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }

    private val alikeMem = ConcurrentHashMap<String, List<Trend>>()

    /** Las que TMDB recomienda a quien vio esa, la más parecida primero */
    suspend fun alike(id: Long, series: Boolean): List<Trend> = withContext(Dispatchers.IO) {
        val k = "${if (series) "tv" else "movie"}/$id"
        alikeMem[k]?.let { return@withContext it }
        if (key.isBlank()) return@withContext emptyList()
        try { (1..2).flatMap { parseTitles(get(key, "$k/recommendations?language=es-ES&page=$it").toString(), series) }.distinct().also { alikeMem[k] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { emptyList() }
    }

    /** Lo que calza con los filtros, lo más votado primero ([VodFilter.query]); hasta 300 títulos. null = no se pudo consultar */
    suspend fun discover(f: VodFilter): List<Trend>? = withContext(Dispatchers.IO) {
        if (key.isBlank()) return@withContext null
        try {
            kotlinx.coroutines.coroutineScope {
                val gate = kotlinx.coroutines.sync.Semaphore(4)
                val q = f.query()
                (1..15).map { p -> async { gate.withPermit { parseTitles(get(key, "$q&language=es-ES&page=$p").toString(), f.series) } } }.awaitAll().flatten().distinct()
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { null }
    }

    data class EpMeta(val name: String?, val overview: String?, val still: String?)

    private val tvIds = ConcurrentHashMap<String, Long>()
    private val seasonMem = ConcurrentHashMap<String, Map<Int, EpMeta>>()

    /**
     * Nombres, sinopsis e imagen de los episodios de una temporada (para series de listas M3U, que
     * solo traen "S01E02"). Una consulta por temporada, guardada en memoria y en disco.
     */
    suspend fun season(ctx: Context, rawName: String, season: Int): Map<Int, EpMeta>? = withContext(Dispatchers.IO) {
        val apiKey = key
        if (apiKey.isBlank()) return@withContext null
        val k = "$rawName|$season"
        seasonMem[k]?.let { return@withContext it }
        val sp = ctx.getSharedPreferences("tmdbseason", Context.MODE_PRIVATE)
        fun parse(j: String): Map<Int, EpMeta>? = try {
            val arr = org.json.JSONArray(j)
            (0 until arr.length()).associate { i ->
                val o = arr.getJSONObject(i)
                o.getInt("n") to EpMeta(o.optString("t").ifBlank { null }, o.optString("o").ifBlank { null }, o.optString("s").ifBlank { null })
            }
        } catch (_: Exception) { null }
        sp.getString(k, null)?.let { j -> parse(j)?.let { seasonMem[k] = it; return@withContext it } }
        try {
            val id = mem["tv:$rawName"]?.tmdbId ?: tvIds[rawName] ?: run {
                val (name, year) = cleanName(rawName)
                val yearParam = if (year == null) "" else "&first_air_date_year=$year"
                get(apiKey, "search/tv?query=${URLEncoder.encode(name, "UTF-8")}&language=es-ES$yearParam")
                    .optJSONArray("results")?.optJSONObject(0)?.optLong("id")?.takeIf { it > 0 }
            } ?: return@withContext null
            tvIds[rawName] = id
            val eps = get(apiKey, "tv/$id/season/$season?language=es-ES").optJSONArray("episodes") ?: return@withContext null
            val out = org.json.JSONArray()
            val map = (0 until eps.length()).associate { i ->
                val o = eps.getJSONObject(i)
                val n = o.optInt("episode_number")
                val still = o.optString("still_path").ifBlank { null }?.let { IMG + "w300" + it }
                out.put(JSONObject().put("n", n).put("t", o.optString("name")).put("o", o.optString("overview")).put("s", still ?: ""))
                n to EpMeta(o.optString("name").ifBlank { null }, o.optString("overview").ifBlank { null }, still)
            }
            seasonMem[k] = map
            sp.edit().putString(k, out.toString()).apply()
            map
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { null }
    }

    /** Prueba la clave; devuelve null si funciona o el error */
    suspend fun test(apiKey: String): String? = withContext(Dispatchers.IO) {
        try { get(apiKey, "configuration?x=1"); null } catch (e: Exception) { e.message ?: "No se pudo conectar" }
    }

    private fun toCache(m: Meta): String = JSONObject().apply {
        put("t", m.title); put("y", m.year); put("o", m.overview); put("r", m.rating ?: 0.0)
        put("p", m.poster); put("b", m.backdrop); put("g", m.genres.joinToString("|")); put("c", m.cast.joinToString("|"))
        put("k", m.trailerKey); put("rt", m.runtime ?: 0); put("id", m.tmdbId ?: 0L); put("v", 2)
    }.toString()

    private fun parseCached(j: String): Meta? = try {
        val o = JSONObject(j)
        Meta(
            o.getString("t"), o.optString("y").ifBlank { null }, o.optString("o").ifBlank { null },
            o.optDouble("r").takeIf { it > 0 }, o.optString("p").ifBlank { null }, o.optString("b").ifBlank { null },
            o.optString("g").split('|').filter { it.isNotBlank() }, o.optString("c").split('|').filter { it.isNotBlank() },
            o.optString("k").ifBlank { null }, o.optInt("rt").takeIf { it > 0 },
            o.optLong("id").takeIf { it > 0 },
        )
    } catch (_: Exception) { null }
}
