package com.danilo.fluxiptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.Tmdb
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

/** Un título (película o serie) con todas las versiones encontradas en las listas */
data class TitleGroup(val kind: String, val title: String, val sources: List<Stream>) {
    val listCount get() = sources.distinctBy { it.playlistId }.size

    /** «Moana (2016)»: con el año si alguna lista lo dice, para distinguir las que se llaman igual */
    val label: String get() = VodName.of(sources[0].name).title + (sources.firstNotNullOfOrNull { CrossCatalog.yearOf(it.name) }?.let { " ($it)" } ?: "")
}

/**
 * Buscar un título en TODAS las listas y elegir dónde verlo.
 *
 * Las películas y series se agrupan por nombre limpio ([matchKey]: sin idioma, año ni calidad), así
 * "Dune 2 (2024) 4K" de una lista y "LAT - Dune 2" de otra quedan juntas. La lista maestra no se
 * recorre: sus títulos son copias de las otras y saldrían repetidos.
 */
object CrossCatalog {
    private fun lists(vm: MainViewModel): List<Playlist> =
        vm.playlists.value.orEmpty().filter { it.type != PlaylistType.MASTER }

    internal fun visible(vm: MainViewModel, s: Stream) = s.categoryId !in vm.store.blocked(s.playlistId, s.kind)

    /** Búsqueda por texto: películas y series de todas las listas, agrupadas por título */
    suspend fun search(vm: MainViewModel, q: String): List<TitleGroup> = withContext(Dispatchers.Default) {
        val pls = lists(vm)
        val order = pls.withIndex().associate { (i, p) -> p.id to i }
        val (clean, year) = TitleSearch.query(q)
        // solo un año o una marca («1917», «4K»): no queda nombre limpio, se busca el texto tal cual
        if (clean.isEmpty()) return@withContext group(vm.repo.library.searchVodAll(q).filter { it.playlistId in order && visible(vm, it) }, order)
        val out = listOf(Kind.MOVIE, Kind.SERIES).flatMap { kind ->
            readCategories(vm, kind)
            val idx = pls.map { it.id to indexOf(vm, it.id, kind) }
            val keys = TitleSearch.pick(idx.flatMapTo(HashSet()) { it.second.keys }, q, 100)
            group(load(vm, kind, idx, keys).filter { sameYear(yearOf(it.name), year) }, order, keys)
        }
        out.take(200)
    }

    /**
     * Lo mismo con otro nombre: «Vaiana» en unas listas es «Moana» en otras. Los nombres los da TMDB; se agregan los
     * títulos que no salieron ya en [have].
     */
    suspend fun searchOtherNames(vm: MainViewModel, q: String, have: List<TitleGroup>): List<TitleGroup> = withContext(Dispatchers.Default) {
        val names = Tmdb.otherNames(vm.settings.value.tmdbKey, q)
        if (names.isEmpty()) return@withContext have
        val seen = have.flatMapTo(HashSet()) { g -> g.sources.map { "${it.playlistId}:${it.kind}:${it.streamId}" } }
        val extra = listOf(Kind.MOVIE, Kind.SERIES).flatMap { kind ->
            val t = names.filter { it.first == (kind == Kind.SERIES) }.map { it.second }
            inLists(vm, kind, t.map { it.names }) { i, s ->
                "${s.playlistId}:${s.kind}:${s.streamId}" !in seen && sameYear(yearOf(s.name), t[i].year)
            }
        }
        // los que se llaman justo como se escribió, después los del otro nombre, y al final los demás
        val clean = TitleSearch.query(q).first
        val (exact, rest) = have.partition { g -> matchKey(g.sources[0].name) == clean }
        exact + extra + rest
    }

    /** Los títulos con esos nombres limpios, en todas las listas */
    private suspend fun load(vm: MainViewModel, kind: String, idx: List<Pair<Long, Map<String, List<String>>>>, keys: List<String>): List<Stream> =
        idx.flatMap { (pid, m) ->
            keys.flatMap { m[it].orEmpty() }.distinct().chunked(500).flatMap { vm.repo.library.listByIds(pid, kind, it) }
        }.filter { visible(vm, it) }

