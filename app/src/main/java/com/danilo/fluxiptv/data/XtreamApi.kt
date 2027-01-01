package com.danilo.fluxiptv.data

import android.util.JsonReader
import android.util.JsonToken
import java.io.InputStreamReader

/** Lectura en streaming de la API Xtream: no carga el JSON completo en memoria. */
object XtreamApi {

    fun base(p: Playlist): String = p.url.trim().trimEnd('/').let {
        if (it.startsWith("http://") || it.startsWith("https://")) it else "http://$it"
    }

    fun apiUrl(p: Playlist, action: String, extra: String = ""): String =
        "${base(p)}/player_api.php?username=${enc(p.username)}&password=${enc(p.password)}&action=$action$extra"

    fun authUrl(p: Playlist): String =
        "${base(p)}/player_api.php?username=${enc(p.username)}&password=${enc(p.password)}"

    fun xmltvUrl(p: Playlist): String =
        "${base(p)}/xmltv.php?username=${enc(p.username)}&password=${enc(p.password)}"

    fun liveUrl(p: Playlist, streamId: String, format: String): String =
        "${base(p)}/live/${p.username}/${p.password}/$streamId.$format"

    fun movieUrl(p: Playlist, streamId: String, ext: String?): String =
        "${base(p)}/movie/${p.username}/${p.password}/$streamId.${ext?.ifBlank { null } ?: "mp4"}"

    fun episodeUrl(p: Playlist, episodeId: String, ext: String?): String =
        if (episodeId.startsWith("http") || episodeId.startsWith("${StalkerApi.SCHEME}://")) episodeId else "${base(p)}/series/${p.username}/${p.password}/$episodeId.${ext?.ifBlank { null } ?: "mp4"}"

    private fun enc(s: String) = java.net.URLEncoder.encode(s, "UTF-8")

    /**
     * Lista M3U que en verdad es una cuenta Xtream («…/get.php?username=…&password=…»): la misma lista
     * como Xtream (carga más rápido, trae portadas, guía y repeticiones). Null si es un M3U común.
     */
    fun asXtream(p: Playlist): Playlist? {
        if (p.type != PlaylistType.M3U) return null
        val uri = runCatching { java.net.URI(p.url.trim()) }.getOrNull() ?: return null
        val scheme = uri.scheme?.lowercase() ?: return null
        if (scheme != "http" && scheme != "https" || uri.host.isNullOrBlank()) return null
        val path = uri.rawPath.orEmpty()
        if (!path.endsWith("/get.php")) return null
        val q = uri.rawQuery.orEmpty().split('&').mapNotNull {
            val i = it.indexOf('=')
            if (i <= 0) null else it.substring(0, i).lowercase() to runCatching { java.net.URLDecoder.decode(it.substring(i + 1), "UTF-8") }.getOrDefault("")
        }.toMap()
        val user = q["username"].orEmpty(); val pass = q["password"].orEmpty()
        if (user.isBlank() || pass.isBlank()) return null
        val port = if (uri.port > 0) ":${uri.port}" else ""
        val server = "$scheme://${uri.host}$port${path.removeSuffix("/get.php")}"
        // la guía xmltv.php de esta misma cuenta: Xtream la pone sola
        val epg = p.epgUrl.takeUnless { it.contains("/xmltv.php") && runCatching { java.net.URI(it.trim()).host }.getOrNull() == uri.host }.orEmpty()
        return p.copy(type = PlaylistType.XTREAM, url = server, username = user, password = pass, epgUrl = epg)
    }

    // ---------------------------------------------------------------------------------

    data class RawCategory(val id: String, val name: String)

    fun readCategories(reader: JsonReader): List<RawCategory> {
        val out = ArrayList<RawCategory>()
        if (reader.peek() != JsonToken.BEGIN_ARRAY) { reader.skipValue(); return out }
        reader.beginArray()
        while (reader.hasNext()) {
            var id = ""; var name = ""
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "category_id" -> id = reader.str() ?: ""
                    "category_name" -> name = reader.str() ?: ""
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (id.isNotEmpty()) out += RawCategory(id, name.trim())
        }
        reader.endArray()
        return out
    }

