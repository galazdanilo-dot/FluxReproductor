package com.danilo.fluxiptv.player

import android.content.Context
import android.net.wifi.WifiManager
import android.os.SystemClock
import android.util.Xml
import com.danilo.fluxiptv.data.Net
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.xmlpull.v1.XmlPullParser
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.SocketTimeoutException
import java.net.URL

/** Un televisor (u otro reproductor) DLNA en la red */
data class DlnaDevice(val name: String, val controlUrl: String, val location: String, val renderUrl: String? = null)

/**
 * "Enviar a la TV" por DLNA/UPnP (lo soportan los LG webOS, Samsung, Sony, etc.).
 * El celular le pasa la URL del canal a la TV y la TV lo reproduce por su cuenta.
 */
object DlnaCaster {
    private const val SSDP_ADDR = "239.255.255.250"
    private const val AVT = "urn:schemas-upnp-org:service:AVTransport:1"

    /** Busca televisores en la misma red Wi-Fi (tarda ~4 s). */
    /** Busca TVs DLNA y equipos con Flux abierto (estos primero: reproducen todo). */
    suspend fun discover(ctx: Context, timeoutMs: Long = 4000): List<DlnaDevice> = kotlinx.coroutines.coroutineScope {
        val flux = async { try { FluxLink.discover(ctx) } catch (_: Exception) { emptyList() } }
        val dlna = async { discoverDlna(ctx, timeoutMs) }
        flux.await() + dlna.await()
    }

    private suspend fun discoverDlna(ctx: Context, timeoutMs: Long): List<DlnaDevice> = withContext(Dispatchers.IO) {
        val wifi = ctx.applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
        val lock = wifi.createMulticastLock("flux-dlna").apply { setReferenceCounted(false); acquire() }
        val locations = LinkedHashSet<String>()
        try {
            DatagramSocket().use { sock ->
                sock.soTimeout = 700
                val addr = InetAddress.getByName(SSDP_ADDR)
                listOf(AVT, "urn:schemas-upnp-org:device:MediaRenderer:1").forEach { st ->
                    val msg = ("M-SEARCH * HTTP/1.1\r\nHOST: $SSDP_ADDR:1900\r\nMAN: \"ssdp:discover\"\r\n" +
                        "MX: 2\r\nST: $st\r\n\r\n").toByteArray()
                    repeat(2) { sock.send(DatagramPacket(msg, msg.size, addr, 1900)) }
                }
                val buf = ByteArray(8192)
                val deadline = SystemClock.elapsedRealtime() + timeoutMs
                while (SystemClock.elapsedRealtime() < deadline) {
                    val pkt = DatagramPacket(buf, buf.size)
                    try { sock.receive(pkt) } catch (_: SocketTimeoutException) { continue }
                    val text = String(pkt.data, 0, pkt.length)
                    text.lineSequence()
                        .firstOrNull { it.startsWith("LOCATION:", ignoreCase = true) }
                        ?.substringAfter(':')?.trim()
                        ?.let { locations += it }
                }
            }
        } finally {
            try { lock.release() } catch (_: Exception) {}
        }
        locations.mapNotNull { loc -> try { describe(loc) } catch (_: Exception) { null } }
            .distinctBy { it.controlUrl }
    }

    /** Lee la descripción del equipo para obtener su nombre y la URL de control AVTransport */
    private fun describe(location: String): DlnaDevice? {
        val xml = Net.api.newCall(Request.Builder().url(location).build()).execute().use { it.body?.string() } ?: return null
        val p = Xml.newPullParser()
        p.setFeature(XmlPullParser.FEATURE_PROCESS_NAMESPACES, false)
        p.setInput(xml.reader())
        var name: String? = null
        var urlBase: String? = null
        var curType: String? = null
        var curControl: String? = null
        var control: String? = null
        var render: String? = null
        var ev = p.eventType
        while (ev != XmlPullParser.END_DOCUMENT) {
            if (ev == XmlPullParser.START_TAG) {
                when (p.name) {
                    "friendlyName" -> if (name == null) name = p.nextText().trim()
                    "URLBase" -> urlBase = p.nextText().trim()
                    "service" -> { curType = null; curControl = null }
                    "serviceType" -> curType = p.nextText().trim()
                    "controlURL" -> curControl = p.nextText().trim()
                }
            } else if (ev == XmlPullParser.END_TAG && p.name == "service") {
                if (curType?.contains("AVTransport") == true && control == null) control = curControl
                if (curType?.contains("RenderingControl") == true && render == null) render = curControl
            }
            ev = p.next()
        }
        val c = control ?: return null
        val base = URL(urlBase?.ifBlank { null } ?: location)
        return DlnaDevice(name ?: "TV", URL(base, c).toString(), location, render?.let { URL(base, it).toString() })
    }

