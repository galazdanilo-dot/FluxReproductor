package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Tamaño real del video de una película o episodio, leído del propio archivo (el panel Xtream de
 * xdplayer no lo informa en la ficha: "bitrate": 0 y sin bloque "video").
 *
 * Pide solo el comienzo del archivo (512 KB). En MKV ahí están las pistas (PixelWidth/PixelHeight);
 * en MP4, la caja "tkhd" de cada pista, si el índice va al principio. Si en MP4 el índice va al final,
 * se pide también el último tramo (2 MB). Un resultado por archivo, guardado en memoria.
 */
object VideoProbe {
    private val cache = ConcurrentHashMap<String, Pair<Int, Int>>()

    private val client by lazy {
        Net.api.newBuilder()
            .connectTimeout(6, TimeUnit.SECONDS).readTimeout(6, TimeUnit.SECONDS)
            .callTimeout(12, TimeUnit.SECONDS)
            .build()
    }

    /** (ancho, alto) o null si no se pudo saber */
    suspend fun size(url: String, userAgent: String): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        cache[url]?.let { return@withContext it.takeIf { it.second > 0 } }
        val r = try { probe(url, userAgent) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        cache[url] = r ?: (0 to 0)
        r
    }

    private fun probe(url: String, ua: String): Pair<Int, Int>? {
        val (head, total) = fetch(url, ua, "bytes=0-524287") ?: return null
        if (head.size >= 4 && head[0] == 0x1A.toByte() && head[1] == 0x45.toByte() && head[2] == 0xDF.toByte() && head[3] == 0xA3.toByte())
            return mkv(head)
        mp4(head)?.let { return it }
        // MP4 con el índice ("moov") después del video: se recorren las cajas de primer nivel (cada una
        // dice su tamaño) hasta llegar al índice, y se lee solo su comienzo. Antes se pedían los últimos
        // 2 MB, pero en películas largas el índice ocupa más y su comienzo (donde va el tamaño) quedaba fuera.
        if (head.size >= 8 && String(head, 4, 4, Charsets.ISO_8859_1) in MP4_START) return mp4Moov(url, ua, head, total)
        return null
    }

    private fun mp4Moov(url: String, ua: String, head: ByteArray, total: Long): Pair<Int, Int>? {
        var off = 0L
        repeat(12) {
            val h: ByteArray = if (off + 16 <= head.size) head.copyOfRange(off.toInt(), off.toInt() + 16)
                else fetch(url, ua, "bytes=$off-${off + 15}")?.first ?: return null
            if (h.size < 8) return null
            var size = u32(h, 0)
            val type = String(h, 4, 4, Charsets.ISO_8859_1)
            if (size == 1L && h.size >= 16) size = (u32(h, 8) shl 32) or u32(h, 12)     // tamaño de 64 bits
            else if (size == 0L) size = if (total > 0) total - off else return null   // hasta el final
            if (type == "moov") {
                val (m, _) = fetch(url, ua, "bytes=$off-${off + minOf(size, 1024L * 1024) - 1}") ?: return null
                return mp4(m)
            }
            if (size < 8) return null
            off += size
            if (total in 1..off) return null
        }
        return null
    }

    /**
     * ¿El servidor responde una página web (o un error) en vez del video? Pasa con episodios/películas
     * que el proveedor ya no tiene: el reproductor no los reconoce y reintentar formatos no sirve.
     */
    suspend fun isNotVideo(url: String, ua: String): Boolean = withContext(Dispatchers.IO) {
        try {
            val req = Request.Builder().url(url).header("User-Agent", ua).header("Range", "bytes=0-511").build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) return@withContext r.code in 400..499
                val type = r.header("Content-Type").orEmpty().lowercase()
                if ("html" in type || type.startsWith("text/") || "json" in type) return@withContext true
                val head = r.body?.byteStream()?.let { s -> ByteArray(64).let { b -> b.copyOf(maxOf(0, s.read(b))) } } ?: return@withContext false
                String(head, Charsets.ISO_8859_1).trimStart().let { it.startsWith("<") || it.startsWith("{") }
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { false }   // sin respuesta: puede ser la red; se sigue reintentando
    }

    /** Llegó video: cuánto tardó y a qué velocidad bajó */
    data class Opened(val startMs: Long, val mbps: Double, val bytes: Long = -1)

