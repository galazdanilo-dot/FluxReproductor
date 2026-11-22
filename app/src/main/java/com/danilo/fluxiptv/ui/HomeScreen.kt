@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.danilo.fluxiptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.VirtualCat
import com.danilo.fluxiptv.player.PlayerActivity

/** Pantalla de Inicio: continuar viendo, favoritos, recientes y deportes en vivo */
@Composable
fun HomeScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val cont by vm.continueWatching.collectAsState()
    val favs by vm.live.favorites.collectAsState()
    val recents by vm.recentLive.collectAsState()
    val sports by vm.sportsNow.collectAsState()
    val movieFavs by vm.movies.favorites.collectAsState()
    val seriesFavs by vm.series.favorites.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    val active by vm.active.collectAsState()
    val most by vm.mostWatched.collectAsState()
    val sync by vm.sync.collectAsState()
    val trend by vm.crossTrending.collectAsState()
    val trendMovies = trend.first
    val trendSeries = trend.second
    val todayMatches by produceState<List<com.danilo.fluxiptv.data.AgendaItem>>(emptyList(), active?.id, sync.epgRunning) {
        // primero se quitan los que ya terminaron (si no, los de la tarde ocupaban la fila y los de la noche no salían)
        // se rehace cada 20 min para que entren los que van empezando. Primero se deja dibujar Inicio (la
        // fila está más abajo) y se reusa la agenda si la Agenda la armó hace poco
        kotlinx.coroutines.delay(2_500)
        while (true) {
            val t = System.currentTimeMillis()
            value = vm.agendaShared(0, 10 * 60_000L).filter { it.isMatch && it.stop > t }.take(15)
            kotlinx.coroutines.delay(20 * 60_000L)
        }
    }
    // escudos, colores y marcadores de ESPN para las tarjetas de partido (más seguido si hay uno en juego)
    val espnToday by produceState<List<com.danilo.fluxiptv.data.Leagues.Game>>(emptyList()) {
        kotlinx.coroutines.delay(3_000)
        while (true) {
            val day = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            val got = try { com.danilo.fluxiptv.data.Leagues.allGames(day - 6 * 3_600_000L, day + 30 * 3_600_000L) } catch (_: Exception) { emptyList() }
            if (got.isNotEmpty()) value = got
            kotlinx.coroutines.delay(if (value.any { it.live }) 2 * 60_000L else 10 * 60_000L)
        }
    }
    val homeRowsPref = vm.settings.collectAsState().value.homeRows
    val progressMap by vm.progressFrac.collectAsState()
    // "Para ti": del mismo género que lo que viste (películas con avance) o marcaste favorito
    val forYou by produceState<List<com.danilo.fluxiptv.data.Stream>>(emptyList(), active?.id, movieFavs, seriesFavs, progressMap.size) {
        val pid = active?.id ?: return@produceState
        kotlinx.coroutines.delay(1_500)
        value = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
            try {
                val M = com.danilo.fluxiptv.data.Kind.MOVIE; val S = com.danilo.fluxiptv.data.Kind.SERIES
                val watched = progressMap.keys.mapNotNull { k -> k.split(':', limit = 2).takeIf { it.size == 2 } }
                val done = watched.filter { (progressMap["${it[0]}:${it[1]}"] ?: 0f) >= 0.9f }.mapTo(HashSet()) { it[1] }
                suspend fun pick(kind: String, favIds: List<String>): List<com.danilo.fluxiptv.data.Stream> {
                    val seedIds = (favIds + watched.filter { it[0] == kind }.map { it[1] }).toSet()
                    if (seedIds.isEmpty()) return emptyList()
                    val all = vm.repo.library.liteOfKind(pid, kind)
                    val ids = com.danilo.fluxiptv.data.ForYou.pick(all.filter { it.streamId in seedIds }, all, done, 20)
                    val found = vm.repo.library.listByIds(pid, kind, ids).associateBy { it.streamId }
                    return ids.mapNotNull { found[it] }
                }
                val m = pick(M, movieFavs.filter { it.playlistId == pid }.map { it.streamId })
                val sr = pick(S, seriesFavs.filter { it.playlistId == pid }.map { it.streamId })
                // intercaladas: una película, una serie…
                (0 until maxOf(m.size, sr.size)).flatMap { listOfNotNull(m.getOrNull(it), sr.getOrNull(it)) }.take(30)
            } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
        }
    }
    val recTick by com.danilo.fluxiptv.data.Recorder.changes.collectAsState()
    val recFiles = androidx.compose.runtime.remember(recTick) { com.danilo.fluxiptv.data.Recorder.recordings(ctx).take(10) }
    val recActive by com.danilo.fluxiptv.data.Recorder.active.collectAsState()

    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val teamAll by vm.teamMatches.collectAsState()
    // la lista se arma cada 30 min: los partidos que ya terminaron se quitan solos cada minuto
    val minute by produceState(System.currentTimeMillis()) { while (true) { kotlinx.coroutines.delay(60_000); value = System.currentTimeMillis() } }
    val team = androidx.compose.runtime.remember(teamAll, minute) { teamAll.filter { it.stop > minute } }
    // ESPN de los días en que juega tu equipo (escudos y colores de la fila "Tu equipo")
    val teamDays = androidx.compose.runtime.remember(team) {
        team.map { java.util.Calendar.getInstance().apply { timeInMillis = it.start
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0) }.timeInMillis }.distinct()
    }
    val espnTeam by produceState<List<com.danilo.fluxiptv.data.Leagues.Game>>(emptyList(), teamDays) {
        if (teamDays.isEmpty()) return@produceState
        kotlinx.coroutines.delay(4_000)
        while (true) {
            val got = teamDays.flatMap { d -> try { com.danilo.fluxiptv.data.Leagues.allGames(d, d + 86_400_000L) } catch (_: Exception) { emptyList() } }
            if (got.isNotEmpty()) value = got
            kotlinx.coroutines.delay(if (value.any { it.live }) 2 * 60_000L else 15 * 60_000L)
        }
    }
    var teamDetail by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<com.danilo.fluxiptv.data.AgendaItem?>(null) }
    teamDetail?.let { m -> MatchDialog(vm, m) { teamDetail = null } }
    // partido: abre el mejor canal (Chile, FHD…), como en la Agenda; si no se encuentra, el detalle
    val playMatch: (com.danilo.fluxiptv.data.AgendaItem) -> Unit = { m ->
        val best = bestChannel(m)
        scope.launch {
            val st = vm.repo.library.listByIds(best.program.playlistId, com.danilo.fluxiptv.data.Kind.LIVE, listOf(best.sStreamId)).firstOrNull()
            if (st != null) PlayerActivity.startStream(ctx, st, st.categoryId) else teamDetail = m
        }
    }
    val storeTick by vm.store.changes.collectAsState()
    val nextEp = androidx.compose.runtime.remember(storeTick, active?.id) { active?.id?.let { vm.store.nextEp(it) } }

    val empty = cont.isEmpty() && favs.isEmpty() && recents.isEmpty() && sports.isEmpty() && movieFavs.isEmpty() && seriesFavs.isEmpty()

    // al llegar a la portada se ve entera (si no, el foco en un botón la dejaba cortada bajo la barra)
    // (con una pausa: el desplazamiento propio del foco llega después y la volvía a cortar)
    val heroTop = Modifier.onFocusChanged {
        if (it.hasFocus && vm.homeReturn == null) scope.launch { kotlinx.coroutines.delay(180); listState.animateScrollToItem(0) }
    }
    // volviendo de una película/serie (y de "¿Dónde verla?"): el foco vuelve al póster que se abrió.
    // La posición de la lista se guarda sola (AppRoot conserva el estado del Inicio mientras se ve el detalle)
    val backFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val back: (String) -> Modifier = { k -> if (k == vm.homeReturn) Modifier.focusRequester(backFocus) else Modifier }
    val pickerOpen by vm.picker.collectAsState()
    androidx.compose.runtime.LaunchedEffect(pickerOpen) {
        if (pickerOpen != null || vm.homeReturn == null) return@LaunchedEffect
        // la fila puede tardar en armarse (tendencias): se intenta un rato y si no está, se suelta
        repeat(10) {
            kotlinx.coroutines.delay(150)
            if (runCatching { backFocus.requestFocus() }.isSuccess) { kotlinx.coroutines.delay(400); vm.homeReturn = null; return@LaunchedEffect }
        }
        vm.homeReturn = null
    }
    // la portada llega un poco después que el resto (canales recientes): si se estaba al principio, se
    // muestra (si no, quedaba arriba, fuera de la pantalla, y se veía "Tu equipo" primero)
    val hasHero = recents.isNotEmpty() || team.any { it.start - minute < 3 * 3_600_000L } || cont.isNotEmpty()
    // las filas que llegan después (Para ti, tendencias) se agregan arriba de lo que se ve: si estabas al
    // principio, la lista vuelve arriba para mostrarlas (si no, quedaban fuera de la vista)
    androidx.compose.runtime.LaunchedEffect(forYou.isNotEmpty(), trendMovies.isNotEmpty(), recents.isNotEmpty()) {
        if (listState.firstVisibleItemIndex <= 2 && !listState.isScrollInProgress) listState.scrollToItem(0)
    }
    androidx.compose.runtime.LaunchedEffect(hasHero) {
        if (hasHero && listState.firstVisibleItemIndex <= 1) listState.scrollToItem(0)
    }
    val density = androidx.compose.ui.platform.LocalDensity.current
    val colSpec = androidx.compose.runtime.remember(density) { MarginBringIntoView(with(density) { 56.dp.toPx() }) }
    val rowSpec = androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides colSpec, LocalRowSpec provides rowSpec,
    ) {
    LazyColumn(
        Modifier.fillMaxSize(),
        state = listState,
        contentPadding = PaddingValues(top = 4.dp, bottom = navInset() + 12.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // Flux 2: sin portada grande; el partido de tu equipo y el último canal van en sus filas
        val blocks = LinkedHashMap<String, androidx.compose.foundation.lazy.LazyListScope.() -> Unit>()
        if (empty) item(key = "empty") {
            Column(Modifier.padding(24.dp)) {
                Text("¡Bienvenido a Flux!", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                Text(
                    "Aquí aparecerá lo que estés viendo, tus favoritos y los deportes en vivo. " +
                        "Mantén presionado un canal o película para marcarlo como favorito.",
                    color = FluxColors.TextDim, fontSize = 14.sp,
                )
            }
        }
        // ⚽ partidos de mi equipo (hoy y mañana)
        blocks["team"] = {
            if (team.isNotEmpty()) item(key = "team", contentType = "row") {
                HomeRow("Tu equipo", "próximos 7 días · te avisamos 10 min antes y al empezar") {
                    items(team.size, key = { "tm_$it" }) { i ->
                        val m = team[i]
                        val t = System.currentTimeMillis()
                        val game = androidx.compose.runtime.remember(m, espnTeam) { com.danilo.fluxiptv.data.MatchArt.find(espnTeam, m.title, m.start) }
                        val live = game?.live ?: (m.start <= t && m.stop > t)
                        val day = dayLabel(m.start)
                        com.danilo.fluxiptv.ui.moderna.MatchCard(
                            title = m.title, start = m.start, live = live, game = game,
                            channel = bestChannel(m).sName,
                            // en vivo: directo al mejor canal; si no, el detalle (otros canales, aviso, grabar)
                            onClick = { if (m.start <= t && m.stop > t) playMatch(m) else teamDetail = m },
                            dateLabel = if (day == "Hoy") null else day,
                        )
                    }
                }
            }
        }
        // 🎬 próximo episodio de la serie que estabas viendo
        blocks["nextEp"] = {
            if (nextEp != null && active != null) item(key = "nextEp", contentType = "row") {
                HomeRow("Próximo episodio") {
                    item(key = "ne") {
                        val shape = RoundedCornerShape(18.dp)
                        FocusBox(
                            onClick = {
                                PlayerActivity.startQueue(ctx, active!!.id, nextEp.titles, nextEp.urls, nextEp.keys, 0, nextEp.logo)
                            },
                            shape = shape, scaleOnFocus = 1.05f,
                            modifier = Modifier.width(360.dp).height(118.dp).glass(shape),
                        ) { _ ->
                            Row(Modifier.fillMaxSize().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                                Logo(nextEp.logo, Modifier.size(width = 64.dp, height = 94.dp), contentScale = ContentScale.Crop, fallback = nextEp.title)
                                Spacer(Modifier.width(12.dp))
                                Column(Modifier.weight(1f)) {
                                    Eyebrow("▶ Seguir con")
                                    Spacer(Modifier.height(4.dp))
                                    Text(nextEp.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 3,
                                        overflow = TextOverflow.Ellipsis)
                                }
                            }
                        }
                    }
                }
            }
        }
        val contRow = cont
        blocks["favs"] = {
            if (favs.isNotEmpty()) item(key = "favs", contentType = "row") {
                HomeRow("Favoritos", "OK para ver · mantén OK para opciones") {
                    items(favs, key = { "f_" + it.streamId }, contentType = { "ch" }) { s ->
                        LiveCard(s, s.epgId?.let { now[it] }) { PlayerActivity.startStream(ctx, s, VirtualCat.FAV) }
                    }
                }
            }
        }
        blocks["cont"] = {
            if (contRow.isNotEmpty()) item(key = "cont", contentType = "row") {
                HomeRow("Continuar viendo", "películas y series") {
                    items(contRow, key = { "c_" + it.progress.key }, contentType = { "cont" }) { c -> ContinueCard(c) { resume(ctx, active?.id, c) } }
                }
            }
        }
        val todayLeft = todayMatches.filter { it.stop > minute }
        blocks["matches"] = {
            if (todayLeft.isNotEmpty()) item(key = "matches") {
                HomeRow("Partidos de hoy", "OK: ver en vivo · los que vienen: canales y aviso") {
                    items(todayLeft.size, key = { "pm_$it" }) { i -> val m = todayLeft[i]
                        val t = System.currentTimeMillis()
                        val game = androidx.compose.runtime.remember(m, espnToday) { com.danilo.fluxiptv.data.MatchArt.find(espnToday, m.title, m.start) }
                        val live = game?.live ?: (m.start <= t && m.stop > t)
                        com.danilo.fluxiptv.ui.moderna.MatchCard(
                            title = m.title, start = m.start, live = live, game = game,
                            channel = bestChannel(m).sName,
                            onClick = { if (m.start <= t && m.stop > t) playMatch(m) else teamDetail = m },
                        )
                    }
                    item(key = "pm_all") {
                        val shape = RoundedCornerShape(16.dp)
                        FocusBox(onClick = { vm.section.value = Section.AGENDA }, shape = shape, modifier = Modifier.width(150.dp).height(140.dp).glass(shape)) { _ ->
                            Text("Ver toda la agenda ›", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.Center).padding(10.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                        }
                    }
                }
            }
        }
        blocks["sports"] = {
            if (sports.isNotEmpty()) item(key = "sports") {
                HomeRow("Deportes en vivo ahora") {
                    items(sports, key = { "s_" + it.first.streamId }) { (s, p) ->
                        LiveCard(s, p) { PlayerActivity.startStream(ctx, s, s.categoryId) }
                    }
                }
            }
        }
        blocks["most"] = {
            if (most.isNotEmpty()) item(key = "most") {
                HomeRow("Tus más vistos") {
                    items(most, key = { "mw_" + it.streamId }) { s ->
                        LiveCard(s, s.epgId?.let { now[it] }) { PlayerActivity.startStream(ctx, s, s.categoryId) }
                    }
                }
            }
        }
        blocks["recs"] = {
            if (recFiles.isNotEmpty() || recActive != null) item(key = "recs") {
                HomeRow("Grabaciones") {
                    item(key = "all") {
                        FocusBox(onClick = { vm.recordingsOpen.value = true }, shape = RoundedCornerShape(16.dp),
                            modifier = Modifier.width(150.dp).height(96.dp).glass(RoundedCornerShape(16.dp))) { _ ->
                            Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                                Text(if (recActive != null) "● Grabando" else "Ver todas", color = if (recActive != null) FluxColors.Live else Color.White,
                                    fontSize = 14.sp, fontWeight = FontWeight.Bold)
                                Text("${recFiles.size} grabadas", color = FluxColors.TextDim, fontSize = 11.sp)
                            }
                        }
                    }
                    items(recFiles, key = { "rf_" + it.name }) { f ->
                        val shape = RoundedCornerShape(16.dp)
                        FocusBox(onClick = {
                            val pid = active?.id
                            if (pid != null) PlayerActivity.startQueue(ctx, pid, listOf(f.nameWithoutExtension),
                                listOf(android.net.Uri.fromFile(f).toString()), listOf("rec:${f.name}"), 0, null)
                        }, shape = shape, modifier = Modifier.width(200.dp).height(96.dp).glass(shape)) { _ ->
                            Column(Modifier.padding(10.dp)) {
                                Text(f.nameWithoutExtension.drop(17), color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                                    maxLines = 3, overflow = TextOverflow.Ellipsis)
                                Text(f.nameWithoutExtension.take(10), color = FluxColors.TextDim, fontSize = 10.sp)
                            }
                        }
                    }
                }
            }
        }
        blocks["rec"] = {
            if (recents.isNotEmpty()) item(key = "rec", contentType = "row") {
                HomeRow("Visto recientemente") {
                    items(recents, key = { "r_" + it.streamId }, contentType = { "ch" }) { s ->
                        LiveCard(s, s.epgId?.let { now[it] }) { PlayerActivity.startStream(ctx, s, VirtualCat.RECENT) }
                    }
                }
            }
        }
        // lo más visto de la semana que está en alguna de tus listas: OK → eliges en cuál verlo
        blocks["trm"] = {
            if (trendMovies.isNotEmpty()) item(key = "trm") {
                HomeRow("Películas en tendencia", "en todas tus listas · OK: elige dónde verla") {
                    // clave con la posición: dos títulos de TMDB pueden llamarse igual (Mi Box 15/11: cierre por "Cómo robar un banco")
                    items(trendMovies.size, key = { "trm_${it}_" + trendMovies[it].title }) { i -> val g = trendMovies[i]; val k = "trm_$i"
                        TitlePoster(vm, g, back(k)) { vm.homeReturn = k; vm.picker.value = g } }
                }
            }
        }
        blocks["trs"] = {
            if (trendSeries.isNotEmpty()) item(key = "trs") {
                HomeRow("Series en tendencia", "en todas tus listas · OK: elige dónde verla") {
                    items(trendSeries.size, key = { "trs_${it}_" + trendSeries[it].title }) { i -> val g = trendSeries[i]; val k = "trs_$i"
                        TitlePoster(vm, g, back(k)) { vm.homeReturn = k; vm.picker.value = g } }
                }
            }
        }
        blocks["mfav"] = {
            if (movieFavs.isNotEmpty()) item(key = "mfav") {
                HomeRow("Películas favoritas") {
                    items(movieFavs, key = { "m_" + it.streamId }) { s -> val k = "m_${s.playlistId}_${s.streamId}"
                        PosterMini(vm, s, false, back(k)) { vm.homeReturn = k; vm.openMovie(s) } }
                }
            }
        }
        blocks["sfav"] = {
            if (seriesFavs.isNotEmpty()) item(key = "sfav") {
                HomeRow("Series favoritas") {
                    items(seriesFavs, key = { "sr_" + it.streamId }) { s -> val k = "sr_${s.playlistId}_${s.streamId}"
                        PosterMini(vm, s, true, back(k)) { vm.homeReturn = k; vm.openSeries(s) } }
                }
            }
        }
        blocks["parati"] = {
            if (forYou.isNotEmpty()) item(key = "parati", contentType = "row") {
                HomeRow("Para ti") {
                    items(forYou, key = { "py_" + it.kind + it.streamId }) { s -> val k = "py_${s.playlistId}_${s.streamId}"
                        val series = s.kind == com.danilo.fluxiptv.data.Kind.SERIES
                        PosterMini(vm, s, series, back(k)) { vm.homeReturn = k; if (series) vm.openSeries(s) else vm.openMovie(s) } }
                }
            }
        }
        // las filas en el orden elegido en Ajustes → Inicio (las ocultas no se arman)
        for (k in com.danilo.fluxiptv.data.HomeRows.visible(homeRowsPref)) blocks[k]?.invoke(this)
        // agregar otra lista: al final de Inicio (antes solo en Ajustes, dentro de un chip)
        item(key = "addList") {
            val pls by vm.playlists.collectAsState()
            AddPlaylistCard(pls.orEmpty().count { it.type != com.danilo.fluxiptv.data.PlaylistType.MASTER },
                onClick = { vm.addPlaylistRequest.value = true }, modifier = Modifier.padding(horizontal = 18.dp))
        }
    }
    }
}

/** El comportamiento normal de las filas horizontales (la lista vertical usa [MarginBringIntoView]) */
private val LocalRowSpec = androidx.compose.runtime.staticCompositionLocalOf<androidx.compose.foundation.gestures.BringIntoViewSpec?> { null }

/**
 * La lista de Inicio se mueve solo lo justo para mostrar lo que tiene el foco (con [margin] para que se vea el
 * título de la fila). En la TV, por defecto la llevaba hacia el centro: al pasar entre "Ver ahora", "Guía" y
 * "Favorito" la portada bajaba y volvía a subir.
 */
@OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)
private class MarginBringIntoView(private val margin: Float) : androidx.compose.foundation.gestures.BringIntoViewSpec {
    override fun calculateScrollDistance(offset: Float, size: Float, containerSize: Float): Float {
        val lead = offset - margin
        val trail = offset + size + margin
        return when {
            lead >= 0 && trail <= containerSize -> 0f
            size + 2 * margin > containerSize || lead < 0 -> lead
            else -> trail - containerSize
        }
    }
}

