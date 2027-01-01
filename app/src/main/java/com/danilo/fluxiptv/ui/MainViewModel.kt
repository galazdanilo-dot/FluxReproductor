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
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.Job
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.conflate
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.transformLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

enum class Section(val label: String, val short: String) {
    HOME("Inicio", "Inicio"), LIVE("TV en vivo", "En vivo"), AGENDA("Agenda deportiva", "Agenda"), LEAGUES("Ligas", "Ligas"), GUIDE("Guía", "Guía"), MOVIES("Películas", "Cine"), SERIES("Series", "Series"),
    FAVORITES("Favoritos", "Favs"), SEARCH("Buscar", "Buscar"), SETTINGS("Ajustes", "Ajustes"),
    // Deportes por pestañas: AGENDA es Fútbol; estas son las otras (09/12/2026)
    SPORT_NBA("NBA", "NBA"), SPORT_F1("Fórmula 1", "F1"), SPORT_UFC("UFC", "UFC"), SPORT_TENNIS("Tenis", "Tenis"), SPORT_NFL("NFL", "NFL"),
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
        /**
         * La lista de donde sale esta sección: la que está en uso o, si no trae películas o series (un portal MAC es solo
         * TV en vivo), otra que sí tenga. Ver [com.danilo.fluxiptv.data.VodSource].
         */
        val source: StateFlow<Playlist?> = if (kind == Kind.LIVE) active
            else combine(active, playlists, com.danilo.fluxiptv.data.VodSource.chosen) { p, _, ch -> p to ch[kind] }.mapLatest { (p, ch) ->
                if (p == null) return@mapLatest null
                val lacks = com.danilo.fluxiptv.data.VodSource.lacks(p.type, p.lastUpdated, repo.library.countOfKind(p.id, kind))
                // un portal con las suyas igual puede usar otra, si la elegiste
                if (!lacks && (p.type != com.danilo.fluxiptv.data.PlaylistType.STALKER || (ch ?: 0L) == 0L)) return@mapLatest p
                val all = sources()
                if (!lacks) return@mapLatest all.firstOrNull { it.first.id == ch }?.first ?: p
                val id = com.danilo.fluxiptv.data.VodSource.pick(all.map { (q, n) ->
                    val (opened, failed) = com.danilo.fluxiptv.data.ListHealth.week(getApplication(), q.id)
                    com.danilo.fluxiptv.data.VodSource.Option(q.id, q.type == com.danilo.fluxiptv.data.PlaylistType.XTREAM, n, failed >= 3 && failed * 3 >= opened)
                }, ch)
                all.firstOrNull { it.first.id == id }?.first ?: p
            }.distinctUntilChanged().stateIn(viewModelScope, SharingStarted.Eagerly, null)

        /** ¿Se puede elegir de qué lista sale? (sale de otra, o la que está en uso es un portal) */
        val borrowed: StateFlow<Boolean> = combine(source, active) { s, a -> s != null && a != null && (s.id != a.id || a.type == com.danilo.fluxiptv.data.PlaylistType.STALKER) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, false)

        /** Las listas que traen de este tipo y cuántos títulos */
        suspend fun sources(): List<Pair<Playlist, Int>> = playlists.value.orEmpty().filter { it.type != com.danilo.fluxiptv.data.PlaylistType.MASTER }
            .map { it to repo.library.countOfKind(it.id, kind) }.filter { it.second > 0 }
            // de un portal se guarda solo una parte: se dice cuántas tiene en total
            .map { (p, n) -> p to maxOf(n, if (p.type == com.danilo.fluxiptv.data.PlaylistType.STALKER) repo.portalVod.total(p.id, kind) else 0) }

        val selected = MutableStateFlow(VirtualCat.ALL)