    /** ¿Entrega el video? null si no responde, da error o manda una página. Con [forMs] sigue bajando para medir la velocidad */
    suspend fun open(url: String, ua: String, forMs: Long = 0): Opened? = withContext(Dispatchers.IO) {
        try {
            val t0 = System.nanoTime()
            val req = Request.Builder().url(url).header("User-Agent", ua).apply { if (forMs == 0L) header("Range", "bytes=0-65535") }.build()
            client.newCall(req).execute().use { r ->
                val type = r.header("Content-Type").orEmpty().lowercase()
                if (!r.isSuccessful || "html" in type || "json" in type) return@withContext null
                val size = r.body?.contentLength() ?: -1L
                val src = r.body?.byteStream() ?: return@withContext null
                val buf = ByteArray(64 * 1024)
                val n = src.read(buf)
                if (n <= 0 || String(buf, 0, minOf(n, 64), Charsets.ISO_8859_1).trimStart().let { it.startsWith("<") || it.startsWith("{") }) return@withContext null
                val start = (System.nanoTime() - t0) / 1_000_000
                var total = 0L
                var t1 = System.nanoTime()
                var warm = false
                while (forMs > 0 && (System.nanoTime() - t1) / 1_000_000 < forMs) {
                    val k = src.read(buf); if (k < 0) break; total += k
                    // los primeros instantes no cuentan: la bajada todavía está tomando velocidad
                    if (!warm && (System.nanoTime() - t1) / 1_000_000 > 700) { warm = true; total = 0; t1 = System.nanoTime() }
                }
                val secs = (System.nanoTime() - t1) / 1e9
                Opened(start, if (total == 0L || secs <= 0) 0.0 else total * 8 / 1e6 / secs, size)
            }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { null }
    }

    /** Descarga un tramo; devuelve los bytes y el tamaño total del archivo (-1 si no se sabe) */
    private fun fetch(url: String, ua: String, range: String): Pair<ByteArray, Long>? {
        val req = Request.Builder().url(url).header("User-Agent", ua).header("Range", range).build()
        client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) return null
            val total = r.header("Content-Range")?.substringAfter('/')?.toLongOrNull() ?: -1L
            val body = r.body ?: return null
            // aunque el servidor ignore el Range (manda el archivo entero), se leen solo 2 MB
            val input = body.byteStream()
            val out = java.io.ByteArrayOutputStream()
            val buf = ByteArray(64 * 1024)
            val limit = 2 * 1024 * 1024
            while (out.size() < limit) {
                val n = input.read(buf, 0, minOf(buf.size, limit - out.size()))
                if (n < 0) break
                out.write(buf, 0, n)
            }
            return out.toByteArray() to total
        }
    }

    /** Cajas "tkhd" (cabecera de pista): ancho y alto en 16.16; se queda con la pista más alta (el video) */
    private fun mp4(b: ByteArray): Pair<Int, Int>? {
        var best: Pair<Int, Int>? = null
        var i = 4
        while (i + 4 <= b.size) {
            if (b[i] == 't'.code.toByte() && b[i + 1] == 'k'.code.toByte() && b[i + 2] == 'h'.code.toByte() && b[i + 3] == 'd'.code.toByte()) {
                val start = i - 4
                val version = b.getOrNull(i + 4)?.toInt() ?: 0
                val wOff = start + if (version == 1) 96 else 84
                if (wOff + 8 <= b.size) {
                    val w = u32(b, wOff) ushr 16
                    val h = u32(b, wOff + 4) ushr 16
                    if (w in 1..10_000 && h in 1..10_000 && (best == null || h > best.second)) best = w.toInt() to h.toInt()
                }
            }
            i++
        }
        return best
    }

    /** MKV: dentro de Tracks, el elemento Video (0xE0) trae PixelWidth (0xB0) y PixelHeight (0xBA) */
    private fun mkv(b: ByteArray): Pair<Int, Int>? {
        var i = 0
        while (i + 2 < b.size) {
            if (b[i] == 0xE0.toByte()) {
                val v = vint(b, i + 1)
                if (v == null) { i++; continue }
                val (size, len) = v
                var j = i + 1 + len
                val end = minOf(b.size.toLong(), j + size).toInt()
                var w = 0; var h = 0
                while (j < end) {
                    val id = b[j].toInt() and 0xFF
                    val (sz, l) = vint(b, j + 1) ?: break
                    val data = j + 1 + l
                    if (sz <= 0 || (sz > 8 && (id == 0xB0 || id == 0xBA)) || data + sz > b.size) break
                    if (id == 0xB0) w = uint(b, data, sz.toInt())
                    if (id == 0xBA) h = uint(b, data, sz.toInt())
                    // los hijos de Video tienen IDs de 1 byte (0xB0, 0xBA, 0x9A…); uno más largo: fin
                    if (id < 0x80) break
                    j = (data + sz).toInt()
                }
                if (w in 16..10_000 && h in 16..10_000) return w to h
            }
            i++
        }
        return null
    }

    /** Entero de largo variable de EBML (tamaño): (valor, bytes que ocupa) */
    private fun vint(b: ByteArray, at: Int): Pair<Long, Int>? {
        if (at >= b.size) return null
        val first = b[at].toInt() and 0xFF
        if (first == 0) return null
        var len = 1
        while (len <= 8 && first and (0x80 ushr (len - 1)) == 0) len++
        if (len > 8 || at + len > b.size) return null
        var v = (first and (0xFF ushr len)).toLong()
        for (k in 1 until len) v = (v shl 8) or (b[at + k].toLong() and 0xFF)
        return v to len
    }

    private fun uint(b: ByteArray, at: Int, len: Int): Int {
        var v = 0
        for (k in 0 until len) v = (v shl 8) or (b[at + k].toInt() and 0xFF)
        return v
    }

    private fun u32(b: ByteArray, at: Int): Long =
        ((b[at].toLong() and 0xFF) shl 24) or ((b[at + 1].toLong() and 0xFF) shl 16) or
            ((b[at + 2].toLong() and 0xFF) shl 8) or (b[at + 3].toLong() and 0xFF)

    private val MP4_START = setOf("ftyp", "mdat", "free", "wide", "skip", "moov")
}
