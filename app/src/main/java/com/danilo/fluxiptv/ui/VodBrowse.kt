@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.danilo.fluxiptv.ui

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.offset
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.focusGroup

import androidx.compose.ui.focus.focusProperties

import androidx.compose.ui.draw.alpha

import androidx.compose.foundation.clickable

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.material.icons.filled.Star
import kotlinx.coroutines.launch
import kotlinx.coroutines.async
import kotlinx.coroutines.sync.withLock
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.coroutineScope
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Stream

/** Lo que muestra la portada: la ficha del panel Xtream, completada con TMDB si hay clave */
data class VodCard(
    val title: String,
    val year: String?,
    val rating: String?,
    val duration: String?,
    val genres: String?,
    val cast: String?,
    val director: String?,
    val plot: String?,
    val backdrop: String?,
    /** calidad de imagen: "4K", "1080p", "720p", "SD" (null = no se sabe) */
    val quality: String? = null,
    /** el panel ya informó el tamaño del video: no hace falta leer el archivo */
    val qualityKnown: Boolean = false,
)

/**
 * Calidad de imagen de una película o serie. Primero el tamaño real que informa el panel (bloque
 * "video" de la ficha); si no lo informa, lo que diga el nombre ("4K", "1080p", "FHD", "HD"…).
 */
fun videoQuality(w: Int, h: Int, name: String?): String? {
    if (h > 0 || w > 0) return when {
        h >= 1600 || w >= 3000 -> "4K"
        h >= 900 || w >= 1700 -> "1080p"
        h >= 600 || w >= 1200 -> "720p"
        else -> "SD"
    }
    val n = name?.uppercase() ?: return null
    return when {
        com.danilo.fluxiptv.data.Rx.q4k.containsMatchIn(n) -> "4K"
        com.danilo.fluxiptv.data.Rx.q1080.containsMatchIn(n) -> "1080p"
        com.danilo.fluxiptv.data.Rx.q720.containsMatchIn(n) -> "720p"
        com.danilo.fluxiptv.data.Rx.qSd.containsMatchIn(n) -> "SD"
        else -> null
    }
}

/** Título enfocado y su posición dentro de la fila (para el contador "2 / 563") */
data class VodFocus(val stream: Stream, val index: Int, val total: Int, val list: List<Stream> = emptyList())

private fun fmtDuration(min: Int?): String? = when {
    min == null || min <= 0 -> null
    min >= 60 -> "${min / 60} h ${min % 60} min"
    else -> "$min min"
}

private fun fmtRating(r: String?): String? =
    r?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }?.let { String.format(java.util.Locale.US, "%.1f", it) }

/**
 * Catálogo por nombre limpio, para cruzarlo con las tendencias. Armarlo con 17 mil películas toma
 * un par de segundos en la TV: se guarda y se rehace solo si cambia la cantidad de títulos.
 */
/**
 * Filas de Películas/Serie (tendencias, recién agregados, por género): se guardan 30 min por lista y
 * tipo, junto con la cantidad de títulos (si la lista se actualiza, cambia y se rehacen). Al volver a
 * la pestaña aparecen al tiro y no se relee el catálogo; el cálculo corre una sola vez aunque se
 * cambie de pestaña rápido (antes se acumulaban y ocupaban los 4 núcleos: tirones de 60-90 ms).
 */
private val topRowsCache = com.danilo.fluxiptv.data.ScreenCache<Pair<Int, Map<String, Pair<String, List<Stream>?>>>>(30 * 60_000L)
private val autoRowsCache = com.danilo.fluxiptv.data.ScreenCache<Pair<Int, Map<String, Pair<String, List<String>>>>>(30 * 60_000L)
private val rowsInFlight = HashMap<String, kotlinx.coroutines.Deferred<Any?>>()
@Suppress("UNCHECKED_CAST")
private suspend fun <T> onceAtATime(vm: MainViewModel, key: String, block: suspend () -> T): T {
    val d = synchronized(rowsInFlight) {
        rowsInFlight[key]?.takeIf { it.isActive } ?: vm.viewModelScope.async(kotlinx.coroutines.Dispatchers.Default) {
            try { block() } finally { synchronized(rowsInFlight) { rowsInFlight.remove(key) } }
        }.also { rowsInFlight[key] = it as kotlinx.coroutines.Deferred<Any?> }
    }
    return d.await() as T
}

private val nameIndexCache = HashMap<String, Pair<Int, Map<String, List<com.danilo.fluxiptv.data.StreamName>>>>()
/** De los que se llaman igual, el de [year]: primero el que lo dice, después uno que no diga el año; los de otro año, no */
internal fun pickByYear(l: List<com.danilo.fluxiptv.data.StreamName>, year: Int?): com.danilo.fluxiptv.data.StreamName? {
    if (year == null) return l.firstOrNull()
    val ok = l.filter { CrossCatalog.sameYear(CrossCatalog.yearOf(it.name), year) }
    return ok.firstOrNull { CrossCatalog.yearOf(it.name) != null } ?: ok.firstOrNull()
}

/** nombre limpio → títulos que se llaman así */
private suspend fun nameIndex(vm: MainViewModel, pid: Long, kind: String): Map<String, List<com.danilo.fluxiptv.data.StreamName>> {
    val k = "$pid:$kind"
    val n = vm.repo.library.countOfKind(pid, kind)
    synchronized(nameIndexCache) { nameIndexCache[k]?.let { if (it.first == n) return it.second } }
    // se arma fuera de la pantalla: si la pantalla deja de esperar (3 s), igual termina y queda guardado
    return vm.viewModelScope.async(kotlinx.coroutines.Dispatchers.Default) {
        val m = HashMap<String, MutableList<com.danilo.fluxiptv.data.StreamName>>()
        for (st in vm.repo.library.namesOfKind(pid, kind)) m.getOrPut(matchKey(st.name)) { ArrayList(1) } += st
        synchronized(nameIndexCache) { nameIndexCache[k] = n to m }
        m as Map<String, List<com.danilo.fluxiptv.data.StreamName>>
    }.await()
}

/**
 * Las filas de arriba. Tendencias que no alcanza a llegar ([trend] = null) guarda su lugar con siluetas: al llegar se
 * llena ahí mismo y las demás no se corren. Si al final no trae nada, queda vacía (sin alto) en el mismo lugar.
 */
