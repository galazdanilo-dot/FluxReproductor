package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/**
 * Revisa si un canal en vivo está caído sin mostrarlo: abre la conexión, lee los primeros KB y
 * cuelga. Cuenta como vivo si llega video de verdad (TS, fMP4, audio AAC) o, en HLS, si la lista
 * trae segmentos y el primero se puede leer. Usa una sola conexión a la vez y la suelta enseguida.
 */
object ChannelCheck {
    data class Result(val ok: Boolean, val why: String)

    private val client: OkHttpClient by lazy {
        Net.live.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(10, TimeUnit.SECONDS)
            .build()
    }

    suspend fun check(url: String, userAgent: String): Result = withContext(Dispatchers.IO) {
        try { probe(url, userAgent, 0) }
        catch (_: java.io.InterruptedIOException) { Result(false, "no responde") }
        catch (_: java.net.UnknownHostException) { Result(false, "servidor no encontrado") }
        catch (_: Exception) { Result(false, "sin conexión") }
    }

    private fun probe(url: String, ua: String, depth: Int): Result {
        val req = Request.Builder().url(url).header("User-Agent", ua).build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return Result(false, when (r.code) {
                401, 403 -> "acceso denegado"
                404 -> "no existe"
                else -> "error ${r.code}"
            })
            val body = r.body ?: return Result(false, "sin datos")
            val input = body.byteStream()
            val buf = ByteArray(64 * 1024)
            var n = 0
            // basta con unos KB para reconocer el video; las listas HLS se leen completas (son chicas)
            val want = 8 * 1024
            while (n < buf.size) {
                val k = input.read(buf, n, buf.size - n)
                if (k < 0) break
                n += k
                if (n >= want && !looksLikePlaylist(buf, n)) break
            }
            if (n == 0) return Result(false, "sin datos")
            if (looksLikePlaylist(buf, n)) {
                if (depth >= 2) return Result(true, "")
                val text = String(buf, 0, n, Charsets.UTF_8)
                val next = text.lineSequence().map { it.trim() }.firstOrNull { it.isNotEmpty() && !it.startsWith("#") }
                    ?: return Result(false, "lista vacía")
                val abs = r.request.url.resolve(next)?.toString() ?: next.toHttpUrlOrNull()?.toString()
                    ?: return Result(false, "lista inválida")
                return probe(abs, ua, depth + 1)
            }
            if (isMedia(buf, n)) return Result(true, "")
            val head = String(buf, 0, minOf(n, 512), Charsets.ISO_8859_1).trimStart().lowercase()
            if (head.startsWith("<") || head.startsWith("{")) return Result(false, "no es video")
            if (n < 1024) return Result(false, "sin datos")
            // otro contenedor que no reconocemos, pero manda datos: se da por vivo
            return Result(true, "")
        }
    }

    private fun looksLikePlaylist(b: ByteArray, n: Int): Boolean {
        var i = 0
        if (n >= 3 && b[0] == 0xEF.toByte() && b[1] == 0xBB.toByte() && b[2] == 0xBF.toByte()) i = 3
        while (i < n && (b[i] == ' '.code.toByte() || b[i] == '\n'.code.toByte() || b[i] == '\r'.code.toByte())) i++
        return n - i >= 7 && String(b, i, 7, Charsets.ISO_8859_1) == "#EXTM3U"
    }

    private fun isMedia(b: ByteArray, n: Int): Boolean {
        // MPEG-TS: byte de sincronía 0x47 cada 188 bytes
        for (i in 0 until minOf(n - 376, 188)) {
            if (b[i] == 0x47.toByte() && b[i + 188] == 0x47.toByte() && b[i + 376] == 0x47.toByte()) return true
        }
        if (n >= 8) {
            val box = String(b, 4, 4, Charsets.ISO_8859_1)
            if (box in setOf("ftyp", "moof", "styp", "sidx", "moov")) return true   // MP4 fragmentado
        }
        if (n >= 3 && String(b, 0, 3, Charsets.ISO_8859_1) == "ID3") return true      // audio HLS con etiqueta ID3
        if (n >= 2 && b[0] == 0xFF.toByte() && (b[1].toInt() and 0xF0) == 0xF0) return true  // AAC ADTS
        return false
    }
}