    /** Resultado de enviar a la TV */
    data class CastResult(val error: String?, val viaPhone: Boolean = false)

    private fun didl(title: String, url: String, protocolInfo: String) =
        """<DIDL-Lite xmlns="urn:schemas-upnp-org:metadata-1-0/DIDL-Lite/" """ +
            """xmlns:dc="http://purl.org/dc/elements/1.1/" xmlns:upnp="urn:schemas-upnp-org:metadata-1-0/upnp/">""" +
            """<item id="0" parentID="-1" restricted="1"><dc:title>${esc(title)}</dc:title>""" +
            """<upnp:class>object.item.videoItem</upnp:class>""" +
            """<res protocolInfo="$protocolInfo">${esc(url)}</res></item></DIDL-Lite>"""

    /** Estado de la TV: PLAYING, TRANSITIONING, STOPPED… (null si la TV no lo informa) */
    private fun transportState(device: DlnaDevice): String? = try {
        val xml = soap(device, "GetTransportInfo", "")
        Regex("<CurrentTransportState>([A-Z_]+)</CurrentTransportState>").find(xml)?.groupValues?.get(1)
    } catch (_: Exception) { null }

    /** Intenta una forma de enviar; true si la TV terminó reproduciendo (o no informa estado) */
    private fun attempt(device: DlnaDevice, url: String, meta: String): Boolean {
        try { soap(device, "Stop", "") } catch (_: Exception) {}
        try {
            soap(device, "SetAVTransportURI", "<CurrentURI>${esc(url)}</CurrentURI><CurrentURIMetaData>${esc(meta)}</CurrentURIMetaData>")
        } catch (_: Exception) { return false }
        // muchas LG empiezan solas y responden error al "Play": no importa
        try { soap(device, "Play", "<Speed>1</Speed>") } catch (_: Exception) {
            try { Thread.sleep(800); soap(device, "Play", "<Speed>1</Speed>") } catch (_: Exception) {}
        }
        // confirmar que de verdad está reproduciendo (las Samsung antiguas aceptan y luego fallan)
        var last: String? = null
        repeat(7) {
            Thread.sleep(1000)
            last = transportState(device) ?: return true
            if (last == "PLAYING") return true
            if (last == "STOPPED" || last == "NO_MEDIA_PRESENT") { if (it >= 2) return false }
        }
        return last == "TRANSITIONING"
    }

    /**
     * Envía el canal probando, en orden: el modo normal (LG y la mayoría), un modo con cabeceras
     * DLNA estrictas, sin metadatos, y por último el modo "a través del celular" para TVs antiguas.
     */
    suspend fun play(
        ctx: android.content.Context, device: DlnaDevice, url: String, title: String, mime: String, userAgent: String,
        onStep: (String) -> Unit = {}, extra: Map<String, String> = emptyMap(),
    ): CastResult = withContext(Dispatchers.IO) {
        if (FluxLink.isFlux(device)) {
            onStep("Enviando a ${device.name}…")
            return@withContext FluxLink.play(ctx, device, url, title, extra)
        }
        CastRelay.stop()
        onStep("Enviando…")
        if (attempt(device, url, didl(title, url, "http-get:*:$mime:*"))) return@withContext CastResult(null)
        onStep("Probando modo compatible (2/4)…")
        val strict = "http-get:*:video/mpeg:${CastRelay.DLNA_FLAGS}"
        if (attempt(device, url, didl(title, url, strict))) return@withContext CastResult(null)
        onStep("Probando modo compatible (3/4)…")
        if (attempt(device, url, "")) return@withContext CastResult(null)
        onStep("Probando a través del celular (4/4)…")
        val local = CastRelay.publish(ctx, url, userAgent)
            ?: return@withContext CastResult("El celular no está conectado a Wi-Fi")
        if (attempt(device, local, didl(title, local, strict))) return@withContext CastResult(null, viaPhone = true)
        CastRelay.stop()
        CastResult("La TV no pudo reproducir este canal")
    }