private fun resume(ctx: android.content.Context, pid: Long?, c: MainViewModel.ContinueItem) {
    pid ?: return
    PlayerActivity.startQueue(
        ctx, pid, listOf(c.progress.title), listOf(c.info.url), listOf(c.progress.key), 0, c.info.logo,
        c.info.altUrl?.let { listOf(it) },
    )
}

@Composable
private fun HomeRow(title: String, hint: String? = null, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    Column {
        // encabezado al estilo Flux 2: MAYÚSCULAS chicas en gris
        Text(title.uppercase(), color = com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim,
            fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp,
            letterSpacing = 1.sp, modifier = Modifier.padding(start = 20.dp, bottom = 6.dp))
        // padding vertical: deja espacio para que la tarjeta con foco crezca sin cortarse
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides (LocalRowSpec.current ?: androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current),
        ) {
            LazyRow(
                // al final de la fila ←/→ no hacen nada (antes el foco saltaba a otra fila o a la portada)
                Modifier.focusProperties {
                    exit = { dir ->
                        if (dir == androidx.compose.ui.focus.FocusDirection.Left || dir == androidx.compose.ui.focus.FocusDirection.Right)
                            androidx.compose.ui.focus.FocusRequester.Cancel
                        else androidx.compose.ui.focus.FocusRequester.Default
                    }
                }.focusGroup(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), content = content,
            )
        }
    }
}

