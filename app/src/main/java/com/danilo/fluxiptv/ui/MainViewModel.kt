package com.danilo.fluxiptv.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.danilo.fluxiptv.FluxApp
import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.VirtualCat
import com.danilo.fluxiptv.data.XtreamApi
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Section(val label: String, val short: String) {
    HOME("Inicio", "Inicio"), LIVE("TV en vivo", "En vivo"), AGENDA("Agenda deportiva", "Agenda"), GUIDE("Guía", "Guía"), MOVIES("Películas", "Cine"), SERIES("Series", "Series"),
    FAVORITES("Favoritos", "Favs"), SEARCH("Buscar", "Buscar"), SETTINGS("Ajustes", "Ajustes")
}

sealed interface SeriesUi {
    data object Loading : SeriesUi
    data class Error(val msg: String) : SeriesUi
    data class Ready(val info: XtreamApi.SeriesInfo) : SeriesUi
}

@OptIn(ExperimentalCoroutinesApi::class, FlowPreview::class)
class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val fa = application as FluxApp
    val repo = fa.repo
    val prefs = fa.prefs
    val store = fa.userStore
    val settings = prefs.state
    val sync = repo.sync

    /** null = cargando desde la BD */
    val playlists: StateFlow<List<Playlist>?> = repo.playlists.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    val active: StateFlow<Playlist?> = combine(playlists, settings) { list, s ->
        list?.firstOrNull { it.id == s.activePlaylistId } ?: list?.firstOrNull()
    }.stateIn(viewModelScope, SharingStarted.Eagerly, null)

    /** Navegación simple */
    val section = MutableStateFlow(Section.HOME)

    /** Estado por sección (vivo / películas / series) */
    inner class Browse(val kind: String) {
        val selected = MutableStateFlow(VirtualCat.ALL)

        /** Todas las categorías tal como vienen del servidor (para el editor) */
        val rawCategories: StateFlow<List<Category>> = active.flatMapLatest { p ->
            if (p == null) flowOf(emptyList()) else repo.library.observeCategories(p.id, kind)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        /** Categorías visibles, en el orden elegido por el usuario (las bloqueadas llevan 🔒) */
        val categories: StateFlow<List<Category>> = combine(rawCategories, active, store.changes) { cats, p, _ ->
            if (p == null) cats else {
                val blocked = store.blocked(p.id, kind)
                store.arrange(p.id, kind, cats).map { c -> if (c.categoryId in blocked) c.copy(name = "🔒 " + c.name) else c }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        private var focusJob: Job? = null

        /**
         * Para el foco con control remoto: cambia la lista recién cuando el usuario se detiene
         * en una categoría (no en cada una que pasa) y nunca abre las bloqueadas.
         */
        fun selectIfOpen(categoryId: String) {
            focusJob?.cancel()
            focusJob = viewModelScope.launch {
                delay(280)
                val p = active.value
                if (p == null || categoryId !in store.blocked(p.id, kind)) selected.value = categoryId
            }
        }

        /** Elegir categoría; si está bloqueada pide el PIN primero */
        fun select(categoryId: String) {
            val p = active.value
            if (p != null && categoryId in store.blocked(p.id, kind)) {
                pinPrompt.value = PinPrompt(PinMode.VERIFY) { selected.value = categoryId }
            } else selected.value = categoryId
        }

        val streams: StateFlow<List<Stream>?> = combine(active, selected, store.changes) { p, c, _ -> p to c }
            .flatMapLatest { (p, cat) ->
                when {
                    p == null -> flowOf(emptyList())
                    cat == VirtualCat.ALL -> {
                        val hidden = store.hidden(p.id, kind) + store.blocked(p.id, kind)
                        repo.library.observeAllOfKind(p.id, kind).map { l ->
                            if (hidden.isEmpty()) l else l.filter { it.categoryId !in hidden }
                        }
                    }
                    cat == VirtualCat.FAV -> repo.library.observeFavorites(p.id, kind, store.activeProfile)
                        .map { store.arrangeFavorites(p.id, it) }
                    cat == VirtualCat.RECENT -> recentFlow(p.id, kind)
                    else -> repo.library.observeByCategory(p.id, kind, cat)
                }.map { l -> if (cat == VirtualCat.FAV || p == null) l else store.decorate(p.id, l) }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

        val favorites: StateFlow<List<Stream>> = combine(active, store.profileFlow, store.changes) { p, prof, _ -> p to prof }.flatMapLatest { (p, prof) ->
            if (p == null) flowOf(emptyList())
            else repo.library.observeFavorites(p.id, kind, prof).map { store.arrangeFavorites(p.id, it) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        val favIds: StateFlow<Set<String>> = combine(active, store.profileFlow) { p, prof -> p to prof }.flatMapLatest { (p, prof) ->
            if (p == null) flowOf(emptyList()) else repo.library.observeFavoriteIds(p.id, kind, prof)
        }.map { it.toHashSet() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    }

    /** Canales recientes en el orden en que se vieron */
    private fun recentFlow(pid: Long, kind: String): kotlinx.coroutines.flow.Flow<List<Stream>> {
        val ids = store.recents(pid)
        if (ids.isEmpty()) return flowOf(emptyList())
        return repo.library.observeByIds(pid, kind, ids).map { l ->
            val m = l.associateBy { it.streamId }
            ids.mapNotNull { m[it] }
        }
    }

    val recentLive: StateFlow<List<Stream>> = combine(active, store.changes) { p, _ -> p }
        .flatMapLatest { p -> if (p == null) flowOf(emptyList()) else recentFlow(p.id, Kind.LIVE) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ------------------------------------------------------------------ Inicio
    /** Elemento de "Continuar viendo" */
    data class ContinueItem(val progress: com.danilo.fluxiptv.data.WatchProgress, val info: com.danilo.fluxiptv.data.UserStore.ResumeInfo)

    val continueWatching: StateFlow<List<ContinueItem>> = combine(active, store.profileFlow) { p, _ -> p }.flatMapLatest { p ->
        if (p == null) flowOf(emptyList()) else repo.progress.observeRecent(p.id).map { list ->
            list.mapNotNull { wp ->
                if (store.unscoped(wp.key) == null) return@mapNotNull null   // es de otro perfil
                val info = store.resume(p.id, wp.key) ?: return@mapNotNull null
                // ocultar lo que ya está casi terminado
                if (wp.durationMs > 0 && wp.positionMs > wp.durationMs * 0.95) null else ContinueItem(wp, info)
            }
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Canales de deportes que están transmitiendo algo ahora (según la guía) */
    val sportsNow = MutableStateFlow<List<Pair<Stream, Program>>>(emptyList())
    private val sportsRx = Regex("(?i)(deport|sport|f[uú]tbol|futbol|espn|tnt|fox ?sports|dsports|directv sports|gol|tyc|win sports|liga|bein|dazn|eurosport|nba|nfl|f1|ufc)")

    private suspend fun loadSportsNow() {
        val p = active.value ?: return
        val now = nowPlaying.value
        if (now.isEmpty()) { sportsNow.value = emptyList(); return }
        val blocked = store.blocked(p.id, Kind.LIVE) + store.hidden(p.id, Kind.LIVE)
        val cats = repo.library.categoriesOf(p.id, Kind.LIVE).filter { sportsRx.containsMatchIn(it.name) && it.categoryId !in blocked }
        val out = ArrayList<Pair<Stream, Program>>()
        val seenEpg = HashSet<String>()
        for (c in cats) {
            for (s in repo.library.listByCategory(p.id, Kind.LIVE, c.categoryId)) {
                val epg = s.epgId ?: continue
                val prog = now[epg] ?: continue
                if (!seenEpg.add(epg)) continue
                out += s to prog
                if (out.size >= 30) break
            }
            if (out.size >= 30) break
        }
        sportsNow.value = out
    }

    // ------------------------------------------------------------------ agenda deportiva
    /** 0 = hoy, 1 = mañana */
    suspend fun agenda(dayOffset: Int): List<com.danilo.fluxiptv.data.AgendaItem> {
        val p = active.value ?: return emptyList()
        val cal = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            add(java.util.Calendar.DAY_OF_YEAR, dayOffset)
        }
        val dayStart = cal.timeInMillis
        val dayEnd = dayStart + 86_400_000L
        // hoy: desde lo que está en curso; mañana: el día completo
        val from = if (dayOffset == 0) System.currentTimeMillis() else dayStart
        val names = repo.library.categoriesOf(p.id, Kind.LIVE).associate { it.categoryId to it.name }
        val streams = repo.library.listAllOfKind(p.id, Kind.LIVE)
        // "A - B" solo se busca en la guía de los canales de deportes
        val sportsEpg = streams.filter { s ->
            s.epgId != null && (com.danilo.fluxiptv.data.Agenda.isSportsChannel(s.name) ||
                com.danilo.fluxiptv.data.Agenda.isSportsChannel(names[s.categoryId].orEmpty()))
        }.mapNotNull { it.epgId }.distinct()
        val hits = (repo.epg.sportsCandidates(p.id, from, dayEnd) +
            sportsEpg.chunked(500).flatMap { repo.epg.dashCandidates(p.id, it, from, dayEnd) })
            .distinctBy { it.program.id }
            .filter { it.program.start >= dayStart || dayOffset == 0 }
        val blocked = store.blocked(p.id, Kind.LIVE) + store.hidden(p.id, Kind.LIVE)
        // armar la agenda son varias pasadas con expresiones regulares: fuera del hilo de la pantalla
        return kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            // canales-evento: el partido y la hora vienen en el nombre del canal (no tienen guía)
            val events = com.danilo.fluxiptv.data.Agenda.events(streams, from, dayStart, dayEnd)
            com.danilo.fluxiptv.data.Agenda.build(hits + events, names, blocked)
        }
    }

    // ------------------------------------------------------------------ fichas TMDB / detalle de película
    val movieOpen = MutableStateFlow<Stream?>(null)
    val recordingsOpen = MutableStateFlow(false)
    fun openMovie(s: Stream) { movieOpen.value = s }
    fun closeMovie() { movieOpen.value = null }

    suspend fun meta(name: String, series: Boolean): com.danilo.fluxiptv.data.Tmdb.Meta? =
        com.danilo.fluxiptv.data.Tmdb.lookup(getApplication(), settings.value.tmdbKey, name, series)

    // ------------------------------------------------------------------ actualizaciones
    val update = MutableStateFlow<com.danilo.fluxiptv.data.Updater.Info?>(null)
    val updateMsg = MutableStateFlow<String?>(null)

    /** [manual] = el usuario tocó "Buscar actualización" (muestra "ya está al día") */
    fun checkUpdates(manual: Boolean) {
        val url = settings.value.updateUrl
        if (url.isBlank()) { if (manual) updateMsg.value = "Primero escribe la URL de actualizaciones"; return }
        val sp = getApplication<android.app.Application>().getSharedPreferences("flux", android.content.Context.MODE_PRIVATE)
        if (!manual && System.currentTimeMillis() - sp.getLong("lastUpdCheck", 0) < 12 * 3_600_000L) return
        viewModelScope.launch {
            try {
                val info = com.danilo.fluxiptv.data.Updater.check(getApplication(), url)
                sp.edit().putLong("lastUpdCheck", System.currentTimeMillis()).apply()
                if (info != null) update.value = info
                else if (manual) updateMsg.value = "Ya tienes la última versión"
            } catch (e: Exception) {
                if (manual) updateMsg.value = com.danilo.fluxiptv.data.Repository.friendly(e)
            }
        }
    }

    // ------------------------------------------------------------------ control parental
    val pinPrompt = MutableStateFlow<PinPrompt?>(null)

    /**
     * Cambia de perfil. Salir de un perfil infantil pide el PIN (si existe).
     */
    fun switchProfile(p: com.danilo.fluxiptv.data.UserStore.Profile, done: () -> Unit) {
        val apply = {
            store.setActiveProfile(p.id)
            listOf(live, movies, series).forEach { it.selected.value = VirtualCat.ALL }
            done()
        }
        if (store.isKids() && !p.kids && p.id != store.activeProfile && store.hasPin()) {
            pinPrompt.value = PinPrompt(PinMode.VERIFY) { apply() }
        } else apply()
    }

    /** Vuelve a bloquear y saca al usuario de categorías bloqueadas */
    fun lockNow() {
        store.lockNow()
        listOf(live, movies, series).forEach { it.selected.value = VirtualCat.ALL }
    }

    /** Pide PIN (o lo crea si no existe) antes de [action] */
    fun requirePin(action: () -> Unit) {
        pinPrompt.value = PinPrompt(if (store.hasPin()) PinMode.VERIFY else PinMode.CREATE, action)
    }

    /** Canales más vistos por tiempo (por perfil) */
    val mostWatched: StateFlow<List<Stream>> = combine(active, store.changes) { p, _ -> p }
        .flatMapLatest { p ->
            if (p == null) flowOf(emptyList()) else {
                val ids = store.mostWatched(p.id)
                if (ids.isEmpty()) flowOf(emptyList())
                else repo.library.observeByIds(p.id, Kind.LIVE, ids).map { l -> val m = l.associateBy { it.streamId }; ids.mapNotNull { m[it] } }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val live = Browse(Kind.LIVE)
    val movies = Browse(Kind.MOVIE)
    val series = Browse(Kind.SERIES)

    val progressKeys: StateFlow<Set<String>> = combine(active, store.profileFlow) { p, _ -> p }.flatMapLatest { p ->
        if (p == null) flowOf(emptyList()) else repo.progress.observeKeys(p.id)
    }.map { keys -> keys.mapNotNull { store.unscoped(it) }.toHashSet() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    // ------------------------------------------------------------------ EPG
    val nowPlaying = MutableStateFlow<Map<String, Program>>(emptyMap())
    /** Partidos de hoy y mañana de los equipos favoritos */
    val teamMatches = MutableStateFlow<List<com.danilo.fluxiptv.data.AgendaItem>>(emptyList())
    val focusedChannel = MutableStateFlow<Stream?>(null)
    val focusedSchedule: StateFlow<List<Program>> = focusedChannel
        .debounce(350)
        .mapLatest { s ->
            val p = active.value
            val epg = s?.epgId
            if (epg == null || p == null) emptyList()
            else repo.epg.upcoming(p.id, epg, System.currentTimeMillis(), 12)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private var tickJob: Job? = null

    // ------------------------------------------------------------------ guía en cuadrícula
    private val guideMem = java.util.concurrent.ConcurrentHashMap<String, List<Program>>()

    fun guideCached(epg: String?): List<Program>? = epg?.let { guideMem[it] }

    suspend fun guidePrograms(epg: String?): List<Program> {
        if (epg == null) return emptyList()
        guideMem[epg]?.let { return it }
        val p = active.value ?: return emptyList()
        val list = repo.epg.upcoming(p.id, epg, floor30(System.currentTimeMillis()) - 6 * 3_600_000L, 60)
        guideMem[epg] = list
        return list
    }

    // ------------------------------------------------------------------ búsqueda
    val query = MutableStateFlow("")
    /** Se incrementa para pedir búsqueda por voz (botón buscar del control remoto) */
    val voiceRequest = MutableStateFlow(0)
    val results: StateFlow<List<Stream>> = combine(query.debounce(300), active, store.changes) { q, p, _ -> q.trim() to p }
        .mapLatest { (q, p) ->
            if (q.length < 2 || p == null) emptyList()
            else {
                val hide = listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES).associateWith { k -> store.blocked(p.id, k) }
                repo.library.search(p.id, q).filter { it.categoryId !in (hide[it.kind] ?: emptySet()) }
            }
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Búsqueda en la guía de programación */
    val guideResults: StateFlow<List<com.danilo.fluxiptv.data.ProgramHit>> =
        combine(query.debounce(350), active) { q, p -> q.trim() to p }
            .distinctUntilChanged()
            .mapLatest { (q, p) ->
                if (q.length < 2 || p == null) emptyList()
                else {
                    val blocked = store.blocked(p.id, Kind.LIVE)
                    repo.epg.search(p.id, q, System.currentTimeMillis() - 6 * 3_600_000L)
                        .filter { it.sCategoryId !in blocked }
                }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ------------------------------------------------------------------ series
    val seriesOpen = MutableStateFlow<Stream?>(null)
    val seriesUi = MutableStateFlow<SeriesUi>(SeriesUi.Loading)

    init {
        val fa0 = fa
        viewModelScope.launch {
            // reinstalación: si no hay listas pero sí copia de seguridad, se restaura sola
            com.danilo.fluxiptv.data.AutoBackup.restoreIfEmpty(fa0)
        }
        viewModelScope.launch {
            combine(playlists, store.changes, live.favorites, movies.favorites, settings) { _, _, _, _, _ -> Unit }
                .debounce(8000)
                .collect { com.danilo.fluxiptv.data.AutoBackup.save(fa0) }
        }
        viewModelScope.launch {
            active.filterNotNull().map { it.id }.distinctUntilChanged().collect { id ->
                listOf(live, movies, series).forEach { it.selected.value = VirtualCat.ALL }
                guideMem.clear()
                repo.refreshIfNeeded(id)
                startTicker()
            }
        }
        // Favoritos en vivo -> fila en la pantalla de inicio de Android TV
        viewModelScope.launch {
            combine(active, live.favorites) { p, f -> p to f }
                .debounce(1500)
                .collect { (p, favs) -> if (p != null) com.danilo.fluxiptv.data.TvHome.sync(getApplication(), p.id, favs) }
        }
        // Al terminar de bajar la guía, refresca "ahora en emisión"
        viewModelScope.launch {
            sync.map { it.epgRunning }.distinctUntilChanged().collect { running ->
                if (!running) { guideMem.clear(); loadNowPlaying(); refreshTeam() }
            }
        }
        // Mi equipo: al cambiar el equipo o la lista, se buscan sus partidos
        viewModelScope.launch {
            combine(settings.map { it.myTeams }.distinctUntilChanged(), active.map { it?.id }.distinctUntilChanged()) { _, _ -> Unit }
                .collect { refreshTeam() }
        }
    }

    // ------------------------------------------------------------------ mi equipo


    private fun norm(t: String): String = java.text.Normalizer.normalize(t.lowercase(), java.text.Normalizer.Form.NFD)
        .replace(Regex("[^a-z0-9]"), "")

    fun myTeamList(): List<String> = settings.value.myTeams.split(',').map { norm(it) }.filter { it.length >= 3 }

    fun isMyTeam(title: String, teams: List<String> = myTeamList()): Boolean {
        if (teams.isEmpty()) return false
        val n = norm(title)
        return teams.any { n.contains(it) }
    }

    private fun refreshTeam() {
        viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            val teams = myTeamList()
            val p = active.value
            if (teams.isEmpty() || p == null) { teamMatches.value = emptyList(); return@launch }
            val now = System.currentTimeMillis()
            val list = try { agenda(0) + agenda(1) } catch (_: Exception) { emptyList() }
            val mine = list.filter { it.isMatch && it.stop > now && isMyTeam(it.title, teams) }.distinctBy { it.title + it.start }
            teamMatches.value = mine
            // avisos automáticos 10 min antes (una sola vez por partido: si lo borras no vuelve a aparecer)
            val ctx = getApplication<android.app.Application>()
            val sp = ctx.getSharedPreferences("team", android.content.Context.MODE_PRIVATE)
            val done = sp.getStringSet("done", emptySet()).orEmpty().toMutableSet()
            var changed = false
            mine.filter { it.start > now + 60_000 }.forEach { m ->
                val h = m.channels.first()
                val r = com.danilo.fluxiptv.data.Reminder(p.id, h.sStreamId, h.sCategoryId, m.start, m.title, h.sName)
                if (r.key !in done) {
                    if (!com.danilo.fluxiptv.data.Reminders.has(ctx, p.id, h.sStreamId, m.start)) com.danilo.fluxiptv.data.Reminders.add(ctx, r)
                    done += r.key; changed = true
                }
            }
            if (changed) sp.edit().putStringSet("done", done.filter { k -> (k.substringAfterLast('|').toLongOrNull() ?: 0) > now - 86_400_000L }.toSet()).apply()
        }
    }

    private fun startTicker() {
        tickJob?.cancel()
        // en segundo plano: armar "ahora en emisión" y "deportes en vivo" recorre miles de canales
        // y en el hilo principal trababa la pantalla una vez por minuto
        tickJob = viewModelScope.launch(kotlinx.coroutines.Dispatchers.Default) {
            while (true) { loadNowPlaying(); delay(60_000) }
        }
    }

    private suspend fun loadNowPlaying() {
        val p = active.value ?: return
        try {
            nowPlaying.value = repo.epg.nowPlaying(p.id, System.currentTimeMillis()).associateBy { it.channelEpgId }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { /* base de datos ocupada (p. ej. guardando la guía): se reintenta al minuto */ }
        try { loadSportsNow() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
    }

    fun refresh(force: Boolean = true) { active.value?.let { repo.refreshIfNeeded(it.id, force) } }

    fun setActive(id: Long) = prefs.update { it.copy(activePlaylistId = id) }

    fun toggleFavorite(s: Stream, done: (Boolean) -> Unit) {
        viewModelScope.launch { done(repo.toggleFavorite(s)) }
    }

    fun openSeries(s: Stream) {
        seriesOpen.value = s
        seriesUi.value = SeriesUi.Loading
        val p = active.value ?: return
        viewModelScope.launch {
            seriesUi.value = try {
                SeriesUi.Ready(repo.seriesInfo(p, s.streamId))
            } catch (e: Exception) {
                SeriesUi.Error(com.danilo.fluxiptv.data.Repository.friendly(e))
            }
        }
    }

    fun closeSeries() { seriesOpen.value = null }

    fun deletePlaylist(id: Long) = viewModelScope.launch {
        repo.deletePlaylist(id)
        if (settings.value.activePlaylistId == id) prefs.update { it.copy(activePlaylistId = -1) }
    }
}