internal fun topRowsOf(trend: List<Stream>?, waitTrend: Boolean, newest: List<Stream>): Map<String, Pair<String, List<Stream>?>> {
    val out = LinkedHashMap<String, Pair<String, List<Stream>?>>()
    if (waitTrend) out[TOP_PREFIX + "trend"] = "Tendencias" to trend?.takeIf { it.size >= 3 }.let { if (trend != null) it.orEmpty() else null }
    if (newest.size >= 3) out[TOP_PREFIX + "new"] = "Recién agregados" to newest
    return out
}

/** id de las filas automáticas que van arriba de todo */
private const val TOP_PREFIX = "__top:"

/** Nombre para cruzar TMDB con el catálogo: sin prefijo de idioma, año, calidad, tildes ni signos */
// letra por letra, sin expresiones regulares: con 14–17 mil títulos, las expresiones tomaban 10 s en la TV
internal fun matchKey(raw: String): String {
    var s = raw
    // prefijo de idioma o país: "ES - ", "LAT | "
    val sep = s.indexOfFirst { it == '-' || it == '|' }
    if (sep in 2..4 && s.substring(0, sep).trim().let { p -> p.length in 2..3 && p.all { it.isUpperCase() } }) s = s.substring(sep + 1)
    val sb = StringBuilder(s.length)
    var depth = 0
    for (c in s) when {
        c == '(' || c == '[' -> depth++
        c == ')' || c == ']' -> if (depth > 0) depth--
        depth > 0 -> {}
        c in '\u0300'..'\u036f' -> {}   // tilde escrita aparte de su letra («ó» en dos caracteres)
        else -> { val l = foldChar(c); sb.append(if (l in 'a'..'z' || l in '0'..'9') l else ' ') }
    }
    return sb.split(' ').filter { w ->
        w.isNotEmpty() && w !in DROP_WORDS &&
            !(w.length == 4 && (w.startsWith("19") || w.startsWith("20")) && w.all { it.isDigit() })   // año
    }.joinToString(" ")
}
private val DROP_WORDS = setOf("4k", "uhd", "fhd", "hd", "sd", "1080p", "720p", "hevc", "x265", "h264", "latino",
    "castellano", "subtitulado", "subtitulada", "dual", "multi", "vose", "cam", "ts")
private fun foldChar(c: Char): Char = when (val l = c.lowercaseChar()) {
    'á', 'à', 'ä', 'â', 'ã' -> 'a'; 'é', 'è', 'ë', 'ê' -> 'e'; 'í', 'ì', 'ï', 'î' -> 'i'
    'ó', 'ò', 'ö', 'ô', 'õ' -> 'o'; 'ú', 'ù', 'ü', 'û' -> 'u'; 'ñ' -> 'n'; 'ç' -> 'c'
    else -> l
}

/** Fichas ya armadas (por título): volver a uno ya visto, o a uno precargado, es instantáneo */
private val cardCache = java.util.concurrent.ConcurrentHashMap<String, VodCard>()
// con la lista: el mismo número de película en dos listas es otra película (antes se mezclaban)
private fun cardKey(s: Stream) = "${s.playlistId}:${s.kind}:${s.streamId}"

// sin imagen de fondo hasta tener la buena (antes salía el póster recortado y luego cambiaba: dos saltos y dos descargas)
private fun basicCard(s: Stream) = VodCard(VodName.of(s.name).title, null, fmtRating(s.rating), null, null, null, null, s.plot, null,
    quality = videoQuality(0, 0, s.name))

/** Ficha completa: el panel y TMDB se piden A LA VEZ (antes uno tras otro: el doble de espera) */
private suspend fun loadVodCard(vm: MainViewModel, s: Stream, isSeries: Boolean): VodCard = coroutineScope {
    cardCache[cardKey(s)]?.let { return@coroutineScope it }
    val p = vm.playlistOf(s)   // la lista de ESA película (puede venir de otra desde el Inicio)
    val provJob = async { if (p != null) vm.repo.vodInfo(p, s) else null }
    val tmJob = async { try { vm.meta(s.name, isSeries) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null } }
    val prov = provJob.await()
    val tm = tmJob.await()
    val card = VodCard(
        title = tm?.title ?: VodName.of(prov?.title?.takeIf { it.isNotBlank() } ?: s.name).title,
        year = prov?.year ?: tm?.year,
        rating = fmtRating(prov?.rating) ?: tm?.rating?.let { fmtRating(it.toString()) } ?: fmtRating(s.rating),
        duration = fmtDuration(prov?.durationMin ?: tm?.runtime),
        // el panel a veces lo manda en inglés ("Action & Adventure"): se pasa a español
        genres = prov?.genre?.let { g -> com.danilo.fluxiptv.data.Genres.split(g).distinct().joinToString(", ").ifBlank { g } }
            ?: tm?.genres?.take(2)?.joinToString(", ")?.ifBlank { null },
        cast = prov?.cast ?: tm?.cast?.take(5)?.joinToString(", ")?.ifBlank { null },
        director = prov?.director,
        plot = tm?.overview?.ifBlank { null } ?: prov?.plot ?: s.plot,
        backdrop = heroImage(tm?.backdrop ?: prov?.backdrop ?: tm?.poster ?: prov?.poster ?: s.logo),
        quality = videoQuality(prov?.videoW ?: 0, prov?.videoH ?: 0, s.name),
        qualityKnown = (prov?.videoH ?: 0) > 0 || p == null,
    )
    card.also { cardCache[cardKey(s)] = it }
}

/**
 * Calidad leída del archivo (el panel no la informa): se pide APARTE de la ficha, porque leer el
 * comienzo del video es lo más lento (1–3 s) y antes la ficha entera esperaba por ella.
 */
private val qualityCache = java.util.concurrent.ConcurrentHashMap<String, String>()
// de a una lectura a la vez: muchos paneles limitan las conexiones simultáneas de la cuenta
private val probeLock = kotlinx.coroutines.sync.Mutex()
internal suspend fun probeQuality(vm: MainViewModel, s: Stream): String? {
    qualityCache[cardKey(s)]?.let { return it.ifEmpty { null } }
    val p = vm.playlistOf(s) ?: return null
    return probeLock.withLock {
        qualityCache[cardKey(s)]?.let { return@withLock it.ifEmpty { null } }
        val q = vm.repo.videoSize(p, s)?.let { (w, h) -> videoQuality(w, h, null) }
        qualityCache[cardKey(s)] = q ?: ""
        q
    }
}

