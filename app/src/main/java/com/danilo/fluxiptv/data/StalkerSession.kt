package com.danilo.fluxiptv.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/** Pedido GET al portal: devuelve (código, cuerpo); código -1 si no hubo respuesta. */
fun interface PortalHttp {
    fun get(url: String, headers: Map<String, String>, timeoutMs: Long): Pair<Int, String>
}

class StalkerException(message: String) : IOException(message)

/** PortalHttp real, sobre el cliente de la app; cada pedido con su tiempo límite. */
val okHttpPortal = PortalHttp { url, headers, timeoutMs ->
    val client: OkHttpClient = Net.api.newBuilder().callTimeout(timeoutMs, TimeUnit.MILLISECONDS).build()
    val b = Request.Builder().url(url)
    headers.forEach { (k, v) -> b.header(k, v) }
    try {
        client.newCall(b.build()).execute().use { r -> r.code to (r.body?.string() ?: "") }
    } catch (e: IOException) {
        -1 to "${e.javaClass.simpleName}: ${e.message}"
    }
}

/**
 * Sesión con un portal: encuentra la dirección de la API, saluda (token) y activa el perfil.
 * Si el portal deja de reconocer el token, saluda de nuevo una vez. Errores 5xx o sin respuesta:
 * hasta 2 reintentos (1 s y 2 s).
 */
