package com.danilo.fluxiptv.data

import org.json.JSONArray
import org.json.JSONObject
import java.net.URLDecoder
import java.net.URLEncoder

/**
 * Portales Stalker/Ministra (cuentas por MAC, como las cajas MAG). Solo TV en vivo.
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
        if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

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