        /** Todas las categorías tal como vienen del servidor (para el editor) */
        val rawCategories: StateFlow<List<Category>> = source.flatMapLatest { p ->
            if (p == null) flowOf(emptyList()) else repo.library.observeCategories(p.id, kind)
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        /**
         * Categorías visibles, en el orden elegido por el usuario. Con el control parental activo las
         * bloqueadas no aparecen; desbloqueado con el PIN se ven con 🔓.
         */
        val categories: StateFlow<List<Category>> = combine(rawCategories, source, store.changes) { cats, p, _ ->
            if (p == null) cats else {
                // categorías de adultos que el proveedor agregó después de activar el filtro
                if (store.adultFilter()) store.lockAdult(p.id, kind, cats)
                val locked = store.locked(p.id, kind)
                val blocked = store.blocked(p.id, kind)
                store.arrange(p.id, kind, cats).filter { it.categoryId !in blocked }
                    .map { c -> if (store.hasPin() && c.categoryId in locked) c.copy(name = "🔓 " + c.name) else c }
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
                val p = source.value
                if (p == null || categoryId !in store.blocked(p.id, kind)) selected.value = categoryId
            }
        }

        /** Elegir categoría; si está bloqueada pide el PIN primero */
        fun select(categoryId: String) {
            val p = source.value
            if (p != null && categoryId in store.blocked(p.id, kind)) {
                pinPrompt.value = PinPrompt(PinMode.VERIFY) { selected.value = categoryId }
            } else selected.value = categoryId
        }

        val streams: StateFlow<List<Stream>?> = combine(source, selected, store.changes) { p, c, _ -> p to c }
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

        val favorites: StateFlow<List<Stream>> = combine(source, store.profileFlow, store.changes) { p, prof, _ -> p to prof }.flatMapLatest { (p, prof) ->
            if (p == null) flowOf(emptyList())
            else repo.library.observeFavorites(p.id, kind, prof).map { store.arrangeFavorites(p.id, it) }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

        /**
         * Canales por categoría para el menú de TV en directo. Con el control parental activo no se muestran:
         * también esconde canales por su nombre y el número no calzaría con la lista.
         */
        val counts: StateFlow<Map<String, Int>> = combine(source, store.changes) { p, _ -> p }.flatMapLatest { p ->
            if (p == null || store.parentalOn()) flowOf(emptyMap())
            else combine(repo.library.observeCategoryCounts(p.id, kind), favorites) { rows, favs ->
                val out = store.hiddenChannels(p.id).toList().chunked(500)
                    .flatMap { repo.library.categoryIdsOf(p.id, kind, it) }.groupingBy { it }.eachCount()
                com.danilo.fluxiptv.ui.moderna.LiveTv.counts(
                    rows.associate { it.categoryId to it.n }, out, store.hidden(p.id, kind) + store.blocked(p.id, kind), favs.size)
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

        val favIds: StateFlow<Set<String>> = combine(source, store.profileFlow) { p, prof -> p to prof }.flatMapLatest { (p, prof) ->
            if (p == null) flowOf(emptyList()) else repo.library.observeFavoriteIds(p.id, kind, prof)
        }.map { it.toHashSet() }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())
    }

    /** Canales recientes en el orden en que se vieron */
    private fun recentFlow(pid: Long, kind: String): kotlinx.coroutines.flow.Flow<List<Stream>> {
        val ids = store.recents(pid)
        if (ids.isEmpty()) return flowOf(emptyList())
        return repo.library.observeByIds(pid, kind, ids).map { l ->
            val m = l.associateBy { it.streamId }
            store.decorate(pid, ids.mapNotNull { m[it] })
        }
    }

    val recentLive: StateFlow<List<Stream>> = combine(active, store.changes) { p, _ -> p }
        .flatMapLatest { p -> if (p == null) flowOf(emptyList()) else recentFlow(p.id, Kind.LIVE) }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ------------------------------------------------------------------ Inicio
    /** Elemento de "Continuar viendo" */
    data class ContinueItem(val progress: com.danilo.fluxiptv.data.WatchProgress, val info: com.danilo.fluxiptv.data.UserStore.ResumeInfo)

    /** La película o serie de algo a medias (para abrir su ficha); null si ya no está en la lista */
    suspend fun titleOf(c: ContinueItem): Stream? {
        val pid = c.progress.playlistId
        val (kind, id) = store.unscoped(c.progress.key)?.split(':', limit = 2)?.takeIf { it.size == 2 } ?: return null
        return when (kind) {
            Kind.MOVIE -> repo.library.listByIds(pid, Kind.MOVIE, listOf(id)).firstOrNull()
            // del episodio solo se guarda el título («Lost · T1E4 …»): la serie se busca por su nombre
            "ep" -> repo.library.byName(pid, Kind.SERIES, com.danilo.fluxiptv.player.PlayerLook.vodTitle(c.progress.title).first)
            else -> null
        }
    }

    /** Por dónde vas en cada título, sumando todas las listas (ver [SharedProgress]) */
    val shared: StateFlow<SharedProgress.View> = combine(repo.progress.observeAll(), store.profileFlow) { rows, _ -> rows }
        // con un video abierto el avance se guarda a cada rato y nadie mira esto: se junta al salir
        .conflate().map { rows ->
            while (com.danilo.fluxiptv.data.Watching.screens.now) delay(400)
            SharedProgress.view(rows) { store.unscoped(it) }
        }
        .flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SharedProgress.EMPTY)

    /** Películas de la lista activa que viste en otra: su avance */
    private val sharedMovies = MutableStateFlow<Map<String, Float>>(emptyMap())

    /** Lo que dejaste a medias en cualquier lista */
    val continueWatching: StateFlow<List<ContinueItem>> = combine(shared, playlists, store.changes) { v, pl, _ ->
        val mine = pl.orEmpty().mapTo(HashSet()) { it.id }
        SharedProgress.unfinished(v).mapNotNull { r ->
            if (r.pid !in mine) return@mapNotNull null
            val info = store.resume(r.pid, r.wp.key) ?: return@mapNotNull null
            if (store.parentalOn() && store.adultFilter() && store.isAdultName(r.wp.title)) null else ContinueItem(r.wp, info)
        }.take(60)
    }.flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Algo para marcar a mano: su lista, clave sin perfil, título guardado y duración (0 = no se sabe) */
    data class ToMark(val pid: Long, val key: String, val title: String, val durMs: Long = 0)

    /** Visto o no visto, a mano. No visto se guarda en cero (no se borra): así manda sobre las demás listas y equipos */
    fun setWatched(l: List<ToMark>, watched: Boolean) {
        val now = System.currentTimeMillis()
        viewModelScope.launch {
            for (m in l) {
                val d = if (watched) m.durMs.coerceAtLeast(1) else 0
                repo.progress.save(com.danilo.fluxiptv.data.WatchProgress(m.pid, store.scoped(m.key), m.title, d, d, now))
            }
        }
    }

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
    // la agenda se arma una vez y la comparten Inicio ("Partidos de hoy") y la Agenda: armarla son ~3 s de
    // trabajo y en teles de 2 GB competía con el dibujo de Inicio al abrir la app
    private val agendaLock = kotlinx.coroutines.sync.Mutex()
    // un día por casilla: Próximamente pide 6 y con una sola se rehacían todos al cambiar de pestaña
    private val agendaMemo = com.danilo.fluxiptv.data.DayMemo<List<com.danilo.fluxiptv.data.AgendaItem>>(12)

    /** La agenda del día, reusando la última si tiene menos de [maxAgeMs] y es de la misma lista y guía */
    suspend fun agendaShared(dayOffset: Int, maxAgeMs: Long): List<com.danilo.fluxiptv.data.AgendaItem> {
        val key = "${active.value?.id}|$dayOffset|${webAgendaVersion.value}"
        agendaMemo.get(key, maxAgeMs)?.let { return it }
        return agendaLock.withLock {
            // si otra pantalla la estaba armando, se usa esa
            agendaMemo.get(key, maxAgeMs)?.let { return@withLock it }
            agendaBuild(dayOffset).also { agendaMemo.put(key, it) }
        }
    }

    /** Arma la agenda de nuevo (la pantalla Agenda: datos frescos) y la deja para Inicio */
    suspend fun agenda(dayOffset: Int): List<com.danilo.fluxiptv.data.AgendaItem> = agendaShared(dayOffset, 0L)

    private suspend fun agendaBuild(dayOffset: Int): List<com.danilo.fluxiptv.data.AgendaItem> {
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
        suspend fun candidates(pid: Long, epgIds: List<String>) = (repo.epg.sportsCandidates(pid, from, dayEnd) +
            epgIds.chunked(500).flatMap { repo.epg.dashCandidates(pid, it, from, dayEnd) })
            .distinctBy { it.program.id }
            .filter { it.program.start >= dayStart || dayOffset == 0 }
        val hits = candidates(p.id, sportsEpg)
        val blocked = store.blocked(p.id, Kind.LIVE) + store.hidden(p.id, Kind.LIVE)
        val events = kotlinx.coroutines.withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) { com.danilo.fluxiptv.data.Agenda.events(streams, from, dayStart, dayEnd, store.nameTz(p.id), store.eventShift(p.id), freshEvents(p.id, recentlyPlayed(), dayStart)) }
        // armar la agenda son varias pasadas con expresiones regulares: fuera del hilo de la pantalla
        suspend fun build(h: List<com.danilo.fluxiptv.data.ProgramHit>) = kotlinx.coroutines.withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
            com.danilo.fluxiptv.data.Agenda.build(h, names, blocked)
        }
        // partidos de fútbol con su canal, desde la página (lo guardado; si está viejo se pide de nuevo aparte)
        val web = kotlinx.coroutines.withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) { webHits(p, streams, names, from, dayEnd) }
            .filter { it.program.start >= dayStart || dayOffset == 0 }
        refreshWebAgenda()
        val webDay = webCovers(from, dayEnd)
        val own = liveOnly(build(hits + events + web), webDay)
        agendaNote.value = null
        // la guía de esta lista trae partidos (no solo los de la página)
        if (own.any { it.isMatch && it.channels.any { c -> c.program.channelEpgId != WEB_EPG } }) return own
        // la guía de esta lista no trae partidos (puede traer noticieros o programas de deporte): probar la de otra lista
        val (borrowed, from2) = borrowHits(p, streams, accept = { h -> build(h).any { it.isMatch } }) { q, qStreams ->
            val qNames = repo.library.categoriesOf(q, Kind.LIVE).associate { it.categoryId to it.name }
            candidates(q, qStreams.filter { s ->
                s.epgId != null && (com.danilo.fluxiptv.data.Agenda.isSportsChannel(s.name) ||
                    com.danilo.fluxiptv.data.Agenda.isSportsChannel(qNames[s.categoryId].orEmpty()))
            }.mapNotNull { it.epgId }.distinct())
        }
        agendaNote.value = when {
            from2 == null && web.isNotEmpty() -> "La guía de \"${p.name.trim()}\" no trae partidos: los de fútbol salen de futbolenvivochile.com, con los canales de tu lista que los transmiten."
            from2 != null -> "\"${p.name.trim()}\" no trae partidos en su guía: uso la guía de \"$from2\" con los canales de esta lista que se llaman igual."
            repo.epg.count(p.id) == 0 -> "\"${p.name.trim()}\" no trae guía de programas (EPG), y en tus otras listas no encontré partidos en canales que se llamen igual."
            else -> "La guía de \"${p.name.trim()}\" no trae partidos, y en tus otras listas no encontré partidos en canales que se llamen igual."
        }
        return (if (from2 != null) liveOnly(build(hits + borrowed + events + web), webDay) else own)
    }

    /** La página trae partidos para este rango (si no, no se puede saber qué es repetición) */
    private fun webCovers(from: Long, to: Long) = com.danilo.fluxiptv.data.WebAgenda.all(getApplication())
        .count { it.start in from..to || (it.start < from && it.start + com.danilo.fluxiptv.data.WebAgenda.MATCH_LEN > from) } >= 5

    private val liveMarkRx = Regex("(?i)(\\(l\\)|\\ben vivo\\b|\\blive\\b|\\ben directo\\b|\\bvivo\\b)")

    /**
     * Solo en vivo: la guía repite mucho fútbol (el partido de la mañana a la noche, el de ayer). Si
     * la página trae los partidos del día, un partido de fútbol de la guía que no está en ella (o
     * está a otra hora) es repetición. Quedan los canales-evento y lo que la guía marca "en vivo".
     */
    private fun liveOnly(items: List<com.danilo.fluxiptv.data.AgendaItem>, webDay: Boolean): List<com.danilo.fluxiptv.data.AgendaItem> {
        if (!webDay) return items
        // todos los partidos de la página, también los que van por canales que la lista no tiene
        val page = com.danilo.fluxiptv.data.WebAgenda.all(getApplication()).map { "${it.home} vs ${it.away}" to it.start }
        return items.filter { a ->
            if (a.isWeb || a.isEvent || a.sport != com.danilo.fluxiptv.data.Sport.FUTBOL) return@filter true
            val same = page.filter { (t, _) -> com.danilo.fluxiptv.data.Agenda.sameTeams(t, a.title) }
            when {
                // el partido de la página a la misma hora: es el en vivo
                same.any { (_, st) -> kotlin.math.abs(st - a.start) <= 30 * 60_000L } -> true
                // el partido de la página a otra hora: repetición (aunque la guía diga "En Vivo")
                same.isNotEmpty() -> false
                // no está en la página: solo si la guía lo marca en vivo
                else -> liveMarkRx.containsMatchIn(a.title)
            }
        }
    }

    // ------------------------------------------------------------------ marcadores (ESPN)

    /** Marcador de un partido de la agenda: texto ("1-0 · 44'", "Final 2-1"), o repetición (se oculta) */
    data class ScoreTag(val text: String?, val live: Boolean, val replay: Boolean)

    val scoreTags = MutableStateFlow<Map<String, ScoreTag>>(emptyMap())

    fun agendaKey(m: com.danilo.fluxiptv.data.AgendaItem) = m.title + "|" + m.start

    /**
     * Trae los marcadores (si los guardados tienen más de [maxAge] ms) y los cruza con la agenda.
     * Todo fuera de la pantalla; la agenda solo lee el mapa resultante.
     */
    suspend fun updateScores(items: List<com.danilo.fluxiptv.data.AgendaItem>, maxAge: Long) {
        com.danilo.fluxiptv.data.LiveScores.refresh(maxAge)
        val games = com.danilo.fluxiptv.data.LiveScores.cached()
        if (games.isEmpty()) return
        scoreTags.value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { matchScores(items, games) }
    }

    private fun matchScores(
        items: List<com.danilo.fluxiptv.data.AgendaItem>, games: List<com.danilo.fluxiptv.data.LiveScores.Game>,
    ): Map<String, ScoreTag> {
        val A = com.danilo.fluxiptv.data.Agenda
        // un "título" por partido de ESPN con todas las formas de los nombres ("Los Angeles Lakers", "Lakers"…)
        val titled = games.map { g -> g to (g.a.joinToString(" ") + " vs " + g.b.joinToString(" ")) }
        val out = HashMap<String, ScoreTag>()
        for (m in items) {
            if (!m.isMatch) continue
            val cands = titled.filter { (g, t) ->
                (g.sport == m.sport || g.sport == com.danilo.fluxiptv.data.Sport.OTRO || m.sport == com.danilo.fluxiptv.data.Sport.OTRO) && A.sameTeams(t, m.title)
            }
            if (cands.isEmpty()) continue
            // el tenis tiene horario aproximado ("no antes de"); el resto, ±30 min (canal-evento ±90)
            val window = when { m.sport == com.danilo.fluxiptv.data.Sport.TENIS -> 4 * 3_600_000L; m.isEvent -> 90 * 60_000L; else -> 30 * 60_000L }
            val same = cands.minByOrNull { kotlin.math.abs(it.first.start - m.start) }?.takeIf { kotlin.math.abs(it.first.start - m.start) <= window }
            if (same == null) {
                // el mismo partido a otra hora (más de 2 h): la guía está dando una repetición
                val replay = m.sport != com.danilo.fluxiptv.data.Sport.TENIS && !m.isWeb && !m.isEvent &&
                    cands.all { kotlin.math.abs(it.first.start - m.start) > 2 * 3_600_000L }
                if (replay) out[agendaKey(m)] = ScoreTag(null, false, true)
                continue
            }
            val (g, t) = same
            val swap = A.teamsOrder(t, m.title) == -1
            val (x, y) = if (swap) g.scoreB to g.scoreA else g.scoreA to g.scoreB
            val score = if (x != null && y != null) "$x-$y" else null
            val text = when {
                g.live -> listOfNotNull(score, g.detail.takeIf { it.isNotBlank() }).joinToString(" · ").ifBlank { null }
                g.done -> listOfNotNull("Final", score).joinToString(" ")
                else -> null
            }
            out[agendaKey(m)] = ScoreTag(text, g.live, false)
        }
        return out
    }

    /** Sube cuando llegan partidos nuevos de la página: la agenda abierta se vuelve a armar */
    val webAgendaVersion = MutableStateFlow(0)
    /** Canales que Deportes encontró en las otras listas (ver SportsBoard.ChannelMemo) */
    val sportsChannels = com.danilo.fluxiptv.data.SportsBoard.channels

    /**
     * Hora de la guía de cada lista: se compara con los partidos de la página (hora real) y,
     * si viene corrida horas, se corrige sola y se vuelve a descargar (una vez por guía descargada).
     * Si el usuario la corrigió a mano en Ajustes, no se toca.
     */
    private var epgClockJob: Job? = null
    private val epgLogged = java.util.Collections.synchronizedSet(HashSet<Long>())
    private val emptyEpgTried = java.util.Collections.synchronizedSet(HashSet<Long>())

    private fun checkEpgClocks() {
        // se pide varias veces seguidas al abrir la app: una sola revisión a la vez
        if (epgClockJob?.isActive == true) return
        epgClockJob = viewModelScope.launch(com.danilo.fluxiptv.data.BgWork.dispatcher) {
            val web = com.danilo.fluxiptv.data.WebAgenda.all(getApplication())
            if (web.size < 5) return@launch
            val now = System.currentTimeMillis()
            for (p in playlists.value.orEmpty()) {
                if (p.type == com.danilo.fluxiptv.data.PlaylistType.MASTER || p.lastEpgUpdated <= 0) continue
                if (epgLogged.add(p.id)) android.util.Log.i("FluxEpg", "${p.name}: guía con ${try { repo.epg.count(p.id) } catch (_: Exception) { -1 }} programas, corrección ${store.epgShiftMin(p.id)} min" +
                    (if (store.epgShiftManual(p.id)) " (a mano)" else if (store.epgShiftAuto(p.id)) " (automática)" else ""))
                if (store.epgShiftManual(p.id) || store.epgClockChecked(p.id) == p.lastEpgUpdated) continue
                val progs = try { repo.epg.sportsCandidates(p.id, now - 24 * 3_600_000L, now + 48 * 3_600_000L) } catch (_: Exception) { continue }
                val deltas = ArrayList<Long>()
                for (m in web) {
                    val keys = m.channels.mapNotNull { com.danilo.fluxiptv.data.WebChannel.key(it) }.toSet()
                    val title = "${m.home} vs ${m.away}"
                    progs.firstOrNull { h ->
                        kotlin.math.abs(h.program.start - m.start) <= 6 * 3_600_000L &&
                            com.danilo.fluxiptv.data.WebChannel.key(h.sName) in keys && com.danilo.fluxiptv.data.Agenda.sameTeams(h.program.title, title)
                    }?.let { deltas += it.program.start - m.start }
                }
                val cur = store.epgShiftMin(p.id)
                val next = com.danilo.fluxiptv.data.EpgClock.suggest(deltas, cur)
                val total = try { repo.epg.count(p.id) } catch (_: Exception) { -1 }
                // guía vacía (falló o nunca bajó): se intenta descargar una vez por sesión
                if (total == 0 && emptyEpgTried.add(p.id)) repo.refreshEpgNow(p.id)
                android.util.Log.i("FluxEpg", "${p.name}: guía con $total programas (${progs.size} de deportes), ${deltas.size} partidos, desfase (min) ${deltas.map { it / 60_000 }.sorted()}, corrección ${cur} -> ${next ?: cur}")
                // con pocos partidos no se puede saber: se vuelve a mirar más tarde (cuando haya más)
                if (deltas.size >= 3) store.setEpgClockChecked(p.id, p.lastEpgUpdated)
                if (next != null && next != cur) { store.setEpgShiftAuto(p.id, next); repo.refreshEpgNow(p.id) }
            }
        }
    }

    private fun refreshWebAgenda() {
        checkEpgClocks()
        val ctx = getApplication<android.app.Application>()
        if (!com.danilo.fluxiptv.data.WebAgenda.isStale(ctx)) return
        viewModelScope.launch {
            if (com.danilo.fluxiptv.data.WebAgenda.refresh(ctx)) { webAgendaVersion.value++; refreshTeam() }
        }
    }

    // uno por lista: con una sola, las 3 listas de «Tu equipo» (que se buscan a la vez) se borraban el
    // índice entre ellas y cada búsqueda lo volvía a armar (3-4 s por lista)
    private val webIndex = java.util.concurrent.ConcurrentHashMap<Long, Pair<Int, HashMap<String, MutableList<Stream>>>>()

    /** Nombre limpio -> canales de la lista: se arma una vez (son miles de canales) */
    private fun channelIndex(p: Playlist, streams: List<Stream>): Map<String, List<Stream>> =
        webIndex[p.id]?.takeIf { it.first == streams.size }?.second
            ?: HashMap<String, MutableList<Stream>>().also { m ->
                streams.forEach { s -> com.danilo.fluxiptv.data.WebChannel.matchKey(s.name)?.let { k -> m.getOrPut(k) { mutableListOf() } += s } }
                webIndex[p.id] = streams.size to m
            }

    /**
     * Partidos de la página pasados a los canales de esta lista: "ESPN 4" calza con "ESPN 4 HD" o
     * "ESPN 4 CL *FHD", nunca con "ESPN 2". Si la lista trae el mismo canal de varios países, se
     * prefiere el de Chile (la página es de Chile y cada país pasa partidos distintos).
     */
    private fun webHits(p: Playlist, streams: List<Stream>, names: Map<String, String>, from: Long, to: Long,
                        given: List<com.danilo.fluxiptv.data.WebAgenda.Match>? = null): List<com.danilo.fluxiptv.data.ProgramHit> {
        val matches = (given ?: com.danilo.fluxiptv.data.WebAgenda.forChannels(getApplication()))
            .filter { it.start < to && it.start + com.danilo.fluxiptv.data.WebAgenda.MATCH_LEN > from }
        if (matches.isEmpty()) return emptyList()
        val byKey = channelIndex(p, streams)
        val found = HashMap<String, List<Stream>>()
        val choices = com.danilo.fluxiptv.data.ChannelChoices.get(getApplication())
        fun streamsFor(ch: String) = found.getOrPut(ch) {
            // el nombre de la página y, si elegiste otro canal para ese nombre, también ese
            val all = choices.keysFor(ch).mapNotNull { com.danilo.fluxiptv.data.WebChannel.matchKey(it) }.flatMap { byKey[it].orEmpty() }.distinct()
            val chile = all.filter { s -> chileRx.containsMatchIn(com.danilo.fluxiptv.player.Variants.base(s.name)) || chileRx.containsMatchIn(names[s.categoryId].orEmpty()) }
            // «ESPN 5» en la categoría «BRASIL | ESPORTES» es el de Brasil aunque el nombre no lo diga
            val plain = all.filter { s -> com.danilo.fluxiptv.data.WebChannel.isLocal(s.name, names[s.categoryId].orEmpty()) }
            // de Chile y los que no dicen país; si no hay, cualquiera. Mejor calidad primero, todas las versiones
            (chile + plain).distinct().ifEmpty { all }.sortedWith(compareByDescending<Stream> { it in chile }
                .thenByDescending { com.danilo.fluxiptv.player.Variants.rank(it.name) })
        }
        // canales de otro país: solo los que en la lista dicen ese país (el ESPN 4 de Brasil no es el de Chile)
        fun abroadFor(country: String, ch: String) = found.getOrPut("$country|$ch") {
            com.danilo.fluxiptv.data.WebChannel.matchKey(ch)?.let { byKey[it] }.orEmpty()
                .filter { s -> com.danilo.fluxiptv.data.WebChannel.countryOf(s.name, names[s.categoryId].orEmpty()) == country }
                .sortedByDescending { com.danilo.fluxiptv.player.Variants.rank(it.name) }
        }
        val out = ArrayList<com.danilo.fluxiptv.data.ProgramHit>()
        for (m in matches) {
            val title = "${m.home} vs ${m.away}"
            for (ch in com.danilo.fluxiptv.data.WebAgenda.tvChannels(m)) for (s in streamsFor(ch)) {
                out += com.danilo.fluxiptv.data.ProgramHit(
                    Program(playlistId = p.id, channelEpgId = WEB_EPG, start = m.start, stop = m.start + com.danilo.fluxiptv.data.WebAgenda.MATCH_LEN,
                        title = title, desc = webDesc(m, ch), gen = 0),
                    sStreamId = s.streamId, sName = s.name, sLogo = s.logo, sNum = s.num, sCategoryId = s.categoryId, sArchiveDays = s.archiveDays,
                )
            }
            for ((country, chans) in m.abroad) for (ch in chans) for (s in abroadFor(country, ch)) {
                out += com.danilo.fluxiptv.data.ProgramHit(
                    Program(playlistId = p.id, channelEpgId = WEB_EPG, start = m.start, stop = m.start + com.danilo.fluxiptv.data.WebAgenda.MATCH_LEN,
                        title = title, desc = "${m.competition} · según la página de ${com.danilo.fluxiptv.data.WebAgenda.countryName(country)}", gen = 0),
                    sStreamId = s.streamId, sName = s.name, sLogo = s.logo, sNum = s.num, sCategoryId = s.categoryId, sArchiveDays = s.archiveDays,
                )
            }
        }
        return out.distinctBy { it.program.title + it.program.start + it.sStreamId }
    }
    private val chileRx = Regex("(?i)(^\\W*(CL|CHI)\\b|\\b(CL|CHI)\\W*$|chile)")

    /** Descripción del canal de la página: la competición y de dónde salió ("Champions League · según futbolenvivochile.com") */
    private fun webDesc(m: com.danilo.fluxiptv.data.WebAgenda.Match, ch: String): String {
        val src = com.danilo.fluxiptv.data.WebAgenda.sourceOf(m, ch)
        val how = if (src == com.danilo.fluxiptv.data.WebAgenda.SRC_PROBABLE) com.danilo.fluxiptv.data.Leagues.probableWhy(m.competition) else "según $src"
        return listOf(m.competition.takeIf { it.isNotBlank() }, how).filterNotNull().joinToString(" · ")
    }
    private val WEB_EPG = com.danilo.fluxiptv.data.Agenda.WEB_EPG

    /** Aviso bajo la agenda cuando la lista no tiene guía propia (o se usa la de otra lista) */
    val agendaNote = MutableStateFlow<String?>(null)

    /**
     * Guía prestada: hay listas sin guía (o con guía vacía de deportes). Se buscan los partidos en la
     * guía de las otras listas y se pasan a los canales de esta que se llaman igual ("CL: ESPN 2 FHD" =
     * "ESPN 2 HD"). Devuelve los programas y el nombre de la lista de donde salieron.
     */
    private suspend fun borrowHits(
        p: Playlist, streams: List<Stream>,
        accept: suspend (List<com.danilo.fluxiptv.data.ProgramHit>) -> Boolean = { it.isNotEmpty() },
        query: suspend (Long, List<Stream>) -> List<com.danilo.fluxiptv.data.ProgramHit>,
    ): Pair<List<com.danilo.fluxiptv.data.ProgramHit>, String?> {
        val byKey = HashMap<String, MutableList<Stream>>()
        streams.forEach { s -> chanKeys(s.name).forEach { k -> byKey.getOrPut(k) { mutableListOf() } += s } }
        if (byKey.isEmpty()) return emptyList<com.danilo.fluxiptv.data.ProgramHit>() to null
        for (q in playlists.value.orEmpty()) {
            if (q.id == p.id || q.type == com.danilo.fluxiptv.data.PlaylistType.MASTER || repo.epg.count(q.id) == 0) continue
            val hits = query(q.id, repo.library.listAllOfKind(q.id, Kind.LIVE))
            val mapped = hits.flatMap { h ->
                val mine = chanKeys(h.sName).firstNotNullOfOrNull { byKey[it] }.orEmpty()
                // el programa queda a nombre de esta lista: recordatorios, grabar y "ver" buscan el canal aquí
                mine.map { s -> h.copy(program = h.program.copy(playlistId = p.id), sStreamId = s.streamId, sName = s.name, sLogo = s.logo ?: h.sLogo, sNum = s.num,
                    sCategoryId = s.categoryId, sArchiveDays = s.archiveDays) }
            }.distinctBy { it.program.title + it.program.start + it.sStreamId }
            if (mapped.isNotEmpty() && accept(mapped)) return mapped to q.name
        }
        return emptyList<com.danilo.fluxiptv.data.ProgramHit>() to null
    }

    /** Formas de comparar el nombre de un canal entre listas: sin calidad y sin prefijo de país */
    private fun chanKeys(name: String): List<String> {
        val b = com.danilo.fluxiptv.player.Variants.base(name)
        if (b.length < 3) return emptyList()
        val noCountry = b.replace(countryRx, "").trim()
        return listOf(b, noCountry).filter { it.length >= 3 }.distinct()
    }
    private val countryRx = Regex("^(CL|AR|MX|US|USA|ES|CO|PE|UY|PY|BO|EC|VE|BR|UK|CA|LAT|LATAM|LA|CHI|ARG|MEX|COL|PER|URU|ESP)\\s+")

    // ------------------------------------------------------------------ fichas TMDB / detalle de película
    val movieOpen = MutableStateFlow<Stream?>(null)
    val recordingsOpen = MutableStateFlow(false)
    fun openMovie(s: Stream) { movieOpen.value = s }
    fun closeMovie() { movieOpen.value = null; if (!backToDetail()) backToPicker() }

    // fichas desde las que se abrió otra (Reparto → actor → título): Atrás vuelve a la anterior
    private val detailStack = ArrayDeque<Stream>()
    /** Cambia al pasar de una ficha a otra por ahí: la pantalla parte de cero (foco en «Ver») */
    val detailTick = MutableStateFlow(0)
    fun openFromDetail(g: TitleGroup) {
        (movieOpen.value ?: seriesOpen.value)?.let { detailStack.addLast(it) }
        movieOpen.value = null; seriesOpen.value = null; detailTick.value++
        CrossCatalog.openTitle(this, g)
    }
    private fun backToDetail(): Boolean {
        val s = detailStack.removeLastOrNull() ?: return false
        detailTick.value++
        CrossCatalog.open(this, s)
        return true
    }

    /** "¿Dónde verla?" abierto (se dibuja sobre cualquier pantalla) */
    val picker = MutableStateFlow<TitleGroup?>(null)
    /** El título del que se eligió una versión: al volver del detalle se reabre su selector */
    var pickReturn: TitleGroup? = null
    /** La última versión elegida (para dejar el foco en ella al volver) */
    var lastPicked: Stream? = null
    /** El póster del Inicio que se abrió: al volver, el foco (y la pantalla) quedan en él y no arriba */
    var homeReturn: String? = null

    private fun backToPicker() {
        pickReturn?.let { picker.value = it }
        pickReturn = null
    }

    init { viewModelScope.launch { settings.collect { com.danilo.fluxiptv.data.Tmdb.key = it.tmdbKey } } }

    suspend fun meta(name: String, series: Boolean): com.danilo.fluxiptv.data.Tmdb.Meta? =
        com.danilo.fluxiptv.data.Tmdb.lookup(getApplication(), settings.value.tmdbKey, name, series)

    // ------------------------------------------------------------------ actualizaciones
    val update = MutableStateFlow<com.danilo.fluxiptv.data.Updater.Info?>(null)
    val updateMsg = MutableStateFlow<String?>(null)
    /** Hay otra versión publicada en MediaFire (se instala con Downloader) */
    val newVersion = MutableStateFlow(false)
    fun snoozeNewVersion() {
        newVersion.value = false
        getApplication<android.app.Application>().getSharedPreferences("mfupdate_ui", android.content.Context.MODE_PRIVATE)
            .edit().putLong("snooze", System.currentTimeMillis()).apply()
    }

    /** «Más tarde»: esta versión se vuelve a ofrecer al día siguiente */
    fun snoozeUpdate() {
        update.value?.let { com.danilo.fluxiptv.data.Updater.snooze(getApplication(), it) }
        update.value = null
    }

    private var updateJob: kotlinx.coroutines.Job? = null

    /** [manual] = el usuario tocó "Versión" en Ajustes (muestra "ya tienes la última") */
    fun checkUpdates(manual: Boolean) {
        if (update.value != null || updateJob?.isActive == true) return
        val ctx = getApplication<android.app.Application>()
        updateJob = viewModelScope.launch {
            try {
                val info = com.danilo.fluxiptv.data.Updater.check(ctx, manual)
                if (info != null) update.value = info else if (manual) updateMsg.value = "Ya tienes la última versión"
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                android.util.Log.i("FluxUpdate", "GitHub no respondió: ${e.javaClass.simpleName}: ${e.message}")
                checkMediaFire(ctx, manual)
            }
        }
    }

    /** Respaldo si GitHub no responde: se mira si cambió el APK publicado en MediaFire (se instala con Downloader) */
    private suspend fun checkMediaFire(ctx: android.app.Application, manual: Boolean) {
        val sp = ctx.getSharedPreferences("mfupdate_ui", android.content.Context.MODE_PRIVATE)
        val newer = try { com.danilo.fluxiptv.data.MediaFireUpdate.check(ctx, force = manual) } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { false }
        when {
            newer && (manual || System.currentTimeMillis() - sp.getLong("snooze", 0) > 24 * 3_600_000L) -> newVersion.value = true
            !newer && manual -> updateMsg.value = "No se pudo buscar la versión nueva. Prueba más tarde."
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
                else repo.library.observeByIds(p.id, Kind.LIVE, ids).map { l -> val m = l.associateBy { it.streamId }; store.decorate(p.id, ids.mapNotNull { m[it] }) }
            }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val live = Browse(Kind.LIVE)

    // ------------------------------------------------------------------ revisión de canales caídos

    /** Revisión de canales caídos (compartida con el reproductor) */
    val scan = com.danilo.fluxiptv.data.ChannelScanner.state

    fun scanChannels(catId: String, list: List<Stream>): String? {
        val p = active.value ?: return null
        return com.danilo.fluxiptv.data.ChannelScanner.start(fa, p, catId, list)
    }

    fun cancelScan() = com.danilo.fluxiptv.data.ChannelScanner.cancel()
    fun closeScan() = com.danilo.fluxiptv.data.ChannelScanner.close()
    fun hideDead(): Int = com.danilo.fluxiptv.data.ChannelScanner.hideDead(fa)
    val movies = Browse(Kind.MOVIE)
    val series = Browse(Kind.SERIES)

    /** Avance de cada película/episodio (0..1); 1 = visto (llegó al 90 %, los créditos) */
    val progressFrac: StateFlow<Map<String, Float>> = combine(active, movies.source, series.source, store.profileFlow) { p, m, s, _ -> listOfNotNull(p, m, s).map { it.id }.distinct() }.flatMapLatest { ids ->
        // la lista en uso y la que le presta películas o series: no se pisan, la primera no tiene
        if (ids.isEmpty()) flowOf(emptyList()) else combine(ids.map { repo.progress.observeFractions(it) }) { l -> l.toList().flatten() }
    }.map { rows -> fractions(rows) }.combine(sharedMovies) { own, other -> if (other.isEmpty()) own else own + other }
        .flowOn(kotlinx.coroutines.Dispatchers.Default).stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyMap())

    private fun fractions(rows: List<com.danilo.fluxiptv.data.KeyPos>): Map<String, Float> {
        val m = HashMap<String, Float>(rows.size * 2)
        for (r in rows) {
            val k = store.unscoped(r.key) ?: continue   // de otro perfil
            if (r.positionMs <= 0) continue             // marcada como no vista
            val f = if (r.durationMs > 0) (r.positionMs.toFloat() / r.durationMs).coerceIn(0f, 1f) else 0.05f
            m[k] = if (f >= 0.9f) 1f else f
        }
        return m
    }

    /**
     * Avance guardado en la lista de UN título. Una serie o película abierta desde otra lista ("¿Dónde
     * verla?") se guarda en esa lista: la ficha tiene que leer de ahí y no de la lista activa.
     */
    fun progressOf(playlistId: Long): kotlinx.coroutines.flow.Flow<Map<String, Float>> =
        if (playlistId == active.value?.id) progressFrac
        else combine(repo.progress.observeFractions(playlistId), store.profileFlow) { rows, _ -> fractions(rows) }
            .flowOn(kotlinx.coroutines.Dispatchers.Default)

    /** Empezados y sin terminar ("Continuar") */
    val progressKeys: StateFlow<Set<String>> = progressFrac.map { m -> m.filterValues { it < 1f }.keys }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptySet())

    // ------------------------------------------------------------------ EPG
    val nowPlaying = MutableStateFlow<Map<String, Program>>(emptyMap())
    /** Partidos de hoy y mañana de los equipos favoritos */
    val teamMatches = MutableStateFlow<List<com.danilo.fluxiptv.data.AgendaItem>>(emptyList())
    /** Los partidos por canal, para los que no traen guía (ver MatchGuide) */
    val matchIndex = MutableStateFlow(com.danilo.fluxiptv.data.MatchGuide.EMPTY)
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
                // solo canales (las películas y series van en crossResults), por el índice y sin importar tildes
                val hide = store.blocked(p.id, Kind.LIVE)
                val ids = repo.library.namesOfKind(p.id, Kind.LIVE).filter { TitleSearch.channelMatches(it.name, q) }.map { it.streamId }.take(500)
                store.decorate(p.id, repo.library.listByIds(p.id, Kind.LIVE, ids).filter { it.categoryId !in hide }.sortedBy { it.sortOrder }.take(300))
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
                    val adult = store.parentalOn() && store.adultFilter()
                    repo.epg.search(p.id, q, System.currentTimeMillis() - 6 * 3_600_000L)
                        .filter { it.sCategoryId !in blocked && !(adult && store.isAdultName(it.sName)) }
                }
            }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // ------------------------------------------------------------------ series
    val seriesOpen = MutableStateFlow<Stream?>(null)
    val seriesUi = MutableStateFlow<SeriesUi>(SeriesUi.Loading)

    init {
        val fa0 = fa
        // al salir de Buscar a otra sección se borra el texto: al volver, lo nuevo se escribía pegado («canal 13canal 13»)
        viewModelScope.launch {
            var before = section.value
            section.collect { now -> if (before == Section.SEARCH && now != Section.SEARCH) query.value = ""; before = now }
        }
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
                repo.refreshOthers(id)
                startTicker()
            }
        }
        // otra lista al día: sus canales-evento nuevos entran a Tu equipo y Deportes
        viewModelScope.launch {
            repo.othersVersion.drop(1).collect { webAgendaVersion.value++; refreshTeam() }
        }
                // Favoritos en vivo -> fila en la pantalla de inicio de Android TV
        viewModelScope.launch {
            combine(active, live.favorites) { p, f -> p to f }
                .debounce(1500)
                .collect { (p, favs) -> if (p != null) com.danilo.fluxiptv.data.TvHome.sync(getApplication(), p.id, favs) }
        }
        // Películas y episodios a medias -> «Continuar viendo» del inicio de Google TV
        viewModelScope.launch {
            combine(active, continueWatching) { p, c -> p to c }
                .debounce(3000)
                .collect { (p, items) ->
                    if (p != null) com.danilo.fluxiptv.data.TvHome.syncWatchNext(getApplication(), p.id, items.filter { it.progress.playlistId == p.id }.map {
                        com.danilo.fluxiptv.data.TvHome.Resume(it.progress.key, it.progress.title, it.info.logo,
                            it.progress.positionMs, it.progress.durationMs, it.progress.updatedAt)
                    })
                }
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


    fun myTeamList(): List<com.danilo.fluxiptv.data.MyTeam.Fav> = com.danilo.fluxiptv.data.MyTeam.parse(settings.value.myTeams)

    fun isMyTeam(title: String, teams: List<com.danilo.fluxiptv.data.MyTeam.Fav> = myTeamList()): Boolean =
        com.danilo.fluxiptv.data.MyTeam.matches(title, teams)

    /** Días hacia adelante en que se buscan los partidos de "Mi equipo" (lo que alcance la guía) */
    private val teamDays = 7

    /** Minutos de anticipación del primer aviso de un partido de mi equipo (el segundo es al empezar) */
    private val TEAM_LEAD_MIN = 10

    /**
     * Partidos de mis equipos en los próximos [teamDays] días. En vez de recorrer toda la agenda de
     * la semana, se busca en la guía por el nombre de cada equipo (las vocales como comodín: la
     * guía puede traer "Católica" o "Catolica") y se suman los canales-evento.
     */
    /**
     * Partidos de tus equipos en TODAS tus listas (la que está en uso primero): un partido que solo da un
     * canal de otra lista también aparece en «Tu equipo» y avisa. La lista maestra ya junta sus listas.
     */
    private suspend fun teamAgenda(
        teams: List<com.danilo.fluxiptv.data.MyTeam.Fav>,
        onFirst: (List<com.danilo.fluxiptv.data.AgendaItem>) -> Unit = {},
    ): List<com.danilo.fluxiptv.data.AgendaItem> = kotlinx.coroutines.coroutineScope {
        val act = active.value ?: return@coroutineScope emptyList()
        val lists = if (act.type == com.danilo.fluxiptv.data.PlaylistType.MASTER) listOf(act)
            else listOf(act) + playlists.value.orEmpty().filter { it.id != act.id && it.type != com.danilo.fluxiptv.data.PlaylistType.MASTER }
        // mundiales juveniles y femeninos de tus equipos (la selección Sub-17…): ninguna página les trae canal
        val probable = try {
            val now = System.currentTimeMillis()
            com.danilo.fluxiptv.data.Leagues.dsportsCupGames(now - com.danilo.fluxiptv.data.WebAgenda.MATCH_LEN, now + teamDays * 86_400_000L)
                .filter { g -> g.home.any { h -> g.away.any { a -> isMyTeam("$h vs $a", teams) } } }
                .mapNotNull { com.danilo.fluxiptv.data.Leagues.probableMatch(it) }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        // las listas a la vez (antes una tras otra: con 3 listas la fila tardaba el triple)
        val jobs = lists.map { p ->
            async {
                try { teamAgendaOf(p, teams, probable) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
            }
        }
        // la lista en uso se muestra apenas está; las otras se suman después
        val first = jobs.first().await()
        if (lists.size > 1) onFirst(first)
        com.danilo.fluxiptv.data.Agenda.mergeLists(listOf(first) + jobs.drop(1).map { it.await() })
    }

    private suspend fun teamAgendaOf(p: Playlist, teams: List<com.danilo.fluxiptv.data.MyTeam.Fav>,
                                     probable: List<com.danilo.fluxiptv.data.WebAgenda.Match> = emptyList()): List<com.danilo.fluxiptv.data.AgendaItem> {
        val now = System.currentTimeMillis()
        val todayStart = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val end = todayStart + teamDays * 86_400_000L
        val t0 = android.os.SystemClock.elapsedRealtime()
        fun lap() = android.os.SystemClock.elapsedRealtime() - t0
        val names = repo.library.categoriesOf(p.id, Kind.LIVE).associate { it.categoryId to it.name }
        val streams = repo.library.listAllOfKind(p.id, Kind.LIVE)
        val tStreams = lap()
        // sin buscar en la guía: recorrer la semana de programación de cada lista tardaba ~10 s y la guía
        // ponía horas del bloque, no del pitazo. Los partidos salen de la página y de los canales-evento.
        val hits = emptyList<com.danilo.fluxiptv.data.ProgramHit>()
        val tGuide = lap()
        val blocked = store.blocked(p.id, Kind.LIVE) + store.hidden(p.id, Kind.LIVE)
        val played = recentlyPlayed()
        return kotlinx.coroutines.withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
            val web = webHits(p, streams, names, now, end) +
                (if (probable.isEmpty()) emptyList() else webHits(p, streams, names, now, end, probable))
            val tWeb = lap()
            liveOnly(com.danilo.fluxiptv.data.Agenda.build(hits + com.danilo.fluxiptv.data.Agenda.events(streams, now, todayStart, end, store.nameTz(p.id), store.eventShift(p.id), freshEvents(p.id, played, todayStart)) +
                web, names, blocked), webCovers(now, end)).also {
                android.util.Log.i("FluxBuf", "tu equipo ${p.name.trim()}: ${streams.size} canales ${tStreams} ms · página ${tWeb - tGuide} ms · armar ${lap() - tWeb} ms")
            }
        }
    }

    /**
     * Filtro de canales-evento con la hora sola: solo los que aparecieron hace poco (un canal que la lista nunca
     * borró parece de hoy). Anota los que ve para la próxima vez.
     */
    private fun freshEvents(pid: Long, played: List<com.danilo.fluxiptv.data.Leagues.Game> = emptyList(), dayStart: Long = 0L): (String) -> Boolean {
        val now = System.currentTimeMillis()
        val seen = store.eventSeen(pid)
        val keys = java.util.Collections.synchronizedList(ArrayList<String>())
        var saved = false
        return { key ->
            keys += key
            if (!saved) { saved = true; viewModelScope.launch { kotlinx.coroutines.delay(5_000); store.setEventSeen(pid, store.eventSeen(pid).record(keys.toList(), now)) } }
            seen.fresh(key, now) && !(played.isNotEmpty() &&
                com.danilo.fluxiptv.data.Agenda.playedEarlier(key.substringAfter('|'), now, played, dayStart).also {
                    if (it) android.util.Log.i("FluxBuf", "canal-evento de un partido ya jugado: ${key.substringAfter('|')}")
                })
        }
    }

    @Volatile private var playedMemo: Pair<Long, List<com.danilo.fluxiptv.data.Leagues.Game>>? = null

    /** Partidos de ESPN desde 2 días antes hasta mañana, para descartar canales-evento de partidos ya jugados. */
    private suspend fun recentlyPlayed(): List<com.danilo.fluxiptv.data.Leagues.Game> {
        val now = System.currentTimeMillis()
        playedMemo?.let { (at, l) -> if (now - at < 30 * 60_000L) return l }
        val today0 = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val l = try {
            com.danilo.fluxiptv.data.Leagues.allGames(today0 - 2 * 86_400_000L, today0 + 2 * 86_400_000L)
        } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        if (l.isNotEmpty()) playedMemo = now to l
        return l
    }

    /** Pedido de abrir "Agregar lista" desde una pantalla que no la tiene a mano (Inicio) */
    val addPlaylistRequest = MutableStateFlow(false)

    // ------------------------------------------------------------------ ligas
    /** Ligas para elegir: las fijas y las demás competiciones que trae hoy la página */
    fun leagues(): List<com.danilo.fluxiptv.data.Leagues.League> = com.danilo.fluxiptv.data.Leagues.available(
        com.danilo.fluxiptv.data.WebAgenda.cached(getApplication()).filter { it.start + com.danilo.fluxiptv.data.WebAgenda.MATCH_LEN > System.currentTimeMillis() })

    fun playlistName(id: Long): String = playlists.value?.firstOrNull { it.id == id }?.name?.trim() ?: "Lista"

    /** Un partido de la liga con los canales de TODAS las listas que lo dan (cada canal sabe su lista) */
    data class LeagueMatch(val game: com.danilo.fluxiptv.data.Leagues.Game, val channels: List<com.danilo.fluxiptv.data.ProgramHit>)

    private val vsNameRx = Regex("(?i)(\\bvs\\.?\\b|\\bv\\b|\\bx\\b|@| - )")

    /**
     * Partidos de [league] del día [dayOffset] (0 = hoy, 1 = mañana) y, para cada uno, sus canales en
     * todas las listas: canales-evento (con o sin fecha en el nombre), la guía de cada lista y la página
     * de partidos. La lista maestra no se recorre: sus canales son copias de las otras.
     */
    suspend fun leagueMatches(league: com.danilo.fluxiptv.data.Leagues.League, dayOffset: Int): List<LeagueMatch> =
        kotlinx.coroutines.withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
            val A = com.danilo.fluxiptv.data.Agenda
            val dayStart = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                add(java.util.Calendar.DAY_OF_YEAR, dayOffset)
            }.timeInMillis
            val dayEnd = dayStart + 86_400_000L
            val now = System.currentTimeMillis()
            refreshWebAgenda()
            val games = com.danilo.fluxiptv.data.Leagues.games(league, dayStart, dayEnd, com.danilo.fluxiptv.data.WebAgenda.cached(getApplication()))
            if (games.isEmpty()) return@withContext emptyList()
            val found = gamesChannels(games, dayOffset, guide = true)
            val order = playlists.value.orEmpty().filter { it.type != com.danilo.fluxiptv.data.PlaylistType.MASTER }
                .withIndex().associate { (i, p) -> p.id to i }
            games.map { g ->
                LeagueMatch(g, found[g.id].orEmpty()
                    .sortedWith(compareBy<com.danilo.fluxiptv.data.ProgramHit> { order[it.program.playlistId] ?: 99 }.thenByDescending { channelScore(it) }))
            }
        }

    /**
     * Canales de cada partido de ESPN en TODAS las listas: canales-evento (con o sin hora en el nombre),
     * la página de partidos y, con [guide], la guía de cada lista (más lento). Id del partido -> canales.
     */
    suspend fun gamesChannels(games: List<com.danilo.fluxiptv.data.Leagues.Game>, dayOffset: Int, guide: Boolean):
        Map<String, List<com.danilo.fluxiptv.data.ProgramHit>> =
        kotlinx.coroutines.withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
            if (games.isEmpty()) return@withContext emptyMap()
            val A = com.danilo.fluxiptv.data.Agenda
            val dayStart = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
                add(java.util.Calendar.DAY_OF_YEAR, dayOffset)
            }.timeInMillis
            val dayEnd = dayStart + 86_400_000L
            val now = System.currentTimeMillis()
            // hoy: también lo que ya está en juego
            val from = if (dayOffset == 0) minOf(now, games.minOf { it.start }) else dayStart
            // la guía desde 3 h antes del pitazo: hay canales que ponen la previa como inicio del partido
            val guideFrom = minOf(from, games.minOf { it.start }) - com.danilo.fluxiptv.data.MatchChannels.BEFORE_MS
            // los equipos de cada forma de escribir el partido ("U. Católica" / "Universidad Católica"), separados
            // una sola vez: los canales-evento sin hora son ~1300 por lista × 90 partidos
            val teams = games.associateWith { com.danilo.fluxiptv.data.MatchChannels.gameTeams(it) }
            val out = games.associateWith { ArrayList<com.danilo.fluxiptv.data.ProgramHit>() }
            // NBA sin canal en ninguna página: el canal chileno probable (ver Leagues.probableChannels)
            val probable = games.mapNotNull { g -> com.danilo.fluxiptv.data.Leagues.probableMatch(g) }
            val pls = playlists.value.orEmpty().filter { it.type != com.danilo.fluxiptv.data.PlaylistType.MASTER }
            // los canales que nombra la página para cada partido, de todos los países
            val pageMatches = com.danilo.fluxiptv.data.WebAgenda.forChannels(getApplication())
            val pageNames = games.associateWith { g ->
                pageMatches.filter { kotlin.math.abs(it.start - g.start) < 2 * 3_600_000L && A.teamsOf("${it.home} vs ${it.away}")?.let { t -> teams.getValue(g).any { A.sameTeams(it, t) } } == true }
                    .flatMap { it.channels + it.abroad.values.flatten() }
            }
            val byList = HashMap<Long, Triple<Playlist, List<Stream>, Map<String, String>>>()
            for (p in pls) {
                val streams = try { repo.library.listAllOfKind(p.id, Kind.LIVE) } catch (_: Exception) { continue }
                val names = repo.library.categoriesOf(p.id, Kind.LIVE).associate { it.categoryId to it.name }
                val blocked = store.blocked(p.id, Kind.LIVE) + store.hidden(p.id, Kind.LIVE)
                val ok = streams.filter { it.categoryId !in blocked }
                byList[p.id] = Triple(p, ok, names)
                // «12:00 - Everton - Sunderland (TNT MX)» se lee como «Everton vs Sunderland»
                val dated = ok.map { s -> com.danilo.fluxiptv.data.EventName.dashed(s.name)?.let { s.copy(name = it) } ?: s }
                // canales-evento con fecha y hora en el nombre
                val tz = store.nameTz(p.id)
                // el horario de la lista: sus eventos (sin corregir) contra la hora real de los partidos del mismo nombre
                val rawEvents = A.events(dated, from - 12 * 3_600_000L, dayStart - 12 * 3_600_000L, dayEnd + 12 * 3_600_000L, tz)
                if (tz.isBlank()) {
                    val original = dated.associate { it.streamId to it.name }
                    val pairs = rawEvents.mapNotNull { e ->
                        // los que dicen su zona («20:00 CL») ya están bien: no enseñan nada del horario de la lista
                        val name = original[e.sStreamId] ?: return@mapNotNull null
                        if (com.danilo.fluxiptv.data.EventName.parse(name, e.program.start, "")?.zoned != false) return@mapNotNull null
                        games.firstOrNull { g -> kotlin.math.abs(g.start - e.program.start) <= 12 * 3_600_000L && A.sameTeams(e.program.title, g.title) }
                            ?.let { g -> e.sCategoryId to (e.program.start to g.start) }
                    }
                    val learned = com.danilo.fluxiptv.data.EventShift.learnByCategory(pairs)
                    val before = store.eventShift(p.id)
                    for ((cat, h) in learned) if (before[cat] != h)
                        android.util.Log.i("FluxBuf", "horario de ${p.name.trim()} · ${names[cat] ?: cat}: corre sus eventos $h h (${pairs.count { it.first == cat }} partidos)")
                    store.learnEventShift(p.id, learned)
                }
                val events = A.events(dated, from, dayStart, dayEnd, tz, store.eventShift(p.id))
                // canales-evento sin hora ("⭐️ SANTA CRUZ VS RANGERS ⭐️"): solo para hoy, se suponen en vivo
                val bare = if (dayOffset != 0) emptyList() else ok.filter { vsNameRx.containsMatchIn(it.name) && A.matchSides(it.name) != null }
                    .mapNotNull { s -> A.teamsOf(s.name)?.let { s to it } }
                // todos los partidos en una consulta por lista (en tandas: SQLite acepta ~999 parámetros, hasta 14 por partido)
                val epg = if (!guide) emptyList() else games.chunked(60).flatMap { gs ->
                    val (sql, args) = com.danilo.fluxiptv.data.MatchChannels.guideQueryOrNull(p.id, guideFrom, dayEnd, gs) ?: return@flatMap emptyList()
                    try {
                        repo.epg.hitsRaw(androidx.sqlite.db.SimpleSQLiteQuery(sql, args)).also {
                            if (it.size >= com.danilo.fluxiptv.data.MatchChannels.LIMIT)
                                android.util.Log.w("FluxBuf", "guía de partidos: ${p.name.trim()} llenó las ${it.size} filas (faltan partidos tarde)")
                        }
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                        android.util.Log.w("FluxBuf", "guía de partidos: falló en ${p.name.trim()}: ${e.javaClass.simpleName}")
                        emptyList()
                    }
                }
                    .distinctBy { it.program.id to it.sStreamId }.filter { it.sCategoryId !in blocked }
                // el título dice solo el torneo y los equipos van en la descripción
                if (guide) {
                    val (sql, args) = com.danilo.fluxiptv.data.MatchChannels.genericQuery(p.id, guideFrom, games.maxOf { it.start } + 30 * 60_000L)
                    val rows = try { repo.epg.hitsRaw(androidx.sqlite.db.SimpleSQLiteQuery(sql, args)) }
                        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (e: Exception) {
                            android.util.Log.w("FluxBuf", "guía por descripción: falló en ${p.name.trim()}: ${e.javaClass.simpleName}"); emptyList()
                        }
                    for (rowsOf in rows.groupBy { it.program.id }.values) {
                        val prog = rowsOf.first().program
                        val near = games.filter { com.danilo.fluxiptv.data.MatchChannels.covers(it, prog) }
                        if (near.isEmpty()) continue
                        val text = com.danilo.fluxiptv.data.MatchChannels.descText(prog)
                        if (near.none { com.danilo.fluxiptv.data.MatchChannels.describes(it, prog, text) }) continue
                        val same = com.danilo.fluxiptv.data.MatchChannels.trusted(rowsOf).filter { it.sCategoryId !in blocked }
                        for (g in near) if (com.danilo.fluxiptv.data.MatchChannels.describes(g, prog, text))
                            out.getValue(g) += same.filter { com.danilo.fluxiptv.data.MatchChannels.pageAgrees(it.sName, pageNames.getValue(g)) }
                    }
                }
                val web = webHits(p, ok, names, from, dayEnd) + webHits(p, ok, names, from, dayEnd, probable)
                val bareOf = com.danilo.fluxiptv.data.MatchChannels.bareMatches(teams, bare)
                for (g in games) {
                    val list = out.getValue(g)
                    // la guía y la página (3 h antes a 90 min después) y los canales-evento (±3 h), un renglón por canal
                    list += com.danilo.fluxiptv.data.MatchChannels.pick(g, epg + web, events).map { h ->
                        // un canal-evento de un partido conocido: en su nombre, la hora del partido (la de ESPN)
                        if (h.program.channelEpgId != A.EVENT_EPG) h
                        else com.danilo.fluxiptv.data.EventName.relabel(h.sName, g.start)?.let { h.copy(sName = it) } ?: h
                    }
                    for (s in bareOf[g].orEmpty()) list += com.danilo.fluxiptv.data.ProgramHit(
                        Program(playlistId = p.id, channelEpgId = A.EVENT_EPG, start = g.start, stop = g.start + 2 * 3_600_000L,
                            title = g.title, desc = null, gen = 0),
                        sStreamId = s.streamId, sName = s.name, sLogo = s.logo, sNum = s.num, sCategoryId = s.categoryId, sArchiveDays = s.archiveDays,
                    )
                }
            }
            if (guide) for (g in games) out.getValue(g).let { it += twins(g, it, byList) }
            // el canal que elegiste para ese partido, primero
            val picks = com.danilo.fluxiptv.data.ChannelChoices.get(getApplication()).picks
            for (g in games) {
                val pk = picks[g.id] ?: continue
                if (pls.none { it.id == pk.playlistId }) continue
                val s = runCatching { repo.library.listByIds(pk.playlistId, Kind.LIVE, listOf(pk.streamId)).firstOrNull() }.getOrNull() ?: continue
                out.getValue(g).add(0, pickHit(pk.playlistId, s, g))
            }
            // las tarjetas eligen canal por idioma: se sabe antes de mostrarlas
            channelLangs(out.values.flatten())
            val act = active.value?.id
            android.util.Log.i("FluxBuf", "canales de ${games.size} partidos (guía: $guide) en ${(System.currentTimeMillis() - now) / 1000} s: " +
                games.take(25).joinToString { g ->
                    val l = out.getValue(g).distinctBy { it.program.playlistId to it.sStreamId }
                    fun n(e: String) = l.count { it.program.channelEpgId == e }
                    "${g.title} ${l.size} (página ${n(A.WEB_EPG)}, evento ${n(A.EVENT_EPG)}, otra lista ${n(A.TWIN_EPG)})"
                })
            games.associate { g ->
                g.id to out.getValue(g).distinctBy { it.program.playlistId to it.sStreamId }
                    // la lista en uso primero, luego la mejor señal
                    .sortedWith(compareByDescending<com.danilo.fluxiptv.data.ProgramHit> { it.program.playlistId == act }.thenByDescending { channelScore(it) })
            }
        }

    /**
     * El mismo canal en las otras listas (y sus otras calidades): hay listas sin guía, y ahí el canal no salía
     * aunque la guía de otra lista dijera que da el partido. Se deja fuera el que en su propia guía dice otra cosa.
     */
    private suspend fun twins(g: com.danilo.fluxiptv.data.Leagues.Game, found: List<com.danilo.fluxiptv.data.ProgramHit>,
                              lists: Map<Long, Triple<Playlist, List<Stream>, Map<String, String>>>): List<com.danilo.fluxiptv.data.ProgramHit> {
        val A = com.danilo.fluxiptv.data.Agenda
        val W = com.danilo.fluxiptv.data.WebChannel
        // solo los que dice una guía de verdad
        val sure = found.filter { it.program.channelEpgId !in setOf(A.WEB_EPG, A.EVENT_EPG, A.PICK_EPG) }
            .distinctBy { it.sName to it.sCategoryId }.groupBy { W.matchKey(it.sName) }
        val have = found.mapTo(HashSet()) { it.program.playlistId to it.sStreamId }
        val out = ArrayList<com.danilo.fluxiptv.data.ProgramHit>()
        for ((pid, l) in lists) {
            val (p, streams, names) = l
            val index = channelIndex(p, streams)
            val cand = sure.flatMap { (k, hits) ->
                index[k ?: return@flatMap emptyList()].orEmpty().filter { s ->
                    (pid to s.streamId) !in have && hits.any { h ->
                        W.sameSignal(h.sName, lists[h.program.playlistId]?.third?.get(h.sCategoryId).orEmpty(), s.name, names[s.categoryId].orEmpty())
                    }
                }
            }
            if (cand.isEmpty()) continue
            val other = HashSet<String>()
            for (ids in cand.mapNotNull { it.epgId?.takeIf { e -> e.isNotBlank() } }.distinct().chunked(400)) {
                // media hora después del pitazo: ahí la previa ya terminó
                val (sql, args) = com.danilo.fluxiptv.data.MatchChannels.airingQuery(pid, ids, g.start + 30 * 60_000L)
                try {
                    repo.epg.hitsRaw(androidx.sqlite.db.SimpleSQLiteQuery(sql, args))
                        .filter { com.danilo.fluxiptv.data.MatchChannels.contradicts(g, it.program) }.mapTo(other) { it.program.channelEpgId }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { }
            }
            for (s in cand) if (s.epgId !in other) out += com.danilo.fluxiptv.data.ProgramHit(
                Program(playlistId = pid, channelEpgId = A.TWIN_EPG, start = g.start, stop = g.start + 2 * 3_600_000L, title = g.title, desc = null, gen = 0),
                sStreamId = s.streamId, sName = s.name, sLogo = s.logo, sNum = s.num, sCategoryId = s.categoryId, sArchiveDays = s.archiveDays,
            )
        }
        return out
    }

    /** El idioma de cada canal (lista + canal): para eso hace falta el nombre de su categoría */
    suspend fun channelLangs(hits: List<com.danilo.fluxiptv.data.ProgramHit>): Map<Pair<Long, String>, com.danilo.fluxiptv.data.ChannelLang> =
        kotlinx.coroutines.withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
            val out = HashMap<Pair<Long, String>, com.danilo.fluxiptv.data.ChannelLang>()
            for ((pid, l) in hits.groupBy { it.program.playlistId }) {
                val names = runCatching { repo.library.categoriesOf(pid, Kind.LIVE) }.getOrNull().orEmpty().associate { it.categoryId to it.name }
                for (h in l) com.danilo.fluxiptv.data.ChannelLang.of(h.sName, names[h.sCategoryId].orEmpty())?.let { out[pid to h.sStreamId] = it }
            }
            MatchLang.learn(out)
            out
        }

    private fun pickHit(pid: Long, s: Stream, g: com.danilo.fluxiptv.data.Leagues.Game) = com.danilo.fluxiptv.data.ProgramHit(
        Program(playlistId = pid, channelEpgId = com.danilo.fluxiptv.data.Agenda.PICK_EPG, start = g.start, stop = g.start + 2 * 3_600_000L,
            title = g.title, desc = null, gen = 0),
        sStreamId = s.streamId, sName = s.name, sLogo = s.logo, sNum = s.num, sCategoryId = s.categoryId, sArchiveDays = s.archiveDays,
    )

    /**
     * Elegiste [s] como canal del partido [g]: queda para ese partido y, si la página nombra un canal para él
     * («HBO MAX»), ese nombre pasa a buscar también tu canal en los partidos siguientes. Devuelve el renglón nuevo.
     */
    fun chooseChannel(g: com.danilo.fluxiptv.data.Leagues.Game, pid: Long, s: Stream): com.danilo.fluxiptv.data.ProgramHit {
        val ctx = getApplication<android.app.Application>()
        val page = com.danilo.fluxiptv.data.WebAgenda.forChannels(ctx)
            .filter { kotlin.math.abs(it.start - g.start) < 2 * 3_600_000L && com.danilo.fluxiptv.data.SportsBoard.sameMatch("${it.home} vs ${it.away}", g.title) }
            .flatMap { it.channels }
        com.danilo.fluxiptv.data.ChannelChoices.update(ctx) { it.learn(page, s.name).pick(g.id, com.danilo.fluxiptv.data.ChannelChoices.Pick(pid, s.streamId, g.start)) }
        val hit = pickHit(pid, s, g)
        val old = sportsChannels.get()[g.id].orEmpty().filter { it.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.PICK_EPG }
        sportsChannels.put(mapOf(g.id to listOf(hit) + old), mapOf(g.id to g.start))
        // los avisos de este partido pasan al canal elegido (si no, sonaban con el canal de antes)
        val moved = com.danilo.fluxiptv.data.Reminders.moveTo(ctx, g.title, g.start, pid, s.streamId, s.categoryId, s.name)
        android.util.Log.i("FluxBuf", "canal elegido para ${g.title}: ${s.name} (página: ${page.joinToString()}; avisos movidos: $moved)")
        return hit
    }

    private var teamJob: Job? = null

    private fun refreshTeam() {
        refreshWebAgenda()
        // al abrir la app se pide varias veces seguidas (lista, guía, página): solo vale la última
        teamJob?.cancel()
        teamJob = viewModelScope.launch(com.danilo.fluxiptv.data.BgWork.dispatcher) {
            val teams = myTeamList()
            val p = active.value
            if (teams.isEmpty() || p == null) { teamMatches.value = emptyList(); return@launch }
            val now = System.currentTimeMillis()
            val cacheSp = getApplication<android.app.Application>().getSharedPreferences("team", android.content.Context.MODE_PRIVATE)
            val cacheKey = "last_${p.id}"
            // al abrir la app: los últimos partidos guardados se muestran al tiro mientras se buscan de nuevo
            if (teamMatches.value.isEmpty()) {
                com.danilo.fluxiptv.data.TeamCache.decode(cacheSp.getString(cacheKey, "").orEmpty())
                    .filter { it.stop > now && isMyTeam(it.title, teams) }.takeIf { it.isNotEmpty() }?.let { teamMatches.value = it }
            }
            fun mineOf(l: List<com.danilo.fluxiptv.data.AgendaItem>) =
                l.filter { (it.isMatch || it.isEvent) && it.stop > now && isMyTeam(it.title, teams) }.distinctBy { it.title + it.start }
            val t0 = android.os.SystemClock.elapsedRealtime()
            val list = try {
                teamAgenda(teams) { first -> mineOf(first).takeIf { it.isNotEmpty() }?.let { teamMatches.value = it } }
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
            val mine = mineOf(list)
            android.util.Log.i("FluxBuf", "tu equipo: ${mine.size} partidos en ${android.os.SystemClock.elapsedRealtime() - t0} ms")
            channelLangs(mine.flatMap { it.channels })
            teamMatches.value = mine
            cacheSp.edit().putString(cacheKey, com.danilo.fluxiptv.data.TeamCache.encode(mine)).apply()
            // avisos automáticos 10 min antes y al empezar (una sola vez por partido: si lo borras no vuelve a aparecer)
            val ctx = getApplication<android.app.Application>()
            val sp = ctx.getSharedPreferences("team", android.content.Context.MODE_PRIVATE)
            val done = sp.getStringSet("done", emptySet()).orEmpty().toMutableSet()
            var changed = false
            mine.filter { it.start > now + 60_000 }.forEach { m ->
                // el canal de la lista en uso; si el partido solo está en otra lista, el aviso abre esa
                val h = teamChannel(m, p.id)
                for (lead in listOf(TEAM_LEAD_MIN, 0)) {
                    val r = com.danilo.fluxiptv.data.Reminder(h.program.playlistId, h.sStreamId, h.sCategoryId, m.start, m.title, h.sName, lead)
                    if (r.key !in done) {
                        com.danilo.fluxiptv.data.Reminders.add(ctx, r)
                        done += r.key; changed = true
                    }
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
            var minutes = 0
            while (true) {
                loadNowPlaying()
                // cada 30 min: los partidos de mi equipo (aparecen canales-evento nuevos, salen los terminados)
                if (minutes++ % 30 == 29) { refreshTeam(); active.value?.let { repo.refreshOthers(it.id) } }
                delay(60_000)
            }
        }
    }

    private suspend fun loadNowPlaying() {
        val p = active.value ?: return
        try { matchIndex.value = com.danilo.fluxiptv.data.MatchGuide.index(getApplication()) }
        catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
        try {
            nowPlaying.value = repo.epg.nowPlaying(p.id, System.currentTimeMillis()).associateBy { it.channelEpgId }
        } catch (e: kotlinx.coroutines.CancellationException) { throw e
        } catch (_: Exception) { /* base de datos ocupada (p. ej. guardando la guía): se reintenta al minuto */ }
        try { loadSportsNow() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
    }

    fun refresh(force: Boolean = true) { active.value?.let { repo.refreshIfNeeded(it.id, force) } }

    /** La lista a la que pertenece un título (la activa si no se encuentra) */
    fun playlistOf(s: Stream): Playlist? = playlists.value?.firstOrNull { it.id == s.playlistId } ?: active.value

    // ------------------------------------------------------------------ en todas las listas
    /** Búsqueda de películas y series en todas las listas, agrupadas por título */
    /** el texto cuya búsqueda en todas las listas ya terminó (mientras tanto se dice «Buscando…») */
    val crossDone = MutableStateFlow("")
    val crossResults: StateFlow<List<TitleGroup>> = combine(query.debounce(250), playlists) { q, pl -> q.trim() to pl }
        .transformLatest { (q, pl) ->
            if (q.length < 2 || pl == null) { emit(emptyList()); return@transformLatest }
            val here = CrossCatalog.search(this@MainViewModel, q)
            emit(here)
            if (here.isNotEmpty()) crossDone.value = q
            // después, con sus otros nombres (TMDB), cuando se deja de escribir
            if (q.length >= 3) {
                delay(500)
                val all = CrossCatalog.searchOtherNames(this@MainViewModel, q, here)
                if (all.size > here.size) emit(all)
                // los portales no tienen todo guardado: se les pregunta
                val portals = pl.filter { it.type == com.danilo.fluxiptv.data.PlaylistType.STALKER }
                if (portals.map { repo.portalVod.search(it, q) }.any { it }) {
                    val again = CrossCatalog.search(this@MainViewModel, q)
                    emit(CrossCatalog.searchOtherNames(this@MainViewModel, q, again))
                }
            }
            crossDone.value = q
        }
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /** Tendencias de TMDB que están en alguna de las listas: películas y series */
    val crossTrending = MutableStateFlow<Pair<List<TitleGroup>, List<TitleGroup>>>(emptyList<TitleGroup>() to emptyList())

    /** Series recién estrenadas que están en alguna de las listas */
    val crossNewSeries = MutableStateFlow<List<TitleGroup>>(emptyList())

    init {
        viewModelScope.launch {
            combine(playlists.filterNotNull(), settings.map { it.tmdbKey }.distinctUntilChanged()) { pl, k -> pl to k }
                .debounce(1500)
                .collectLatest { (pl, k) ->
                    if (k.isBlank() || pl.isEmpty()) { crossTrending.value = emptyList<TitleGroup>() to emptyList(); crossNewSeries.value = emptyList(); return@collectLatest }
                    // tras el arranque (que no compita con la actualización de la lista y el video)
                    kotlinx.coroutines.delay(6_000)
                    try {
                        crossNewSeries.value = CrossCatalog.newSeries(this@MainViewModel)
                        android.util.Log.i("FluxHome", "series nuevas: " + crossNewSeries.value.joinToString(" | ") { "${it.title} (${it.listCount})" })
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
                    try {
                        val movies = CrossCatalog.trending(this@MainViewModel, Kind.MOVIE)
                        val series = CrossCatalog.trending(this@MainViewModel, Kind.SERIES)
                        crossTrending.value = movies to series
                    } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
                }
        }
    }

    /** «Para ti» con todas las listas: lo que TMDB recomienda por lo último que viste y tus favoritas */
    val forYou = MutableStateFlow<List<TitleGroup>>(emptyList())

    /** Lo último que viste y tus favoritas: (¿serie?, nombre), hasta 10 */
    private suspend fun tasteSeeds(v: SharedProgress.View): List<Pair<Boolean, String>> {
        val seen = v.rows.filter { it.frac != null && it.id != null }.sortedByDescending { it.at }.map { r ->
            if (r.key.startsWith("ep:")) true to com.danilo.fluxiptv.player.PlayerLook.vodTitle(r.wp.title).first else false to r.wp.title
        }.distinctBy { it.first to matchKey(it.second) }.take(7)
        val favs = playlists.value.orEmpty().flatMap { p ->
            repo.library.favoritesOf(p.id, store.activeProfile).filter { it.kind != Kind.LIVE }.takeLast(4).groupBy { it.kind }
                .flatMap { (k, l) -> repo.library.listByIds(p.id, k, l.map { it.streamId }) }
        }.map { (it.kind == Kind.SERIES) to it.name }
        return (seen + favs).distinctBy { it.first to matchKey(it.second) }.filter { !store.isAdultName(it.second) }.take(10)
    }

    private suspend fun loadForYou(v: SharedProgress.View, seeds: List<Pair<Boolean, String>>) {
        val known = HashSet<String>()   // lo que ya viste o empezaste, y las favoritas
        v.rows.filter { it.frac != null }.forEach { r -> r.id?.key?.split('|')?.let { known += it[0] + "|" + it[1] } }
        seeds.forEach { (tv, n) -> known += (if (tv) "e|" else "m|") + matchKey(n) }
        val lists = seeds.mapNotNull { (tv, n) -> meta(n, tv)?.tmdbId?.let { tv to com.danilo.fluxiptv.data.Tmdb.alike(it, tv) } }
        fun pick(tv: Boolean) = com.danilo.fluxiptv.data.Taste.rank(lists.filter { it.first == tv }.map { it.second }) { t ->
            t.names.none { (if (tv) "e|" else "m|") + matchKey(it) in known }
        }
        // la lista puede llamar «Dexter (Resurrection)» a la que ya ves: se mira también qué ficha le toca a cada una
        suspend fun fresh(l: List<TitleGroup>, tv: Boolean) = l.filter { g ->
            val t = g.sources.firstOrNull()?.let { meta(it.name, tv)?.title }
            t == null || (if (tv) "e|" else "m|") + matchKey(t) !in known
        }.take(20)
        val m = fresh(CrossCatalog.having(this, Kind.MOVIE, pick(false), 24), false)
        val s = fresh(CrossCatalog.having(this, Kind.SERIES, pick(true), 24), true)
        forYou.value = (0 until maxOf(m.size, s.size)).flatMap { listOfNotNull(m.getOrNull(it), s.getOrNull(it)) }.take(30)
        android.util.Log.i("FluxHome", "para ti: ${seeds.size} de base, ${m.size} películas y ${s.size} series")
    }

    init {
        viewModelScope.launch {
            combine(shared, playlists.filterNotNull(), settings.map { it.tmdbKey }.distinctUntilChanged(), store.changes) { v, pl, k, _ -> Triple(v, pl, k) }
                .debounce(9_000)
                .map { (v, pl, k) -> Triple(v, pl.map { "${it.id}:${it.lastUpdated}" } + k, if (k.isBlank()) emptyList() else tasteSeeds(v)) }
                .distinctUntilChanged { a, b -> a.second == b.second && a.third == b.third }
                .collectLatest { (v, _, seeds) ->
                    while (com.danilo.fluxiptv.data.Watching.screens.now) delay(10_000)
                    if (seeds.isEmpty()) forYou.value = emptyList()
                    else try { loadForYou(v, seeds) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
                }
        }
        viewModelScope.launch {
            combine(shared, movies.source) { v, p -> v to p?.id }.debounce(1_500).collectLatest { (v, pid) ->
                val other = v.rows.filter { it.pid != pid && it.id != null && it.key.startsWith("movie:") }
                if (pid == null || other.isEmpty()) { sharedMovies.value = emptyMap(); return@collectLatest }
                sharedMovies.value = try {
                    kotlinx.coroutines.withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
                        CrossCatalog.moviesNamed(this@MainViewModel, pid, other.mapTo(HashSet()) { it.id!!.key.substring(2) }).mapNotNull { s ->
                            val k = "movie:${s.streamId}"
                            v.last(pid, k, SharedProgress.movie(s.name))?.takeIf { it.pid != pid }?.frac?.let { k to it }
                        }.toMap()
                    }
                } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyMap() }
            }
        }
    }

    // ------------------------------------------------------------------ episodios nuevos
    /** Las series que sigues que sumaron episodios: la serie y cuántos */
    val newEpisodes = MutableStateFlow<List<Pair<Stream, Int>>>(emptyList())
    /** En la ficha abierta, los episodios después de este son nuevos (ver [com.danilo.fluxiptv.data.NewEpisodes.code]) */
    var freshAfter = Int.MAX_VALUE
        private set

    private fun codesOf(i: XtreamApi.SeriesInfo) = i.seasons.values.flatten().map { com.danilo.fluxiptv.data.NewEpisodes.code(it.season, it.number) }

    /** Abriste la ficha: lo que hay hasta ahora ya no es nuevo */
    private fun episodesSeen(s: Stream, info: XtreamApi.SeriesInfo) {
        val prof = store.activeProfile
        val prev = com.danilo.fluxiptv.data.NewEpisodes.get(fa, prof, s.playlistId, s.streamId)
        val codes = codesOf(info)
        freshAfter = prev?.seen ?: Int.MAX_VALUE
        com.danilo.fluxiptv.data.NewEpisodes.opened(codes, prev, System.currentTimeMillis())?.let { com.danilo.fluxiptv.data.NewEpisodes.put(fa, prof, s.playlistId, s.streamId, it) }
        com.danilo.fluxiptv.data.NewEpisodes.badges.remove("${s.playlistId}:${s.streamId}")
        val k = matchKey(s.name)
        newEpisodes.value = newEpisodes.value.filter { it.first !== s && !(it.first.playlistId == s.playlistId && it.first.streamId == s.streamId) && matchKey(it.first.name) != k }
    }

    /** Las que sigues: series favoritas y las que viste en los últimos 60 días, en cualquier lista */
    private suspend fun followedSeries(): List<Stream> {
        val out = ArrayList<Stream>()
        val recent = System.currentTimeMillis() - 60 * 86_400_000L
        val watched = repo.progress.everything().filter { it.updatedAt > recent && it.positionMs > 0 && store.unscoped(it.key)?.startsWith("ep:") == true }
            .sortedByDescending { it.updatedAt }.map { it.playlistId to com.danilo.fluxiptv.player.PlayerLook.vodTitle(it.title).first }.distinct().take(20)
        for ((pid, name) in watched) repo.library.byName(pid, Kind.SERIES, name)?.let { out += it }
        for (p in playlists.value.orEmpty()) {
            val ids = repo.library.favoritesOf(p.id, store.activeProfile).filter { it.kind == Kind.SERIES }.map { it.streamId }
            if (ids.isNotEmpty()) out += repo.library.listByIds(p.id, Kind.SERIES, ids.takeLast(40))
        }
        return out.distinctBy { "${it.playlistId}:${it.streamId}" }.filter { CrossCatalog.visible(this, it) }
            .let { l -> l.groupBy { it.playlistId }.flatMap { (pid, x) -> store.decorate(pid, x) } }.take(40)
    }

    private fun showNewEpisodes(prof: Long, followed: List<Stream>) {
        val l = followed.mapNotNull { s -> com.danilo.fluxiptv.data.NewEpisodes.get(fa, prof, s.playlistId, s.streamId)?.fresh?.takeIf { it > 0 }?.let { s to it } }
        com.danilo.fluxiptv.data.NewEpisodes.badges.apply { clear(); l.forEach { (s, n) -> put("${s.playlistId}:${s.streamId}", n) } }
        // la misma serie seguida en dos listas: una sola tarjeta, la que tiene más
        newEpisodes.value = l.sortedByDescending { it.second }.distinctBy { matchKey(it.first.name) }
    }

    /** Pregunta a la lista por los episodios de cada serie que sigues (cada 6 h, de a una y sin video abierto) */
    private suspend fun checkEpisodes() {
        val prof = store.activeProfile
        val followed = followedSeries()
        showNewEpisodes(prof, followed)
        var asked = 0
        for (s in followed) {
            if (com.danilo.fluxiptv.data.Watching.screens.now || store.activeProfile != prof) return
            val prev = com.danilo.fluxiptv.data.NewEpisodes.get(fa, prof, s.playlistId, s.streamId)
            if (prev != null && System.currentTimeMillis() - prev.at in 0 until 6 * 3_600_000L) continue
            val p = playlists.value?.firstOrNull { it.id == s.playlistId } ?: continue
            val info = try { repo.seriesInfo(p, s.streamId) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { continue }
            // mientras contestaba pudiste abrir la ficha: vale lo último guardado
            val now = com.danilo.fluxiptv.data.NewEpisodes.get(fa, prof, s.playlistId, s.streamId)
            com.danilo.fluxiptv.data.NewEpisodes.update(now, codesOf(info), System.currentTimeMillis())?.let { com.danilo.fluxiptv.data.NewEpisodes.put(fa, prof, s.playlistId, s.streamId, it) }
            asked++
            delay(400)
        }
        com.danilo.fluxiptv.data.NewEpisodes.prune(fa, prof, followed.mapTo(HashSet()) { "${it.playlistId}:${it.streamId}" }, System.currentTimeMillis())
        if (asked > 0) showNewEpisodes(prof, followed)
        android.util.Log.i("FluxHome", "episodios nuevos: ${followed.size} series seguidas, $asked consultadas, ${newEpisodes.value.size} con nuevos")
    }

    init {
        viewModelScope.launch {
            combine(playlists.filterNotNull().map { l -> l.map { it.id } }.distinctUntilChanged(), store.profileFlow) { _, p -> p }
                .collectLatest {
                    newEpisodes.value = emptyList(); com.danilo.fluxiptv.data.NewEpisodes.badges.clear()
                    delay(5_000)
                    while (true) {
                        try { checkEpisodes() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) {}
                        delay(20 * 60_000L)
                    }
                }
        }
    }

    fun setActive(id: Long) = prefs.update { it.copy(activePlaylistId = id) }

    fun toggleFavorite(s: Stream, done: (Boolean) -> Unit) {
        viewModelScope.launch { done(repo.toggleFavorite(s)) }
    }

    fun openSeries(s: Stream) {
        seriesOpen.value = s
        seriesUi.value = SeriesUi.Loading
        // la lista del título (puede venir de otra lista, elegida en "¿Dónde verla?")
        val p = playlistOf(s) ?: return
        viewModelScope.launch {
            seriesUi.value = try {
                SeriesUi.Ready(repo.seriesInfo(p, s.streamId).also { if (seriesOpen.value === s) episodesSeen(s, it) })
            } catch (e: Exception) {
                SeriesUi.Error(com.danilo.fluxiptv.data.Repository.friendly(e))
            }.takeIf { seriesOpen.value === s } ?: return@launch   // se cambió de versión antes de que llegara
        }
    }

    fun closeSeries() { seriesOpen.value = null; if (!backToDetail()) backToPicker() }

    fun deletePlaylist(id: Long) = viewModelScope.launch {
        repo.deletePlaylist(id)
        if (settings.value.activePlaylistId == id) prefs.update { it.copy(activePlaylistId = -1) }
    }
}
