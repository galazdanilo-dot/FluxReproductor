package com.danilo.fluxiptv.player

import android.net.Uri
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.datasource.DataSpec
import androidx.media3.datasource.TransferListener
import androidx.media3.datasource.okhttp.OkHttpDataSource
import com.danilo.fluxiptv.data.Net
import okhttp3.Call
import java.io.IOException
import java.io.InterruptedIOException

/**
 * Fuente de datos del reproductor. Para canales TS en vivo reconecta "por debajo":
 *
 * Cuando una transmisión TS en vivo se corta (microcorte de internet, el servidor cierra o deja de
 * mandar datos), ExoPlayer NO reconecta al tiro: espera a que se acabe todo el buffer y recién ahí
 * vuelve a pedir el canal desde cero. Resultado: cada microcorte termina en "cargando…" aunque
 * hubiera 8–15 s de colchón. Aquí la conexión se reabre apenas falla, mientras el video sigue
 * saliendo del buffer, y los bytes nuevos se pegan a continuación (igual que hace el timeshift).
 * El reproductor nunca ve el error. Si no logra reconectar, el error sigue el camino de siempre.
 *
 * Además el reproductor puede pedir una reconexión con [kick] (servidor que manda más lento que el
 * video, o que se quedó mudo): se corta la conexión actual y se reabre sin tocar el buffer.
 */
@OptIn(UnstableApi::class)
class PlayerSource {
    private val main = OkHttpDataSource.Factory(Net.player).setDefaultRequestProperties(HEADERS)
    @Volatile private var userAgent: String? = null

    /**
     * URL del canal TS en vivo que se está reproduciendo (null = VOD, HLS o nada). Se vuelve a
     * fijar en cada carga, aunque sea el mismo canal: eso jubila a la fuente anterior.
     */
    @Volatile var liveTsUrl: String? = null
        set(v) { field = v; generation++ }

    /** Enlace real de un canal de portal → su dirección stalker:// (lo llena [PlayerFactory] al resolverla) */
    val aliases = java.util.concurrent.ConcurrentHashMap<String, String>()

    /** Dirección con que se reconoce al canal: la stalker:// de la que salió el enlace, o la misma */
    private fun keyOf(uri: android.net.Uri?): String? = uri?.toString()?.let { aliases[it] ?: it }

    /** URL de la película o el episodio que se está viendo: su conexión se renueva si queda lenta (ver [VodStream]) */
    @Volatile var vodUrl: String? = null

    /** Película que se baja ahora por [VodStream] (para avisarle el buffer) */
    @Volatile private var vodNow: VodStream? = null

    /** El reproductor avisa cada segundo el buffer: si va lento, la película cambia de conexión */
    fun tuneVod(bufferedMs: Long, durationMs: Long) { vodNow?.tune(bufferedMs, durationMs) }

    /** Sube con cada carga: una fuente de una carga anterior ya no debe reconectar. */
    @Volatile private var generation = 0

    /** Reconexiones hechas sin que se notara (para la info técnica). */
    @Volatile var silentReconnects = 0

    /** Empalmes en que el audio quedó con un salto (ver [TsSplice.audioJumps]): hay que renovar el audio */
    @Volatile var audioJumps = 0

    /** Empalmes en que el servidor saltó varios segundos (ver [TsSplice.bigJumps]): hay que recargar */
    @Volatile var bigJumps = 0

    /** Momento (elapsedRealtime) en que llegaron los últimos bytes del canal en vivo. */
    @Volatile var lastDataAt = 0L
    /** Bytes recibidos del vivo (para el registro de diagnóstico: llegada en Mbps) */
    @Volatile var liveBytes = 0L
        private set

    /** Fuente del canal en vivo conectada ahora (null = ninguna, o está reconectando). */
    @Volatile private var active: Source? = null

    /** Hay un canal TS en vivo recibiendo datos (es decir, [kick] tiene a quién reconectar). */
    val liveConnected get() = current() != null

    private fun current() = active?.takeIf { it.gen == generation }

    fun setUserAgent(ua: String) { main.setUserAgent(ua); userAgent = ua }

    /**
     * Reconecta YA el canal en vivo, sin vaciar el buffer: corta la conexión (eso desbloquea la
     * lectura aunque el servidor no mande nada) y [Source.read] la reabre. false si no hay canal.
     */
    fun kick(): Boolean {
        val s = current() ?: return false
        s.kicked = true
        s.call?.cancel()   // cancel() de OkHttp se puede llamar desde cualquier hilo
        return true
    }

    /**
     * Suelta del todo la conexión al servidor (para pasarle el canal a otro reproductor): ninguna
     * fuente vieja reconecta, se corta la lectura en curso y se cierran las conexiones guardadas.
     * Con player.stop() solo, el servidor seguía viendo a Flux conectado y rechazaba a VLC.
     */
    fun disconnect() {
        val s = active
        liveTsUrl = null
        s?.call?.cancel()
        Net.live.connectionPool.evictAll()   // live y player comparten el mismo pool
    }

