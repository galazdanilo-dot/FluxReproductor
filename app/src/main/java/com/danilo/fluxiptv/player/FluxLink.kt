package com.danilo.fluxiptv.player

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import com.danilo.fluxiptv.data.Net
import com.danilo.fluxiptv.data.TransferServer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.Request
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.CopyOnWriteArrayList

/**
 * "Enviar a Flux en la TV": el celular encuentra la app Flux abierta en la Mi Box / Android TV
 * (por la red Wi-Fi) y le pide reproducir el mismo canal o película. A diferencia de DLNA o
 * Chromecast, la TV usa el reproductor completo de Flux: TS, HLS, anticortes, guía, zapping…
 *
 * Los equipos Flux aparecen en la misma lista de "Enviar a la TV" (controlUrl = "flux://ip:puerto").
 */
object FluxLink {
    private const val TYPE = com.danilo.fluxiptv.AppIdentity.NSD_TYPE
    private var registered: NsdManager.RegistrationListener? = null

    /** ¿El servicio encontrado es de esta app? (Flux anuncia _fluxtv, Flux 2 _flux2tv) */
    fun isOwnService(type: String): Boolean = type.contains(TYPE.trim('.').substringBefore('.'))

    fun isFlux(d: DlnaDevice) = d.controlUrl.startsWith("flux://")
    private fun base(d: DlnaDevice) = "http://" + d.controlUrl.removePrefix("flux://")

    // ------------------------------------------------------------------ lado TV

    /** Anuncia este equipo en la red (lo llama el servidor del control remoto). */
    fun advertise(ctx: Context, port: Int) {
        if (registered != null) return
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return
        val info = NsdServiceInfo().apply {
            serviceName = com.danilo.fluxiptv.AppIdentity.NSD_NAME_PREFIX + (android.os.Build.MODEL ?: "TV")
            serviceType = TYPE
            setPort(port)
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) {}
            override fun onRegistrationFailed(i: NsdServiceInfo, e: Int) { registered = null }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, e: Int) {}
        }
        registered = l
        try { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) } catch (_: Exception) { registered = null }
    }

    // ------------------------------------------------------------------ lado celular

    /** Busca equipos con Flux abierto en la red. */
    @Suppress("DEPRECATION")
    suspend fun discover(ctx: Context, timeoutMs: Long = 3500): List<DlnaDevice> {
        val nsd = ctx.getSystemService(Context.NSD_SERVICE) as? NsdManager ?: return emptyList()
        val found = ConcurrentLinkedQueue<NsdServiceInfo>()
        val out = CopyOnWriteArrayList<DlnaDevice>()
        val myIp = TransferServer.localIp()
        val disc = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onServiceFound(i: NsdServiceInfo) { if (isOwnService(i.serviceType)) found += i }
            override fun onServiceLost(i: NsdServiceInfo) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, e: Int) {}
            override fun onStopDiscoveryFailed(t: String, e: Int) {}
        }
        try { nsd.discoverServices(TYPE, NsdManager.PROTOCOL_DNS_SD, disc) } catch (_: Exception) { return emptyList() }
        val deadline = android.os.SystemClock.elapsedRealtime() + timeoutMs
        val seen = HashSet<String>()
        // se resuelven de a uno (Android antiguo no permite varios a la vez)
        while (android.os.SystemClock.elapsedRealtime() < deadline) {
            val next = found.poll()
            if (next == null) { delay(150); continue }
            if (!seen.add(next.serviceName)) continue
            val done = java.util.concurrent.atomic.AtomicBoolean(false)
            nsd.resolveService(next, object : NsdManager.ResolveListener {
                override fun onResolveFailed(i: NsdServiceInfo, e: Int) { done.set(true) }
                override fun onServiceResolved(i: NsdServiceInfo) {
                    val host = i.host?.hostAddress
                    if (host != null && host != myIp && !host.contains(':')) {
                        out += DlnaDevice(name = i.serviceName, controlUrl = "flux://$host:${i.port}", location = "flux")
                    }
                    done.set(true)
                }
            })
            var waited = 0
            while (!done.get() && waited < 2000) { delay(50); waited += 50 }
        }
        try { nsd.stopServiceDiscovery(disc) } catch (_: Exception) {}
        return out.distinctBy { it.controlUrl }
    }

    private fun sp(ctx: Context) = ctx.getSharedPreferences("fluxlink", Context.MODE_PRIVATE)
    fun hasCode(ctx: Context, d: DlnaDevice) = sp(ctx).getString(d.name, null) != null
    fun saveCode(ctx: Context, d: DlnaDevice, code: String) = sp(ctx).edit().putString(d.name, code.trim()).apply()
    private fun code(ctx: Context, d: DlnaDevice) = sp(ctx).getString(d.name, "").orEmpty()

    /** Error especial: falta el código de la TV o es incorrecto. */
    const val NEED_CODE = "NEED_CODE"

    suspend fun play(ctx: Context, d: DlnaDevice, url: String, title: String, extra: Map<String, String>): DlnaCaster.CastResult =
        withContext(Dispatchers.IO) {
            if (!hasCode(ctx, d)) return@withContext DlnaCaster.CastResult(NEED_CODE)
            val b = (base(d) + "/cast").toHttpUrl().newBuilder()
                .addQueryParameter("k", code(ctx, d))
                .addQueryParameter("url", url)
                .addQueryParameter("title", title)
            extra.forEach { (k, v) -> b.addQueryParameter(k, v) }
            try {
                Net.api.newCall(Request.Builder().url(b.build()).build()).execute().use { r ->
                    val body = r.body?.string().orEmpty()
                    when {
                        body.contains("Código incorrecto") -> DlnaCaster.CastResult(NEED_CODE)
                        body.contains("\"ok\":false") -> DlnaCaster.CastResult(Regex("\"error\":\"([^\"]*)\"").find(body)?.groupValues?.get(1) ?: "La TV no pudo")
                        r.isSuccessful -> DlnaCaster.CastResult(null)
                        else -> DlnaCaster.CastResult("La TV respondió ${r.code}")
                    }
                }
            } catch (e: Exception) {
                DlnaCaster.CastResult("No se pudo conectar con Flux en la TV (¿está abierta?)")
            }
        }

    private suspend fun cmd(ctx: Context, d: DlnaDevice, path: String) = withContext(Dispatchers.IO) {
        try {
            val sep = if (path.contains('?')) '&' else '?'
            Net.api.newCall(Request.Builder().url(base(d) + path + sep + "k=" + code(ctx, d)).build()).execute().close()
            true
        } catch (_: Exception) { false }
    }

    suspend fun pause(ctx: Context, d: DlnaDevice) = cmd(ctx, d, "/key?c=playpause")
    suspend fun stop(ctx: Context, d: DlnaDevice) = cmd(ctx, d, "/key?c=back")
    suspend fun volume(ctx: Context, d: DlnaDevice, up: Boolean) = cmd(ctx, d, "/vol?d=" + if (up) "up" else "down")
}
