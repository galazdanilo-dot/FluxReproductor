package com.danilo.fluxiptv.data

import android.app.Activity
import android.content.Context
import android.media.AudioManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.KeyEvent
import com.danilo.fluxiptv.FluxApp
import com.danilo.fluxiptv.player.PlayerActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.ServerSocket
import java.net.Socket
import java.net.URLDecoder

/**
 * Control remoto desde el celular: la TV box abre una página web en la red local
 * (protegida con un código de 4 dígitos) con flechas, OK, canales, volumen, teclado y favoritos.
 */
object RemoteServer {
    const val PORT = com.danilo.fluxiptv.BuildConfig.PORT
    private var server: ServerSocket? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.background)
    private val main = Handler(Looper.getMainLooper())
    @Volatile var currentActivity: Activity? = null

    /** Texto que llega desde el teclado del celular (lo usa la pantalla de búsqueda) */
    @Volatile var onText: ((String) -> Unit)? = null

    fun code(ctx: Context): String {
        val sp = ctx.getSharedPreferences("flux", Context.MODE_PRIVATE)
        return sp.getString("remoteCode", null) ?: (1000..9999).random().toString().also { sp.edit().putString("remoteCode", it).apply() }
    }

    fun url(ctx: Context): String? = TransferServer.localIp()?.let { "http://$it:$PORT/?k=${code(ctx)}" }

    fun start(app: FluxApp) {
        if (server != null) return
        val ss = try { ServerSocket(PORT) } catch (_: Exception) { return }
        server = ss
        // para que el celular encuentre esta TV en "Enviar a la TV"
        com.danilo.fluxiptv.player.FluxLink.advertise(app, PORT)
        scope.launch {
            while (true) {
                val sock = try { ss.accept() } catch (_: Exception) { break }
                launch { try { handle(app, sock) } catch (_: Exception) {} finally { try { sock.close() } catch (_: Exception) {} } }
            }
        }
    }

    private fun handle(app: FluxApp, sock: Socket) {
        sock.soTimeout = 10_000
        val input = sock.getInputStream()
        val req = readLine(input) ?: return
        while (true) { val h = readLine(input) ?: break; if (h.isEmpty()) break }
        val target = req.split(' ').getOrNull(1) ?: "/"
        val path = target.substringBefore('?')
        val q = target.substringAfter('?', "").split('&').mapNotNull {
            val i = it.indexOf('='); if (i <= 0) null else it.substring(0, i) to URLDecoder.decode(it.substring(i + 1), "UTF-8")
        }.toMap()

        val ok = q["k"] == code(app)
        val (type, body) = when {
            !ok -> "text/html" to "<h2 style='font-family:sans-serif'>Código incorrecto. Escanea de nuevo el QR que muestra la TV.</h2>"
            path == "/" -> "text/html" to page()
            path == "/key" -> { q["c"]?.let { pressKey(it) }; "application/json" to "{}" }
            path == "/vol" -> { volume(app, q["d"] == "up"); "application/json" to "{}" }
            path == "/text" -> { q["t"]?.let { t -> main.post { onText?.invoke(t) } }; "application/json" to "{}" }
            path == "/favs" -> "application/json" to favorites(app)
            path == "/play" -> { play(app, q); "application/json" to "{}" }
            path == "/cast" -> "application/json" to cast(app, q)
            else -> "text/plain" to "404"
        }
        val bytes = body.toByteArray(Charsets.UTF_8)
        sock.getOutputStream().apply {
            write("HTTP/1.1 200 OK\r\nContent-Type: $type; charset=utf-8\r\nContent-Length: ${bytes.size}\r\nConnection: close\r\n\r\n".toByteArray())
            write(bytes); flush()
        }
    }

    private val KEYS = mapOf(
        "up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN, "left" to KeyEvent.KEYCODE_DPAD_LEFT,
        "right" to KeyEvent.KEYCODE_DPAD_RIGHT, "ok" to KeyEvent.KEYCODE_DPAD_CENTER, "back" to KeyEvent.KEYCODE_BACK,
        "chup" to KeyEvent.KEYCODE_CHANNEL_UP, "chdown" to KeyEvent.KEYCODE_CHANNEL_DOWN, "menu" to KeyEvent.KEYCODE_MENU,
        "info" to KeyEvent.KEYCODE_INFO, "search" to KeyEvent.KEYCODE_SEARCH, "playpause" to KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE,
        "live" to KeyEvent.KEYCODE_PROG_GREEN, "last" to KeyEvent.KEYCODE_LAST_CHANNEL,
    ) + (0..9).associate { "n$it" to KeyEvent.KEYCODE_0 + it }

    /** Simula una tecla del control dentro de la app (solo funciona con Flux en pantalla) */
    private fun pressKey(name: String) {
        val code = KEYS[name] ?: return
        main.post {
            val a = currentActivity ?: return@post
            val t = SystemClock.uptimeMillis()
            if (code == KeyEvent.KEYCODE_BACK) { a.onBackPressedCompat(); return@post }
            a.dispatchKeyEvent(KeyEvent(t, t, KeyEvent.ACTION_DOWN, code, 0))
            a.dispatchKeyEvent(KeyEvent(t, t + 50, KeyEvent.ACTION_UP, code, 0))
        }
    }

    private fun Activity.onBackPressedCompat() {
        if (this is androidx.activity.ComponentActivity) onBackPressedDispatcher.onBackPressed() else finish()
    }

    private fun volume(ctx: Context, up: Boolean) {
        val am = ctx.getSystemService(Context.AUDIO_SERVICE) as AudioManager
        am.adjustStreamVolume(AudioManager.STREAM_MUSIC, if (up) AudioManager.ADJUST_RAISE else AudioManager.ADJUST_LOWER, AudioManager.FLAG_SHOW_UI)
    }

    private fun favorites(app: FluxApp): String = kotlinx.coroutines.runBlocking {
        val pid = app.prefs.current.activePlaylistId
        val p = app.db.playlists().get(pid) ?: app.db.playlists().all().firstOrNull() ?: return@runBlocking "[]"
        val prof = app.userStore.activeProfile
        val favs = app.db.library().listFavorites(p.id, Kind.LIVE, prof)
        val rec = app.userStore.recents(p.id).let { ids -> if (ids.isEmpty()) emptyList() else app.db.library().listByIds(p.id, Kind.LIVE, ids) }
        val arr = JSONArray()
        (favs + rec.filter { r -> favs.none { it.streamId == r.streamId } }).take(60).forEach { s ->
            arr.put(JSONObject().put("pid", p.id).put("sid", s.streamId).put("cat", s.categoryId).put("name", s.name).put("logo", s.logo ?: "").put("num", s.num))
        }
        arr.toString()
    }

    private fun play(app: FluxApp, q: Map<String, String>) {
        val pid = q["pid"]?.toLongOrNull() ?: return
        val sid = q["sid"] ?: return
        val cat = q["cat"] ?: VirtualCat.ALL
        main.post {
            app.startActivity(
                PlayerActivity.intentFor(app, pid, Kind.LIVE, cat, sid).addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    /**
     * El celular manda lo que está viendo. Si esta TV tiene la misma lista, se abre el canal dentro
     * de su categoría (con zapping, guía, etc.); si no, se reproduce la URL tal cual.
     */
    private fun cast(app: FluxApp, q: Map<String, String>): String = kotlinx.coroutines.runBlocking {
        val url = q["url"].orEmpty()
        val title = q["title"].orEmpty().ifBlank { "Desde el celular" }
        val pos = q["pos"]?.toLongOrNull() ?: 0L
        val all = app.db.playlists().all()
        val srv = q["srv"]?.trim()?.trimEnd('/')
        val same = all.firstOrNull { srv != null && it.url.trim().trimEnd('/') == srv && it.username == q["user"].orEmpty() }
        val sid = q["sid"]
        val intent = if (same != null && sid != null && app.db.library().listByIds(same.id, q["kind"] ?: Kind.LIVE, listOf(sid)).isNotEmpty()) {
            PlayerActivity.intentFor(app, same.id, q["kind"] ?: Kind.LIVE, q["cat"] ?: VirtualCat.ALL, sid)
        } else {
            val pid = all.firstOrNull { it.id == app.prefs.current.activePlaylistId }?.id ?: all.firstOrNull()?.id
                ?: return@runBlocking "{\"ok\":false,\"error\":\"La TV no tiene ninguna lista\"}"
            if (url.isBlank()) return@runBlocking "{\"ok\":false,\"error\":\"Sin dirección\"}"
            android.content.Intent(app, PlayerActivity::class.java).apply {
                putExtra(PlayerActivity.EXTRA_PLAYLIST, pid)
                putExtra(PlayerActivity.EXTRA_MODE, PlayerActivity.MODE_QUEUE)
                putStringArrayListExtra(PlayerActivity.EXTRA_TITLES, arrayListOf(title))
                putStringArrayListExtra(PlayerActivity.EXTRA_URLS, arrayListOf(url))
                putStringArrayListExtra(PlayerActivity.EXTRA_KEYS, arrayListOf())
                putExtra(PlayerActivity.EXTRA_INDEX, 0)
                if (q["live"] == "1") putExtra(PlayerActivity.EXTRA_QUEUE_LIVE, true)
            }
        }
        if (pos > 0) intent.putExtra(PlayerActivity.EXTRA_SEEK, pos)
        intent.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK or android.content.Intent.FLAG_ACTIVITY_CLEAR_TOP)
        main.post { app.startActivity(intent) }
        "{\"ok\":true}"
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

    private fun page() = """
<!doctype html><html lang='es'><head><meta charset='utf-8'>
<meta name='viewport' content='width=device-width,initial-scale=1,user-scalable=no'>
<meta name='apple-mobile-web-app-capable' content='yes'><title>Control Flux</title>
<style>
*{box-sizing:border-box;-webkit-tap-highlight-color:transparent}
body{margin:0;padding:16px;font-family:system-ui,sans-serif;background:#05060a;color:#f3f6fc;user-select:none}
h1{font-size:20px;margin:4px 0 14px;background:linear-gradient(90deg,#00d4ff,#8b5cf6);-webkit-background-clip:text;color:transparent}
.pad{display:grid;grid-template-columns:repeat(3,1fr);gap:10px;max-width:340px;margin:0 auto}
button{border:1px solid #ffffff22;background:#141925;color:#fff;border-radius:18px;font-size:20px;padding:18px 0;font-weight:700}
button:active{background:#00d4ff;color:#000}
.ok{background:linear-gradient(135deg,#00d4ff,#8b5cf6);color:#000;border-radius:50%;aspect-ratio:1}
.row{display:flex;gap:10px;max-width:340px;margin:12px auto}.row button{flex:1;font-size:15px;padding:14px 0}
.nums{display:grid;grid-template-columns:repeat(5,1fr);gap:8px;max-width:340px;margin:12px auto}.nums button{font-size:16px;padding:12px 0}
input{width:100%;padding:14px;border-radius:14px;border:1px solid #ffffff22;background:#141925;color:#fff;font-size:16px}
.favs{display:grid;grid-template-columns:repeat(auto-fill,minmax(96px,1fr));gap:8px;margin-top:10px}
.fav{background:#141925;border:1px solid #ffffff1a;border-radius:14px;padding:8px;text-align:center;font-size:12px}
.fav img{width:100%;height:46px;object-fit:contain}
h2{font-size:15px;color:#8790a3;margin:20px 0 6px}
</style></head><body>
<h1>FLUX · Control remoto</h1>
<div class='pad'>
<span></span><button onclick="k('up')">▲</button><span></span>
<button onclick="k('left')">◀</button><button class='ok' onclick="k('ok')">OK</button><button onclick="k('right')">▶</button>
<span></span><button onclick="k('down')">▼</button><span></span>
</div>
<div class='row'><button onclick="k('back')">↩ Atrás</button><button onclick="k('menu')">☰ Menú</button><button onclick="k('playpause')">⏯</button></div>
<div class='row'><button onclick="k('chdown')">CH −</button><button onclick="k('chup')">CH +</button><button onclick="k('last')">↺ Último</button></div>
<div class='row'><button onclick="v('down')">🔉 Vol −</button><button onclick="v('up')">🔊 Vol +</button><button onclick="k('live')">● Vivo</button></div>
<div class='nums'>
<button onclick="k('n1')">1</button><button onclick="k('n2')">2</button><button onclick="k('n3')">3</button><button onclick="k('n4')">4</button><button onclick="k('n5')">5</button>
<button onclick="k('n6')">6</button><button onclick="k('n7')">7</button><button onclick="k('n8')">8</button><button onclick="k('n9')">9</button><button onclick="k('n0')">0</button>
</div>
<h2>Buscar en la TV</h2>
<form onsubmit="t();return false"><input id='q' placeholder='Escribe y presiona Enter' autocomplete='off'></form>
<h2>Favoritos y recientes</h2>
<div class='favs' id='favs'></div>
<script>
const K=new URLSearchParams(location.search).get('k');
function f(p){fetch(p+(p.includes('?')?'&':'?')+'k='+K);if(navigator.vibrate)navigator.vibrate(15)}
function k(c){f('/key?c='+c)}
function v(d){f('/vol?d='+d)}
function t(){const q=document.getElementById('q');f('/text?t='+encodeURIComponent(q.value));q.blur()}
fetch('/favs?k='+K).then(r=>r.json()).then(list=>{const el=document.getElementById('favs');
list.forEach(c=>{const d=document.createElement('div');d.className='fav';
d.innerHTML=(c.logo?'<img src="'+c.logo+'">':'')+'<div>'+c.num+' · '+c.name+'</div>';
d.onclick=()=>f('/play?pid='+c.pid+'&sid='+encodeURIComponent(c.sid)+'&cat='+encodeURIComponent(c.cat));el.appendChild(d)})})
</script></body></html>
""".trimIndent()
}
