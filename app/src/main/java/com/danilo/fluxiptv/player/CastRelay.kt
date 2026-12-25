package com.danilo.fluxiptv.player

import com.danilo.fluxiptv.data.CrashLog
import android.content.Context
import android.net.wifi.WifiManager
import com.danilo.fluxiptv.data.Net
import com.danilo.fluxiptv.data.TransferServer
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import okhttp3.Request
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.ConcurrentHashMap

/**
 * Modo compatible para TVs antiguas (p. ej. Samsung 2012-2016): el celular descarga el canal y se
 * lo entrega a la TV con las cabeceras DLNA que esas TVs exigen (y con el User-Agent correcto).
 * El celular debe quedar con la app abierta y en la misma red mientras se ve.
 */
object CastRelay {
    private const val PORT = com.danilo.fluxiptv.BuildConfig.PORT + 1
    private var server: ServerSocket? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.background)
    private val streams = ConcurrentHashMap<String, Pair<String, String>>() // token -> (url, userAgent)
    private var wifiLock: WifiManager.WifiLock? = null

    const val DLNA_FLAGS = "DLNA.ORG_OP=00;DLNA.ORG_CI=0;DLNA.ORG_FLAGS=01700000000000000000000000000000"

    /** Publica un canal y devuelve la URL local que se le entrega a la TV (o null si no hay red) */
    fun publish(ctx: Context, url: String, userAgent: String): String? {
        val ip = TransferServer.localIp() ?: return null
        if (server == null) {
            val ss = try { ServerSocket(PORT) } catch (_: Exception) { return null }
            server = ss
            scope.launch {
                while (true) {
                    val sock = try { ss.accept() } catch (_: Exception) { break }
                    launch { try { serve(sock) } catch (_: Exception) {} finally { try { sock.close() } catch (_: Exception) {} } }
                }
            }
        }
        if (wifiLock == null) {
            val wm = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
            @Suppress("DEPRECATION")
            wifiLock = wm.createWifiLock(WifiManager.WIFI_MODE_FULL_HIGH_PERF, "flux-relay").apply { setReferenceCounted(false); acquire() }
        }
        val token = (100000..999999).random().toString()
        streams.clear()                 // solo un canal a la vez
        streams[token] = url to userAgent
        return "http://$ip:$PORT/s/$token.ts"
    }

    fun stop() {
        streams.clear()
        try { server?.close() } catch (_: Exception) {}
        server = null
        try { wifiLock?.release() } catch (_: Exception) {}
        wifiLock = null
    }

    private fun serve(sock: Socket) {
        val input = sock.getInputStream()
        val req = readLine(input) ?: return
        while (true) { val h = readLine(input) ?: break; if (h.isEmpty()) break }
        val parts = req.split(' ')
        val method = parts.getOrNull(0) ?: "GET"
        val token = parts.getOrNull(1)?.substringAfter("/s/")?.substringBefore('.') ?: ""
        val out = sock.getOutputStream()
        val target = streams[token]
        if (target == null) {
            out.write("HTTP/1.1 404 Not Found\r\nContent-Length: 0\r\nConnection: close\r\n\r\n".toByteArray()); out.flush(); return
        }
        val headers = "HTTP/1.1 200 OK\r\nContent-Type: video/mpeg\r\n" +
            "transferMode.dlna.org: Streaming\r\ncontentFeatures.dlna.org: $DLNA_FLAGS\r\n" +
            "Accept-Ranges: none\r\nConnection: close\r\n\r\n"
        out.write(headers.toByteArray())
        out.flush()
        if (method == "HEAD") return
        val (url, ua) = target
        Net.player.newCall(Request.Builder().url(url).header("User-Agent", ua).build()).execute().use { r ->
            val src = r.body?.byteStream() ?: return
            val buf = ByteArray(64 * 1024)
            while (streams.containsKey(token)) {
                val n = src.read(buf)
                if (n < 0) break
                out.write(buf, 0, n)   // si la TV cierra la conexión, esto lanza excepción y termina
            }
        }
    }

    private fun readLine(input: InputStream): String? {
        val bos = ByteArrayOutputStream()
        while (true) {
            val b = input.read()
            if (b < 0) return if (bos.size() == 0) null else bos.toString("UTF-8")
            if (b == '\n'.code) break
            if (b != '\r'.code) bos.write(b)
            if (bos.size() > 8192) break
        }
        return bos.toString("UTF-8")
    }
}
