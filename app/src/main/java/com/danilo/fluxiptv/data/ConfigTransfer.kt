package com.danilo.fluxiptv.data

import android.util.Base64
import com.danilo.fluxiptv.FluxApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.GZIPInputStream
import java.util.zip.GZIPOutputStream

/**
 * Exportar / importar toda la configuración (listas, ajustes, categorías ordenadas/ocultas y
 * favoritos) como un código de texto, para pasarla del celular a la TV box o a otro equipo.
 */
object ConfigTransfer {
    private const val PREFIX = "FLUX1:"
    private val KINDS = listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES)

    suspend fun export(app: FluxApp): String = withContext(Dispatchers.IO) {
        val root = JSONObject()
        val s = app.prefs.current
        root.put("settings", JSONObject().apply {
            put("liveFormat", s.liveFormat); put("buffer", s.bufferProfile); put("ua", s.userAgent)
            put("refreshH", s.refreshHours); put("epgRefreshH", s.epgRefreshHours)
            put("fallback", s.autoFallbackFormat); put("liveDelay", s.liveDelay); put("autoLive", s.autoLive)
            put("tmdbKey", s.tmdbKey); put("theme", s.theme)
        })
        val arr = JSONArray()
        for (p in app.db.playlists().all()) {
            val o = JSONObject()
            o.put("name", p.name); o.put("type", p.type); o.put("url", p.url)
            o.put("username", p.username); o.put("password", p.password)
            o.put("epgUrl", p.epgUrl); o.put("userAgent", p.userAgent)
            val hidden = JSONObject(); val order = JSONObject()
            KINDS.forEach { k ->
                hidden.put(k, JSONArray(app.userStore.hidden(p.id, k).toList()))
                order.put(k, JSONArray(app.userStore.order(p.id, k)))
            }
            o.put("hidden", hidden); o.put("order", order)
            o.put("favorites", JSONArray().apply {
                app.db.library().favoritesOf(p.id).forEach { f -> put(JSONObject().put("k", f.kind).put("id", f.streamId)) }
            })
            arr.put(o)
        }
        root.put("playlists", arr)
        val bos = ByteArrayOutputStream()
        GZIPOutputStream(bos).use { it.write(root.toString().toByteArray(Charsets.UTF_8)) }
        PREFIX + Base64.encodeToString(bos.toByteArray(), Base64.NO_WRAP)
    }

    /** Devuelve cuántas listas se importaron (lanza excepción si el código no es válido) */
    suspend fun import(app: FluxApp, code: String): Int = withContext(Dispatchers.IO) {
        val clean = code.trim().replace("\\s".toRegex(), "")
        require(clean.startsWith(PREFIX)) { "El código no es de Flux IPTV" }
        val bytes = Base64.decode(clean.removePrefix(PREFIX), Base64.NO_WRAP)
        val json = GZIPInputStream(ByteArrayInputStream(bytes)).use { it.readBytes().toString(Charsets.UTF_8) }
        val root = JSONObject(json)

        root.optJSONObject("settings")?.let { st ->
            app.prefs.update {
                it.copy(
                    liveFormat = st.optString("liveFormat", it.liveFormat),
                    bufferProfile = st.optString("buffer", it.bufferProfile),
                    userAgent = st.optString("ua", it.userAgent),
                    refreshHours = st.optInt("refreshH", it.refreshHours),
                    epgRefreshHours = st.optInt("epgRefreshH", it.epgRefreshHours),
                    autoFallbackFormat = st.optBoolean("fallback", it.autoFallbackFormat),
                    liveDelay = st.optString("liveDelay", it.liveDelay),
                    autoLive = st.optBoolean("autoLive", it.autoLive),
                    tmdbKey = st.optString("tmdbKey", it.tmdbKey),
                    theme = st.optString("theme", it.theme),
                )
            }
        }

        val existing = app.db.playlists().all()
        val arr = root.optJSONArray("playlists") ?: JSONArray()
        var lastId = -1L
        for (i in 0 until arr.length()) {
            val o = arr.getJSONObject(i)
            val type = o.optString("type"); val url = o.optString("url"); val user = o.optString("username")
            val same = existing.firstOrNull { it.type == type && it.url == url && it.username == user }
            val id = same?.id ?: app.db.playlists().insert(
                Playlist(
                    name = o.optString("name", "Lista"), type = type, url = url, username = user,
                    password = o.optString("password"), epgUrl = o.optString("epgUrl"), userAgent = o.optString("userAgent"),
                )
            )
            lastId = id
            val hidden = o.optJSONObject("hidden"); val order = o.optJSONObject("order")
            KINDS.forEach { k ->
                hidden?.optJSONArray(k)?.let { a -> for (j in 0 until a.length()) app.userStore.setHidden(id, k, a.getString(j), true) }
                order?.optJSONArray(k)?.let { a -> app.userStore.setOrder(id, k, (0 until a.length()).map { a.getString(it) }) }
            }
            o.optJSONArray("favorites")?.let { a ->
                val now = System.currentTimeMillis()
                for (j in 0 until a.length()) {
                    val f = a.getJSONObject(j)
                    app.db.library().addFavorite(Favorite(id, f.getString("k"), f.getString("id"), now + j))
                }
            }
        }
        if (lastId > 0) app.prefs.update { it.copy(activePlaylistId = lastId) }
        arr.length()
    }
}
