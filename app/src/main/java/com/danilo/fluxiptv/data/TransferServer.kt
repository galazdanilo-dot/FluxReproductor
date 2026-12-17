package com.danilo.fluxiptv.data

import com.danilo.fluxiptv.FluxApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.Inet4Address
import java.net.NetworkInterface
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * Pequeño servidor web en la red local: la TV muestra un QR con su dirección, el celular la abre
 * en el navegador y desde ahí se escribe usuario/clave (o se pega el código de configuración).
 */
class TransferServer(private val app: FluxApp, private val onEvent: (String) -> Unit) {
    private var server: ServerSocket? = null
    private var job: Job? = null

    /** Inicia el servidor y devuelve la dirección para el QR (null si no hay Wi-Fi/red) */
    fun start(scope: CoroutineScope): String? {
        val ip = localIp() ?: return null
        val ss = (8765..8775).firstNotNullOfOrNull { port -> try { ServerSocket(port) } catch (_: Exception) { null } } ?: return null
        server = ss
        job = scope.launch(Dispatchers.IO) {
            while (isActive) {
                val sock = try { ss.accept() } catch (_: Exception) { break }
                launch(Dispatchers.IO) { try { handle(sock) } catch (_: Exception) {} finally { try { sock.close() } catch (_: Exception) {} } }
            }
        }
        return "http://$ip:${ss.localPort}/"
    }

    fun stop() {
        job?.cancel()
        try { server?.close() } catch (_: Exception) {}
        server = null
    }

    private suspend fun handle(sock: Socket) {
        sock.soTimeout = 15_000
        val input = sock.getInputStream()
        val requestLine = readLine(input) ?: return
        var length = 0
        while (true) {
            val h = readLine(input) ?: break
            if (h.isEmpty()) break
            if (h.startsWith("Content-Length:", ignoreCase = true)) length = h.substringAfter(':').trim().toIntOrNull() ?: 0
        }
        val body = if (length > 0) {
            val buf = ByteArray(minOf(length, 512 * 1024))
            var read = 0
            while (read < buf.size) { val n = input.read(buf, read, buf.size - read); if (n < 0) break; read += n }
            String(buf, 0, read, Charsets.UTF_8)
        } else ""
        val parts = requestLine.split(' ')
        val method = parts.getOrNull(0) ?: "GET"
        val path = parts.getOrNull(1)?.substringBefore('?') ?: "/"

        val html = if (method == "POST") {
            val form = parseForm(body)
            when (path) {
                "/xtream" -> addPlaylist(
                    Playlist(
                        name = form["name"].orEmpty().ifBlank { "Xtream" }, type = PlaylistType.XTREAM,
                        url = form["server"].orEmpty().trim(), username = form["user"].orEmpty().trim(),
                        password = form["pass"].orEmpty().trim(), epgUrl = form["epg"].orEmpty().trim(),
                    )
                )
                "/m3u" -> addPlaylist(
                    Playlist(
                        name = form["name"].orEmpty().ifBlank { "Lista M3U" }, type = PlaylistType.M3U,
                        url = form["url"].orEmpty().trim(), epgUrl = form["epg"].orEmpty().trim(),
                    )
                )
                "/portal" -> StalkerApi.playlistFromForm(
                    form["name"].orEmpty(), form["portal"].orEmpty(), form["mac"].orEmpty(), form["epg"].orEmpty(),
                ).fold({ addPlaylist(it) }, { page("❌ MAC inválida", it.message ?: "", back = true) })
                "/tmdb" -> {
                    val key = form["key"].orEmpty().trim()
                    val err = if (key.isBlank()) "Pega la clave" else Tmdb.test(key)
                    if (err == null) {
                        app.prefs.update { it.copy(tmdbKey = key) }
                        onEvent("Clave de TMDB guardada")
                        page("✅ Clave guardada", "Las películas y series ahora mostrarán sinopsis, pósters y tráileres.")
                    } else page("❌ La clave no funcionó", err, back = true)
                }
                "/subs" -> {
                    val key = form["key"].orEmpty().trim()
                    val err = if (key.isBlank()) "Pega la clave" else Subtitles.test(key)
                    if (err == null) {
                        app.prefs.update { it.copy(subsKey = key) }
                        onEvent("Clave de OpenSubtitles guardada")
                        page("✅ Clave guardada", "Ya puedes buscar subtítulos en español: en una película, OK → Audio y subt.")
                    } else page("❌ La clave no funcionó", err, back = true)
                }
                "/update" -> {
                    if (!Updater.ENABLED) page("Actualizaciones desactivadas", "Flux Reproductor no busca versiones nuevas.", back = true)
                    else {
                        val url = form["url"].orEmpty().trim()
                        app.prefs.update { it.copy(updateUrl = url) }
                        onEvent("URL de actualizaciones guardada")
                        page("✅ Guardado", "La TV revisará actualizaciones en esa dirección.")
                    }
                }
                "/import" -> try {
                    val n = ConfigTransfer.import(app, form["code"].orEmpty())
                    onEvent("Configuración importada ($n listas)")
                    page("✅ Listo", "Se importó la configuración con $n lista(s). Ya puedes mirar la TV.")
                } catch (e: Exception) {
                    page("❌ Código no válido", e.message ?: "Revisa que copiaste el código completo.", back = true)
                }
                else -> page("No encontrado", "", back = true)
            }
        } else form()

        val bytes = html.toByteArray(Charsets.UTF_8)
        val out = sock.getOutputStream()
        out.write(
            ("HTTP/1.1 200 OK\r\nContent-Type: text/html; charset=utf-8\r\nContent-Length: ${bytes.size}\r\n" +
                "Connection: close\r\n\r\n").toByteArray()
        )
        out.write(bytes)
        out.flush()
    }