/** Calidad ya conocida (leída antes) o, si no, la que dice el nombre ("… 4K") */
internal fun knownQuality(s: Stream): String? =
    qualityCache[cardKey(s)]?.takeIf { it.isNotEmpty() } ?: videoQuality(0, 0, s.name)

/** Etiqueta de calidad: "1080p" con borde blanco */
@Composable
internal fun QualityBadge(q: String, modifier: Modifier = Modifier, fontSize: Int = 13) {
    Text(q, color = Color.White, fontSize = fontSize.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 0.5.sp,
        modifier = modifier.border(1.5.dp, Color.White.copy(alpha = 0.85f), RoundedCornerShape(4.dp))
            .padding(horizontal = 7.dp, vertical = 1.dp))
}
/** La mejor de dos calidades ("4K" > "1080p" > "720p" > otras) */
internal fun betterQuality(a: String?, b: String?): String? {
    fun r(q: String?) = when (q) { "4K" -> 0; "1080p" -> 1; "720p" -> 2; null -> 9; else -> 3 }
    return if (r(b) < r(a)) b else a
}
private fun VodCard.withQuality(s: Stream) = qualityCache[cardKey(s)]?.takeIf { it.isNotEmpty() }?.let { copy(quality = it) } ?: this

/** Fondo de TMDB en 780 px en vez de 1280: la mitad de datos y de trabajo para la TV, y se ve igual */
internal fun heroImage(url: String?): String? = url?.replace("/t/p/w1280/", "/t/p/w780/")?.replace("/t/p/original/", "/t/p/w780/")

/** Ficha del título: lo básico de la lista al tiro; luego la completa (o la guardada, si ya se vio) */
@Composable
fun rememberVodCard(vm: MainViewModel, s: Stream?, isSeries: Boolean): VodCard? {
    val card by produceState(s?.let { (cardCache[cardKey(it)] ?: basicCard(it)).withQuality(it) }, s?.streamId) {
        if (s == null) { value = null; return@produceState }
        val full = (cardCache[cardKey(s)] ?: run { value = basicCard(s).withQuality(s); loadVodCard(vm, s, isSeries) }).withQuality(s)
        value = full
        // el panel no informó la calidad: se lee del archivo y se agrega cuando llega
        if (!qualityCache.containsKey(cardKey(s)) && !full.qualityKnown) {
            probeQuality(vm, s)?.let { value = full.copy(quality = it) }
        }
    }
    return card
}