    val factory = DataSource.Factory {
        lateinit var src: Source
        // timeout de lectura corto: un servidor "pegado" se detecta en segundos, con colchón aún lleno.
        // Se guarda cada llamada para poder cortarla desde afuera (kick).
        val liveDs = OkHttpDataSource.Factory(Call.Factory { req -> Net.live.newCall(req).also { src.call = it } })
            .setDefaultRequestProperties(HEADERS).setUserAgent(userAgent).createDataSource()
        src = Source(main.createDataSource(), liveDs)
        src
    }

    /**
     * Pide un rango de la película por OkHttp, siempre por la dirección de la lista: el proveedor
     * redirige cada pedido a uno de sus servidores, y una conexión nueva solo sirve si puede caer en
     * otro (reusar la dirección final volvía siempre al mismo servidor lento).
     */
    private fun rangeFetch(spec: DataSpec): (Long, Long) -> VodStream.Part {
        val url = spec.uri.toString()
        return { from, to ->
            val b = okhttp3.Request.Builder().url(url)
            HEADERS.forEach { (k, v) -> b.header(k, v) }
            spec.httpRequestHeaders.forEach { (k, v) -> b.header(k, v) }
            userAgent?.let { b.header("User-Agent", it) }
            b.header("Range", "bytes=$from-${if (to >= 0) to.toString() else ""}")
            val call = Net.player.newCall(b.build())
            val r = call.execute()
            val total = when (r.code) {
                206 -> r.header("Content-Range")?.substringAfterLast('/')?.trim()?.toLongOrNull() ?: -1L
                200 -> r.body?.contentLength()?.takeIf { it >= 0 } ?: -1L
                else -> -1L
            }
            val body = r.body?.byteStream() ?: java.io.ByteArrayInputStream(ByteArray(0))
            VodStream.Part(r.code, total, body, release = { call.cancel(); r.close() }, cancel = { call.cancel() })
        }
    }

    private inner class Source(private val vod: DataSource, private val liveDs: DataSource) : DataSource {
        @Volatile var call: Call? = null
        private var pv: VodStream? = null
        @Volatile var kicked = false
        private var cur: DataSource = vod
        private var spec: DataSpec? = null
        private var isLive = false
        private var fails = 0
        private var readSinceReconnect = 0L
        private var reconnected = false
        // tras reconectar, los datos pasan por el empalme (descarta lo que el servidor repite)
        private var splice = TsSplice()
        private var spliced = false
        var gen = -1

        override fun addTransferListener(transferListener: TransferListener) {
            vod.addTransferListener(transferListener); liveDs.addTransferListener(transferListener)
        }

        override fun open(dataSpec: DataSpec): Long {
            spec = dataSpec; fails = 0; readSinceReconnect = 0; reconnected = false
            splice = TsSplice(); spliced = true   // siempre por el empalme: entrega PES completos
            isLive = dataSpec.position == 0L && keyOf(dataSpec.uri) == liveTsUrl
            gen = generation
            cur = if (isLive) liveDs else vod
            kicked = false
            val scheme = dataSpec.uri.scheme
            if (!isLive && dataSpec.uri.toString() == vodUrl && (scheme == "http" || scheme == "https")) {
                val p = VodStream(rangeFetch(dataSpec), log = { android.util.Log.i("FluxBuf", it) })
                try {
                    val len = p.open(dataSpec.position, dataSpec.length)
                    pv = p; vodNow = p
                    return if (len >= 0) len else C.LENGTH_UNSET.toLong()
                } catch (e: IOException) {
                    p.close()
                    if (e is InterruptedIOException) throw e
                    android.util.Log.i("FluxBuf", "películas: sin rangos (${e.message}), como siempre")
                }
            }
            val len = cur.open(dataSpec)
            if (isLive) { lastDataAt = android.os.SystemClock.elapsedRealtime(); active = this }
            // en vivo el largo no es real (algunos servidores mandan uno inventado)
            return if (isLive) C.LENGTH_UNSET.toLong() else len
        }

        override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
            pv?.let { val n = it.read(buffer, offset, length); return if (n < 0) C.RESULT_END_OF_INPUT else n }
            if (!isLive) return cur.read(buffer, offset, length)
            // reconexión pedida por el reproductor (el servidor manda, pero más lento que el video)
            if (kicked) reopen("pedida por el reproductor")
            while (true) {
                if (spliced && splice.hasOutput()) return splice.drain(buffer, offset, length)
                val n = try {
                    cur.read(buffer, offset, length)
                } catch (e: IOException) {
                    if (e is InterruptedIOException || Thread.currentThread().isInterrupted || fails >= MAX_FAILS) throw e
                    why = "error ${e.javaClass.simpleName}"
                    null
                }
                if (n != null && n != C.RESULT_END_OF_INPUT) {
                    if (n > 0) {
                        lastDataAt = android.os.SystemClock.elapsedRealtime()
                        liveBytes += n
                        readSinceReconnect += n
                        // recién con datos de verdad se da por recuperado (evita bucles con respuestas cortas)
                        if (readSinceReconnect >= RECOVERED_BYTES) fails = 0
                    }
                    val was = splice.isFiltering
                    val jumps = splice.audioJumps
                    val big = splice.bigJumps
                    splice.filter(buffer, offset, n)
                    if (splice.audioJumps != jumps) audioJumps++
                    if (splice.bigJumps != big) bigJumps++
                    if (was && !splice.isFiltering)
                        android.util.Log.i("FluxBuf", "empalme: descartados ${splice.dropped / 1024} KB repetidos al reconectar · ${splice.lastNote}${splice.trackNotes}")
                    if (splice.hasOutput()) return splice.drain(buffer, offset, length)
                    continue   // todo lo leído era repetido: seguir leyendo
                }
                // la primera conexión terminó casi sin datos: no es un TS en vivo, que decida el reproductor
                if (n == C.RESULT_END_OF_INPUT && !reconnected && readSinceReconnect < RECOVERED_BYTES) return n
                reopen(if (n == C.RESULT_END_OF_INPUT) "el servidor cerró la conexión" else why)
            }
        }

