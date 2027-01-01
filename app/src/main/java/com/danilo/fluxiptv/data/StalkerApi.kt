package com.danilo.fluxiptv.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Portales Stalker/Ministra (cuentas por MAC, como las cajas MAG): TV en vivo, películas y series.
 * La MAC y el token nunca se escriben en registros ni mensajes.
 */
object StalkerApi {
    const val UA = "Mozilla/5.0 (QtEmbedded; U; Linux; C) AppleWebKit/533.3 (KHTML, like Gecko) MAG200 stbapp ver: 2 rev: 250 Safari/533.3"
    /** Categoría para los canales cuya categoría no existe en el portal */
    const val OTHERS = "__otros__"
    const val SCHEME = "stalker"

    data class ProfileInfo(val status: Int, val blocked: Boolean)

    data class RawChannel(
        val id: String, val name: String, val number: Int, val genreId: String,
        val cmd: String, val logo: String?, val xmltvId: String?,
    )

    /** "00-1a-79-00-00-02" → "00:1A:79:00:00:02"; null si no son 12 dígitos hexadecimales. */
    fun normalizeMac(input: String): String? {
        val hex = input.trim().replace(Regex("[:\\-\\s.]"), "").uppercase()
        if (!hex.matches(Regex("[0-9A-F]{12}"))) return null
        return hex.chunked(2).joinToString(":")
    }

    /** Lista a partir de lo escrito en el formulario (TV o celular). */
    fun playlistFromForm(name: String, portal: String, mac: String, epg: String, id: Long = 0): Result<Playlist> {
        val m = normalizeMac(mac) ?: return Result.failure(IllegalArgumentException("La MAC debe tener 12 caracteres (0-9 y A-F)"))
        return Result.success(
            Playlist(
                id = id, name = name.trim().ifEmpty { "Portal" }, type = PlaylistType.STALKER, url = portal.trim(),
                username = m, password = "", epgUrl = epg.trim(),
            )
        )
    }

    /** "http://host:80/c/" →"http://host:80" (sin /c/, sin / final, con http:// si falta). */
    fun rootOf(portal: String): String {
        var s = portal.trim()
        if (!s.contains("://")) s = "http://$s"
        s = s.trimEnd('/')
        if (s.endsWith("/c")) s = s.dropLast(2)
        return s.trimEnd('/')
    }

    /** Direcciones donde suele estar la API, en el orden en que se prueban. */
    fun endpoints(portal: String): List<String> {
        val r = rootOf(portal)
        return listOf("$r/portal.php", "$r/c/portal.php", "$r/server/load.php", "$r/stalker_portal/server/load.php")
    }

    private val subscriptDigits = Regex("[₀-₉]+")
    private val spaces = Regex("\\s{2,}")

    /** Quita los números en subíndice que algunos paneles pegan al nombre ("CDF HD ₄₁₀₁₅₉"). */
    fun cleanName(name: String): String = name.replace(subscriptDigits, " ").replace(spaces, " ").trim()

    private val htmlEntity = Regex("&#(x?[0-9A-Fa-f]+);")

    private fun decodeEntities(s: String): String = s.replace(htmlEntity) { m ->
        val v = m.groupValues[1]
        val cp = if (v.startsWith("x") || v.startsWith("X")) v.drop(1).toIntOrNull(16) else v.toIntOrNull()
        if (cp == null) m.value else String(Character.toChars(cp))
    }

    private fun js(json: String): Any? = try { JSONObject(json).opt("js") } catch (_: Exception) { null }

    /** Arreglo de la respuesta: viene como "js": [...] o "js": {"data": [...]} */
    private fun jsArray(json: String): JSONArray = when (val j = js(json)) {
        is JSONArray -> j
        is JSONObject -> j.optJSONArray("data") ?: JSONArray()
        else -> JSONArray()
    }