/**
 * Películas y Series en TV: arriba la portada del título enfocado (imagen, datos, reparto,
 * sinopsis) y abajo filas por categoría que se recorren de lado. OK abre el título.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun VodBrowse(
    vm: MainViewModel,
    b: MainViewModel.Browse,
    isSeries: Boolean,
    favIds: Set<String>,
    progress: Map<String, Float>,
    onOpen: (Stream) -> Unit,
    onFav: (Stream) -> Unit,
) {
    val active by b.source.collectAsState()
    val borrowed by b.borrowed.collectAsState()
    var choosing by remember { mutableStateOf(false) }
    val cats by b.categories.collectAsState()
    val favs by b.favorites.collectAsState()
    val tick by vm.store.changes.collectAsState()
    val pid = active?.id ?: return
    // portal: cada categoría llega a medida que se recorre
    val portal = active?.takeIf { it.type == com.danilo.fluxiptv.data.PlaylistType.STALKER }
    val portalVersion by vm.repo.portalVod.version.collectAsState()
    fun portalMore(cat: String) { portal?.let { p -> vm.viewModelScope.launch { vm.repo.portalVod.more(p, b.kind, cat) } } }
    // categorías visibles (sin las ocultas ni las bloqueadas con PIN)
    // filas automáticas, debajo de las categorías del panel: primero por plataforma (Netflix, Max…,
    // según TMDB, que se va revisando en segundo plano) y luego por género (lo informa el panel)
    val ctx = androidx.compose.ui.platform.LocalContext.current
    // arriba de todo: lo más visto de la semana (TMDB) que esté en el catálogo, y lo último agregado.
    // La lista espera a tenerlas (máx. 3 s): si llegaran después quedarían arriba, fuera de la vista,
    // y correrían el número de cada fila (↑/↓ irían a la fila equivocada)
    val topKey = "$pid:${b.kind}"
    val topRows by produceState(topRowsCache.get(topKey)?.second, pid, b.kind) {
        val n = vm.repo.library.countOfKind(pid, b.kind)
        topRowsCache.get(topKey)?.takeIf { it.first == n }?.let { value = it.second; return@produceState }
        val key = vm.settings.value.tmdbKey
        val newest = vm.repo.library.listNewest(pid, b.kind, 40)
        suspend fun trend(): List<Stream> = onceAtATime(vm, "trend:$topKey:$n") {
            val names = com.danilo.fluxiptv.data.Tmdb.trending(ctx, key, b.kind == com.danilo.fluxiptv.data.Kind.SERIES)
            if (names.isEmpty()) return@onceAtATime emptyList()
            val byName = nameIndex(vm, pid, b.kind)
            val ids = names.mapNotNull { t -> t.names.firstNotNullOfOrNull { byName[matchKey(it)]?.let { l -> pickByYear(l, t.year) } }?.streamId }.distinct().take(40)
            val found = vm.repo.library.listByIds(pid, b.kind, ids).associateBy { it.streamId }
            ids.mapNotNull { found[it] }   // en el orden de TMDB
        }
        if (key.isBlank()) { value = topRowsOf(null, false, newest); return@produceState }
        // si tarda más de 3 s (la primera vez se arma el índice de nombres) se muestra lo demás y se sigue esperando
        var got = kotlinx.coroutines.withTimeoutOrNull(3_000) { trend() }?.ifEmpty { null }
        if (got == null) {
            value = topRowsOf(null, true, newest)
            for (wait in longArrayOf(0, 5_000, 20_000)) {   // TMDB pudo fallar: se intenta un par de veces más
                kotlinx.coroutines.delay(wait)
                got = trend().ifEmpty { null }
                if (got != null) break
            }
        }
        value = topRowsOf(got.orEmpty(), true, newest)
        // sin Tendencias no se guarda: la próxima vez se reintenta
        if (got != null) topRowsCache.put(topKey, n to value!!)
    }
    // filas por género (lo informa el panel), debajo de las categorías del panel. Consulta liviana
    // (id y género, sin sinopsis ni nada más); cada fila trae sus títulos recién al aparecer
    val autoKey = remember(pid, b.kind, cats) { "$pid:${b.kind}:" + cats.map { it.categoryId }.sorted().hashCode() }
    val autoRows by produceState(autoRowsCache.get(autoKey)?.second ?: emptyMap(), autoKey) {
        if (portal != null) return@produceState   // ya vienen por género, y aquí solo habría una parte
        val n = vm.repo.library.countOfKind(pid, b.kind)
        autoRowsCache.get(autoKey)?.takeIf { it.first == n }?.let { value = it.second; return@produceState }
        value = onceAtATime(vm, "auto:$autoKey:$n") {
            val visible = cats.mapTo(HashSet()) { it.categoryId }   // nada de categorías ocultas por el panel
            val all = vm.repo.library.genresOfKind(pid, b.kind).filter { it.categoryId in visible }
            val m: Map<String, Pair<String, List<String>>> = com.danilo.fluxiptv.data.Genres.group(all).associateTo(LinkedHashMap()) { (g, l) ->
                (com.danilo.fluxiptv.data.Genres.PREFIX + g.key) to (g.label to l.take(60).map { it.streamId })
            }
            autoRowsCache.put(autoKey, n to m)
            m
        }
    }
    val rowCats = remember(cats, tick, pid, autoRows, topRows) {
        val hidden = vm.store.hidden(pid, b.kind)
        val own = cats.filter { it.categoryId !in hidden && !it.name.startsWith("🔒") }
        val ownKeys = own.mapTo(HashSet()) { com.danilo.fluxiptv.data.Genres.key(cleanCategoryName(it.name)) }
        val rest = autoRows.mapNotNull { (id, v) ->
            if (com.danilo.fluxiptv.data.Genres.key(v.first) in ownKeys) null   // el panel ya tiene esa categoría
            else Category(pid, b.kind, id, v.first, 0, 0)
        }
        // Tendencias y Recién agregados primero (después de Favoritos); el resto, debajo de las del panel
        val top = topRows.orEmpty().map { (id, v) -> Category(pid, b.kind, id, v.first, 0, 0) }
        top + own + rest
    }
    // título con foco y el primero cargado: los lee SOLO la portada (VodHeroArea). Si los leyera esta
    // pantalla, cada flecha volvía a armar todas las filas y sus pósters (150 ms por flecha en la TCL)
    // dónde quedaste (fila y título de cada fila): al abrir una película o serie esta pantalla se
    // cierra; al volver con Atrás se retoma ahí mismo (antes volvía siempre a Tendencias)
    val mem = remember(pid, b.kind) { browseMemory.getOrPut("$pid:${b.kind}") { BrowseMemory() } }
    val returning = remember(pid, b.kind) { mem.returning.also { mem.returning = false } }
    val open: (Stream) -> Unit = remember(onOpen, mem) { { s -> mem.returning = true; onOpen(s) } }
    val focusState = remember { mutableStateOf<VodFocus?>(if (returning) mem.focus else null) }
    val firstLoadedState = remember { mutableStateOf<VodFocus?>(null) }
    // las filas de arriba y abajo se preparan con la pantalla quieta, póster por póster (ver AheadPrefetch)
    @OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState(
        initialFirstVisibleItemIndex = if (returning) mem.row.coerceAtLeast(0) else 0,
        prefetchStrategy = remember { AheadPrefetch(nested = 8) },
    )
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val favOffset = if (favs.isNotEmpty()) 1 else 0
    val rowCount = rowCats.size + favOffset

    // ↑/↓ entre filas los maneja la pantalla: así nunca salta a la barra de arriba por estar la
    // fila anterior fuera de la vista. Cada fila recuerda en qué póster quedaste.
    var focusedRow by remember { mutableStateOf(-1) }
    var pendingRow by remember { mutableStateOf(if (returning) mem.row else -1) }      // fila que debe tomar el foco
    var pendingDir by remember { mutableStateOf(0) }       // -1 subiendo, +1 bajando (para saltar filas vacías)
    // en qué póster quedó cada fila (mapa simple: se lee recién cuando la fila recibe el foco)
    val lastIdx = remember(mem) { if (!returning) mem.lastIdx.clear(); mem.lastIdx }

    // al entrar a una fila, la lista se acomoda para mostrarla ENTERA (con su nombre arriba).
    // Una función por fila, siempre la misma: así las filas no se rearman por recibir una nueva.
    val rowFocusFns = remember { HashMap<Int, (Stream, Int, List<Stream>) -> Unit>() }
    fun rowFocus(row: Int): (Stream, Int, List<Stream>) -> Unit = rowFocusFns.getOrPut(row) {
        { s, i, l ->
            focusState.value = VodFocus(s, i, l.size, l)
            focusedRow = row
            lastIdx[row] = i
            mem.row = row; mem.focus = focusState.value
            if (listState.firstVisibleItemIndex != row || listState.firstVisibleItemScrollOffset != 0) {
                scope.launch { listState.animateScrollToItem(row) }
            }
        }
    }
    fun goToRow(target: Int, dir: Int) {
        if (target !in 0 until rowCount) return
        pendingDir = dir
        pendingRow = target
        scope.launch { listState.animateScrollToItem(target) }
    }
    // una fila vacía no puede tomar el foco: se pasa a la siguiente en la misma dirección
    val skipEmpty: (Int) -> Unit = { row ->
        val next = row + pendingDir
        if (pendingDir != 0 && next in 0 until rowCount) goToRow(next, pendingDir) else pendingRow = -1
    }
    val focusDone: () -> Unit = { pendingRow = -1 }

    // la lista vertical NO se acomoda sola al póster con foco: al moverse hacia el lado, el póster
    // agrandado la hacía bajar un poco y rowFocus la volvía a subir (la fila "saltaba" y se perdía su
    // nombre). Las filas se mueven solo con ↑/↓ (goToRow/rowFocus); las filas horizontales sí se acomodan.
    val rowSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    // "Mostrar todo": la grilla completa de una fila, encima de las filas (que siguen ahí, ocultas: así el
    // foco nunca queda sin dueño y salta a la barra de arriba). Atrás devuelve el foco a la fila y recién
    // entonces se quita la grilla.
    var showAll by remember { mutableStateOf<Pair<String, List<Stream>>?>(null) }
    var closingAll by remember { mutableStateOf(false) }
    var showAllCat by remember { mutableStateOf<String?>(null) }   // categoría de un portal: sigue llegando
    val onShowAll: (String, List<Stream>) -> Unit = remember { { t, l -> showAllCat = null; showAll = t to l } }
    val gridFocus = remember { FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(showAll) {
        if (showAll == null) return@LaunchedEffect
        repeat(15) { androidx.compose.runtime.withFrameNanos { }; if (runCatching { gridFocus.requestFocus() }.isSuccess) return@LaunchedEffect }
    }
    androidx.compose.runtime.LaunchedEffect(closingAll, pendingRow) {
        if (closingAll && pendingRow == -1) { showAll = null; closingAll = false }
    }
    if (showAll != null) androidx.activity.compose.BackHandler {
        if (focusedRow >= 0) { closingAll = true; pendingDir = 0; pendingRow = focusedRow } else showAll = null
    }
    Box(Modifier.fillMaxSize()) {
    val gridOn = showAll != null
    Column(Modifier.fillMaxSize().then(if (gridOn) Modifier.alpha(0f) else Modifier)
        .focusProperties { if (gridOn && !closingAll) enter = { FocusRequester.Cancel } }.focusGroup()) {
        // franja fina con los datos del póster enfocado (sin portada grande, al estilo Flux 2)
        val filter = com.danilo.fluxiptv.ui.moderna.FilterState.of(isSeries)
        // solo se llega subiendo desde los pósters: al entrar en la sección el control va al primer póster
        var inside by remember { mutableStateOf(false) }
        val filterFocus = remember { FocusRequester() }
        var filterWas by remember { mutableStateOf(filter.open) }
        // al cerrar el filtro, el control vuelve a su botón
        androidx.compose.runtime.LaunchedEffect(filter.open) {
            if (filterWas && !filter.open) { inside = true; repeat(3) { kotlinx.coroutines.delay(80); runCatching { filterFocus.requestFocus() } } }
            filterWas = filter.open
        }
        Box(Modifier.fillMaxWidth()) {
            VodHeroArea(vm, focusState, firstLoadedState, isSeries, Modifier.fillMaxWidth().height(if (isWide()) 168.dp else 58.dp))
            // desde la primera fila, ↑ llega aquí
            val canFilter = vm.settings.collectAsState().value.tmdbKey.isNotBlank()
            if (canFilter || borrowed) Row(Modifier.align(if (isWide()) Alignment.BottomEnd else Alignment.CenterEnd).padding(end = if (isWide()) 40.dp else 70.dp, bottom = if (isWide()) 6.dp else 0.dp)
                .onFocusChanged { if (it.hasFocus) inside = true }.focusProperties { canFocus = inside || filter.open || choosing },
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                // la lista en uso no trae: se dice de cuál salen y se puede cambiar
                if (borrowed) com.danilo.fluxiptv.ui.moderna.Pill("De ${active?.name?.trim()}", choosing) { choosing = true }
                if (canFilter) Box(Modifier.focusRequester(filterFocus)) {
                    com.danilo.fluxiptv.ui.moderna.Pill("Filtrar", filter.open) { filter.open = true }
                }
            }
        }
        if (filter.open) com.danilo.fluxiptv.ui.moderna.FilterScreen(vm, filter)
        if (choosing) com.danilo.fluxiptv.ui.moderna.VodSourceDialog(vm, b, isSeries) { choosing = false }
        // la lista aparece con Tendencias y Recién agregados ya puestas (ver topRows)
        if (topRows == null) Column {
            repeat(2) {
                com.danilo.fluxiptv.ui.moderna.SkeletonRow(posterW(), posterH(), modifier = Modifier.padding(start = if (isWide()) 36.dp else 16.dp, top = 30.dp))
            }
        }
        if (topRows != null) androidx.compose.runtime.CompositionLocalProvider(androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides NoVerticalBringIntoView) {
        LazyColumn(
            Modifier.fillMaxSize().onFocusChanged { inside = it.hasFocus }.onPreviewKeyEvent { e ->
                if (e.type != KeyEventType.KeyDown || focusedRow < 0) return@onPreviewKeyEvent false
                when (e.key) {
                    // desde la primera fila, ↑ sí va a la barra de arriba (comportamiento normal)
                    Key.DirectionUp -> if (focusedRow > 0) { goToRow(focusedRow - 1, -1); true } else false
                    Key.DirectionDown -> if (focusedRow < rowCount - 1) { goToRow(focusedRow + 1, +1); true } else true
                    else -> false
                }
            },
            state = listState, contentPadding = PaddingValues(bottom = navInset() + 200.dp),
        ) {
            if (favs.isNotEmpty()) item(key = "__fav") {
                VodRow("Favoritos", favs, favIds, progress, open, onFav, rowFocus(0), onShowAll = onShowAll,
                    wantFocus = pendingRow == 0, focusIndex = lastIdx[0] ?: 0, onEmpty = { skipEmpty(0) }, onFocused = focusDone,
                    rowSpec = rowSpec)
            }
            itemsIndexed(rowCats, key = { _, c -> c.categoryId }) { ci, c ->
                // cada fila carga sus títulos recién cuando aparece en pantalla
                // (el filtrado de ocultos/control parental, fuera del hilo principal)
                val top = topRows?.get(c.categoryId)?.second
                val genreIds = autoRows[c.categoryId]?.second
                // la clave cambia si cambia lo que alimenta la fila (lista, ocultos/favoritos, tendencias, géneros)
                val fromPortal = portal != null && top == null && genreIds == null && topRows?.containsKey(c.categoryId) != true
                val ver = if (fromPortal) vm.repo.portalVod.versionOf(portalVersion, pid, b.kind, c.categoryId) else 0
                val rowKey = "$ver:$pid:${b.kind}:${c.categoryId}:$tick:${top?.map { it.streamId }?.hashCode()}:${genreIds?.hashCode()}"
                val list by produceState(rowListCache.get(rowKey), pid, c.categoryId, tick, top, genreIds, ver) {
                    if (fromPortal) {
                        rowListCache.get(rowKey)?.let { value = it; return@produceState }
                        // primera vez: se pide; su llegada sube la versión y vuelve a pasar por aquí
                        if (ver == 0) { vm.repo.portalVod.ensure(portal!!, b.kind, c.categoryId)
                            if (vm.repo.portalVod.versionOf(vm.repo.portalVod.version.value, pid, b.kind, c.categoryId) > 0) return@produceState }
                    } else if (value != null) return@produceState
                    if (top == null && topRows?.containsKey(c.categoryId) == true) return@produceState   // Tendencias aún no llega: siluetas
                    val raw = when {
                        top != null -> top
                        // fila de género: sus títulos recién ahora (hasta 60), en el orden del panel
                        genreIds != null -> {
                            val found = vm.repo.library.listByIds(pid, b.kind, genreIds).associateBy { it.streamId }
                            genreIds.mapNotNull { found[it] }
                        }
                        else -> null
                    }?.let { l ->
                        // en las automáticas, solo títulos de categorías visibles (nada oculto ni bloqueado con PIN)
                        val ok = rowCats.mapTo(HashSet()) { it.categoryId }
                        l.filter { it.categoryId in ok }
                    } ?: vm.repo.library.listByCategory(pid, b.kind, c.categoryId)
                    value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { vm.store.decorate(pid, raw) }
                        .also { rowListCache.put(rowKey, it) }
                }
                // la portada parte mostrando el primer título disponible (nunca vacía)
                androidx.compose.runtime.LaunchedEffect(list) {
                    val l = list
                    if (firstLoadedState.value == null && !l.isNullOrEmpty()) firstLoadedState.value = VodFocus(l.first(), 0, l.size, l)
                }
                val row = ci + favOffset
                VodRow(displayCategoryName(c.name), list, favIds, progress, open, onFav, rowFocus(row),
                    onShowAll = if (fromPortal) { t, l -> onShowAll(t, l); showAllCat = c.categoryId } else onShowAll,
                    total = if (fromPortal) vm.repo.portalVod.totalOf(pid, b.kind, c.categoryId) else null,
                    onNearEnd = if (fromPortal) { { portalMore(c.categoryId) } } else null,
                    wantFocus = pendingRow == row, focusIndex = lastIdx[row] ?: 0, onEmpty = { skipEmpty(row) }, onFocused = focusDone,
                    rowSpec = rowSpec)
            }
        }
        }
    }
    showAll?.let { (t, l) ->
        Column(Modifier.fillMaxSize()) {
            Text(t.uppercase(), color = com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim,
                fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                letterSpacing = 1.sp, modifier = Modifier.padding(start = if (isWide()) 36.dp else 16.dp, top = 6.dp, bottom = 10.dp))
            val cat = showAllCat
            val live by produceState(l, l, cat, if (cat == null) 0 else vm.repo.portalVod.versionOf(portalVersion, pid, b.kind, cat)) {
                value = if (cat == null) l else vm.store.decorate(pid, vm.repo.library.listByCategory(pid, b.kind, cat))
            }
            PosterGrid(live, favIds, progress, open, onFav, Modifier.weight(1f), firstFocus = gridFocus,
                onNearEnd = if (cat != null) { { portalMore(cat) } } else null)
        }
    }
    }
}

/**
 * Títulos de cada fila ya leídos (5 min): al volver a pasar por una fila, o al prepararla antes de que
 * asome, los pósters están al tiro y no hay que esperar la base de datos.
 */