class StalkerSession(
    val portal: String,
    val mac: String,
    private val http: PortalHttp = okHttpPortal,
    private val log: (String) -> Unit = {},
    private val sleep: (Long) -> Unit = Thread::sleep,
) {
    @Volatile private var endpoint: String? = null
    @Volatile private var token: String? = null
    @Volatile private var profile: StalkerApi.ProfileInfo? = null
    /** Sube en cada saludo: si varios pedidos ven el token vencido, saluda uno solo */
    @Volatile private var generation = 0
    /** Solo para el saludo: los pedidos normales van sin turno (una lista lenta no frena los canales) */
    private val loginLock = Any()
    private companion object {
        /**
         * Pedidos chicos (saludo, perfil, enlace): responden en <1 s, pero en algunos portales ~1 de cada 5
         * se queda colgado ~20 s. Cortar a los 3 s y reintentar al tiro (hasta 5 veces) es mucho más rápido.
         */
        const val QUICK_MS = 3_000L
        const val QUICK_TRIES = 5
        const val PAGES_AT_ONCE = 4
        const val MAX_PAGES = 2_500
    }

    private val host = runCatching { java.net.URI(StalkerApi.rootOf(portal)).host }.getOrNull() ?: "?"

    private fun headers(tok: String? = token): Map<String, String> = buildMap {
        put("User-Agent", StalkerApi.UA)
        put("Cookie", "mac=$mac; stb_lang=en; timezone=America/Santiago")
        tok?.let { put("Authorization", "Bearer $it") }
    }

    /** Un pedido con reintentos ante 5xx o sin respuesta. */
    private fun fetch(
        url: String, timeoutMs: Long, tok: String? = token,
        tries: Int = if (timeoutMs <= QUICK_MS) QUICK_TRIES else 3, // intentos ante pedidos colgados
    ): Pair<Int, String> {
        var last = -1 to ""
        for (attempt in 0 until tries) {
            last = http.get(url, headers(tok), timeoutMs)
            if (last.first in 200..499) return last
            // colgado (timeout): la espera ya pasó, reintentar al tiro y más veces; otros errores: 3 intentos con pausa
            val stuck = last.first == -1 && last.second.contains("timeout")
            if (attempt >= (if (stuck) tries else minOf(tries, 3)) - 1) break
            log("portal $host sin respuesta (${last.first}${if (last.first == -1) " " + last.second.take(100) else ""}), reintento ${attempt + 1}")
            if (!stuck) sleep(1000L * (attempt + 1))
        }
        return last
    }

    private fun handshakeQuery() = "type=stb&action=handshake&token=&JsHttpRequest=1-xml"

    /**
     * Saludo + perfil, si nadie lo hizo desde [seen] (la generación que vio quien lo pide).
     * Lanza StalkerException con el texto para el usuario.
     */
    private fun login(seen: Int? = null) = synchronized(loginLock) {
        if (seen != null && seen != generation && token != null) return@synchronized
        val known = endpoint
        val candidates = known?.let { listOf(it) } ?: StalkerApi.endpoints(portal)
        var reached = false
        var ep: String? = null
        var tok: String? = null
        for (c in candidates) {
            // buscando la dirección: un intento corto por cada una (un portal caído no tarda minutos)
            val (code, body) = if (known != null) fetch("$c?${handshakeQuery()}", QUICK_MS, null)
                else fetch("$c?${handshakeQuery()}", QUICK_MS, null, tries = 2)
            if (code == -1 || code >= 500 || code == 404) {
                log("portal $host: ${c.substringAfter(host).ifEmpty { "/" }} → $code ${if (code == -1) body.take(100) else ""}")
                continue
            }
            reached = true
            tok = StalkerApi.readToken(body) ?: continue
            ep = c
            break
        }
        if (tok == null || ep == null) log("portal $host: no se pudo iniciar sesión (respondió: $reached)")
        if (tok == null || ep == null) throw StalkerException(if (reached) "El portal no acepta esta MAC" else "No se pudo conectar al portal")
        val (code, body) = fetch(
            "$ep?type=stb&action=get_profile&hd=1&sn=&stb_type=MAG250&device_id=&device_id2=&signature=&JsHttpRequest=1-xml",
            QUICK_MS, tok,
        )
        if (code !in 200..299) throw StalkerException("No se pudo conectar al portal")
        profile = StalkerApi.readProfile(body)
        endpoint = ep
        token = tok
        generation++
        log("portal $host: sesión iniciada (perfil: ${StalkerApi.shape(body)})")
    }

    /** Pedido a la API (query sin JsHttpRequest). Devuelve el cuerpo. */
    fun call(query: String, timeoutMs: Long = 15_000): String {
        if (token == null) login(generation)
        repeat(2) { attempt ->
            val gen = generation
            val ep = endpoint ?: throw StalkerException("No se pudo conectar al portal")
            val (code, body) = fetch("$ep?$query&JsHttpRequest=1-xml", timeoutMs)
            if (code == -1 || code >= 500) throw StalkerException("No se pudo conectar al portal")
            // hay portales que, al olvidar la sesión, contestan 200 en blanco en vez de un error: se entra de nuevo una
            // vez (1/1/2027: la lista recién agregada quedaba sin canales hasta reiniciar la app)
            if (attempt == 0 && code in 200..299 && body.isBlank()) {
                log("portal $host contestó en blanco: se inicia sesión de nuevo")
                login(gen)
                return@repeat
            }
            val auth = StalkerApi.isAuthFailure(code, body)
            if (!auth && code in 200..299) return body
            if (!auth) {
                log("portal $host respondió $code: ${body.take(120).replace(Regex("[\\r\\n]+"), " ")}")
                throw StalkerException("El portal respondió $code")
            }
            if (attempt == 0) login(gen)
        }
        throw StalkerException("El portal no acepta esta MAC")
    }

    /** null si la cuenta funciona; si no, el texto del problema. */
    fun check(): String? = try {
        login()
        val p = profile!!
        when {
            p.blocked -> "La cuenta está bloqueada"
            p.status != 0 -> "El portal no acepta esta MAC"
            else -> null
        }
    } catch (e: StalkerException) {
        e.message
    }

    /**
     * Los canales página por página, como los pide una caja MAG: hay portales que mandan vacía la lista completa.
     * Devuelve los canales y cuántas páginas no llegaron.
     */
    suspend fun channelsByPages(genre: String = "*", onProgress: (Int, Int) -> Unit = { _, _ -> }): Pair<List<StalkerApi.RawChannel>, Int> = coroutineScope {
        val body = call(StalkerApi.pageQuery(genre, 1))
        val first = StalkerApi.readPage(body)
        log("portal $host: por páginas → ${StalkerApi.shape(body)}")
        val pages = minOf(first.pages, MAX_PAGES)
        if (pages <= 1) return@coroutineScope first.channels to 0
        val gate = Semaphore(PAGES_AT_ONCE)
        val done = java.util.concurrent.atomic.AtomicInteger(1)
        val rest = (2..pages).map { n ->
            async(Dispatchers.IO) {
                gate.withPermit {
                    val l = (0..1).firstNotNullOfOrNull { runCatching { StalkerApi.readPage(call(StalkerApi.pageQuery(genre, n))).channels }.getOrNull()?.ifEmpty { null } }
                    onProgress(done.incrementAndGet(), pages)
                    l
                }
            }
        }.awaitAll()
        (first.channels + rest.filterNotNull().flatten()).distinctBy { it.id } to rest.count { it == null }
    }

    /** Qué manda el portal al abrir una serie y si da el enlace: solo formas y cantidades, nada de la cuenta */
    fun vodReport(seriesId: String, movie: String?): List<String> {
        fun ask(q: String) = try { call(q, 20_000) } catch (e: StalkerException) { "error: ${e.message}" }
        fun link(u: String) = try { createVodLink(StalkerApi.VodRef.parse(StalkerApi.parseLinkUrl(u)!!.second)!!).let { "sí, termina en ." + it.substringBefore('?').substringAfterLast('.').take(6) } }
            catch (e: Exception) { "no (${e.message})" }
        val body = ask(StalkerApi.itemQuery("series", seriesId, "0", "0"))
        val s = runCatching { seasons(0, seriesId) }.getOrDefault(emptyMap())
        return listOf("serie: ${StalkerApi.shape(body)} · ${StalkerApi.sample(body)}",
            "temporadas: " + s.entries.joinToString { "${it.key}=${it.value.size}" } + " · enlace: " + (s.values.firstOrNull()?.firstOrNull()?.let { link(it.id) } ?: "sin episodios"),
            "película, enlace: " + (movie?.let { link(it) } ?: "ninguna"))
    }

    private fun parts(type: String, movie: String, season: String, episode: String): List<StalkerApi.Part> {
        val root = StalkerApi.rootOf(portal)
        val first = call(StalkerApi.itemQuery(type, movie, season, episode))
        return StalkerApi.readParts(first, root) +
            (2..minOf(StalkerApi.partPages(first), 40)).flatMap { StalkerApi.readParts(call(StalkerApi.itemQuery(type, movie, season, episode, it)), root) }
    }

    /**
     * Temporadas y episodios. Según el portal, la temporada trae los números de sus episodios o hay que pedirlos aparte.
     * El id de cada episodio es su dirección stalker:// (ver [XtreamApi.episodeUrl]).
     */
    fun seasons(pid: Long, seriesId: String): Map<Int, List<XtreamApi.Episode>> {
        val out = java.util.TreeMap<Int, List<XtreamApi.Episode>>()
        fun ref(season: String, ep: String, series: String, cmd: String) = StalkerApi.linkUrl(pid, StalkerApi.VodRef("series", seriesId, season, ep, series, cmd).toString())
        parts("series", seriesId, "0", "0").forEachIndexed { i, s ->
            val n = s.number ?: (i + 1)
            val eps = if (s.series.isNotEmpty()) s.series.sorted().map { XtreamApi.Episode(ref(s.id, "0", "$it", s.cmd), n, it, "", null, null, null, null) }
                else parts("series", seriesId, s.id, "0").mapIndexed { k, e -> XtreamApi.Episode(ref(s.id, e.id, "", e.cmd), n, e.number ?: (k + 1), e.name, null, e.image, e.plot, null) }
                    .sortedBy { it.number }
            if (eps.isNotEmpty()) out[n] = (out[n].orEmpty() + eps).distinctBy { it.number }
        }
        return out
    }

    /** Enlace de una película o episodio */
    fun createVodLink(r: StalkerApi.VodRef): String {
        val cmd = r.cmd.ifEmpty { parts(r.type, r.movie, r.season, r.episode).firstNotNullOfOrNull { it.cmd.ifEmpty { null } } }
            ?: throw StalkerException("El portal no dio el archivo")
        // las cajas MAG piden también los episodios como «vod»; algunos portales los quieren como «series»
        for (type in listOf("vod", r.type).distinct()) {
            val body = call("type=$type&action=create_link&cmd=${URLEncoder.encode(cmd, "UTF-8")}&series=${r.series}&forced_storage=&disable_ad=0&download=0", 8_000)
            StalkerApi.readLink(body)?.let { return it }
        }
        throw StalkerException("El portal no dio el enlace")
    }

    fun createLink(cmd: String): String {
        val body = call(
            "type=itv&action=create_link&cmd=${URLEncoder.encode(cmd, "UTF-8")}&series=&forced_storage=0&disable_ad=0&download=0",
            QUICK_MS,
        )
        return StalkerApi.readLink(body) ?: throw StalkerException("El portal no dio el enlace del canal")
    }
}