/** Portada con el último canal en vivo: programa actual, progreso, botones y lo que viene después */
/**
 * Marco de las portadas del inicio: alto, con el logo del canal en grande y desvanecido a la derecha,
 * un brillo del color del tema y el texto a la izquierda sobre un fondo que se oscurece.
 */
@Composable
private fun HeroFrame(logo: String?, logoName: String, right: (@Composable () -> Unit)?, modifier: Modifier = Modifier,
                      content: @Composable () -> Unit) {
    val wide = isWide()
    val shape = RoundedCornerShape(22.dp)
    Box(
        modifier.padding(horizontal = 16.dp).fillMaxWidth().height(if (wide) 300.dp else 260.dp)
            .clip(shape).background(FluxColors.Surface),
    ) {
        // fondo: brillo del color del tema y el logo gigante, apenas visible
        Box(Modifier.fillMaxSize().background(Brush.radialGradient(
            listOf(FluxColors.Accent.copy(alpha = 0.28f), Color.Transparent),
            center = androidx.compose.ui.geometry.Offset(1500f, 120f), radius = 900f,
        )))
        if (wide && !logo.isNullOrBlank()) Box(
            Modifier.align(Alignment.CenterEnd).padding(end = 10.dp).size(width = 560.dp, height = 300.dp)
                .graphicsLayer { alpha = 0.10f; scaleX = 1.25f; scaleY = 1.25f },
        ) {
            // solo la imagen, sin tarjeta ni iniciales (se notaba un rectángulo detrás del texto)
            coil.compose.AsyncImage(model = logo, contentDescription = null, contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
        }
        Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
            0f to FluxColors.Bg.copy(alpha = 0.92f), 0.55f to FluxColors.Bg.copy(alpha = 0.55f), 1f to Color.Transparent,
        )))
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0.6f to Color.Transparent, 1f to FluxColors.Bg.copy(alpha = 0.6f))))
        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 34.dp).fillMaxWidth(if (wide) 0.6f else 1f)) { content() }
        if (wide && right != null) Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 44.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) { right() }
    }
}

