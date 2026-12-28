package com.danilo.fluxiptv.data

import android.os.SystemClock
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.util.concurrent.TimeUnit

/** Pruebas de conexión para saber si un corte es culpa de la red de la casa o del proveedor */
object Diagnostics {

    data class Speed(val mbps: Double, val firstByteMs: Long)

    private val client: OkHttpClient by lazy {
        Net.api.newBuilder().readTimeout(15, TimeUnit.SECONDS).connectTimeout(10, TimeUnit.SECONDS).build()
    }

    /**
     * Descarga durante [seconds] segundos y mide la velocidad.
     * [onProgress] recibe Mbps parciales para mostrar en pantalla.
     */
    suspend fun measure(url: String, userAgent: String, seconds: Int = 8, onProgress: (Double) -> Unit = {}): Speed =
        withContext(Dispatchers.IO) {
            val start = SystemClock.elapsedRealtime()
            val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
            client.newCall(req).execute().use { r ->
                if (!r.isSuccessful) throw IllegalStateException("Error HTTP ${r.code}")
                val src = r.body!!.byteStream()
                val buf = ByteArray(64 * 1024)
                var firstByte = -1L
                var total = 0L
                val t0 = SystemClock.elapsedRealtime()
                var lastReport = t0
                while (true) {
                    val n = src.read(buf)
                    if (n < 0) break
                    if (firstByte < 0) firstByte = SystemClock.elapsedRealtime() - start
                    total += n
                    val now = SystemClock.elapsedRealtime()
                    if (now - lastReport > 400) {
                        onProgress(total * 8.0 / 1_000_000.0 / ((now - t0) / 1000.0).coerceAtLeast(0.1))
                        lastReport = now
                    }
                    if (now - t0 >= seconds * 1000L) break
                }
                val secs = ((SystemClock.elapsedRealtime() - t0) / 1000.0).coerceAtLeast(0.1)
                Speed(total * 8.0 / 1_000_000.0 / secs, firstByte.coerceAtLeast(0))
            }
        }

    /** Tiempo de respuesta del servidor (ms) */
    suspend fun ping(url: String, userAgent: String): Long = withContext(Dispatchers.IO) {
        val start = SystemClock.elapsedRealtime()
        client.newCall(Request.Builder().url(url).header("User-Agent", userAgent).build()).execute().use { r ->
            r.body?.source()?.request(1)
        }
        SystemClock.elapsedRealtime() - start
    }

    /** Archivo grande y rápido para medir la velocidad del internet de la casa (100 MB ya no lo entrega: responde 403) */
    const val INTERNET_TEST_URL = "https://speed.cloudflare.com/__down?bytes=50000000"
}
