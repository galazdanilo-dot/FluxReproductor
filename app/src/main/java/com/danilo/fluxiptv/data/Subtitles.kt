package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONObject
import java.io.File

/**
 * Subtítulos descargables desde OpenSubtitles.com (solo cuando el usuario los pide).
 * Necesita una clave API gratuita: opensubtitles.com → perfil → "API consumers".
 */
object Subtitles {
    private const val API = "https://api.opensubtitles.com/api/v1"
    private const val UA = "FluxIPTV v1.1"

    data class Result(val fileId: Long, val release: String, val language: String, val downloads: Int)

    /** Limpia el nombre que traen las listas: "Dune 2 (2024) LAT 4K" -> "Dune 2" */
    fun cleanTitle(raw: String): String = raw
        .substringBefore(" · ")
        .replace(Regex("\\[.*?]|\\(.*?\\)"), " ")
        .replace(Regex("(?i)\\b(LAT|SUB|ESP|CAST|DUAL|4K|FHD|HD|SD|1080p|720p|HDR|MULTI)\\b"), " ")
        .replace(Regex("^[A-Z]{2,3}\\s*[|:-]\\s*"), "")
        .replace(Regex("\\s+"), " ").trim()

    private fun year(raw: String): String? = Regex("\\((\\d{4})\\)").find(raw)?.groupValues?.get(1)

    /** Temporada y episodio del título ("T1E3", "S01E03", "1x03"); null en películas */
    fun episode(raw: String): Pair<Int, Int>? =
        Regex("(?i)\\b[ST](\\d{1,2})\\s*E(\\d{1,3})\\b|\\b(\\d{1,2})x(\\d{1,3})\\b").find(raw)?.let { m ->
            val g = m.groupValues
            if (g[1].isNotEmpty()) g[1].toInt() to g[2].toInt() else g[3].toInt() to g[4].toInt()
        }

    suspend fun search(key: String, rawTitle: String, langs: String = "es"): List<Result> = withContext(Dispatchers.IO) {
        val url = "$API/subtitles".toHttpUrl().newBuilder()
            .addQueryParameter("query", cleanTitle(rawTitle))
            .addQueryParameter("languages", langs)
            .apply {
                val ep = episode(rawTitle)
                if (ep != null) {
                    // episodio: la serie + temporada y número (si no, devolvía subtítulos de cualquier episodio)
                    addQueryParameter("type", "episode")
                    addQueryParameter("season_number", ep.first.toString())
                    addQueryParameter("episode_number", ep.second.toString())
                } else year(rawTitle)?.let { addQueryParameter("year", it) }
            }
            .build()
        val req = Request.Builder().url(url).header("Api-Key", key).header("User-Agent", UA).build()
        Net.api.newCall(req).execute().use { r ->
            if (r.code == 401 || r.code == 403) throw IllegalStateException("Clave de OpenSubtitles inválida")
            if (!r.isSuccessful) throw IllegalStateException("OpenSubtitles respondió ${r.code}")
            val arr = JSONObject(r.body!!.string()).optJSONArray("data") ?: return@use emptyList()
            (0 until arr.length()).mapNotNull { i ->
                val a = arr.optJSONObject(i)?.optJSONObject("attributes") ?: return@mapNotNull null
                val f = a.optJSONArray("files")?.optJSONObject(0) ?: return@mapNotNull null
                Result(
                    fileId = f.optLong("file_id"),
                    release = a.optString("release").ifBlank { f.optString("file_name") },
                    language = a.optString("language"),
                    downloads = a.optInt("download_count"),
                )
            }.sortedByDescending { it.downloads }.take(12)
        }
    }

    /** Prueba la clave con una búsqueda corta. Devuelve null si sirve, o el error. */
    suspend fun test(key: String): String? = try { search(key, "Avatar"); null } catch (e: Exception) {
        e.message ?: "No se pudo probar la clave"
    }

    /** Descarga el .srt y devuelve el archivo local */
    suspend fun download(ctx: Context, key: String, r: Result): File = withContext(Dispatchers.IO) {
        val body = JSONObject().put("file_id", r.fileId).toString().toRequestBody("application/json".toMediaType())
        val req = Request.Builder().url("$API/download").post(body)
            .header("Api-Key", key).header("User-Agent", UA).header("Accept", "application/json").build()
        val link = Net.api.newCall(req).execute().use { resp ->
            val txt = resp.body?.string().orEmpty()
            if (!resp.isSuccessful) {
                val msg = runCatching { JSONObject(txt).optString("message") }.getOrNull()
                throw IllegalStateException(msg?.ifBlank { null } ?: "No se pudo descargar (${resp.code})")
            }
            JSONObject(txt).optString("link").ifBlank { throw IllegalStateException("OpenSubtitles no entregó el archivo") }
        }
        val dir = File(ctx.cacheDir, "subs").apply { mkdirs() }
        val out = File(dir, "${r.fileId}.srt")
        Net.api.newCall(Request.Builder().url(link).header("User-Agent", UA).build()).execute().use { resp ->
            if (!resp.isSuccessful) throw IllegalStateException("No se pudo bajar el subtítulo")
            out.outputStream().use { o -> resp.body!!.byteStream().copyTo(o) }
        }
        out
    }
}