private val rowListCache = com.danilo.fluxiptv.data.ScreenCache<List<Stream>>(5 * 60_000L, max = 120)

/**
 * Prepara las filas vecinas (una arriba, dos abajo) también con la pantalla quieta, y sus pósters de a
 * uno. Compose solo adelanta trabajo si cree que entra antes del próximo cuadro: una fila entera
 * (20-30 ms en la Mi Box) nunca entraba y se armaba en el cuadro en que asomaba (un salto en cada ↓);
 * un póster (3-4 ms) sí entra.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class AheadPrefetch(private val nested: Int) : androidx.compose.foundation.lazy.LazyListPrefetchStrategy {
    private val handles = HashMap<Int, androidx.compose.foundation.lazy.layout.LazyLayoutPrefetchState.PrefetchHandle>()
    override fun androidx.compose.foundation.lazy.LazyListPrefetchScope.onScroll(delta: Float, layoutInfo: androidx.compose.foundation.lazy.LazyListLayoutInfo) = ahead(layoutInfo)
    override fun androidx.compose.foundation.lazy.LazyListPrefetchScope.onVisibleItemsUpdated(layoutInfo: androidx.compose.foundation.lazy.LazyListLayoutInfo) = ahead(layoutInfo)
    private fun androidx.compose.foundation.lazy.LazyListPrefetchScope.ahead(info: androidx.compose.foundation.lazy.LazyListLayoutInfo) {
        val vis = info.visibleItemsInfo
        if (vis.isEmpty()) return
        val first = vis.first().index; val last = vis.last().index
        val want = listOf(last + 1, last + 2, first - 1).filter { it in 0 until info.totalItemsCount }
        val drop = handles.keys.filter { it !in want }
        for (i in drop) handles.remove(i)?.cancel()   // ya visible (queda armada) o se alejó
        for (i in want) if (i !in handles) handles[i] = schedulePrefetch(i)
    }
    override fun androidx.compose.foundation.lazy.layout.NestedPrefetchScope.onNestedPrefetch(firstVisibleItemIndex: Int) {
        repeat(nested) { schedulePrefetch(firstVisibleItemIndex + it) }
    }
}

/** Dónde quedaste en Películas/Series de cada lista (vive mientras la app está abierta) */
private class BrowseMemory {
    var row = -1
    var focus: VodFocus? = null
    val lastIdx = HashMap<Int, Int>()
    /** se abrió un título desde aquí: al volver, retomar la posición */
    var returning = false
}
private val browseMemory = HashMap<String, BrowseMemory>()