@Composable
private fun HeroTag(text: String, color: Color) {
    Text(text, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold,
        modifier = Modifier.background(color, RoundedCornerShape(6.dp)).padding(horizontal = 9.dp, vertical = 3.dp))
}

@Composable
private fun LiveHero(vm: MainViewModel, s: Stream, isFav: Boolean, modifier: Modifier = Modifier, onPlay: () -> Unit) {
    val wide = isWide()
    val progs by produceState<List<Program>>(emptyList(), s.streamId) {
        val epg = s.epgId
        value = if (epg == null) emptyList() else vm.repo.epg.upcoming(s.playlistId, epg, System.currentTimeMillis(), 2)
    }
    val t = System.currentTimeMillis()
    val cur = progs.firstOrNull { it.start <= t && it.stop > t }
    val next = progs.firstOrNull { it.start >= (cur?.stop ?: t) && it !== cur }
    var fav by androidx.compose.runtime.remember(isFav) { androidx.compose.runtime.mutableStateOf(isFav) }
    val parts = androidx.compose.runtime.remember(s.name) { channelParts(s.name) }
    HeroFrame(s.logo, s.name, modifier = modifier, right = {
        Logo(s.logo, Modifier.size(width = 220.dp, height = 136.dp), fallback = s.name)
        next?.let {
            Spacer(Modifier.height(14.dp))
            Text("Después, ${hhmm(it.start)}", color = FluxColors.TextSoft, fontSize = 14.sp, fontWeight = FontWeight.Medium)
            Text(it.title, color = FluxColors.Text.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.width(240.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        }
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            HeroTag("● En vivo", FluxColors.Live)
            Spacer(Modifier.width(10.dp))
            Eyebrow("Seguir viendo", color = FluxColors.TextSoft)
            Spacer(Modifier.width(12.dp))
            ChannelTags(parts, big = true)
        }
        Spacer(Modifier.height(10.dp))
        val title = parts.title
        Text(title, color = Color.White, fontSize = if (!wide) 34.sp else if (title.length > 20) 44.sp else 54.sp, fontFamily = FluxFonts.Display,
            fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 56.sp)
        if (cur != null) {
            Text(cur.title, color = FluxColors.Text, fontSize = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(10.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                ProgressLine((t - cur.start).toFloat() / (cur.stop - cur.start).coerceAtLeast(1), Modifier.width(260.dp))
                Spacer(Modifier.width(12.dp))
                Text("${hhmm(cur.start)} a ${hhmm(cur.stop)} · ${minutesLeft(cur.stop).replaceFirstChar { it.lowercase() }}",
                    color = FluxColors.TextSoft, fontSize = 14.sp, maxLines = 1)
            }
        } else Text("Sin guía de programación", color = FluxColors.TextSoft, fontSize = 17.sp)
        Spacer(Modifier.height(18.dp))
        Row {
            TvButton(onClick = onPlay) { Text("▶  Ver ahora", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
            TvButton(onClick = { vm.live.select(VirtualCat.RECENT); vm.section.value = Section.GUIDE }) { Text("Guía", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
            TvButton(onClick = { vm.toggleFavorite(s) { fav = it } }) { Text(if (fav) "★ Favorito" else "☆ Favorito", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** Portada con el partido de tu equipo (en juego o por empezar) */
@Composable
private fun TeamHero(m: com.danilo.fluxiptv.data.AgendaItem, modifier: Modifier, onWatch: () -> Unit, onDetail: () -> Unit) {
    val wide = isWide()
    val t = System.currentTimeMillis()
    val live = m.start <= t && m.stop > t
    val h = bestChannel(m)
    HeroFrame(h.sLogo, h.sName, modifier = modifier, right = {
        Logo(h.sLogo, Modifier.size(width = 220.dp, height = 136.dp), fallback = h.sName)
        Spacer(Modifier.height(12.dp))
        Text(h.sName, color = FluxColors.TextSoft, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            modifier = Modifier.width(240.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
        if (m.channels.size > 1) Text("y ${m.channels.size - 1} canales más", color = FluxColors.TextDim, fontSize = 13.sp)
    }) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (live) HeroTag("● En vivo", FluxColors.Live) else HeroTag("⚽ ${dayLabel(m.start)} ${hhmm(m.start)}", FluxColors.Accent.copy(alpha = 0.85f))
            Spacer(Modifier.width(10.dp))
            Eyebrow("Tu equipo", color = FluxColors.TextSoft)
        }
        Spacer(Modifier.height(10.dp))
        Text(m.title, color = Color.White, fontSize = if (wide) 44.sp else 30.sp, fontFamily = FluxFonts.Display,
            fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 48.sp)
        Spacer(Modifier.height(6.dp))
        if (live) {
            ProgressLine((t - m.start).toFloat() / (m.stop - m.start).coerceAtLeast(1), Modifier.width(260.dp))
        } else {
            val min = ((m.start - t) / 60_000).coerceAtLeast(0)
            Text(if (min < 60) "Empieza en $min min" else "Empieza en ${min / 60} h ${min % 60} min",
                color = FluxColors.Accent, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(18.dp))
        Row {
            TvButton(onClick = onWatch) { Text(if (live) "▶  Ver ahora" else "▶  Ir al canal", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
            TvButton(onClick = onDetail) { Text("Más canales y aviso", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
        }
    }
}

/** Portada grande con el fondo de TMDB (si hay clave) */
@Composable
private fun Hero(vm: MainViewModel, c: MainViewModel.ContinueItem, onPlay: () -> Unit) {
    val isEpisode = c.progress.key.startsWith("ep:")
    val meta by produceState<com.danilo.fluxiptv.data.Tmdb.Meta?>(null, c.progress.title) {
        value = vm.meta(if (isEpisode) c.progress.title.substringBefore(" · ") else c.progress.title, isEpisode)
    }
    val shape = RoundedCornerShape(20.dp)
    val frac = if (c.progress.durationMs > 0) c.progress.positionMs.toFloat() / c.progress.durationMs else 0f
    FocusBox(onClick = onPlay, shape = shape, modifier = Modifier.padding(horizontal = 14.dp).fillMaxWidth()) { _ ->
        Box(Modifier.fillMaxWidth().height(if (isWide()) 260.dp else 200.dp).clip(shape).glass(shape)) {
            Logo(meta?.backdrop ?: c.info.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = c.progress.title)
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF20B0E14)))))
            Column(Modifier.align(Alignment.BottomStart).padding(18.dp)) {
                Text("Continuar viendo", color = FluxColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Text(c.progress.title, color = Color.White, fontSize = 30.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                meta?.overview?.let { Text(it, color = FluxColors.Text.copy(alpha = 0.8f), fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis) }
                Spacer(Modifier.height(8.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("▶ Reanudar en ${com.danilo.fluxiptv.player.PlayerActivity.fmt(c.progress.positionMs)}",
                        color = FluxColors.Bg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.background(FluxColors.Accent, RoundedCornerShape(6.dp)).padding(horizontal = 14.dp, vertical = 6.dp))
                    Spacer(Modifier.width(12.dp))
                    if (frac > 0) ProgressLine(frac, Modifier.width(140.dp))
                }
            }
        }
    }
}

@Composable
private fun ContinueCard(c: MainViewModel.ContinueItem, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val frac = if (c.progress.durationMs > 0) c.progress.positionMs.toFloat() / c.progress.durationMs else 0f
    FocusBox(onClick = onClick, shape = shape, scaleOnFocus = 1.05f, modifier = Modifier.width(220.dp)) { _ ->
        Column(Modifier.padding(4.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).glass(shape)) {
                Logo(c.info.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = c.progress.title)
                if (frac > 0) ProgressLine(frac, Modifier.align(Alignment.BottomStart))
            }
            Spacer(Modifier.height(6.dp))
            Text(c.progress.title, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Tarjeta de canal: logo, número, programa actual y cuánto lleva */
@Composable
private fun LiveCard(s: Stream, p: Program?, onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    val parts = androidx.compose.runtime.remember(s.name) { channelParts(s.name) }
    FocusBox(onClick = onClick, shape = shape, scaleOnFocus = 1.06f, modifier = Modifier.width(196.dp).height(118.dp).glass(shape)) { _ ->
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.Top) {
                Logo(s.logo, Modifier.size(width = 72.dp, height = 40.dp), fallback = s.name)
                Spacer(Modifier.weight(1f))
                Column(horizontalAlignment = Alignment.End) {
                    if (s.num > 0) Text(s.num.toString(), color = FluxColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(3.dp))
                    ChannelTags(parts)
                }
            }
            Column {
                Text(parts.title, color = Color.White, fontSize = 17.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(p?.title ?: "Sin guía", color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (p != null) {
                    Spacer(Modifier.height(5.dp))
                    val t = System.currentTimeMillis()
                    ProgressLine((t - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1))
                }
            }
        }
    }
}

@Composable
private fun PosterMini(vm: MainViewModel, s: Stream, series: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    val meta by produceState(com.danilo.fluxiptv.data.Tmdb.cached(s.name, series), s.name) { value = vm.meta(s.name, series) }
    val shape = RoundedCornerShape(14.dp)
    FocusBox(onClick = onClick, shape = shape, scaleOnFocus = 1.05f, modifier = modifier.width(120.dp)) { _ ->
        Column(Modifier.padding(3.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).glass(shape)) {
                Logo(meta?.poster ?: s.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = s.name)
            }
            Spacer(Modifier.height(4.dp))
            Text(meta?.title ?: s.name, color = Color.White, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