    /** Agrupa por título; con [keys], en ese orden */
    private fun group(found: List<Stream>, order: Map<Long, Int>, keys: List<String>? = null): List<TitleGroup> {
        val groups = LinkedHashMap<String, MutableList<Stream>>()
        for (s in found) groups.getOrPut(s.kind + ":" + matchKey(s.name).ifEmpty { s.name.lowercase() }) { ArrayList() } += s
        val sorted = if (keys == null) groups.values.toList() else keys.withIndex().associate { (i, k) -> k to i }.let { at ->
            groups.values.sortedBy { at[matchKey(it[0].name)] ?: Int.MAX_VALUE }
        }
        return sorted.flatMap { splitByYear(it) }.map { l -> TitleGroup(l[0].kind, l[0].name, sortSources(l, order)) }
            .sortedBy { if (it.kind == Kind.MOVIE) 0 else 1 }   // estable: dentro de cada tipo, el orden del panel
            .take(150)
    }

    /** Las versiones en el orden de "Mis listas" y, dentro de cada lista, la de mejor calidad primero */
    private fun sortSources(l: List<Stream>, order: Map<Long, Int>): List<Stream> =
        l.sortedWith(compareBy<Stream>({ order[it.playlistId] ?: 99 }, { qualityRank(knownQuality(it)) }))

    private fun qualityRank(q: String?) = when (q) { "4K" -> 0; "1080p" -> 1; "720p" -> 2; null -> 3; else -> 4 }

    // nombre limpio → ids, por lista y tipo; se rehace si cambia la cantidad de títulos o la lista se actualizó
    // (entra un estreno y sale otro título: la cantidad queda igual)
    private val index = HashMap<String, Pair<String, Map<String, List<String>>>>()

    // armarlo toma segundos en la TV: si la búsqueda y Tendencias lo piden a la vez, se arma una sola vez
    private val building = java.util.concurrent.ConcurrentHashMap<String, kotlinx.coroutines.sync.Mutex>()

    private suspend fun indexOf(vm: MainViewModel, pid: Long, kind: String) = indexOf(vm.repo, vm.playlists.value?.find { it.id == pid }?.lastUpdated, pid, kind)

    private suspend fun indexOf(repo: com.danilo.fluxiptv.data.Repository, updated: Long?, pid: Long, kind: String): Map<String, List<String>> {
        val lock = building.getOrPut("$pid:$kind") { kotlinx.coroutines.sync.Mutex() }
        lock.lock()
        try { return buildIndex(repo, updated, pid, kind) } finally { lock.unlock() }
    }

    private suspend fun buildIndex(repo: com.danilo.fluxiptv.data.Repository, updated: Long?, pid: Long, kind: String): Map<String, List<String>> {
        val k = "$pid:$kind"
        val n = "${repo.library.countOfKind(pid, kind)}:$updated"
        synchronized(index) { index[k]?.let { if (it.first == n) return it.second } }
        val m = HashMap<String, MutableList<String>>()
        for (st in repo.library.namesOfKind(pid, kind)) {
            val key = matchKey(st.name)
            if (key.isNotEmpty()) m.getOrPut(key) { ArrayList(2) } += st.streamId
        }
        synchronized(index) { index[k] = n to m }
        return m
    }