/** La portada: cambia cuando te detienes en un título (no en cada uno que pasa) */
@Composable
private fun VodHeroArea(
    vm: MainViewModel, focus: androidx.compose.runtime.State<VodFocus?>, firstLoaded: androidx.compose.runtime.State<VodFocus?>,
    isSeries: Boolean, modifier: Modifier,
) {
    val f = focus.value
    // espera corta antes de cambiar la portada (que no se rearme con cada flecha al pasar rápido);
    // si la ficha ya está lista (vista o precargada), casi no se espera
    val shown by produceState<VodFocus?>(null, f) {
        kotlinx.coroutines.delay(if (f != null && cardCache.containsKey(cardKey(f.stream))) 90 else 220)
        value = f
    }
    val cur = shown ?: firstLoaded.value
    if (isWide()) VodCine(vm, cur, isSeries, modifier) else VodBand(vm, cur, isSeries, modifier)
    // con el título quieto, se preparan los de al lado (ficha e imagen): al moverse, la portada ya está
    val ctx = androidx.compose.ui.platform.LocalContext.current
    LaunchedEffect(cur) {
        val c = cur ?: return@LaunchedEffect
        kotlinx.coroutines.delay(500)
        for (d in intArrayOf(1, 2, -1)) {
            val n = c.list.getOrNull(c.index + d) ?: continue
            try { loadVodCard(vm, n, isSeries).also { if (!it.qualityKnown) probeQuality(vm, n) } } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { continue }
        }
    }
}

