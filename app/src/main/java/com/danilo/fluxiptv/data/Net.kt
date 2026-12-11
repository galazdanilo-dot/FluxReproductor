package com.danilo.fluxiptv.data

import okhttp3.ConnectionPool
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Dispatcher
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.BufferedInputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import java.util.zip.GZIPInputStream

object Net {
    /** Usar DNS de Cloudflare (se fija al abrir la app; cambiarlo requiere reiniciarla) */
    @Volatile var secureDns = false

    /**
     * DNS sobre HTTPS con Cloudflare y, si falla, el DNS normal del equipo.
     * Sirve cuando el proveedor de internet bloquea o resuelve lento los dominios IPTV.
     */
    private val dns: okhttp3.Dns by lazy {
        if (!secureDns) okhttp3.Dns.SYSTEM else {
            val bootstrap = OkHttpClient.Builder().build()
            val doh = okhttp3.dnsoverhttps.DnsOverHttps.Builder().client(bootstrap)
                .url("https://cloudflare-dns.com/dns-query".toHttpUrl())
                .bootstrapDnsHosts(java.net.InetAddress.getByName("1.1.1.1"), java.net.InetAddress.getByName("1.0.0.1"))
                .build()
            object : okhttp3.Dns {
                override fun lookup(hostname: String): List<java.net.InetAddress> =
                    try { doh.lookup(hostname) } catch (_: Exception) { okhttp3.Dns.SYSTEM.lookup(hostname) }
            }
        }
    }

    /** Para descargar listas y EPG (archivos grandes, timeouts largos). */
    val api: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(dns)
            .connectTimeout(20, TimeUnit.SECONDS)
            // algunos paneles tardan minutos en "armar" la lista de películas antes de enviar el primer byte
            .readTimeout(180, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .build()
    }

    /** Para video: conexiones reutilizables, redirecciones http<->https (falla típica de ExoPlayer). */
    val player: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .dns(dns)
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(20, TimeUnit.SECONDS)
            .retryOnConnectionFailure(true)
            .followRedirects(true)
            .followSslRedirects(true)
            .connectionPool(ConnectionPool(8, 5, TimeUnit.MINUTES))
            .addNetworkInterceptor(netLog)
            .build()
    }

    // a qué servidores redirige cada servidor de lista (10 min) y el último que rechazó la conexión (403):
    // dos listas del mismo proveedor pueden terminar en el mismo servidor, y saltar entre ellas no sirve
    private val redirects = java.util.concurrent.ConcurrentHashMap<String, java.util.concurrent.ConcurrentHashMap<String, Long>>()
    @Volatile private var refused: Pair<String, Long>? = null

    private fun noteServer(host: String, code: Int, location: String?) {
        val now = System.currentTimeMillis()
        if (code in 300..399 && location != null && !location.equals(host, true))
            redirects.getOrPut(host.lowercase()) { java.util.concurrent.ConcurrentHashMap() }[location.lowercase()] = now
        if (code == 403) refused = host.lowercase() to now
    }

    /** Servidor que rechazó la conexión hace menos de [withinMs] (null si ninguno) */
    fun refusedHost(withinMs: Long = 120_000L): String? = refused?.takeIf { System.currentTimeMillis() - it.second < withinMs }?.first

    /** Servidor de lista → servidores a los que redirigió en los últimos 10 min */
    fun recentRedirects(): Map<String, Set<String>> {
        val limit = System.currentTimeMillis() - 10 * 60_000L
        return redirects.mapValues { (_, m) -> m.filterValues { it > limit }.keys }.filterValues { it.isNotEmpty() }
    }

    /**
     * Registro de diagnóstico (FluxNet) de cada pedido de video: servidor, respuesta y redirección,
     * sin la ruta (lleva usuario y contraseña). Sirve para ver por qué una película no carga.
     */
    private val netLog = okhttp3.Interceptor { chain ->
        val req = chain.request()
        val u = req.url
        val what = "${req.method} ${u.host}:${u.port} .${u.pathSegments.lastOrNull()?.substringAfterLast('.', "")} " +
            "range=${req.header("Range") ?: "-"} ua=${req.header("User-Agent") ?: "-"}"
        val t0 = System.currentTimeMillis()
        try {
            val r = chain.proceed(req)
            val loc = r.header("Location")?.let { runCatching { it.toHttpUrl().let { l -> "${l.host}:${l.port}" } }.getOrDefault("?") } ?: "-"
            noteServer(u.host, r.code, r.header("Location")?.let { runCatching { it.toHttpUrl().host }.getOrNull() })
            android.util.Log.i("FluxNet", "$what -> ${r.code} ${r.header("Content-Type") ?: "-"} len=${r.header("Content-Length") ?: "-"} " +
                "loc=$loc ${System.currentTimeMillis() - t0} ms")
            r
        } catch (e: IOException) {
            android.util.Log.i("FluxNet", "$what -> ${e.javaClass.simpleName}: ${e.message?.take(80)} ${System.currentTimeMillis() - t0} ms")
            throw e
        }
    }

    /**
     * TV en vivo (TS directo y timeshift). Cuándo reconectar en un silencio lo decide el reproductor
     * (LiveWait, según la reserva); el timeout de lectura es solo la red de seguridad.
     * Conectar tampoco debería tardar más de unos segundos: si no, mejor reintentar.
     */
    val live: OkHttpClient by lazy {
        // lectura hasta 20 s: los silencios con reserva los decide el vigilante del reproductor (LiveWait),
        // que corta antes si la reserva se acaba. Con 8 s se reconectaba en cada silencio largo del servidor.
        player.newBuilder().connectTimeout(6, TimeUnit.SECONDS).readTimeout(20, TimeUnit.SECONDS).build()
    }

    /** Imágenes: pocas conexiones en paralelo para no robarle ancho de banda al video. */
    val images: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .connectTimeout(8, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .dispatcher(Dispatcher().apply { maxRequests = 6; maxRequestsPerHost = 3 })
            .build()
    }

    fun get(url: String, userAgent: String): Response {
        val req = Request.Builder().url(url).header("User-Agent", userAgent).build()
        val resp = api.newCall(req).execute()
        if (!resp.isSuccessful) {
            val code = resp.code
            resp.close()
            throw IOException(
                when (code) {
                    401, 403 -> "Acceso denegado ($code). Revisa usuario/clave o si la cuenta expiró."
                    404 -> "No encontrado (404). Revisa la URL."
                    else -> "Error del servidor ($code)"
                }
            )
        }
        return resp
    }

    /** Detecta gzip por los bytes mágicos (sirve para .xml.gz sin cabecera correcta). */
    fun maybeGunzip(input: InputStream): InputStream {
        val bis = BufferedInputStream(input, 64 * 1024)
        bis.mark(2)
        val b1 = bis.read()
        val b2 = bis.read()
        bis.reset()
        return if (b1 == 0x1f && b2 == 0x8b) BufferedInputStream(GZIPInputStream(bis, 64 * 1024), 64 * 1024) else bis
    }
}