        private var why = ""

        private fun reopen(reason: String) {
            val t0 = android.os.SystemClock.elapsedRealtime()
            val quiet = t0 - lastDataAt
            active = null   // mientras reconecta no se le puede pedir otra reconexión
            kicked = false
            // conexiones ociosas que quedaron del corte pueden estar muertas: que no se reutilicen
            Net.live.connectionPool.evictAll()
            while (true) {
                fails++
                if (fails > MAX_FAILS) throw IOException("No se pudo reconectar el canal")
                // se cambió de canal (o se cerró): no reconectar el anterior, muchas cuentas
                // permiten una sola conexión y le quitaría el cupo al canal nuevo
                // Lo mismo si se recargó el canal (aunque sea la misma URL): la carga nueva ya abrió su conexión.
                if (Thread.currentThread().isInterrupted || gen != generation || keyOf(spec?.uri) != liveTsUrl) throw InterruptedIOException()
                try { cur.close() } catch (_: IOException) {}
                try {
                    if (fails > 1) Thread.sleep(minOf(300L * fails, 2_000L))
                } catch (e: InterruptedException) {
                    Thread.currentThread().interrupt(); throw InterruptedIOException()
                }
                try {
                    // canal de portal: sus enlaces vencen al rato, se pide uno nuevo para reconectar
                    com.danilo.fluxiptv.data.StalkerLinks.fresh(spec!!.uri.toString(), aliases)?.let {
                        spec = spec!!.withUri(android.net.Uri.parse(it))
                    }
                    cur.open(spec!!.buildUpon().setPosition(0).setLength(C.LENGTH_UNSET.toLong()).build())
                    readSinceReconnect = 0
                    reconnected = true
                    silentReconnects++
                    android.util.Log.i("FluxBuf", "reconexión por debajo: $reason · callado $quiet ms · reabrió en ${android.os.SystemClock.elapsedRealtime() - t0} ms (intento $fails)")
                    splice.reconnected()
                    if (splice.isFiltering) spliced = true
                    lastDataAt = android.os.SystemClock.elapsedRealtime()
                    active = this
                    return
                } catch (e: IOException) {
                    if (e is InterruptedIOException || fails >= MAX_FAILS) throw e
                }
            }
        }

        override fun getUri(): Uri? = if (pv != null) spec?.uri else cur.uri
        override fun getResponseHeaders(): Map<String, List<String>> = if (pv != null) emptyMap() else cur.responseHeaders
        override fun close() {
            if (active === this) active = null
            pv?.let { p ->
                p.close()
                if (vodNow === p) vodNow = null
            }
            pv = null
            cur.close()
        }
    }

    private companion object {
        val HEADERS = mapOf("Accept" to "*/*", "Connection" to "keep-alive")
        const val MAX_FAILS = 6                    // ~6 s intentando antes de rendirse
        const val RECOVERED_BYTES = 256L * 1024    // ~1–2 s de video
    }
}

/**
 * ¿Reconectar un canal TS en vivo que dejó de mandar datos? Muchos servidores mandan a ráfagas y callan
 * varios segundos (ESPN 7 CL, 22/11: silencios de 6-10 s). VLC simplemente espera con lo guardado y no se
 * corta; Flux reconectaba a los 6-8 s y cada reconexión arriesgaba saltos y recargas. Ahora se espera
 * mientras quede reserva, y solo se reconecta si se está acabando o si el silencio ya es demasiado largo.
 */
object LiveWait {
    const val MIN_SILENCE_MS = 6_000L    // antes de esto nunca se reconecta
    const val LOW_AHEAD_MS = 5_000L      // con menos reserva que esto, se reconecta al callar 6 s
    const val MAX_SILENCE_MS = 15_000L   // callado tanto tiempo: reconectar aunque sobre reserva

    fun reconnect(silenceMs: Long, aheadMs: Long): Boolean =
        silenceMs >= MAX_SILENCE_MS || (silenceMs >= MIN_SILENCE_MS && aheadMs < LOW_AHEAD_MS)
}