/** No mover la lista para mostrar lo que tiene el foco (el movimiento lo maneja la pantalla) */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private object NoVerticalBringIntoView : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float = 0f
}

@Composable
private fun VodRow(
    title: String,
    list: List<Stream>?,
    favIds: Set<String>,
    progress: Map<String, Float>,
    onOpen: (Stream) -> Unit,
    onFav: (Stream) -> Unit,
    onFocus: (Stream, Int, List<Stream>) -> Unit,
    onShowAll: (String, List<Stream>) -> Unit = { _, _ -> },
    wantFocus: Boolean = false,
    focusIndex: Int = 0,
    onEmpty: () -> Unit = {},
    onFocused: () -> Unit = {},
    rowSpec: androidx.compose.foundation.gestures.BringIntoViewSpec? = null,
    /** cuántos hay en total, si la fila todavía no los tiene todos */
    total: Int? = null,
    onNearEnd: (() -> Unit)? = null,
) {
    if (list != null && list.isEmpty()) {
        // categoría vacía: no ocupa lugar; si le tocaba el foco, se lo pasa a la siguiente
        if (wantFocus) androidx.compose.runtime.LaunchedEffect(Unit) { onEmpty() }
        return
    }
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    val target = remember { FocusRequester() }
    val size = list?.size ?: 0
    if (onNearEnd != null) androidx.compose.runtime.LaunchedEffect(size) {
        // la fila no trae más sola: recién cuando el control se acerca al final
        androidx.compose.runtime.snapshotFlow { rowState.firstVisibleItemIndex to (rowState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0) }
            .collect { (first, last) -> if (first > 0 && size > 0 && last >= size - 8) onNearEnd() }
    }
    // espera su turno al entrar a la sección (ver Stagger), salvo que le toque el foco
    val ready = com.danilo.fluxiptv.ui.rememberStaggerReady() || wantFocus
    val idx = focusIndex.coerceIn(0, ((list?.size ?: 1) - 1).coerceAtLeast(0))
    // le toca el foco: muestra el póster donde quedaste y se lo da
    androidx.compose.runtime.LaunchedEffect(wantFocus, list) {
        if (!wantFocus || list == null) return@LaunchedEffect
        if (rowState.layoutInfo.visibleItemsInfo.none { it.index == idx }) rowState.scrollToItem(idx)
        repeat(8) {
            androidx.compose.runtime.withFrameNanos { }
            if (runCatching { target.requestFocus() }.isSuccess) { onFocused(); return@LaunchedEffect }
        }
        onFocused()
    }
    Column(Modifier.padding(top = 2.dp)) {
        val pad = if (isWide()) 36.dp else 16.dp
        Row(Modifier.fillMaxWidth().padding(start = pad, end = pad), verticalAlignment = Alignment.CenterVertically) {
          Row(Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            Text(title.uppercase(), color = com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim, fontSize = 14.sp,
                fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (list != null) {
                Spacer(Modifier.width(10.dp))
                Text(String.format(java.util.Locale("es", "CL"), "%,d", maxOf(list.size, total ?: 0)), color = com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim,
                    fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontSize = 13.sp)
            }
          }
                // en el celular el encabezado se toca para ver todo (en la tele: la tarjeta al final de la fila)
                if (list != null && !isWide()) {
                    Spacer(Modifier.width(10.dp))
                    Text("Mostrar todo ›", color = com.danilo.fluxiptv.ui.moderna.ModernColors.Accent,
                        fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
                        modifier = Modifier.clickable { onShowAll(title, list) }.padding(vertical = 4.dp))
                }
        }
        if (list == null) {
            Box(Modifier.fillMaxWidth().height(posterH() + 41.dp).padding(start = pad, top = 10.dp)) {
                com.danilo.fluxiptv.ui.moderna.SkeletonRow(posterW(), posterH())
            }
        } else {
            // la fila horizontal vuelve al comportamiento normal (sigue al póster con foco)
            androidx.compose.runtime.CompositionLocalProvider(
                androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides (rowSpec ?: androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current),
            ) {
            LazyRow(
                modifier = if (ready) Modifier else Modifier.width(pad + 2.dp), // arma solo la primera tarjeta (para el alto)
                state = rowState,
                contentPadding = PaddingValues(start = pad, end = pad, top = 10.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(list, key = { _, s -> s.streamId }, contentType = { _, _ -> 0 }) { i, s ->
                    RowPoster(s, s.streamId in favIds, progress["${s.kind}:${s.streamId}"], onOpen, onFav,
                        onFocus = { onFocus(s, i, list) },
                        modifier = if (i == idx) Modifier.focusRequester(target) else Modifier)
                }
                item(key = "__all", contentType = 1) { ShowAllTile { onShowAll(title, list) } }
            }
            }
        }
    }
}

/** Fondo de cine (TV): imagen del título enfocado arriba a la derecha y, a la izquierda, nombre, datos y sinopsis */
@Composable
private fun VodCine(vm: MainViewModel, pos: VodFocus?, isSeries: Boolean, modifier: Modifier) {
    val card = rememberVodCard(vm, pos?.stream, isSeries)
    val inter = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter
    val dim = com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim
    // mientras llega la ficha del nuevo título se queda la imagen anterior (sin parpadeo a negro)
    var bg by remember { mutableStateOf<String?>(null) }
    LaunchedEffect(pos?.stream?.streamId, card) { if (pos == null) bg = null else if (cardCache.containsKey(cardKey(pos.stream))) bg = card?.backdrop }
    Box(modifier) {
        // empieza detrás de la línea de arriba (62 dp) y termina perdiéndose bajo la primera fila
        com.danilo.fluxiptv.ui.moderna.CineImage(bg, Modifier.align(Alignment.TopEnd)
            .wrapContentSize(Alignment.TopEnd, unbounded = true).offset(y = (-62).dp).size(620.dp, 349.dp))
        Column(Modifier.padding(start = 36.dp).width(520.dp).fillMaxHeight(), verticalArrangement = Arrangement.Center) {
            Text(card?.title ?: pos?.stream?.name ?: if (isSeries) "Series" else "Películas", color = Color.White, fontFamily = inter,
                fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 34.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(card?.year, card?.rating?.let { "★ $it" }, card?.duration, card?.genres).joinToString("  ·  ")
            Row(Modifier.padding(top = 5.dp).height(20.dp), verticalAlignment = Alignment.CenterVertically) {
                card?.quality?.let { QualityBadge(it, fontSize = 11); Spacer(Modifier.width(8.dp)) }
                Text(facts, color = Color(0xCCFFFFFF), fontFamily = inter, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                pos?.let {
                    Text("${it.index + 1} / ${it.total}", color = dim, fontFamily = inter, fontSize = 13.sp, maxLines = 1,
                        modifier = Modifier.padding(start = if (facts.isBlank()) 0.dp else 14.dp))
                }
            }
            Text(card?.plot.orEmpty(), color = Color(0xCCFFFFFF), fontFamily = inter, fontSize = 14.sp, lineHeight = 19.sp,
                minLines = 3, maxLines = 3, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 8.dp))
        }
    }
}

/** Franja fina: título del póster enfocado, una línea con año · nota · duración · géneros y la posición */
@Composable
private fun VodBand(vm: MainViewModel, pos: VodFocus?, isSeries: Boolean, modifier: Modifier) {
    val card = rememberVodCard(vm, pos?.stream, isSeries)
    val pad = if (isWide()) 36.dp else 16.dp
    Row(modifier.padding(horizontal = pad), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(card?.title ?: pos?.stream?.name ?: if (isSeries) "Series" else "Películas", color = Color.White,
                fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontWeight = FontWeight.Bold,
                fontSize = if (isWide()) 24.sp else 19.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            val facts = listOfNotNull(card?.year, card?.rating?.let { "★ $it" }, card?.duration, card?.genres).joinToString("  ·  ")
            if (facts.isNotBlank()) Row(verticalAlignment = Alignment.CenterVertically) {
                card?.quality?.let { QualityBadge(it, fontSize = 11); Spacer(Modifier.width(8.dp)) }
                Text(facts, color = com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim,
                    fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
        pos?.let {
            Text("${it.index + 1} / ${it.total}", color = com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim,
                fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontSize = 14.sp)
        }
    }
}

/** Póster de las filas: la imagen limpia (sin texto encima) y el título debajo */
@Composable
private fun RowPoster(
    s: Stream, fav: Boolean, progress: Float?, onOpen: (Stream) -> Unit, onFav: (Stream) -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(12.dp)
    FocusBox(
        onClick = { onOpen(s) }, onLongClick = { onFav(s) }, scaleOnFocus = 1.08f, shape = shape,
        onFocus = onFocus, modifier = modifier.width(posterW()),
    ) { focused ->
        Column {
            // sin fondo ni recorte propios: la carátula trae las esquinas redondeadas y pone su fondo mientras carga
            Box(Modifier.fillMaxWidth().height(posterH())) {
                VodPoster(s, Modifier.fillMaxSize(), corner = 12.dp)
                fmtRating(s.rating)?.let {
                    Text(it, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                            .background(Color(0xB30B0E14), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                }
                if (fav) androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Star, "Favorito",
                    tint = FluxColors.Accent, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).width(16.dp).height(16.dp))
                if (progress == 1f) WatchedBadge(Modifier.align(Alignment.BottomEnd).padding(5.dp))
                else if (progress != null) WatchBar(progress, Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp))   // dentro de las esquinas
            }
            val name = remember(s.name) { VodName.of(s.name) }
            Row(Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp), verticalAlignment = Alignment.CenterVertically) {
                Text(
                    name.title, color = if (focused) Color.White else com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim, fontSize = 13.sp, maxLines = 1,
                    fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false),
                )
                name.lang?.let {
                    Text(it, color = com.danilo.fluxiptv.ui.moderna.Neon.Cyan, fontSize = 11.sp, maxLines = 1, softWrap = false,
                        fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

/** Pósters 2:3 de las filas: más grandes en la tele (sin portada arriba hay lugar) */
@Composable
internal fun posterW() = if (isWide()) 140.dp else 108.dp
@Composable
internal fun posterH() = if (isWide()) 210.dp else 162.dp

/** Tarjeta al final de cada fila: abre la grilla completa */
@Composable
private fun ShowAllTile(onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    FocusBox(onClick = onClick, shape = shape, scaleOnFocus = 1.08f, modifier = Modifier.width(posterW())) { focused ->
        Box(Modifier.fillMaxWidth().height(posterH()).clip(shape)
            .background(if (focused) Color.White else if (Perf.lite) Color(0xFF1C2430) else com.danilo.fluxiptv.ui.moderna.ModernColors.Surface),
            contentAlignment = Alignment.Center) {
            Text("Mostrar\ntodo ›", color = if (focused) com.danilo.fluxiptv.ui.moderna.ModernColors.OnFocused else Color.White,
                fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }
}