    suspend fun stop(device: DlnaDevice) = withContext(Dispatchers.IO) {
        if (FluxLink.isFlux(device)) { FluxLink.stop(com.danilo.fluxiptv.FluxApp.instance, device); return@withContext }
        try { soap(device, "Stop", "") } catch (_: Exception) {}
        CastRelay.stop()
    }

    suspend fun pause(device: DlnaDevice) = withContext(Dispatchers.IO) {
        if (FluxLink.isFlux(device)) { FluxLink.pause(com.danilo.fluxiptv.FluxApp.instance, device); return@withContext }
        try { soap(device, "Pause", "") } catch (_: Exception) {} }

    suspend fun resume(device: DlnaDevice) = withContext(Dispatchers.IO) {
        if (FluxLink.isFlux(device)) { FluxLink.pause(com.danilo.fluxiptv.FluxApp.instance, device); return@withContext }
        try { soap(device, "Play", "<Speed>1</Speed>") } catch (_: Exception) {}
    }

    /** Volumen actual de la TV (0-100) o null si la TV no permite controlarlo */
    suspend fun getVolume(device: DlnaDevice): Int? = withContext(Dispatchers.IO) {
        if (FluxLink.isFlux(device)) return@withContext 50
        val url = device.renderUrl ?: return@withContext null
        try {
            val xml = soap(device, "GetVolume", "<Channel>Master</Channel>", url, RC)
            Regex("<CurrentVolume>(\\d+)</CurrentVolume>").find(xml)?.groupValues?.get(1)?.toIntOrNull()
        } catch (_: Exception) { null }
    }

    suspend fun setVolume(device: DlnaDevice, v: Int): Boolean = withContext(Dispatchers.IO) {
        // Flux en la TV: sube o baja un paso (50 = referencia que devuelve getVolume)
        if (FluxLink.isFlux(device)) return@withContext FluxLink.volume(com.danilo.fluxiptv.FluxApp.instance, device, v > 50)
        val url = device.renderUrl ?: return@withContext false
        try {
            soap(device, "SetVolume", "<Channel>Master</Channel><DesiredVolume>${v.coerceIn(0, 100)}</DesiredVolume>", url, RC)
            true
        } catch (_: Exception) { false }
    }

    private const val RC = "urn:schemas-upnp-org:service:RenderingControl:1"

    private fun soap(device: DlnaDevice, action: String, args: String, url: String = device.controlUrl, service: String = AVT): String {
        val body = """<?xml version="1.0" encoding="utf-8"?>""" +
            """<s:Envelope xmlns:s="http://schemas.xmlsoap.org/soap/envelope/" s:encodingStyle="http://schemas.xmlsoap.org/soap/encoding/">""" +
            """<s:Body><u:$action xmlns:u="$service"><InstanceID>0</InstanceID>$args</u:$action></s:Body></s:Envelope>"""
        val req = Request.Builder().url(url)
            .header("SOAPAction", "\"$service#$action\"")
            .post(body.toRequestBody("text/xml; charset=\"utf-8\"".toMediaType()))
            .build()
        return Net.api.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("La TV respondió error ${r.code} en $action")
            r.body?.string().orEmpty()
        }
    }

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
        .replace("\"", "&quot;").replace("'", "&apos;")

    /** Tipo de contenido según la URL (la TV lo necesita para decidir si puede reproducir) */
    fun mimeFor(url: String): String {
        val u = url.lowercase().substringBefore('?')
        return when {
            u.endsWith(".m3u8") -> "application/vnd.apple.mpegurl"
            u.endsWith(".mp4") || u.endsWith(".m4v") -> "video/mp4"
            u.endsWith(".mkv") -> "video/x-matroska"
            u.endsWith(".avi") -> "video/x-msvideo"
            else -> "video/mp2t"
        }
    }
}