    /** Lo más visto de la semana (TMDB) que esté en alguna lista, en el orden de TMDB */
    suspend fun trending(vm: MainViewModel, kind: String): List<TitleGroup> = withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
        val t = Tmdb.trending(vm.getApplication<android.app.Application>(), vm.settings.value.tmdbKey, kind == Kind.SERIES)
        inLists(vm, kind, t.map { it.names }) { i, s -> sameYear(yearOf(s.name), t[i].year) }
    }

    /** Series estrenadas en los últimos 90 días (TMDB) que estén en alguna lista: la más reciente primero */
    suspend fun newSeries(vm: MainViewModel): List<TitleGroup> = withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
        val shows = Tmdb.premieres(vm.getApplication<android.app.Application>(), vm.settings.value.tmdbKey).sortedByDescending { it.air }
        inLists(vm, Kind.SERIES, shows.map { it.names }) { i, s -> isPremiere(s.name, s.added, shows[i].air) }
    }

    /** Lo de un actor que está en alguna lista: primero las películas, en el orden de [credits] */
    suspend fun ofPerson(vm: MainViewModel, credits: List<Pair<Boolean, Tmdb.Trend>>): List<TitleGroup> = withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
        listOf(Kind.MOVIE, Kind.SERIES).flatMap { kind ->
            val t = credits.filter { it.first == (kind == Kind.SERIES) }.map { it.second }
            inLists(vm, kind, t.map { it.names }, max = 100) { i, s -> sameYear(yearOf(s.name), t[i].year) }
        }
    }

    /** Títulos de TMDB que están en alguna lista, en su orden */
    suspend fun having(vm: MainViewModel, kind: String, t: List<Tmdb.Trend>, max: Int): List<TitleGroup> = withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
        inLists(vm, kind, t.map { it.names }, max) { i, s -> sameYear(yearOf(s.name), t[i].year) }
    }

    /** Cada película de la saga con las versiones que tienes (null = no está en ninguna lista) */
    suspend fun sagaIn(vm: MainViewModel, saga: Tmdb.Saga): List<Pair<Tmdb.SagaPart, TitleGroup?>> = withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
        val at = ArrayList<Int>()
        val found = inLists(vm, Kind.MOVIE, saga.parts.map { it.title.names }, 60, at) { i, s -> sameYear(yearOf(s.name), saga.parts[i].title.year) }
        saga.parts.mapIndexed { i, p -> p to at.indexOf(i).takeIf { it >= 0 }?.let { found[it] } }
    }

    /** Películas de una lista con ese nombre limpio (para marcar lo visto en otra) */
    suspend fun moviesNamed(vm: MainViewModel, pid: Long, keys: Collection<String>): List<Stream> {
        val idx = indexOf(vm, pid, Kind.MOVIE)
        return keys.flatMap { idx[it].orEmpty() }.distinct().chunked(500).flatMap { vm.repo.library.listByIds(pid, Kind.MOVIE, it) }
    }

    // "lista:tipo:categoría" → idioma que dice el nombre de la categoría («PELICULAS SUBTITULADAS»)
    private val catLangs = java.util.concurrent.ConcurrentHashMap<String, String>()
    private val catsRead = java.util.concurrent.ConcurrentHashMap<String, Long>()

    private suspend fun readCategories(vm: MainViewModel, kind: String) = readCategories(vm.repo, lists(vm), kind)

    private suspend fun readCategories(repo: com.danilo.fluxiptv.data.Repository, pls: List<Playlist>, kind: String) {
        for (p in pls) {
            if (catsRead.put("${p.id}:$kind", p.lastUpdated) == p.lastUpdated) continue
            for (c in repo.library.categoriesOf(p.id, kind)) VodLang.ofCategory(c.name)?.let { catLangs["${p.id}:$kind:${c.categoryId}"] = it }
        }
    }

    /** Idioma de una versión: lo que diga su nombre o, si no dice nada, su categoría */
    fun tagsOf(s: Stream): List<String> =
        versionTags(s.name).ifEmpty { listOfNotNull(catLangs["${s.playlistId}:${s.kind}:${s.categoryId}"]) }

    private val YEAR_TAG = Regex("[(\\[]((?:19|20)\\d{2})[)\\]]")

    private val YEAR_END = Regex("\\s[-–|]\\s*((?:19|20)\\d{2})\\s*$")

    /** El año que la lista le puso al título: «Moana (2016)». Suelto no cuenta: «Blade Runner 2049» */
    fun yearOf(name: String): Int? = (YEAR_TAG.findAll(name).lastOrNull() ?: YEAR_END.find(name))?.groupValues?.get(1)?.toInt()

    /** ¿Puede ser la misma? Un año de diferencia sí (festivales, otro país); si uno no se sabe, también */
    fun sameYear(a: Int?, b: Int?): Boolean = a == null || b == null || kotlin.math.abs(a - b) <= 1

    /** Las que pueden ser la película de [year] (las que se llaman igual y dicen otro año son otras) */
    fun sameWork(l: List<Stream>, year: Int?): List<Stream> = l.filter { sameYear(yearOf(it.name), year) }

    /**
     * Títulos con el mismo nombre, separados por película: un grupo por año. Los que no dicen el año van con el
     * único que haya; si hay varios no se sabe de cuál son y quedan aparte (así no se pierde ninguno).
     */
    fun splitByYear(l: List<Stream>): List<List<Stream>> {
        val years = l.mapNotNull { yearOf(it.name) }.distinct().sorted()
        // años seguidos = la misma película
        val first = HashMap<Int, Int>()
        var start = 0
        for (y in years) { if (first.isEmpty() || y - start > 1) start = y; first[y] = start }
        if (first.values.distinct().size < 2) return listOf(l)
        return l.groupBy { s -> yearOf(s.name)?.let { first[it] } }.values.toList()
    }

    /**
     * ¿Es la serie que se estrenó el día [air] y no una antigua que se llama igual? No, si el nombre trae otro
     * año o si la lista no la toca desde antes del estreno. [added] = 0: la lista no lo informa.
     */
    fun isPremiere(name: String, added: Long, air: Long): Boolean {
        val cal = java.util.Calendar.getInstance(java.util.TimeZone.getTimeZone("UTC")).apply { timeInMillis = air * 1000 }
        val year = YEAR_TAG.find(name)?.groupValues?.get(1)?.toInt()
        if (year != null && kotlin.math.abs(year - cal.get(java.util.Calendar.YEAR)) > 1) return false
        return added <= 0 || added >= air - 30 * 86_400L
    }

    /**
     * Los que no están ya en otro título, y los anota en [used]. Un «Moana» sin año calza con la de 2016 y con la de
     * 2026: en las dos, la fila tenía dos veces la misma clave y la app se cerraba (26/12/2026, buscando «vaiana»).
     */
    internal fun fresh(l: List<Stream>, used: MutableSet<String>): List<Stream> = l.filter { used.add("${it.playlistId}:${it.streamId}") }

    /** Los títulos (cada uno con sus nombres posibles) que están en alguna lista, en el mismo orden; hasta [max] */
    private suspend fun inLists(vm: MainViewModel, kind: String, titles: List<List<String>>, max: Int = 30, at: MutableList<Int>? = null, keep: (Int, Stream) -> Boolean = { _, _ -> true }): List<TitleGroup> {
        if (titles.isEmpty()) return emptyList()
        val pls = lists(vm)
        val order = pls.withIndex().associate { (i, p) -> p.id to i }
        readCategories(vm, kind)
        val idx = pls.map { it.id to indexOf(vm, it.id, kind) }
        val out = ArrayList<TitleGroup>()
        val used = HashSet<String>()      // dos títulos de TMDB que calzan con los mismos videos: uno solo
        for ((i, names) in titles.withIndex()) {
            val keys = names.map { matchKey(it) }.filter { it.isNotEmpty() }.distinct()
            val streams = idx.flatMap { (pid, m) ->
                val ids = keys.flatMap { m[it].orEmpty() }.distinct()
                if (ids.isEmpty()) emptyList() else vm.repo.library.listByIds(pid, kind, ids)
            }.filter { visible(vm, it) && keep(i, it) }.let { fresh(it, used) }
            if (streams.isEmpty()) continue
            out += TitleGroup(kind, names.first(), sortSources(streams, order)); at?.add(i)
            if (out.size >= max) break
        }
        return out
    }

    /** "Latino", "Subtitulada"… según lo que diga el nombre de esa versión */
    fun versionTags(name: String): List<String> {
        // las palabras largas valen en cualquier parte; las cortas, solo en las marcas («Emily en París» no es inglés)
        val long = Regex("[^\\p{L}]+").split(name).filter { it.length >= 6 && it.uppercase() in LONG_LANG }
        return langTags(VodName.marksOf(name) + " " + long.joinToString(" "))
    }
    private val LONG_LANG = setOf("LATINO", "CASTELLANO", "SUBTITULADA", "SUBTITULADO", "INGLES")

    internal fun langTags(name: String): List<String> {
        val words = HashSet<String>()
        val sb = StringBuilder()
        for (c in name.uppercase() + " ") if (c.isLetterOrDigit()) sb.append(c) else { if (sb.isNotEmpty()) words += sb.toString(); sb.setLength(0) }
        return buildList {
            if (words.any { it == "LAT" || it == "LATINO" || it == "LATAM" }) add("Latino")
            if (words.any { it == "CAST" || it == "CASTELLANO" || it == "ESP" }) add("Castellano")
            if (words.any { it == "SUB" || it == "SUBT" || it == "SUBTITULADA" || it == "SUBTITULADO" || it == "VOSE" }) add("Subtitulada")
            if (words.any { it == "DUAL" }) add("Dual")
            if (words.any { it == "ENG" || it == "EN" || it == "INGLES" }) add("Inglés")
        }
    }

    /**
     * Las versiones de una película para la ficha: la abierta siempre está (una vez), la de mejor calidad
     * conocida primero y, a igual calidad, en el orden de "Mis listas".
     */
    fun orderVersions(found: List<Stream>, opened: Stream, listOrder: Map<Long, Int>, quality: (Stream) -> String?): List<Stream> =
        (listOf(opened) + found).distinctBy { "${it.playlistId}:${it.streamId}" }
            .sortedWith(compareBy<Stream>({ qualityRank(quality(it)) }, { listOrder[it.playlistId] ?: 99 }))

    /** La mejor versión de un título: en tu idioma, la de mejor calidad conocida; a igual calidad, la primera (orden de "Mis listas") */
    fun best(sources: List<Stream>, quality: (Stream) -> String?): Stream? =
        sources.minWithOrNull(compareBy({ VodLang.rank(tagsOf(it), VodLang.current) }, { qualityRank(quality(it)) }))

    /**
     * La misma película o serie en todas las listas (por nombre limpio), para elegir versión en la ficha.
     * [year]: el que muestra la ficha, por si el nombre no lo dice; las de otro año no son la misma.
     */
    suspend fun versionsOf(vm: MainViewModel, s: Stream, year: Int?): List<Stream> = withContext(com.danilo.fluxiptv.data.BgWork.dispatcher) {
        val key = matchKey(s.name)
        readCategories(vm, s.kind)
        if (key.isEmpty()) return@withContext listOf(s)
        // también con su otro nombre: «Dexter: Resurrection»
        val keys = SharedProgress.Alias.of((if (s.kind == Kind.SERIES) "e|" else "m|") + key).map { it.substring(2) }
        val pls = lists(vm)
        val order = pls.withIndex().associate { (i, p) -> p.id to i }
        val found = pls.flatMap { p ->
            val idx = indexOf(vm, p.id, s.kind)
            val ids = keys.flatMap { idx[it].orEmpty() }.distinct()
            if (ids.isEmpty()) emptyList() else vm.repo.library.listByIds(p.id, s.kind, ids)
        }.filter { visible(vm, it) }
        orderVersions(sameWork(found, yearOf(s.name) ?: year), s, order, ::knownQuality)
    }

    /**
     * Las versiones de un título en todas las listas, para el reproductor (no tiene la pantalla principal a mano). Si no
     * se sabe el año y hay de varios, ninguna: podría ser otra película con el mismo nombre.
     */
    suspend fun versionsNamed(repo: com.danilo.fluxiptv.data.Repository, store: com.danilo.fluxiptv.data.UserStore, name: String, kind: String, year: Int?): List<Stream> {
        val key = matchKey(name).ifEmpty { return emptyList() }
        val pls = repo.playlists.first().filter { it.type != PlaylistType.MASTER }
        val order = pls.withIndex().associate { (i, p) -> p.id to i }
        readCategories(repo, pls, kind)
        val keys = SharedProgress.Alias.of((if (kind == Kind.SERIES) "e|" else "m|") + key).map { it.substring(2) }
        val found = pls.flatMap { p ->
            val idx = indexOf(repo, p.lastUpdated, p.id, kind)
            keys.flatMap { idx[it].orEmpty() }.distinct().ifEmpty { null }?.let { repo.library.listByIds(p.id, kind, it) }.orEmpty()
        }.filter { it.categoryId !in store.blocked(it.playlistId, kind) }
        if (year == null && splitByYear(found).size > 1) return emptyList()
        return sortSources(sameWork(found, year), order)
    }

    /** Un título de la búsqueda o de Tendencias: abre la ficha con su mejor versión (ahí se elige otra) */
    fun openTitle(vm: MainViewModel, g: TitleGroup) {
        best(g.sources, ::knownQuality)?.let { open(vm, it) }
    }

    fun open(vm: MainViewModel, s: Stream) { if (s.kind == Kind.SERIES) vm.openSeries(s) else vm.openMovie(s) }
}