    private fun JSONObject.str(key: String): String? =
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() && it != "N/A" }

    fun readToken(json: String): String? = (js(json) as? JSONObject)?.str("token")

    fun readProfile(json: String): ProfileInfo {
        val j = js(json) as? JSONObject ?: return ProfileInfo(-1, false)
        val blocked = j.optString("blocked").let { it == "1" || it == "true" }
        return ProfileInfo(j.optInt("status", -1), blocked)
    }

    /** Vencimiento tal como lo dice el portal ("July 9, 2027, 12:32 pm"), o null. */
    fun readExpiry(json: String): String? {
        val j = js(json) as? JSONObject ?: return null
        return j.str("phone") ?: j.str("end_date")
    }

    /** "July 9, 2027, 12:32 pm" o "2027-07-09 12:32:00" → segundos epoch; null si no se entiende. */
    fun expirySeconds(text: String, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): Long? {
        for (f in listOf("MMMM d, yyyy, h:mm a", "yyyy-MM-dd HH:mm:ss")) {
            val fmt = java.text.SimpleDateFormat(f, java.util.Locale.US).apply { timeZone = tz; isLenient = false }
            val d = runCatching { fmt.parse(text.trim()) }.getOrNull() ?: continue
            return d.time / 1000
        }
        return null
    }

    fun readGenres(json: String): List<Pair<String, String>> {
        val a = jsArray(json)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.str("id") ?: return@mapNotNull null
            if (id == "*") null else id to decodeEntities(o.optString("title")).trim()
        }
    }

    /** Una página de get_ordered_list: cuántos canales hay en total, cuántos trae cada página y los de esta */
    data class Page(val total: Int, val perPage: Int, val channels: List<RawChannel>) {
        val pages: Int get() = if (perPage <= 0 || total <= 0) (if (channels.isEmpty()) 0 else 1) else (total + perPage - 1) / perPage
    }

    fun pageQuery(genre: String, page: Int): String =
        "type=itv&action=get_ordered_list&genre=${URLEncoder.encode(genre, "UTF-8")}&force_ch_link_check=&fav=0&sortby=number&hd=0&p=$page"

    fun readPage(json: String): Page {
        val j = js(json) as? JSONObject
        val l = readChannels(json)
        return Page(j?.optInt("total_items") ?: 0, (j?.optInt("max_page_items") ?: 0).takeIf { it > 0 } ?: l.size, l)
    }

    /** Qué forma tiene una respuesta, sin sus datos: para los registros */
    fun shape(json: String): String = "${json.length} letras, " + when (val j = js(json)) {
        is JSONArray -> "lista de ${j.length()}"
        is JSONObject -> "objeto de ${j.length()} campos" + (j.optJSONArray("data")?.let { ", data ${it.length()}" } ?: "") +
            listOf("status", "blocked", "total_items", "max_page_items").filter { j.has(it) }.joinToString("") { ", $it=${j.optString(it).take(8)}" }
        null -> "sin js"
        else -> "js=${j.toString().take(12)}"
    }

    /** Nombres de los primeros títulos de una página y qué campos trae cada uno (sin sus valores) */
    fun sample(json: String): String {
        val a = jsArray(json)
        val l = (0 until minOf(a.length(), 4)).mapNotNull { a.optJSONObject(it) }
        return l.joinToString(" | ") { it.optString("name").take(40) } + (l.firstOrNull()?.let { " · campos: " + it.keys().asSequence().drop(40).joinToString(",") } ?: "")
    }

    fun readChannels(json: String): List<RawChannel> {
        val a = jsArray(json)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.str("id") ?: return@mapNotNull null
            val cmd = o.str("cmd") ?: return@mapNotNull null
            RawChannel(
                id = id, name = o.optString("name").trim(), number = o.optString("number").toIntOrNull() ?: 0,
                genreId = o.str("tv_genre_id") ?: "", cmd = cmd, logo = o.str("logo"), xmltvId = o.str("xmltv_id"),
            )
        }
    }

    /** Enlace reproducible de create_link (sin el "ffmpeg " del principio). */
    fun readLink(json: String): String? {
        val c = (js(json) as? JSONObject)?.str("cmd") ?: return null
        return c.substringAfterLast(' ').trim().takeIf { it.startsWith("http") }
    }

    /** El portal no reconoce la sesión (token vencido o MAC rechazada). */
    fun isAuthFailure(code: Int, body: String): Boolean {
        if (code == 401 || code == 403) return true
        if (code != 200) return false
        if (body.contains("Authorization failed", ignoreCase = true)) return true
        // sin armar el JSON entero (la lista de canales pesa varios MB): "js" va al principio
        if (body.take(300).contains("\"js\"")) return false
        if (body.length > 2_000) return false
        return try { !JSONObject(body).has("js") } catch (_: Exception) { false }
    }

    fun linkUrl(pid: Long, cmd: String): String = "$SCHEME://$pid/" + URLEncoder.encode(cmd, "UTF-8")

    fun parseLinkUrl(url: String): Pair<Long, String>? {
        if (!url.startsWith("$SCHEME://")) return null
        val rest = url.removePrefix("$SCHEME://")
        val pid = rest.substringBefore('/').toLongOrNull() ?: return null
        return pid to URLDecoder.decode(rest.substringAfter('/'), "UTF-8")
    }

    // ------------------------------------------------------------------ películas y series

    fun vodType(kind: String) = if (kind == Kind.SERIES) "series" else "vod"

    fun vodQuery(kind: String, cat: String, page: Int, search: String = ""): String {
        val c = URLEncoder.encode(cat, "UTF-8")
        return "type=${vodType(kind)}&action=get_ordered_list&movie_id=0&season_id=0&episode_id=0&category=$c&genre=*&fav=0&sortby=added&hd=0&not_ended=0" +
            (if (search.isEmpty()) "" else "&search=" + URLEncoder.encode(search, "UTF-8")) + "&p=$page"
    }

    fun itemQuery(type: String, movie: String, season: String, episode: String, page: Int = 1): String {
        fun e(s: String) = URLEncoder.encode(s, "UTF-8")
        return "type=$type&action=get_ordered_list&movie_id=${e(movie)}&season_id=${e(season)}&episode_id=${e(episode)}&category=*&genre=*&sortby=added&p=$page"
    }

    /** Lo que hace falta para pedir el enlace de una película o episodio (los enlaces vencen: se piden al abrir) */
    data class VodRef(val type: String, val movie: String, val season: String, val episode: String, val series: String, val cmd: String) {
        override fun toString() = listOf(MARK, type, movie, season, episode, series, cmd).joinToString("|")
        companion object {
            private const val MARK = "fluxvod"
            fun parse(s: String): VodRef? = s.split("|", limit = 7).takeIf { it.size == 7 && it[0] == MARK }?.let { VodRef(it[1], it[2], it[3], it[4], it[5], it[6]) }
        }
    }

    /** [raw] = cuántos venían en la página, sirvan o no */
    data class VodPage(val total: Int, val perPage: Int, val raw: Int, val items: List<Stream>) {
        val pages: Int get() = if (perPage <= 0 || total <= 0) (if (raw == 0) 0 else 1) else (total + perPage - 1) / perPage
    }

    private val year = Regex("(?:19|20)\\d{2}")

    private fun secondsOf(text: String?): Long = text?.let { t -> t.toLongOrNull()?.takeIf { it > 1_000_000_000 } ?: expirySeconds(t) } ?: 0L

    private fun image(o: JSONObject, root: String): String? = listOf("screenshot_uri", "pic", "cover", "cover_big", "poster").firstNotNullOfOrNull { f ->
        o.str(f)?.let { u -> if (u.startsWith("http")) u else if (u.startsWith("/") && u.length > 4) root.substringBefore("://") + "://" + root.substringAfter("://").substringBefore('/') + u else null }
    }

    private fun yes(o: JSONObject, f: String) = o.optString(f).let { it == "1" || it == "true" }

    /** Una página de títulos. [cat] = la categoría que se pidió; null = de todas (la dice cada título). */
    fun readVodPage(json: String, pid: Long, kind: String, cat: String?, root: String, gen: Long, offset: Int): VodPage {
        val j = js(json) as? JSONObject
        val a = jsArray(json)
        val items = (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val id = o.str("id") ?: return@mapNotNull null
            var name = decodeEntities(o.optString("name")).trim().ifEmpty { return@mapNotNull null }
            // una serie mezclada entre las películas no tiene un archivo que abrir
            if (kind == Kind.MOVIE && yes(o, "is_series")) return@mapNotNull null
            val y = o.str("year")?.let { year.find(it)?.value }
            if (y != null && !year.containsMatchIn(name)) name += " ($y)"
            val added = secondsOf(o.str("added"))
            Stream(
                playlistId = pid, kind = kind, streamId = id, name = name, logo = image(o, root),
                categoryId = cat ?: o.str("category_id") ?: "",
                url = if (kind == Kind.MOVIE) linkUrl(pid, VodRef("vod", id, "0", "0", "", o.str("cmd") ?: "").toString()) else null,
                epgId = null, num = 0, sortOrder = if (added > 0) -added.toInt() else offset + i, ext = null, plot = o.str("description"),
                rating = listOf("rating_imdb", "rating_kinopoisk").firstNotNullOfOrNull { f -> o.str(f)?.toDoubleOrNull()?.takeIf { it > 0 } }?.toString(),
                userAgent = null, gen = gen, genre = o.str("genres_str"), added = added,
            )
        }
        return VodPage(j?.optInt("total_items") ?: 0, (j?.optInt("max_page_items") ?: 0).takeIf { it > 0 } ?: a.length(), a.length(), items)
    }

    /** Una temporada, un episodio o un archivo de un título */
    data class Part(val id: String, val name: String, val number: Int?, val cmd: String, val series: List<Int>, val image: String?, val plot: String?)

    private val anyNumber = Regex("\\d+")

    fun readParts(json: String, root: String): List<Part> {
        val a = jsArray(json)
        return (0 until a.length()).mapNotNull { i ->
            val o = a.optJSONObject(i) ?: return@mapNotNull null
            val name = decodeEntities(o.optString("name")).trim()
            val s = o.optJSONArray("series")
            Part(o.str("id") ?: return@mapNotNull null, name,
                listOf("series_number", "season_number", "episode_number").firstNotNullOfOrNull { o.str(it)?.toIntOrNull() } ?: anyNumber.find(name)?.value?.toIntOrNull(),
                o.str("cmd") ?: "", if (s == null) emptyList() else (0 until s.length()).mapNotNull { s.optString(it).toIntOrNull() }, image(o, root), o.str("description"))
        }
    }

    fun partPages(json: String): Int = (js(json) as? JSONObject)?.let { j -> val per = j.optInt("max_page_items"); if (per <= 0) 1 else (j.optInt("total_items") + per - 1) / per } ?: 1

    fun toLibrary(
        pid: Long, gen: Long, genres: List<Pair<String, String>>, channels: List<RawChannel>,
    ): Pair<List<Category>, List<Stream>> {
        val known = genres.map { it.first }.toHashSet()
        val cats = genres.mapIndexed { i, (id, title) -> Category(pid, Kind.LIVE, id, title, i, gen) }.toMutableList()
        val streams = channels.mapIndexed { i, c ->
            Stream(
                playlistId = pid, kind = Kind.LIVE, streamId = c.id, name = cleanName(c.name), logo = c.logo,
                categoryId = if (c.genreId in known) c.genreId else OTHERS, url = linkUrl(pid, c.cmd),
                epgId = c.xmltvId?.lowercase(), num = c.number, sortOrder = i, ext = null, plot = null,
                rating = null, userAgent = null, gen = gen,
            )
        }
        if (streams.any { it.categoryId == OTHERS }) cats += Category(pid, Kind.LIVE, OTHERS, "Otros", cats.size, gen)
        return cats to streams
    }
}