    /**
     * Lee un arreglo de streams y entrega lotes al [onBatch] (para insertar en la BD
     * mientras se sigue descargando).
     */
    suspend fun readStreams(
        reader: JsonReader,
        playlistId: Long,
        kind: String,
        gen: Long,
        batchSize: Int = 1500,
        onBatch: suspend (List<Stream>) -> Unit,
    ): Int {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) { reader.skipValue(); return 0 }
        var batch = ArrayList<Stream>(batchSize)
        var index = 0
        reader.beginArray()
        while (reader.hasNext()) {
            var id = ""; var name = ""; var icon: String? = null; var cat = ""
            var epg: String? = null; var num = 0; var ext: String? = null
            var plot: String? = null; var rating: String? = null
            var archive = false; var archiveDays = 0
            var genre: String? = null
            var added = 0L
            reader.beginObject()
            while (reader.hasNext()) {
                when (reader.nextName()) {
                    "stream_id", "series_id" -> id = reader.str() ?: ""
                    "name" -> name = reader.str() ?: ""
                    "stream_icon", "cover" -> icon = reader.str()
                    "category_id" -> cat = reader.str() ?: ""
                    "epg_channel_id" -> epg = reader.str()
                    "num" -> num = reader.str()?.toIntOrNull() ?: 0
                    "container_extension" -> ext = reader.str()
                    "plot" -> plot = reader.str()
                    "rating" -> rating = reader.str()
                    "tv_archive" -> archive = reader.str() == "1"
                    "tv_archive_duration" -> archiveDays = reader.str()?.toIntOrNull() ?: 0
                    "added", "last_modified" -> added = maxOf(added, reader.str()?.toLongOrNull() ?: 0L)
                    "genre" -> genre = if (kind == Kind.LIVE) { reader.skipValue(); null } else reader.str()?.trim()?.ifBlank { null }
                    else -> reader.skipValue()
                }
            }
            reader.endObject()
            if (id.isEmpty()) continue
            index++
            batch += Stream(
                playlistId = playlistId, kind = kind, streamId = id, name = name.trim(),
                logo = icon?.takeIf { it.startsWith("http") }, categoryId = cat, url = null,
                epgId = epg?.trim()?.lowercase()?.ifEmpty { null },
                num = if (num > 0) num else index, sortOrder = if (kind == Kind.LIVE && num > 0) num else index,
                ext = ext, plot = plot, rating = rating?.takeIf { it != "0" && it.isNotBlank() },
                userAgent = null, gen = gen,
                archiveDays = if (archive && kind == Kind.LIVE) archiveDays.coerceAtLeast(1) else 0,
                genre = genre,
                added = if (kind == Kind.LIVE) 0L else added,
            )
            if (batch.size >= batchSize) { onBatch(batch); batch = ArrayList(batchSize) }
        }
        reader.endArray()
        if (batch.isNotEmpty()) onBatch(batch)
        return index
    }

    data class Episode(
        val id: String, val season: Int, val number: Int, val title: String,
        val ext: String?, val image: String?, val plot: String?, val duration: String?,
    )

    data class SeriesInfo(
        val plot: String?, val cover: String?, val seasons: Map<Int, List<Episode>>,
        /** ficha completa del bloque "info" (reparto, director, género, fondo…) */
        val details: VodInfo? = null,
    )

    /** Ficha de una película o serie tal como la entrega el panel Xtream (get_vod_info / get_series_info) */
    data class VodInfo(
        val title: String?, val year: String?, val rating: String?, val durationMin: Int?, val genre: String?,
        val cast: String?, val director: String?, val plot: String?, val backdrop: String?, val poster: String?,
        /** tamaño del video según el panel (bloque "video"); 0 = no lo informa */
        val videoW: Int = 0, val videoH: Int = 0,
    )

    /** Bloque "video" de la ficha: { "width": 1920, "height": 1080, ... } → (ancho, alto) */
    private fun readVideoSize(reader: JsonReader): Pair<Int, Int> {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) { reader.skipValue(); return 0 to 0 }
        var w = 0; var h = 0
        reader.beginObject()
        while (reader.hasNext()) when (reader.nextName()) {
            "width", "coded_width" -> reader.str()?.toIntOrNull()?.let { if (w == 0) w = it }
            "height", "coded_height" -> reader.str()?.toIntOrNull()?.let { if (h == 0) h = it }
            else -> reader.skipValue()
        }
        reader.endObject()
        return w to h
    }

    /** Texto o, si es un arreglo, su primer elemento no vacío (backdrop_path viene de las dos formas) */
    private fun JsonReader.strOrFirst(): String? = when (peek()) {
        JsonToken.BEGIN_ARRAY -> {
            beginArray(); var first: String? = null
            while (hasNext()) { val v = str(); if (first == null && !v.isNullOrBlank()) first = v }
            endArray(); first
        }
        else -> str()
    }

    /** Lee el objeto "info" (mismas claves en películas y series, según el panel) */
    fun readInfoObject(reader: JsonReader): VodInfo {
        var title: String? = null; var year: String? = null; var rating: String? = null; var dur: Int? = null
        var genre: String? = null; var cast: String? = null; var director: String? = null; var plot: String? = null
        var backdrop: String? = null; var poster: String? = null
        var vw = 0; var vh = 0
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "name", "title", "o_name" -> reader.str()?.takeIf { it.isNotBlank() }?.let { if (title == null) title = it }
                "releasedate", "releaseDate", "release_date", "year" -> reader.str()?.takeIf { it.isNotBlank() }?.let { if (year == null) year = it.take(4) }
                "rating" -> reader.str()?.takeIf { it.isNotBlank() && it != "0" }?.let { rating = it }
                "duration_secs" -> reader.str()?.toIntOrNull()?.takeIf { it > 0 }?.let { dur = it / 60 }
                "duration" -> reader.str()?.let { d ->
                    // "01:30:00" o "90"
                    val parts = d.split(':').mapNotNull { it.trim().toIntOrNull() }
                    val m = when (parts.size) { 3 -> parts[0] * 60 + parts[1]; 2 -> parts[0] * 60 + parts[1]; 1 -> parts[0]; else -> 0 }
                    if (m > 0 && dur == null) dur = m
                }
                "episode_run_time" -> reader.str()?.toIntOrNull()?.takeIf { it > 0 }?.let { if (dur == null) dur = it }
                "genre" -> genre = reader.str()?.ifBlank { null }
                "cast", "actors" -> reader.str()?.ifBlank { null }?.let { if (cast == null) cast = it }
                "director" -> director = reader.str()?.ifBlank { null }
                "plot", "description" -> reader.str()?.ifBlank { null }?.let { if (plot == null) plot = it }
                "backdrop_path" -> backdrop = reader.strOrFirst()?.ifBlank { null }
                "movie_image", "cover_big", "cover" -> reader.str()?.ifBlank { null }?.let { if (poster == null) poster = it }
                "video" -> readVideoSize(reader).let { (w, h) -> vw = w; vh = h }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return VodInfo(title, year, rating, dur, genre, cast, director, plot, backdrop, poster, vw, vh)
    }

    /** Respuesta de get_vod_info: { "info": {...}, "movie_data": { "name": ... } } */
    fun readVodInfo(reader: JsonReader): VodInfo? {
        var info: VodInfo? = null; var name: String? = null
        if (reader.peek() != JsonToken.BEGIN_OBJECT) { reader.skipValue(); return null }
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "info" -> if (reader.peek() == JsonToken.BEGIN_OBJECT) info = readInfoObject(reader) else reader.skipValue()
                "movie_data" -> if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                    reader.beginObject()
                    while (reader.hasNext()) if (reader.nextName() == "name") name = reader.str() else reader.skipValue()
                    reader.endObject()
                } else reader.skipValue()
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        return info?.let { if (it.title == null && name != null) it.copy(title = name) else it }
    }

    fun readSeriesInfo(reader: JsonReader): SeriesInfo {
        var plot: String? = null; var cover: String? = null; var details: VodInfo? = null
        val eps = ArrayList<Episode>()
        var epVideo = 0 to 0   // las series no traen "video" en su ficha: se toma del primer episodio que lo informe
        val onVideo: (Pair<Int, Int>) -> Unit = { if (epVideo.second == 0 && it.second > 0) epVideo = it }
        reader.beginObject()
        while (reader.hasNext()) {
            when (reader.nextName()) {
                "info" -> if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                    val d = readInfoObject(reader)
                    details = d; plot = d.plot; cover = d.poster
                } else reader.skipValue()
                "episodes" -> when (reader.peek()) {
                    // { "1": [..], "2": [..] }
                    JsonToken.BEGIN_OBJECT -> {
                        reader.beginObject()
                        while (reader.hasNext()) {
                            val season = reader.nextName().toIntOrNull() ?: 0
                            readEpisodeArray(reader, season, eps, onVideo)
                        }
                        reader.endObject()
                    }
                    // [[..], [..]]
                    JsonToken.BEGIN_ARRAY -> {
                        reader.beginArray()
                        var s = 1
                        while (reader.hasNext()) readEpisodeArray(reader, s++, eps, onVideo)
                        reader.endArray()
                    }
                    else -> reader.skipValue()
                }
                else -> reader.skipValue()
            }
        }
        reader.endObject()
        val seasons = eps.groupBy { it.season }.toSortedMap().mapValues { (_, v) -> v.sortedBy { it.number } }
        if (details != null && details!!.videoH == 0 && epVideo.second > 0)
            details = details!!.copy(videoW = epVideo.first, videoH = epVideo.second)
        return SeriesInfo(plot, cover, seasons, details)
    }

    private fun readEpisodeArray(reader: JsonReader, seasonKey: Int, out: MutableList<Episode>, onVideo: (Pair<Int, Int>) -> Unit = {}) {
        if (reader.peek() != JsonToken.BEGIN_ARRAY) { reader.skipValue(); return }
        reader.beginArray()
        while (reader.hasNext()) {
            var id = ""; var num = 0; var title = ""; var ext: String? = null
            var img: String? = null; var plot: String? = null; var dur: String? = null; var season = seasonKey
            reader.beginObject()
            while (reader.hasNext()) when (reader.nextName()) {
                "id" -> id = reader.str() ?: ""
                "episode_num" -> num = reader.str()?.toIntOrNull() ?: 0
                "title" -> title = reader.str() ?: ""
                "container_extension" -> ext = reader.str()
                "season" -> season = reader.str()?.toIntOrNull() ?: seasonKey
                "info" -> if (reader.peek() == JsonToken.BEGIN_OBJECT) {
                    reader.beginObject()
                    while (reader.hasNext()) when (reader.nextName()) {
                        "movie_image" -> img = reader.str()
                        "plot" -> plot = reader.str()
                        "duration" -> dur = reader.str()
                        "video" -> onVideo(readVideoSize(reader))
                        else -> reader.skipValue()
                    }
                    reader.endObject()
                } else reader.skipValue()
                else -> reader.skipValue()
            }
            reader.endObject()
            if (id.isNotEmpty()) out += Episode(id, season, num, title, ext, img, plot, dur)
        }
        reader.endArray()
    }

    /** [activeConnections] -1 = no se sabe; [expires] en segundos epoch, null = sin vencimiento. */
    data class AuthInfo(
        val error: String?, val timezone: String?, val maxConnections: Int = 0,
        val activeConnections: Int = -1, val expires: Long? = null,
    )

    /** "1 de 2 en uso", "máximo 3" o null si el servidor no dijo nada. */
    fun connectionsText(active: Int, max: Int): String? = when {
        max <= 0 -> null
        active < 0 -> "máximo $max"
        else -> "$active de $max en uso"
    }

    fun expiryText(expires: Long?, tz: java.util.TimeZone = java.util.TimeZone.getDefault()): String =
        if (expires == null || expires <= 0) "sin vencimiento"
        else java.text.SimpleDateFormat("dd/MM/yyyy", java.util.Locale.getDefault()).apply { timeZone = tz }
            .format(java.util.Date(expires * 1000))

    /** Lee user_info (credenciales) y server_info (zona horaria, necesaria para el catch-up). */
    fun readAuth(reader: JsonReader): AuthInfo {
        if (reader.peek() != JsonToken.BEGIN_OBJECT) return AuthInfo("Respuesta inesperada del servidor", null)
        var auth: String? = null; var status: String? = null; var tz: String? = null; var maxCon = 0
        var activeCon = -1; var exp: Long? = null
        reader.beginObject()
        while (reader.hasNext()) {
            val name = reader.nextName()
            if (name == "user_info" && reader.peek() == JsonToken.BEGIN_OBJECT) {
                reader.beginObject()
                while (reader.hasNext()) when (reader.nextName()) {
                    "auth" -> auth = reader.str()
                    "status" -> status = reader.str()
                    "max_connections" -> maxCon = reader.str()?.toIntOrNull() ?: 0
                    "active_cons" -> activeCon = reader.str()?.toIntOrNull() ?: -1
                    "exp_date" -> exp = reader.str()?.toLongOrNull()
                    else -> reader.skipValue()
                }
                reader.endObject()
            } else if (name == "server_info" && reader.peek() == JsonToken.BEGIN_OBJECT) {
                reader.beginObject()
                while (reader.hasNext()) when (reader.nextName()) {
                    "timezone" -> tz = reader.str()
                    else -> reader.skipValue()
                }
                reader.endObject()
            } else reader.skipValue()
        }
        reader.endObject()
        val err = when {
            auth == "0" -> "Usuario o clave incorrectos"
            status != null && !status.equals("Active", true) -> "Cuenta no activa ($status)"
            else -> null
        }
        return AuthInfo(err, tz?.ifBlank { null }, maxCon, activeCon, exp)
    }

    /** Verifica credenciales; devuelve mensaje de error o null si todo bien. */
    fun checkAuth(reader: JsonReader): String? = readAuth(reader).error

    /**
     * URLs de catch-up (dos formatos que usan los paneles Xtream; si el primero falla se prueba
     * el segundo). La hora va en la zona horaria del SERVIDOR.
     */
    fun timeshiftUrls(p: Playlist, streamId: String, startMs: Long, durationMin: Int, serverTz: String?): Pair<String, String> {
        val fmt = java.text.SimpleDateFormat("yyyy-MM-dd:HH-mm", java.util.Locale.US).apply {
            timeZone = serverTz?.let { java.util.TimeZone.getTimeZone(it) } ?: java.util.TimeZone.getDefault()
        }
        val start = fmt.format(java.util.Date(startMs))
        val a = "${base(p)}/timeshift/${p.username}/${p.password}/$durationMin/$start/$streamId.ts"
        val b = "${base(p)}/streaming/timeshift.php?username=${enc(p.username)}&password=${enc(p.password)}" +
            "&stream=$streamId&start=$start&duration=$durationMin"
        return a to b
    }

    fun reader(stream: java.io.InputStream) = JsonReader(InputStreamReader(stream, Charsets.UTF_8)).apply { isLenient = true }
}

/** Lee cualquier valor primitivo como texto; ignora objetos/arreglos. */
internal fun JsonReader.str(): String? = when (peek()) {
    JsonToken.NULL -> { nextNull(); null }
    JsonToken.STRING, JsonToken.NUMBER -> nextString()
    JsonToken.BOOLEAN -> nextBoolean().toString()
    else -> { skipValue(); null }
}