/** "¿Dónde verla?": cada lista y versión donde está el título. Con una sola, se abre directo. */
@Composable
fun SourcePicker(vm: MainViewModel, g: TitleGroup, onDismiss: () -> Unit) {
    if (g.sources.size == 1) {
        LaunchedEffect(g) { onDismiss(); CrossCatalog.open(vm, g.sources[0]) }
        return
    }
    val names = remember(g) { vm.playlists.value.orEmpty().associate { it.id to it.name } }
    val first = remember { FocusRequester() }
    // al volver del detalle, el foco queda en la versión que se había elegido
    val startAt = remember(g) { g.sources.indexOfFirst { it.playlistId == vm.lastPicked?.playlistId && it.streamId == vm.lastPicked?.streamId }.coerceAtLeast(0) }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FluxColors.Surface,
        title = {
            Column {
                Text("¿Dónde verla?", fontWeight = FontWeight.Bold)
                Text(g.title, color = FluxColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            val listState = androidx.compose.foundation.lazy.rememberLazyListState(startAt)
            LazyColumn(Modifier.heightIn(max = 380.dp), state = listState, verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(g.sources, key = { _, s -> "${s.playlistId}:${s.streamId}" }) { i, s ->
                    val shape = RoundedCornerShape(12.dp)
                    FocusBox(
                        // Atrás desde el detalle vuelve aquí, para cambiar de lista al tiro
                        onClick = { onDismiss(); vm.pickReturn = g; vm.lastPicked = s; CrossCatalog.open(vm, s) },
                        shape = shape, bar = true,
                        modifier = Modifier.fillMaxWidth().then(if (i == startAt) Modifier.focusRequester(first) else Modifier),
                    ) { _ ->
                        Row(Modifier.padding(horizontal = 12.dp, vertical = 9.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(names[s.playlistId] ?: "Lista", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(s.name, color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                            CrossCatalog.tagsOf(s).forEach {
                                Text(it, color = FluxColors.Accent, fontSize = 12.sp, modifier = Modifier.padding(start = 8.dp))
                            }
                            // la resolución real de esa versión: se lee del archivo (de a una) y aparece cuando llega
                            val q by produceState(knownQuality(s), s.playlistId, s.streamId) {
                                probeQuality(vm, s)?.let { value = it }
                            }
                            q?.let { QualityBadge(it, Modifier.padding(start = 10.dp), fontSize = 12) }
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        },
        confirmButton = {},
        dismissButton = { TvButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

/** Póster de un título encontrado en las listas, con cuántas listas lo tienen */
@Composable
fun TitlePoster(vm: MainViewModel, g: TitleGroup, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val s = g.sources[0]
    val series = g.kind == Kind.SERIES
    val meta by produceState(Tmdb.cached(s.name, series), s.name) { value = vm.meta(s.name, series) }
    val shape = RoundedCornerShape(14.dp)
    // vista o a medias, en cualquiera de las listas
    val shared by vm.shared.collectAsState()
    val seen = remember(shared, g) {
        if (series) null else g.sources.firstNotNullOfOrNull { v -> shared.last(v.playlistId, "${v.kind}:${v.streamId}", SharedProgress.movie(v.name))?.frac }
    }
    // la mejor resolución entre sus versiones: la ya conocida al tiro; al posarse en el póster se lee del archivo
    var quality by remember(g) { mutableStateOf(g.sources.fold(null as String?) { acc, v -> betterQuality(acc, knownQuality(v)) }) }
    FocusBox(onClick = onClick, shape = shape, scaleOnFocus = 1.05f, modifier = modifier.width(120.dp)) { focused ->
        LaunchedEffect(focused, g) {
            if (!focused) return@LaunchedEffect
            kotlinx.coroutines.delay(350)   // pasando rápido por la fila no se lee nada
            probeQuality(vm, s)?.let { quality = betterQuality(quality, it) }
        }
        Column(Modifier.padding(3.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).glass(shape)) {
                Logo(meta?.poster ?: s.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = g.title)
                quality?.let { q ->
                    Text(q, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.ExtraBold,
                        modifier = Modifier.align(Alignment.BottomStart).padding(5.dp)
                            .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(5.dp))
                            .border(1.dp, Color.White.copy(alpha = 0.8f), RoundedCornerShape(5.dp))
                            .padding(horizontal = 5.dp, vertical = 1.dp))
                }
                if (g.listCount > 1) Text(
                    "${g.listCount} listas", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopEnd).padding(5.dp)
                        .background(Color.Black.copy(alpha = 0.7f), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp),
                )
                if (seen == 1f) WatchedBadge(Modifier.align(Alignment.TopStart).padding(5.dp))
                else if (seen != null) WatchBar(seen, Modifier.align(Alignment.BottomStart))
            }
            Spacer(Modifier.height(4.dp))
            Text(meta?.title ?: remember(g.title) { VodName.of(g.title).title }, color = Color.White, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