/** Una sesión por lista, en memoria. */
object StalkerSessions {
    @Volatile var http: PortalHttp = okHttpPortal
    private val map = ConcurrentHashMap<Long, StalkerSession>()

    fun get(p: Playlist): StalkerSession {
        val cur = map[p.id]
        if (cur != null && cur.portal == p.url && cur.mac == p.username) return cur
        val s = StalkerSession(p.url, p.username, http, log = { msg -> runCatching { android.util.Log.i("FluxSync", msg) } })
        map[p.id] = s
        return s
    }

    fun clear() = map.clear()
}

/** Cambia una dirección stalker:// por el enlace que da el portal (bloqueante: llamar fuera del hilo principal). */
object StalkerLinks {
    /** Busca la lista por id (Repository lo asigna al iniciar). */
    @Volatile var playlistOf: (Long) -> Playlist? = { null }

    fun resolve(url: String): String {
        val (pid, cmd) = StalkerApi.parseLinkUrl(url) ?: return url
        val p = playlistOf(pid) ?: throw StalkerException("La lista del portal ya no existe")
        StalkerApi.VodRef.parse(cmd)?.let { return StalkerSessions.get(p).createVodLink(it) }
        return StalkerSessions.get(p).createLink(cmd)
    }

    /**
     * Enlace nuevo para un enlace del portal que ya se usó (vencen al rato): null si no salió de un
     * portal. Registra el nuevo en [aliases] (enlace real → stalker://).
     */
    fun fresh(real: String, aliases: MutableMap<String, String>): String? {
        val orig = aliases[real] ?: return null
        val next = resolve(orig)
        aliases[next] = orig
        return next
    }
}
