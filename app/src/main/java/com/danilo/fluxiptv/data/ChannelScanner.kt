package com.danilo.fluxiptv.data

import com.danilo.fluxiptv.FluxApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch

/**
 * Revisión de canales caídos de una categoría (sirve igual desde TV en vivo y desde el reproductor):
 * abre cada canal un momento, de a uno y con pausa entre medio (muchas conexiones seguidas pueden
 * hacer que el proveedor bloquee la cuenta). Con cuentas de 1 conexión espera mientras se ve un canal.
 */
object ChannelScanner {
    data class Scan(
        val pid: Long, val catId: String, val done: Int, val total: Int, val dead: List<String>,
        val running: Boolean, val paused: Boolean = false,
    )

    const val MAX = 400

    private val _state = MutableStateFlow<Scan?>(null)
    val state: StateFlow<Scan?> = _state
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var job: Job? = null

    /** Devuelve un aviso si no se puede revisar, o null si partió. */
    fun start(app: FluxApp, p: Playlist, catId: String, list: List<Stream>): String? {
        if (_state.value?.running == true) return "Ya hay una revisión en curso"
        if (list.isEmpty()) return "No hay canales aquí"
        if (list.size > MAX) return "Son ${list.size} canales: elige una categoría más chica (hasta $MAX)"
        val memory = com.danilo.fluxiptv.player.ChannelMemory(app)
        val store = app.userStore
        job = scope.launch {
            // conexiones que permite la cuenta: si aún no se sabe, se pregunta al servidor
            if (store.maxConnections(p.id) == 0 && p.type == PlaylistType.XTREAM) try {
                kotlinx.coroutines.withContext(Dispatchers.IO) {
                    Net.get(XtreamApi.authUrl(p), app.repo.userAgentFor(p, null)).use { r ->
                        store.setMaxConnections(p.id, XtreamApi.readAuth(XtreamApi.reader(r.body!!.byteStream())).maxConnections)
                    }
                }
            } catch (_: Exception) {}
            // mientras se ve un canal, revisar en paralelo cortaba el canal visto (medido: D.SPORTS 1 se
            // reconectaba cada ~10 s; el proveedor bota conexiones al abrir otras). Solo con 3 o más se sigue.
            val shareable = store.maxConnections(p.id) >= 3
            android.util.Log.i("FluxCheck", "conexiones de la cuenta: ${store.maxConnections(p.id)}")
            val dead = mutableListOf<String>()
            _state.value = Scan(p.id, catId, 0, list.size, emptyList(), true)
            list.forEachIndexed { i, s ->
                while (!shareable && com.danilo.fluxiptv.player.PlayerActivity.playing) {
                    _state.value = _state.value?.copy(paused = true); delay(1_000)
                }
                val fmt = memory.get(p.id, s.streamId)?.format ?: app.prefs.current.liveFormat
                val r = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    runCatching { app.repo.realUrl(app.repo.playUrl(p, s, fmt)) }
                        .map { ChannelCheck.check(it, app.repo.userAgentFor(p, s)) }
                        .getOrElse { e -> ChannelCheck.Result(false, e.message ?: "portal") }
                }
                android.util.Log.i("FluxCheck", "${s.name} → ${if (r.ok) "ok" else "caído: " + r.why}")
                if (r.ok) store.clearFailure(p.id, s.streamId)
                else { store.markFailure(p.id, s.streamId); dead += s.streamId }
                _state.value = Scan(p.id, catId, i + 1, list.size, dead.toList(), true)
                delay(400)
            }
            _state.value = _state.value?.copy(running = false, paused = false)
        }
        return null
    }

    /** ¿Espera mientras se ve un canal? (para avisarlo al partir desde el reproductor) */
    fun waitsWhilePlaying(app: FluxApp, pid: Long) = app.userStore.maxConnections(pid) < 3

    fun cancel() { job?.cancel(); _state.value = _state.value?.copy(running = false, paused = false) }

    fun close() { job?.cancel(); _state.value = null }

    /** Oculta los caídos de la última revisión (se vuelven a mostrar en Ajustes → Canales ocultos) */
    fun hideDead(app: FluxApp): Int {
        val sc = _state.value ?: return 0
        sc.dead.forEach { app.userStore.setChannelHidden(sc.pid, it, true); app.userStore.clearFailure(sc.pid, it) }
        _state.value = null
        return sc.dead.size
    }
}