    private suspend fun addPlaylist(p: Playlist): String {
        if (p.url.isBlank()) return page("❌ Falta la URL", "Completa el servidor o la URL de la lista.", back = true)
        val err = app.repo.test(p)
        if (err != null) return page("❌ No se pudo conectar", err, back = true)
        app.repo.addPlaylist(p)
        onEvent("Lista \"${p.name}\" agregada")
        return page("✅ Lista agregada", "\"${esc(p.name)}\" se agregó en la TV y se está cargando. Ya puedes cerrar esta página.")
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

    private fun parseForm(body: String): Map<String, String> = body.split('&').mapNotNull { kv ->
        val i = kv.indexOf('=')
        if (i <= 0) null else URLDecoder.decode(kv.substring(0, i), "UTF-8") to URLDecoder.decode(kv.substring(i + 1), "UTF-8")
    }.toMap()

    private fun esc(s: String) = s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")

    private fun page(title: String, msg: String, back: Boolean = false): String =
        shell("<h1>$title</h1><p>${esc(msg)}</p>" + if (back) "<p><a href='/'>← Volver</a></p>" else "")

    private fun form(): String = shell(
        """
        <h1>FLUX · Agregar a la TV</h1>
        <p class='dim'>Lo que escribas aquí se guarda directo en la TV.</p>
        <details open><summary>Xtream Codes</summary>
          <form method='post' action='/xtream'>
            <input name='name' placeholder='Nombre (opcional)'>
            <input name='server' placeholder='Servidor (http://dominio.com:8080)' required autocapitalize='off'>
            <input name='user' placeholder='Usuario' required autocapitalize='off'>
            <input name='pass' placeholder='Contraseña' required autocapitalize='off'>
            <input name='epg' placeholder='URL de EPG (opcional)' autocapitalize='off'>
            <button>Agregar a la TV</button>
          </form></details>
        <details><summary>Lista M3U</summary>
          <form method='post' action='/m3u'>
            <input name='name' placeholder='Nombre (opcional)'>
            <input name='url' placeholder='URL de la lista M3U' required autocapitalize='off'>
            <input name='epg' placeholder='URL de EPG XMLTV (opcional)' autocapitalize='off'>
            <button>Agregar a la TV</button>
          </form></details>
        <details><summary>Portal (MAC)</summary>
          <form method='post' action='/portal'>
            <input name='name' placeholder='Nombre (opcional)'>
            <input name='portal' placeholder='Dirección del portal (http://dominio.com/c/)' required autocapitalize='off'>
            <input name='mac' placeholder='MAC (00:1A:79:…)' required autocapitalize='characters' autocomplete='off'>
            <input name='epg' placeholder='URL de EPG XMLTV (opcional)' autocapitalize='off'>
            <button>Agregar a la TV</button>
          </form></details>
        <details><summary>Clave de TMDB (fichas de películas y series)</summary>
          <form method='post' action='/tmdb'>
            <p class='dim'>Gratis en themoviedb.org → Ajustes → API. Pega la "Clave de la API" o el "Token de lectura".</p>
            <input name='key' placeholder='Clave API de TMDB' required autocapitalize='off' autocomplete='off'>
            <button>Guardar en la TV</button>
          </form></details>
        <details><summary>Clave de OpenSubtitles (subtítulos en español)</summary>
          <form method='post' action='/subs'>
            <p class='dim'>Gratis en opensubtitles.com → tu perfil → "API consumers" → crea una clave y cópiala aquí.</p>
            <input name='key' placeholder='Clave API de OpenSubtitles' required autocapitalize='off' autocomplete='off'>
            <button>Guardar en la TV</button>
          </form></details>
        <details><summary>URL de actualizaciones (version.json)</summary>
          <form method='post' action='/update'>
            <input name='url' placeholder='https://raw.githubusercontent.com/…/version.json' autocapitalize='off'>
            <button>Guardar en la TV</button>
          </form></details>
        <details><summary>Pegar configuración de otro equipo</summary>
          <form method='post' action='/import'>
            <p class='dim'>En Flux del celular: Ajustes → Copiar configuración, y pégala aquí.</p>
            <textarea name='code' rows='5' placeholder='FLUX1:…' required></textarea>
            <button>Importar todo</button>
          </form></details>
        """.trimIndent()
    )

    private fun shell(content: String) = """
        <!doctype html><html lang='es'><head><meta charset='utf-8'>
        <meta name='viewport' content='width=device-width,initial-scale=1'><title>Flux Reproductor</title>
        <style>
          body{margin:0;padding:20px;font-family:system-ui,sans-serif;background:#05060a;color:#f3f6fc}
          h1{font-size:22px;background:linear-gradient(90deg,#00d4ff,#8b5cf6);-webkit-background-clip:text;color:transparent}
          .dim{color:#8790a3;font-size:14px}
          details{background:#0e1119;border:1px solid #ffffff1a;border-radius:16px;padding:14px;margin:12px 0}
          summary{font-weight:700;cursor:pointer}
          input,textarea{display:block;width:100%;box-sizing:border-box;margin:10px 0;padding:14px;border-radius:12px;
            border:1px solid #ffffff22;background:#171c28;color:#fff;font-size:16px}
          button{width:100%;padding:14px;border:0;border-radius:12px;font-weight:700;font-size:16px;color:#000;
            background:linear-gradient(90deg,#00d4ff,#8b5cf6)}
          a{color:#00d4ff}
        </style></head><body>$content</body></html>
    """.trimIndent()

    companion object {
        fun localIp(): String? = try {
            NetworkInterface.getNetworkInterfaces().toList()
                .filter { it.isUp && !it.isLoopback }
                .flatMap { it.inetAddresses.toList() }
                .filterIsInstance<Inet4Address>()
                .firstOrNull { it.isSiteLocalAddress }?.hostAddress
        } catch (_: Exception) { null }
    }
}
