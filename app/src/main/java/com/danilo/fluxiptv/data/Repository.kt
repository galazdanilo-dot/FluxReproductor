package com.danilo.fluxiptv.data

import androidx.room.withTransaction
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicInteger

data class SyncState(
    val running: Boolean = false,
    val message: String = "",
    val error: String? = null,
    val epgRunning: Boolean = false,
)

class Repository(
    private val db: AppDatabase,
    private val prefs: Prefs,
    private val store: UserStore,
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO + CrashLog.background)
    private val _sync = MutableStateFlow(SyncState())
    val sync: StateFlow<SyncState> = _sync.asStateFlow()
    private var listJob: Job? = null
    /** Cada cuánto se ponen al día las listas que no están en uso (canales-evento del día) */
    private val OTHERS_MAX_AGE = 6 * 3_600_000L
    private var epgJob: Job? = null
    // una hora: en las series semanales el capítulo nuevo no salía hasta cerrar la app
    private val seriesCache = AgedCache<XtreamApi.SeriesInfo>(3_600_000L)
    private val vodCache = ConcurrentHashMap<String, XtreamApi.VodInfo>()

    val playlists = db.playlists().observeAll()
    val library get() = db.library()
    /** Películas y series de los portales MAC */
    val portalVod by lazy { PortalVod(db) }
    val epg get() = db.epg()
    val progress get() = db.progress()

    private fun ua(p: Playlist) = p.userAgent.ifBlank { prefs.current.userAgent }

    // ------------------------------------------------------------------ lista maestra

    /** Todas las listas en memoria (para resolver al instante de dónde viene un canal de la maestra) */
    @Volatile private var byId: Map<Long, Playlist> = emptyMap()

    init {
        scope.launch { playlists.collect { list -> byId = list.associateBy { it.id } } }
        StalkerLinks.playlistOf = { id -> byId[id] ?: kotlinx.coroutines.runBlocking { db.playlists().get(id) } }
    }

    /** Lista real de la que viene un canal (en la maestra: la lista miembro; si no, la misma). */
    fun resolvePlaylist(p: Playlist, streamId: String): Playlist {
        if (p.type != PlaylistType.MASTER) return p
        val pid = splitMasterId(streamId)?.first ?: return p
        return byId[pid] ?: kotlinx.coroutines.runBlocking { db.playlists().get(pid) } ?: p
    }

    /** Lista y canal reales (con su id original) de un canal de la maestra. */
    fun resolve(p: Playlist, s: Stream): Pair<Playlist, Stream> {
        if (p.type != PlaylistType.MASTER) return p to s
        val (pid, orig) = splitMasterId(s.streamId) ?: return p to s
        val src = resolvePlaylist(p, s.streamId)
        val cat = splitMasterId(s.categoryId)?.second ?: s.categoryId
        return src to s.copy(playlistId = pid, streamId = orig, categoryId = cat)
    }

    /** Crea la lista maestra con las listas indicadas (si ya existe, la actualiza). */
    suspend fun saveMaster(members: List<Long>, existing: Playlist? = null): Long = withContext(Dispatchers.IO) {
        val url = "master:" + members.joinToString(",")
        if (existing != null) {
            db.playlists().upsert(existing.copy(url = url, lastUpdated = 0, lastEpgUpdated = 0))
            existing.id
        } else addPlaylist(Playlist(name = "⭐ Lista maestra", type = PlaylistType.MASTER, url = url))
    }

    private suspend fun refreshMaster(p: Playlist) {
        val members = p.masterMembers().mapNotNull { db.playlists().get(it) }.filter { it.type != PlaylistType.MASTER }
        if (members.isEmpty()) { _sync.value = SyncState(error = "La lista maestra no tiene listas. Elígelas en Mis listas."); return }
        // 1) cada lista miembro se descarga si está vencida o vacía
        for (m in members) {
            val stale = System.currentTimeMillis() - m.lastUpdated > prefs.current.refreshHours * 3_600_000L
            if (stale || db.library().countStreams(m.id) == 0) refreshLists(m)
        }
        // 2) se copian a la maestra (la primera lista conserva sus números; las demás desde 1000, 2000…)
        _sync.value = SyncState(running = true, message = "Armando la lista maestra…")
        val gen = System.currentTimeMillis()
        try {
            db.withTransaction {
                members.forEachIndexed { i, m ->
                    db.library().copyCategories(p.id, m.id, "${m.id}~", if (i == 0) "" else "${m.name} · ", i * 100_000, gen)
                    db.library().copyStreams(p.id, m.id, "${m.id}~", if (i == 0) 0 else i * 1000, gen)
                }
                db.library().deleteStaleStreamsAll(p.id, gen)
                db.library().deleteStaleCategoriesAll(p.id, gen)
            }
            db.playlists().setUpdated(p.id, System.currentTimeMillis())
            _sync.value = SyncState(message = "Lista maestra lista: ${members.size} listas juntas")
        } catch (e: Exception) {
            _sync.value = SyncState(error = "Lista maestra: " + friendly(e))
        }
    }

    private suspend fun refreshMasterEpg(p: Playlist) {
        val members = p.masterMembers().mapNotNull { db.playlists().get(it) }.filter { it.type != PlaylistType.MASTER }
        for (m in members) {
            val stale = System.currentTimeMillis() - m.lastEpgUpdated > prefs.current.epgRefreshHours * 3_600_000L
            if (stale || db.epg().count(m.id) == 0) refreshEpg(m)
        }
        _sync.value = _sync.value.copy(epgRunning = true)
        try {
            val gen = System.currentTimeMillis()
            db.withTransaction {
                members.forEach { m -> db.epg().copyPrograms(p.id, m.id, gen) }
                db.epg().deleteStale(p.id, gen)
            }
            db.playlists().setEpgUpdated(p.id, System.currentTimeMillis())
        } catch (e: Exception) {
            _sync.value = _sync.value.copy(error = "Guía (lista maestra): ${friendly(e)}")
        } finally {
            _sync.value = _sync.value.copy(epgRunning = false)
        }
    }

    // ------------------------------------------------------------------ listas

    suspend fun addPlaylist(p: Playlist): Long = withContext(Dispatchers.IO) {
        val id = db.playlists().insert(if (p.type == PlaylistType.STALKER) p else preferXtream(p))
        prefs.update { it.copy(activePlaylistId = id) }
        id
    }

    /**
     * Un M3U que es una cuenta Xtream (get.php) se guarda como Xtream, si el servidor responde a la
     * cuenta; si no, queda como M3U (nunca una lista que no ande).
     */
    suspend fun preferXtream(p: Playlist): Playlist {
        val x = XtreamApi.asXtream(p) ?: return p
        val err = runCatching { test(x) }.getOrElse { it.message ?: "error" }
        android.util.Log.i("FluxSync", "M3U «${p.name.trim()}» como Xtream: ${err ?: "sí"}")
        return if (err == null) x else p
    }

    /** Pasa a Xtream una lista M3U ya guardada (mismo número de lista). Devuelve el error o null. */
    suspend fun convertToXtream(p: Playlist): String? = withContext(Dispatchers.IO) {
        val x = XtreamApi.asXtream(p) ?: return@withContext "Esta lista no es una cuenta Xtream"
        test(x)?.let { return@withContext it }
        com.danilo.fluxiptv.data.cloud.CloudShare.listChanging(p.id)
        db.playlists().upsert(x.copy(lastUpdated = 0, lastEpgUpdated = 0))
        refreshIfNeeded(p.id, force = true)
        null
    }

    suspend fun updatePlaylist(p: Playlist) = withContext(Dispatchers.IO) {
        com.danilo.fluxiptv.data.cloud.CloudShare.listChanging(p.id)
        db.playlists().upsert(p)
    }

    suspend fun deletePlaylist(id: Long) = withContext(Dispatchers.IO) {
        com.danilo.fluxiptv.data.cloud.CloudShare.listChanging(id)
        dropPlaylist(id)
    }

    /** Quita la lista de este equipo, sin quitarla de la cuenta */
    suspend fun dropPlaylist(id: Long) = withContext(Dispatchers.IO) {
        db.withTransaction {
            db.library().deleteAllStreams(id)
            db.library().deleteAllCategories(id)
            db.library().deleteAllFavorites(id)
            db.epg().deleteAll(id)
            db.progress().deleteAll(id)
            db.playlists().delete(id)
        }
    }

    /** Prueba la conexión antes de guardar la lista. Devuelve error o null. */
    suspend fun test(p: Playlist): String? = withContext(Dispatchers.IO) {
        try {
            if (p.type == PlaylistType.STALKER) {
                StalkerSessions.get(p).check()
            } else if (p.type == PlaylistType.XTREAM) {
                Net.get(XtreamApi.authUrl(p), ua(p)).use { r ->
                    XtreamApi.checkAuth(XtreamApi.reader(r.body!!.byteStream()))
                }
            } else {
                Net.get(p.url, ua(p)).use { r ->
                    val head = r.body!!.source().peek().readUtf8Line() ?: ""
                    if (head.contains("#EXTM3U") || head.contains("#EXTINF")) null
                    else "La URL no parece una lista M3U"
                }
            }
        } catch (e: Exception) {
            friendly(e)
        }
    }

    /** Refresca si está vencida (o si [force]). La UI sigue mostrando la caché mientras tanto. */
    fun refreshIfNeeded(playlistId: Long, force: Boolean = false) {
        if (listJob?.isActive == true) return
        listJob = scope.launch {
            // la misma lista no se actualiza dos veces a la vez: una borraría lo que trae la otra
            if (catalogOf == playlistId) othersJob?.cancel()
            val p = db.playlists().get(playlistId) ?: return@launch
            val stale = System.currentTimeMillis() - p.lastUpdated > prefs.current.refreshHours * 3_600_000L
            val empty = db.library().countStreams(p.id) == 0 || (p.type == PlaylistType.STALKER && portalVod.neverAsked(p.id))
            if (force || stale || empty) refreshLists(p)
            val p2 = db.playlists().get(playlistId) ?: return@launch
            val epgStale = System.currentTimeMillis() - p2.lastEpgUpdated > prefs.current.epgRefreshHours * 3_600_000L
            if (force || epgStale || db.epg().count(p2.id) == 0) refreshEpg(p2)
            // la app se cerró antes de prestar la guía, o es la primera vez con esta versión
            if (lentAt == 0L && borrowWait == null) scheduleBorrow()
            db.epg().deleteOld(System.currentTimeMillis() - 26 * 3_600_000L)
        }
    }

    @Volatile private var othersJob: Job? = null
    /** Lista que está actualizando sus películas y series en segundo plano */
    @Volatile private var catalogOf: Long? = null
    private val catalogTriedAt = ConcurrentHashMap<Long, Long>()
    private val othersAt = java.util.concurrent.ConcurrentHashMap<Long, Long>()
    /** Avisa cuando otra lista quedó al día (Tu equipo y Deportes vuelven a buscar sus partidos) */
    val othersVersion = kotlinx.coroutines.flow.MutableStateFlow(0)

    /**
     * Las listas que NO están en uso: sus canales en vivo, en segundo plano y sin avisos en pantalla
     * (después, una vez al día, sus películas y series: [refreshCatalogs]).
     * Sus canales-evento cambian cada día («29/11 19:15 | A. Italiano vs Palestino») y Tu equipo y
     * Deportes los buscan en todas las listas; antes solo se actualizaba la lista en uso y las otras
     * quedaban con los partidos del último día en que se usaron.
     */
    fun refreshOthers(activeId: Long) {
        if (othersJob?.isActive == true) return
        othersJob = scope.launch {
            listJob?.join()
            var changed = false
            for (p in db.playlists().all()) {
                if (p.id == activeId || p.type == PlaylistType.MASTER) continue
                if (System.currentTimeMillis() - maxOf(p.lastUpdated, othersAt[p.id] ?: 0L) < OTHERS_MAX_AGE) continue
                try {
                    val gen = System.currentTimeMillis()
                    if (p.type == PlaylistType.XTREAM) {
                        if (refreshXtream(p, gen, liveOnly = true, report = false).isEmpty()) { othersAt[p.id] = System.currentTimeMillis(); changed = true }
                    } else if (p.type == PlaylistType.STALKER) {
                        refreshStalker(p, gen, report = false)
                        db.playlists().setUpdated(p.id, System.currentTimeMillis())
                        changed = true
                    } else {
                        refreshM3u(p, gen, report = false)
                        db.playlists().setUpdated(p.id, System.currentTimeMillis())
                        changed = true
                    }
                    android.util.Log.i("FluxSync", "otra lista ${p.name.trim()}: canales en vivo al día")
                } catch (e: Exception) {
                    if (e is kotlinx.coroutines.CancellationException) throw e
                    android.util.Log.i("FluxSync", "otra lista ${p.name.trim()}: no se pudo actualizar (${e.javaClass.simpleName})")
                }
            }
            if (changed) othersVersion.value++
            refreshCatalogs(activeId)
        }
    }

    /** Películas y series de las otras listas, de a una ([OtherLists]). Al abrir un video se deja para después. */
    private suspend fun refreshCatalogs(activeId: Long) {
        fun due(p: Playlist) = OtherLists.catalogDue(System.currentTimeMillis(), p.lastUpdated, catalogTriedAt[p.id] ?: 0L,
            android.os.Environment.getDataDirectory().usableSpace)
        // las M3U ya llegan completas arriba y los portales solo tienen canales
        val pending = db.playlists().all().filter { it.id != activeId && it.type == PlaylistType.XTREAM && due(it) }
        if (pending.isEmpty()) return
        kotlinx.coroutines.delay(60_000)   // que no compita con el arranque
        for (p0 in pending) {
            if (Watching.screens.now) return
            listJob?.join()
            // mientras tanto pudo pasar a ser la lista en uso, actualizarse o borrarse
            val p = db.playlists().get(p0.id) ?: continue
            if (p.id == prefs.current.activePlaylistId || !due(p)) continue
            catalogTriedAt[p.id] = System.currentTimeMillis()
            catalogOf = p.id
            try {
                val failed = refreshXtream(p, System.currentTimeMillis(), report = false)
                if (failed.isEmpty()) {
                    db.playlists().setUpdated(p.id, System.currentTimeMillis())
                    othersAt[p.id] = System.currentTimeMillis()
                }
                android.util.Log.i("FluxSync", "otra lista ${p.name.trim()}: películas y series " +
                    if (failed.isEmpty()) "al día" else "a medias (falló ${failed.joinToString(" y ")})")
            } catch (e: PausedForVideo) {
                catalogTriedAt.remove(p.id)
                android.util.Log.i("FluxSync", "otra lista ${p.name.trim()}: se abrió un video, sigue después")
                return
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) { catalogTriedAt.remove(p.id); throw e }
                android.util.Log.i("FluxSync", "otra lista ${p.name.trim()}: películas y series sin actualizar (${e.javaClass.simpleName})")
            } finally {
                catalogOf = null
            }
        }
    }

    fun refreshEpgNow(playlistId: Long) {
        scope.launch { db.playlists().get(playlistId)?.let { refreshEpg(it) } }
    }

    private suspend fun refreshLists(p: Playlist) {
        if (p.type == PlaylistType.MASTER) { refreshMaster(p); return }
        _sync.value = SyncState(running = true, message = "Actualizando ${p.name}…")
        val gen = System.currentTimeMillis()
        try {
            if (p.type == PlaylistType.XTREAM) {
                val failed = refreshXtream(p, gen)
                if (failed.size < 3) db.playlists().setUpdated(p.id, System.currentTimeMillis())
                _sync.value = when {
                    failed.isEmpty() -> SyncState(message = "Lista actualizada")
                    failed.size == 3 -> SyncState(error = "No se pudo actualizar: el servidor no respondió. Se mantiene la lista guardada.")
                    else -> SyncState(error = "Actualizado, excepto ${failed.joinToString(" y ")} (el servidor no respondió; se mantiene lo guardado).")
                }
            } else if (p.type == PlaylistType.STALKER) {
                refreshStalker(p, gen)
                db.playlists().setUpdated(p.id, System.currentTimeMillis())
                _sync.value = SyncState(message = "Lista actualizada")
            } else {
                refreshM3u(p, gen)
                db.playlists().setUpdated(p.id, System.currentTimeMillis())
                _sync.value = SyncState(message = "Lista actualizada")
            }
        } catch (e: Exception) {
            // La caché anterior se mantiene intacta: solo se borra lo viejo cuando todo salió bien.
            _sync.value = SyncState(error = friendly(e))
        }
    }

    /** Estado de la cuenta Xtream ahora mismo (conexiones en uso, máximo, vencimiento); null si falla. */
    suspend fun accountInfo(p: Playlist): XtreamApi.AuthInfo? = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
        if (p.type == PlaylistType.STALKER) return@withContext try {
            val body = StalkerSessions.get(p).call("type=account_info&action=get_main_info")
            XtreamApi.AuthInfo(error = null, timezone = null, expires = StalkerApi.readExpiry(body)?.let { StalkerApi.expirySeconds(it) })
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
        if (p.type != PlaylistType.XTREAM) return@withContext null
        try {
            Net.get(XtreamApi.authUrl(p), ua(p)).use { r ->
                XtreamApi.readAuth(XtreamApi.reader(r.body!!.byteStream()))
            }.also { if (it.maxConnections > 0) store.setMaxConnections(p.id, it.maxConnections) }
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            null
        }
    }

    /** Reintenta una descarga hasta 3 veces (los paneles IPTV a veces tardan o cortan la conexión). */
    private suspend fun <T> withRetry(what: String, report: Boolean = true, block: suspend () -> T): T {
        var last: Exception? = null
        repeat(3) { attempt ->
            try {
                return block()
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                // credenciales malas: no tiene sentido reintentar
                if (e.message?.startsWith("Acceso denegado") == true) throw e
                last = e
                android.util.Log.i("FluxSync", "$what intento ${attempt + 1}/3 falló: ${e.javaClass.simpleName}: " +
                    (e.message ?: "-").replace(Regex("(username|password)=[^&\\s]+"), "$1=***"))
                if (report) _sync.value = _sync.value.copy(message = "$what: reintentando (${attempt + 2}/3)…")
                kotlinx.coroutines.delay(2_000L * (attempt + 1))
            }
        }
        throw last ?: IllegalStateException("Error desconocido")
    }

    /**
     * Descarga las secciones UNA POR UNA (muchos proveedores cortan si se piden varias a la vez) y
     * cada sección es independiente: si Películas falla, TV en vivo igual se actualiza.
     * Devuelve los nombres de las secciones que fallaron.
     */
    private suspend fun refreshXtream(p: Playlist, gen: Long, liveOnly: Boolean = false, report: Boolean = true): List<String> {
        // zona horaria del servidor (para catch-up); si falla no es grave
        try {
            Net.get(XtreamApi.authUrl(p), ua(p)).use { r ->
                val info = XtreamApi.readAuth(XtreamApi.reader(r.body!!.byteStream()))
                store.setServerTz(p.id, info.timezone)
                store.setMaxConnections(p.id, info.maxConnections)
            }
        } catch (_: Exception) {}

        val sections = listOf(
            listOf(Kind.LIVE, "get_live_categories", "get_live_streams", "TV en vivo"),
            listOf(Kind.MOVIE, "get_vod_categories", "get_vod_streams", "Películas"),
            listOf(Kind.SERIES, "get_series_categories", "get_series", "Series"),
        ).let { if (liveOnly) it.take(1) else it }
        val failed = ArrayList<String>()
        // en segundo plano (otra lista), un video abierto manda
        fun yieldToVideo() { if (!report && !liveOnly && Watching.screens.now) throw PausedForVideo() }
        for ((kind, catAction, streamAction, label) in sections) {
            yieldToVideo()
            try {
                if (report) _sync.value = _sync.value.copy(message = "Cargando $label…")
                val cats = withRetry(label, report) {
                    Net.get(XtreamApi.apiUrl(p, catAction), ua(p)).use { r ->
                        XtreamApi.readCategories(XtreamApi.reader(r.body!!.byteStream()))
                    }
                }
                db.library().insertCategories(cats.mapIndexed { i, c -> Category(p.id, kind, c.id, c.name, i, gen) })
                val saved = db.library().countOfKind(p.id, kind)
                val lent = if (kind == Kind.LIVE) lentIds(p.id) else emptyMap()
                withRetry(label, report) {
                    Net.get(XtreamApi.apiUrl(p, streamAction), ua(p)).use { r ->
                        var n = 0
                        XtreamApi.readStreams(XtreamApi.reader(r.body!!.byteStream()), p.id, kind, gen) { batch ->
                            yieldToVideo()
                            db.library().insertStreams(GuideBorrow.keepLent(batch, lent))
                            n += batch.size
                            if (report) _sync.value = _sync.value.copy(message = "Cargando $label… $n")
                        }
                        if (!report && OtherLists.suspicious(n, saved)) throw java.io.IOException("respuesta vacía")
                    }
                }
                // solo se borra lo viejo de ESTA sección, y solo si llegó completa
                db.withTransaction {
                    db.library().deleteStaleStreams(p.id, kind, gen)
                    db.library().deleteStaleCategories(p.id, kind, gen)
                }
            } catch (e: Exception) {
                if (e is kotlinx.coroutines.CancellationException) throw e
                if (e.message?.startsWith("Acceso denegado") == true) throw e
                failed += label
            }
        }
        return failed
    }

    /** Portal Stalker: categorías y canales en vivo; lo viejo se borra solo si llegó todo. */
    private suspend fun refreshStalker(p: Playlist, gen: Long, report: Boolean = true) {
        val session = StalkerSessions.get(p)
        if (report) _sync.value = _sync.value.copy(message = "Cargando TV en vivo…")
        val genres = withRetry("TV en vivo", report) { StalkerApi.readGenres(session.call("type=itv&action=get_genres")) }
        var channels = withRetry("TV en vivo", report) {
            try {
                val body = session.call("type=itv&action=get_all_channels", 60_000)
                StalkerApi.readChannels(body).also {
                    // diagnóstico: qué mandó el portal cuando no hay canales (sin MAC)
                    if (it.isEmpty()) android.util.Log.i("FluxSync", "portal sin canales: ${body.length} letras: " +
                        body.take(160).replace(Regex("([0-9A-Fa-f]{2}:){5}[0-9A-Fa-f]{2}"), "MAC").replace(Regex("[\\r\\n]+"), " "))
                }
            } catch (e: OutOfMemoryError) {
                // portales enormes en equipos con poca memoria: error claro en vez de cerrar la app
                throw java.io.IOException("La lista del portal es demasiado grande para este equipo")
            }
        }
        var missing = 0
        if (channels.isEmpty()) {
            android.util.Log.i("FluxSync", "portal: ${genres.size} categorías; se piden los canales por páginas")
            val step: (Int, Int) -> Unit = { n, of -> if (report) _sync.value = _sync.value.copy(message = "Cargando TV en vivo… página $n de $of") }
            val all = session.channelsByPages(onProgress = step)
            channels = all.first; missing = all.second
            // hay portales que tampoco dan «todos»: categoría por categoría
            if (channels.isEmpty()) for ((id, _) in genres) {
                val (l, m) = session.channelsByPages(id)
                channels = channels + l; missing += m
            }
            channels = channels.distinctBy { it.id }
            android.util.Log.i("FluxSync", "portal: ${channels.size} canales por páginas, $missing páginas sin llegar")
        }
        if (channels.isEmpty()) throw java.io.IOException("El portal acepta la cuenta, pero no entrega canales")
        val (cats, streams) = StalkerApi.toLibrary(p.id, gen, genres, channels)
        db.library().insertCategories(cats)
        val lent = lentIds(p.id)
        streams.chunked(500).forEachIndexed { i, batch ->
            db.library().insertStreams(GuideBorrow.keepLent(batch, lent))
            if (report) _sync.value = _sync.value.copy(message = "Cargando TV en vivo… ${minOf((i + 1) * 500, streams.size)}")
        }
        // si faltaron páginas no se borra lo de antes: esos canales siguen existiendo
        if (missing == 0) db.withTransaction {
            db.library().deleteStaleStreams(p.id, Kind.LIVE, gen)
            db.library().deleteStaleCategories(p.id, Kind.LIVE, gen)
        }
        android.util.Log.i("FluxSync", "${p.name}: portal con ${cats.size} categorías y ${streams.size} canales")
        // películas y series: si fallan, los canales ya están
        if (report) _sync.value = _sync.value.copy(message = "Cargando películas y series…")
        try { portalVod.refresh(p, gen) } catch (e: java.io.IOException) { android.util.Log.i("FluxSync", "portal: películas y series no llegaron (${e.message})") }
    }

    /** Dirección lista para usar: las stalker:// se piden al portal (bloqueante; solo fuera del hilo principal). */
    fun realUrl(url: String): String = StalkerLinks.resolve(url)

    /** Los canales a los que se les puso un id de guía prestado (GuideBorrow) */
    private suspend fun lentIds(pid: Long): Map<String, String> = db.library().lentIds(pid).associate { it.streamId to it.name }

    private suspend fun refreshM3u(p: Playlist, gen: Long, report: Boolean = true) {
        var n = 0
        val lent = lentIds(p.id)
        val result = Net.get(p.url, ua(p)).use { r ->
            M3uParser.parse(Net.maybeGunzip(r.body!!.byteStream()), p.id, gen) { batch ->
                db.library().insertStreams(GuideBorrow.keepLent(batch, lent))
                n += batch.size
                if (report) _sync.value = _sync.value.copy(message = "Cargando… $n canales")
            }
        }
        if (result.total == 0) throw IllegalStateException("La lista está vacía o no es M3U válida")
        db.withTransaction {
            result.categories.forEach { (kind, list) ->
                db.library().insertCategories(list.mapIndexed { i, (id, name) -> Category(p.id, kind, id, name, i, gen) })
            }
            listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES, Kind.EPISODE).forEach { kind ->
                db.library().deleteStaleStreams(p.id, kind, gen)
                db.library().deleteStaleCategories(p.id, kind, gen)
            }
        }
        result.epgUrl?.let { db.playlists().setEpgUrlIfEmpty(p.id, it) }
    }

    /**
     * Canales sin guía (de cualquier lista) toman la del mismo canal en otra lista (GuideBorrow).
     * Se corre al terminar cada guía: la que llegó puede prestarle a las otras y al revés.
     */
    private val borrowLock = kotlinx.coroutines.sync.Mutex()
    @Volatile private var borrowWait: Job? = null
    @Volatile private var lentAt = 0L

    /**
     * Al abrir la app se actualizan varias guías seguidas: el préstamo espera a que terminen y corre
     * una sola vez (antes corría tras cada lista y dejaba la CPU alta un par de minutos).
     * Se cancela solo la espera; una copia ya empezada sigue en su propio job.
     */
    private fun scheduleBorrow() {
        borrowWait?.cancel()
        borrowWait = scope.launch {
            kotlinx.coroutines.delay(45_000)
            scope.launch { borrowGuides() }
        }
    }

    // una a la vez: dos guías que terminan juntas copiaban dos veces lo mismo (programas repetidos)
    private suspend fun borrowGuides(): Unit = borrowLock.withLock {
        try {
            lentAt = System.currentTimeMillis()
            val lists = db.playlists().observeAll().first().filter { it.type != PlaylistType.MASTER }
            if (lists.isEmpty()) return
            val streams = lists.associate { it.id to db.library().listAllOfKind(it.id, Kind.LIVE) }
            val have = lists.associate { it.id to db.epg().channelsWithPrograms(it.id, System.currentTimeMillis(), System.currentTimeMillis() + 6 * 3_600_000L).toHashSet() }
            val from = System.currentTimeMillis() - 6 * 3_600_000L
            for (p in lists) {
                // primero otra versión del canal en la misma lista, después las otras listas
                val sources = (listOf(p) + lists.filter { it.id != p.id }).map { Triple(it.id, streams.getValue(it.id), have.getValue(it.id)) }
                val ids = GuideBorrow.missingIds(streams.getValue(p.id), sources)
                val plan = GuideBorrow.plan(streams.getValue(p.id), have.getValue(p.id), sources) +
                    ids.values.distinct().associateBy { GuideBorrow.lentId(it) }.filterKeys { it !in have.getValue(p.id) }
                android.util.Log.i("FluxEpg", "${p.name}: ${streams.getValue(p.id).count { it.epgId.isNullOrBlank() }} canales no traen id de guía; ${ids.size} la toman de otro")
                ids.entries.chunked(400).forEach { part ->
                    db.withTransaction { part.forEach { (id, src) -> db.library().setEpgId(p.id, id, GuideBorrow.lentId(src)) } }
                }
                if (plan.isEmpty()) {
                    continue
                }
                val gen = System.currentTimeMillis()
                // copiar y recién ahí borrar lo anterior de ese canal (si no, quedaba repetido)
                plan.entries.chunked(20).forEach { part ->
                    db.withTransaction {
                        for ((dstEpg, src) in part) {
                            db.epg().copyChannel(p.id, dstEpg, src.first, src.second, gen, from)
                            db.epg().deleteChannel(p.id, dstEpg, gen)
                        }
                    }
                }
                android.util.Log.i("FluxEpg", "${p.name}: ${plan.size} canales sin guía usan la de otra lista (${db.epg().count(p.id)} programas)")
            }
            fillFromWeb(lists)
        } catch (e: Exception) {
            if (e is kotlinx.coroutines.CancellationException) throw e
            android.util.Log.i("FluxEpg", "guía prestada falló: ${e.javaClass.simpleName} ${e.message?.take(100)}")
        }
    }

    @Volatile private var webAt = 0L

    /**
     * Los canales que siguen sin guía después del préstamo la toman de la guía pública de su país (WebGuide). Se baja solo
     * el archivo de los países que hacen falta, a lo más cada 5 h, y nada si está apagado en Ajustes → Guía.
     */
    private suspend fun fillFromWeb(lists: List<Playlist>) {
        val now = System.currentTimeMillis()
        if (!prefs.current.webGuide || now - webAt < 5 * 3_600_000L) return
        // qué canal de qué lista espera cada nombre: (nombre, país) -> (lista, id de guía)
        val waiting = HashMap<Pair<String, String>, HashSet<Pair<Long, String>>>()
        val noId = HashMap<Pair<String, String>, ArrayList<Pair<Long, String>>>()
        val example = HashMap<Pair<String, String>, String>(); val sample = ArrayList<String>()
        for (p in lists) {
            val have = db.epg().channelsWithPrograms(p.id, now, now + 6 * 3_600_000L).toHashSet()
            val cats = db.library().categoriesOf(p.id, Kind.LIVE).associate { it.categoryId to it.name }
            for (s in db.library().listAllOfKind(p.id, Kind.LIVE)) {
                if (s.epgId in have) continue
                val w = WebGuide.wanted(s.name, cats[s.categoryId].orEmpty()) ?: continue
                example.putIfAbsent(w, s.name)
                if (s.epgId.isNullOrBlank()) noId.getOrPut(w) { ArrayList() } += p.id to s.streamId
                else waiting.getOrPut(w) { HashSet() } += p.id to s.epgId
            }
        }
        val need = waiting.keys + noId.keys
        var channels = 0; var programs = 0
        val filled = HashMap<Long, Int>()
        for (c in WebGuide.COUNTRIES) {
            if (need.none { it.second == c }) continue
            val byKey = try {
                Net.get(WebGuide.url(c), Settings.DEFAULT_UA).use { r ->
                    XmltvParser.parseByName(Net.maybeGunzip(r.body!!.byteStream()), now - 3 * 3_600_000L, now + 36 * 3_600_000L) { name ->
                        WebGuide.channel(name, c)?.takeIf { it in need }?.let { "${it.second}|${it.first}" }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.i("FluxEpg", "guía de internet $c falló: ${e.javaClass.simpleName} ${e.message?.take(80)}")
                continue
            }
            val gen = System.currentTimeMillis()
            byKey.entries.chunked(10).forEach { part ->
                db.withTransaction {
                    for ((k, list) in part) {
                        val w = k.substringAfter('|') to k.substringBefore('|')
                        val dst = HashSet(waiting.remove(w).orEmpty())
                        noId.remove(w)?.forEach { (pid, sid) -> db.library().setEpgId(pid, sid, WebGuide.lentId(w)); dst += pid to WebGuide.lentId(w) }
                        for ((pid, epg) in dst) {
                            db.epg().insertPrograms(list.map { it.copy(playlistId = pid, channelEpgId = epg, gen = gen) })
                            db.epg().deleteChannel(pid, epg, gen)
                            filled.merge(pid, 1, Int::plus); programs += list.size
                        }
                        channels++; if (sample.size < 200) sample += "${example[w]}=${w.first}/${w.second}"
                    }
                }
            }
            webAt = now
        }
        android.util.Log.i("FluxEpg", "guía de internet: $channels canales distintos, $programs programas; por lista: " +
            lists.filter { it.id in filled }.joinToString { "${it.name.trim()} ${filled[it.id]}" })
        sample.chunked(40).forEach { android.util.Log.i("FluxEpg", "guía de internet, cruces: " + it.joinToString("  ·  ")) }
    }

    private suspend fun refreshEpg(p: Playlist) {
        if (epgJob?.isActive == true) return
        if (p.type == PlaylistType.MASTER) { refreshMasterEpg(p); return }
        val url = p.epgUrl.ifBlank { if (p.type == PlaylistType.XTREAM) XtreamApi.xmltvUrl(p) else "" }
        if (url.isBlank()) return
        _sync.value = _sync.value.copy(epgRunning = true)
        val gen = System.currentTimeMillis()
        try {
            val ids = db.library().epgIds(p.id).toHashSet()
            android.util.Log.i("FluxEpg", "${p.name}: descargando guía de ${runCatching { java.net.URI(url).host }.getOrNull()} para ${ids.size} canales con id de guía")
            if (ids.isEmpty()) return
            val now = System.currentTimeMillis()
            Net.get(url, ua(p)).use { r ->
                XmltvParser.parse(
                    Net.maybeGunzip(r.body!!.byteStream()), p.id, gen, ids,
                    fromMs = now - 24 * 3_600_000L, toMs = now + 48 * 3_600_000L,
                    shiftMs = store.epgShiftMin(p.id) * 60_000L,
                ) { batch -> db.epg().insertPrograms(batch) }
            }
            db.epg().deleteReplaced(p.id, gen, now)
            db.playlists().setEpgUpdated(p.id, System.currentTimeMillis())
            android.util.Log.i("FluxEpg", "${p.name}: guía lista, ${db.epg().count(p.id)} programas")
            scheduleBorrow()
        } catch (e: Exception) {
            android.util.Log.i("FluxEpg", "${p.name}: la guía falló: ${e.javaClass.simpleName} ${e.message?.take(120)}")
            _sync.value = _sync.value.copy(error = "Guía (EPG): ${friendly(e)}")
        } finally {
            _sync.value = _sync.value.copy(epgRunning = false)
        }
    }

    fun clearMessage() { _sync.value = _sync.value.copy(message = "", error = null) }

    // ------------------------------------------------------------------ series

    suspend fun seriesInfo(p0: Playlist, seriesId0: String): XtreamApi.SeriesInfo = withContext(Dispatchers.IO) {
        val p = resolvePlaylist(p0, seriesId0)
        val seriesId = if (p0.type == PlaylistType.MASTER) splitMasterId(seriesId0)?.second ?: seriesId0 else seriesId0
        val key = "${p.id}:$seriesId"
        // serie armada desde una lista M3U: los episodios están guardados en la tele
        if (seriesId.startsWith("m3us:")) return@withContext seriesCache.get(key) ?: m3uSeries(p0.id, seriesId0).also { seriesCache.put(key, it) }
        if (p.type == PlaylistType.STALKER) return@withContext seriesCache.get(key)
            ?: XtreamApi.SeriesInfo(plot = null, cover = null, seasons = StalkerSessions.get(p).seasons(p.id, seriesId)).also { if (it.seasons.isNotEmpty()) seriesCache.put(key, it) }
        seriesCache.get(key) ?: Net.get(XtreamApi.apiUrl(p, "get_series_info", "&series_id=$seriesId"), ua(p)).use { r ->
            XtreamApi.readSeriesInfo(XtreamApi.reader(r.body!!.byteStream()))
        }.also { seriesCache.put(key, it) }
    }

    private suspend fun m3uSeries(pid: Long, seriesId: String): XtreamApi.SeriesInfo {
        val eps = db.library().episodesOf(pid, seriesId)
        val seasons = eps.map { e ->
            val (season, number) = e.ext.orEmpty().split(':').let { (it.getOrNull(0)?.toIntOrNull() ?: 1) to (it.getOrNull(1)?.toIntOrNull() ?: 0) }
            // id = el enlace del episodio (ver episodeUrl)
            XtreamApi.Episode(e.url ?: e.streamId, season, number, e.name, null, null, null, null)
        }.groupBy { it.season }.toSortedMap().mapValues { (_, l) -> l.sortedBy { it.number } }
        return XtreamApi.SeriesInfo(plot = null, cover = eps.firstOrNull()?.logo, seasons = seasons)
    }

    /**
     * Ficha completa de una película o serie según el panel Xtream (reparto, director, duración,
     * género, fondo…). No necesita clave de TMDB. Devuelve null en listas M3U o si el panel falla.
     */
    suspend fun vodInfo(p0: Playlist, s: Stream): XtreamApi.VodInfo? = withContext(Dispatchers.IO) {
        try {
            val p = resolvePlaylist(p0, s.streamId)
            if (p.type != PlaylistType.XTREAM) return@withContext null
            val id = if (p0.type == PlaylistType.MASTER) splitMasterId(s.streamId)?.second ?: s.streamId else s.streamId
            val key = "${p.id}:${s.kind}:$id"
            vodCache[key] ?: (
                if (s.kind == Kind.SERIES) seriesInfo(p0, s.streamId).details
                else Net.get(XtreamApi.apiUrl(p, "get_vod_info", "&vod_id=$id"), ua(p)).use { r ->
                    XtreamApi.readVodInfo(XtreamApi.reader(r.body!!.byteStream()))
                }
            )?.also { vodCache[key] = it }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { null }
    }

    /**
     * Tamaño real del video de una película (o del primer episodio de una serie), leído del comienzo
     * del archivo: el panel no lo informa. null en listas M3U o si no se pudo leer.
     */
    suspend fun videoSize(p0: Playlist, s: Stream): Pair<Int, Int>? = withContext(Dispatchers.IO) {
        try {
            val p = resolvePlaylist(p0, s.streamId)
            // en un portal habría que pedir un enlace por cada título solo para esto
            if (p.type == PlaylistType.STALKER) return@withContext null
            // listas M3U: cada película trae su enlace directo (no hay panel al que preguntar)
            if (p.type != PlaylistType.XTREAM) {
                val url = when (s.kind) {
                    Kind.MOVIE -> s.url
                    Kind.SERIES -> db.library().episodesOf(p0.id, s.streamId).firstOrNull()?.url   // serie M3U: su 1er episodio
                    else -> null
                }
                return@withContext url?.let { VideoProbe.size(it, ua(p)) }
            }
            val id = if (p0.type == PlaylistType.MASTER) splitMasterId(s.streamId)?.second ?: s.streamId else s.streamId
            val url = if (s.kind == Kind.SERIES) {
                val ep = seriesInfo(p0, s.streamId).seasons.values.firstOrNull()?.firstOrNull() ?: return@withContext null
                XtreamApi.episodeUrl(p, ep.id, ep.ext)
            } else XtreamApi.movieUrl(p, id, s.ext)
            VideoProbe.size(url, ua(p))
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { null }
    }

    // ------------------------------------------------------------------ favoritos

    suspend fun toggleFavorite(s: Stream): Boolean = withContext(Dispatchers.IO) {
        val lib = db.library()
        val prof = store.activeProfile
        if (lib.isFavorite(s.playlistId, s.kind, s.streamId, prof) > 0) {
            lib.removeFavorite(s.playlistId, s.kind, s.streamId, prof); false
        } else {
            lib.addFavorite(Favorite(s.playlistId, s.kind, s.streamId, System.currentTimeMillis(), prof)); true
        }
    }

    // ------------------------------------------------------------------ URLs

    fun playUrl(p0: Playlist, s0: Stream, liveFormat: String = prefs.current.liveFormat): String {
        val (p, s) = resolve(p0, s0)
        return s.url ?: when (s.kind) {
            Kind.LIVE -> XtreamApi.liveUrl(p, s.streamId, liveFormat)
            else -> XtreamApi.movieUrl(p, s.streamId, s.ext)
        }
    }

    /** ¿Se puede ver este programa pasado en repetición? */
    fun canCatchup(p0: Playlist?, s: Stream, prog: Program, now: Long = System.currentTimeMillis()): Boolean =
        p0?.let { resolvePlaylist(it, s.streamId) }?.type == PlaylistType.XTREAM && s.archiveDays > 0 && prog.start < now &&
            prog.start > now - s.archiveDays * 86_400_000L

    fun catchupUrls(p0: Playlist, s0: Stream, prog: Program): Pair<String, String> {
        val (p, s) = resolve(p0, s0)
        val now = System.currentTimeMillis()
        val dur = (((minOf(prog.stop, now) - prog.start) / 60_000L).toInt() + 2).coerceAtLeast(5)
        return XtreamApi.timeshiftUrls(p, s.streamId, prog.start, dur, store.serverTz(p.id))
    }

    fun userAgentFor(p: Playlist, s: Stream?): String =
        s?.userAgent?.ifBlank { null } ?: ua(if (s != null) resolvePlaylist(p, s.streamId) else p)

    companion object {
        fun friendly(e: Throwable): String = when (e) {
            is java.net.UnknownHostException -> "No se encontró el servidor. Revisa la URL o tu internet."
            is java.net.SocketTimeoutException -> "El servidor tardó demasiado en responder."
            is java.net.ConnectException -> "No se pudo conectar al servidor."
            is javax.net.ssl.SSLException -> "Error de seguridad (SSL). Prueba con http://"
            is IllegalArgumentException -> "URL inválida"
            else -> e.message ?: e.javaClass.simpleName
        }
    }
}
