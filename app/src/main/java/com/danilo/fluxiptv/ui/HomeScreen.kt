@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class, androidx.compose.ui.ExperimentalComposeUiApi::class)

package com.danilo.fluxiptv.ui

import androidx.compose.foundation.background
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.focus.focusRequester
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import kotlinx.coroutines.launch
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.wrapContentSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.VirtualCat
import com.danilo.fluxiptv.player.PlayerActivity

/** Los partidos ya encontrados: al volver de una ficha siguen a la vista (antes desaparecían unos segundos y se buscaban de nuevo) */
private object HomeMemo {
    var pid: Long? = null
    var today = emptyList<com.danilo.fluxiptv.data.AgendaItem>()
    var espnToday = emptyList<com.danilo.fluxiptv.data.Leagues.Game>()
    var espnTeam = emptyList<com.danilo.fluxiptv.data.Leagues.Game>()
    /** equipos elegidos → su próximo partido */
    var next: Pair<String, com.danilo.fluxiptv.data.Leagues.Game>? = null
}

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
    val playlistsAll by vm.playlists.collectAsState()
    val most by vm.mostWatched.collectAsState()
    val sync by vm.sync.collectAsState()
    val trend by vm.crossTrending.collectAsState()
    val trendMovies = trend.first
    val trendSeries = trend.second
    val newSeries by vm.crossNewSeries.collectAsState()
    val newEps by vm.newEpisodes.collectAsState()
    val forYouAll by vm.forYou.collectAsState()
    var contMenu by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<MainViewModel.ContinueItem?>(null) }
    val todayMatches by produceState(HomeMemo.today.takeIf { HomeMemo.pid == active?.id }.orEmpty(), active?.id, sync.epgRunning) {
        // primero se quitan los que ya terminaron (si no, los de la tarde ocupaban la fila y los de la noche no salían)
        // se rehace cada 20 min para que entren los que van empezando. Primero se deja dibujar Inicio (la
        // fila está más abajo) y se reusa la agenda si la Agenda la armó hace poco
        kotlinx.coroutines.delay(2_500)
        while (true) {
            val t = System.currentTimeMillis()
            // sin repeticiones: la guía repite partidos de días anteriores (Levante vs Alavés del 12/12 en ESPN 3 el 14/12)
            val past = try { com.danilo.fluxiptv.data.Leagues.recentGames(t - 6 * 86_400_000L, t - 2 * 3_600_000L) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
            val all = vm.agendaShared(0, 10 * 60_000L).filter { it.isMatch }
            // y sin la repetición del mismo día (el mismo partido otra vez más tarde)
            value = all.filter { it.stop > t && com.danilo.fluxiptv.data.SportsBoard.replayOf(it, past) == null &&
                com.danilo.fluxiptv.data.SportsBoard.sameDayReplayOf(it, all) == null }.take(15)
            HomeMemo.pid = active?.id; HomeMemo.today = value
            kotlinx.coroutines.delay(20 * 60_000L)
        }
    }
    // escudos, colores y marcadores de ESPN para las tarjetas de partido (más seguido si hay uno en juego)
    val espnToday by produceState(HomeMemo.espnToday) {
        kotlinx.coroutines.delay(3_000)
        while (true) {
            val day = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            val got = try { com.danilo.fluxiptv.data.Leagues.allGames(day - 6 * 3_600_000L, day + 30 * 3_600_000L) } catch (_: Exception) { emptyList() } +
                chileExtra(day - 6 * 3_600_000L, day + 30 * 3_600_000L)
            if (got.isNotEmpty()) { value = got; HomeMemo.espnToday = got }
            kotlinx.coroutines.delay(if (com.danilo.fluxiptv.ui.moderna.HomePanel.watchClosely(value, System.currentTimeMillis())) 2 * 60_000L else 10 * 60_000L)
        }
    }
    val homeRowsPref = vm.settings.collectAsState().value.homeRows
    val progressMap by vm.progressFrac.collectAsState()
    // "Para ti": del mismo género que lo que viste (películas con avance) o marcaste favorito
    val forYou by produceState<List<com.danilo.fluxiptv.data.Stream>>(emptyList(), active?.id, movieFavs, seriesFavs, progressMap.size) {
        val pid = active?.id ?: return@produceState
        kotlinx.coroutines.delay(1_500)
        // con TMDB la fila sale de todas las listas ([MainViewModel.forYou]); esta, solo de la activa, queda de respaldo
        if (vm.settings.value.tmdbKey.isNotBlank()) kotlinx.coroutines.delay(40_000)
        if (vm.forYou.value.isNotEmpty()) { value = emptyList(); return@produceState }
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
    val espnTeam by produceState(HomeMemo.espnTeam, teamDays) {
        if (teamDays.isEmpty()) return@produceState
        kotlinx.coroutines.delay(4_000)
        while (true) {
            val got = teamDays.flatMap { d -> try { com.danilo.fluxiptv.data.Leagues.allGames(d, d + 86_400_000L) } catch (_: Exception) { emptyList() } +
                chileExtra(d, d + 86_400_000L) }
            if (got.isNotEmpty()) { value = got; HomeMemo.espnTeam = got }
            kotlinx.coroutines.delay(if (com.danilo.fluxiptv.ui.moderna.HomePanel.watchClosely(value, System.currentTimeMillis())) 2 * 60_000L else 15 * 60_000L)
        }
    }
    // hoy no juega (o la guía todavía no lo trae): el próximo partido de los calendarios, sin canal todavía
    val myTeamsText = vm.settings.collectAsState().value.myTeams
    val nextTeam by produceState<com.danilo.fluxiptv.data.Leagues.Game?>(null, team.isEmpty(), myTeamsText) {
        value = HomeMemo.next?.takeIf { team.isEmpty() && it.first == myTeamsText && it.second.start > System.currentTimeMillis() }?.second
        if (team.isNotEmpty()) return@produceState
        val favs = vm.myTeamList()
        if (favs.isEmpty()) return@produceState
        kotlinx.coroutines.delay(6_000)
        while (true) {
            val today0 = java.util.Calendar.getInstance().apply {
                set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
                set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
            }.timeInMillis
            // día por día hasta 14: se para en el primero donde juega (cada día son 3 pedidos a ESPN y 2 a 365)
            var found: com.danilo.fluxiptv.data.Leagues.Game? = null
            for (d in 0 until 14) {
                val from = today0 + d * 86_400_000L
                val games = (try { com.danilo.fluxiptv.data.Leagues.allGames(from, from + 86_400_000L) }
                    catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }) +
                    chileExtra(from, from + 86_400_000L)
                found = com.danilo.fluxiptv.data.MyTeam.nextGame(games, favs, System.currentTimeMillis())
                if (found != null) break
            }
            value = found
            HomeMemo.next = found?.let { myTeamsText to it }
            android.util.Log.i("FluxBuf", "próximo partido de tu equipo: ${found?.title ?: "ninguno en 14 días"}")
            kotlinx.coroutines.delay(30 * 60_000L)
        }
    }
    // canales de la guía de todas las listas para los partidos de las tarjetas (los mismos que muestra la ficha)
    val homeFound by produceState<Map<String, List<com.danilo.fluxiptv.data.ProgramHit>>>(emptyMap(), team, todayMatches, espnToday, espnTeam) {
        val games = (team.mapNotNull { com.danilo.fluxiptv.data.MatchArt.find(espnTeam, it.title, it.start) } +
            todayMatches.mapNotNull { com.danilo.fluxiptv.data.MatchArt.find(espnToday, it.title, it.start) })
            .filter { !it.done }.distinctBy { it.id }
        if (games.isEmpty()) return@produceState
        val memo = vm.sportsChannels
        // al abrir llegan juntos los partidos, ESPN y tu equipo: se espera a que se calmen (se buscaba 3 veces en 3 s)
        kotlinx.coroutines.delay(2_000)
        val today0 = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val t0 = android.os.SystemClock.elapsedRealtime()
        // los que Deportes o la ficha buscaron hace poco no se buscan de nuevo
        val todo = games.filter { !memo.searchedWithin(it.id, 90_000L) }
        val found = todo.groupBy { ((it.start - today0) / 86_400_000L).toInt().coerceAtLeast(0) }
            .flatMap { (d, gs) -> runCatching { vm.gamesChannels(gs, d, guide = true) }.getOrDefault(emptyMap()).entries }
            .associate { it.key to it.value }
        memo.put(found, todo.associate { it.id to it.start })
        val known = memo.get()
        value = games.associate { it.id to known[it.id].orEmpty() }
        android.util.Log.i("FluxBuf", "canales de la guía (Inicio): ${todo.size} de ${games.size} partidos en ${android.os.SystemClock.elapsedRealtime() - t0} ms")
    }
    fun withGuide(m: com.danilo.fluxiptv.data.AgendaItem, game: com.danilo.fluxiptv.data.Leagues.Game?): com.danilo.fluxiptv.data.AgendaItem {
        val more = game?.let { homeFound[it.id] }.orEmpty()
        if (more.isEmpty()) return m
        val all = (m.channels + more).distinctBy { it.program.playlistId to it.sStreamId }
        return if (all.size == m.channels.size) m else m.copy(channels = all)
    }
    /** El canal de un partido: si es de otra lista se dice de cuál; si lo dan varias listas, cuántas más */
    fun channelText(m: com.danilo.fluxiptv.data.AgendaItem): String {
        if (m.channels.isEmpty()) return "sin canal todavía · OK para la ficha"
        val h = teamChannel(m, active?.id)
        val others = m.channels.map { it.program.playlistId }.distinct().size - 1
        val name = if (h.program.playlistId == active?.id) cardChannel(h)
            else cardChannel(h) + (playlistsAll.orEmpty().firstOrNull { it.id == h.program.playlistId }?.name?.let { " · $it" } ?: "")
        return if (others > 0) "$name · +$others ${if (others == 1) "lista" else "listas"}" else name
    }
    // panel de arriba: el partido del momento (o el último canal) y lo que dejaste a medias. Lo que sale aquí
    // no se repite en su fila; las filas ocultas en Ajustes → Inicio tampoco salen en el panel
    // (solo en pantallas anchas: en el celular las dos tarjetas juntas no caben y todo sigue en sus filas)
    val wide = isWide()
    val shownRows = androidx.compose.runtime.remember(homeRowsPref, wide) {
        if (wide) com.danilo.fluxiptv.data.HomeRows.visible(homeRowsPref).toSet() else emptySet()
    }
    val nextItem = androidx.compose.runtime.remember(nextTeam) {
        nextTeam?.let { com.danilo.fluxiptv.data.AgendaItem(it.title, it.start, it.start + 2 * 3_600_000L, emptyList(), isMatch = true) }
    }
    fun gameOf(m: com.danilo.fluxiptv.data.AgendaItem) = if (m === nextItem) nextTeam
        else com.danilo.fluxiptv.data.MatchArt.find(espnTeam, m.title, m.start) ?: com.danilo.fluxiptv.data.MatchArt.find(espnToday, m.title, m.start)
    fun isLive(m: com.danilo.fluxiptv.data.AgendaItem, g: com.danilo.fluxiptv.data.Leagues.Game?) = com.danilo.fluxiptv.data.SportsBoard.liveNow(m, g, minute)
    val panelMatch = androidx.compose.runtime.remember(team, nextItem, todayMatches, espnTeam, espnToday, minute, shownRows) {
        val mine = if ("team" in shownRows) team.ifEmpty { listOfNotNull(nextItem) } else emptyList()
        val today = if ("matches" in shownRows) todayMatches.filter { it.stop > minute } else emptyList()
        com.danilo.fluxiptv.ui.moderna.HomePanel.pick(mine, today.filter { com.danilo.fluxiptv.ui.moderna.HomePanel.confirmed(it, gameOf(it)) }, minute) { isLive(it, gameOf(it)) }
    }
    val panelCont = cont.firstOrNull()?.takeIf { "cont" in shownRows }
    val panelChan = recents.firstOrNull()?.takeIf { "rec" in shownRows }
    // al costado, debajo del partido: el que sigue de tu equipo; si no hay, tu último canal
    val sideTeam = if ("team" in shownRows) com.danilo.fluxiptv.ui.moderna.HomePanel.side(team, nextItem, panelMatch) else null
    // la portada sin nada a medias: una serie nueva o lo más visto de la semana
    val heroTitle = if (panelCont != null) null else newSeries.firstOrNull()?.takeIf { "news" in shownRows }?.let { "Serie nueva" to it }
        ?: trendSeries.firstOrNull()?.takeIf { "trs" in shownRows }?.let { "En tendencia esta semana" to it }
        ?: trendMovies.firstOrNull()?.takeIf { "trm" in shownRows }?.let { "En tendencia esta semana" to it }
    // nombre con el que se busca su ficha (TMDB) y si es serie
    val heroKey = panelCont?.let { c ->
        val ep = vm.store.unscoped(c.progress.key)?.startsWith("ep:") == true
        (if (ep) com.danilo.fluxiptv.player.PlayerLook.vodTitle(c.progress.title).first else c.progress.title) to ep
    } ?: heroTitle?.second?.let { it.sources[0].name to (it.kind == com.danilo.fluxiptv.data.Kind.SERIES) }
    // null: todavía buscando (la imagen anterior se queda hasta saber cuál va)
    val heroMeta by produceState<Pair<Pair<String, Boolean>, com.danilo.fluxiptv.data.Tmdb.Meta?>?>(null, heroKey) {
        value = heroKey?.let { k -> k to (try { vm.meta(k.first, k.second) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }) }
    }
    val heroInfo = heroMeta?.takeIf { it.first == heroKey }?.second
    var heroImg by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<String?>(null) }
    androidx.compose.runtime.LaunchedEffect(heroMeta, heroKey) {
        if (heroKey == null) heroImg = null
        else if (heroMeta?.first == heroKey) heroImg = heroImage(heroInfo?.backdrop ?: heroInfo?.poster ?: panelCont?.info?.logo ?: heroTitle?.second?.sources?.get(0)?.logo)
    }
    val heroStream by produceState<Stream?>(null, panelCont?.progress?.key, panelCont?.progress?.playlistId) { value = null; value = panelCont?.let { vm.titleOf(it) } }
    // OK en una tarjeta de partido: la ficha (escudos, todos los canales, estadísticas, tabla), también en vivo
    var teamDetail by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<Pair<com.danilo.fluxiptv.data.AgendaItem, com.danilo.fluxiptv.data.Leagues.Game?>?>(null) }
    teamDetail?.let { (m, g) -> com.danilo.fluxiptv.ui.moderna.MatchScreen(vm, m, g) { teamDetail = null } }
    val storeTick by vm.store.changes.collectAsState()
    val nextEp = androidx.compose.runtime.remember(storeTick, active?.id) { active?.id?.let { vm.store.nextEp(it) } }

    val empty = cont.isEmpty() && favs.isEmpty() && recents.isEmpty() && sports.isEmpty() && movieFavs.isEmpty() && seriesFavs.isEmpty()

    // al llegar a la portada se ve entera (si no, el foco en un botón la dejaba cortada bajo la barra)
    // (con una pausa: el desplazamiento propio del foco llega después y la volvía a cortar)
    val heroFocus = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    val heroOn = panelCont != null || heroTitle != null || panelChan != null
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
        // ese póster ya no está (viste sus episodios nuevos): a la portada, no a la nada
        runCatching { heroFocus.requestFocus() }
    }
    contMenu?.let { c ->
        ContinueMenu(c, onClose = { contMenu = null }, onFile = {
            contMenu = null
            scope.launch { vm.titleOf(c)?.let { vm.homeReturn = "hero"; CrossCatalog.open(vm, it) } }
        }) { watched ->
            contMenu = null
            val w = c.progress
            vm.setWatched(listOf(MainViewModel.ToMark(w.playlistId, w.key, w.title, w.durationMs)), watched)
            // la tarjeta se va: el control queda en la portada
            scope.launch { kotlinx.coroutines.delay(600); runCatching { heroFocus.requestFocus() } }
        }
    }
    // la portada llega un poco después que el resto (canales recientes): si se estaba al principio, se
    // muestra (si no, quedaba arriba, fuera de la pantalla, y se veía "Tu equipo" primero)
    val hasHero = recents.isNotEmpty() || team.any { it.start - minute < 3 * 3_600_000L } || cont.isNotEmpty()
    // las filas que llegan después (Para ti, tendencias) se agregan arriba de lo que se ve: si estabas al
    // principio, la lista vuelve arriba para mostrarlas (si no, quedaban fuera de la vista)
    // «Tu equipo» (el próximo partido llega ~10 s después: 6 s de espera + calendarios) también va arriba:
    // sin esto quedaba sobre «Visto recientemente», fuera de la vista (09/12/2026, Colo Colo–O'Higgins)
    androidx.compose.runtime.LaunchedEffect(panelMatch != null, heroTitle != null, forYou.isNotEmpty() || forYouAll.isNotEmpty(), trendMovies.isNotEmpty(), newSeries.isNotEmpty(), newEps.isNotEmpty(), recents.isNotEmpty(), nextTeam != null, team.isNotEmpty()) {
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
    Box(Modifier.fillMaxSize()) {
    // la imagen de la portada: detrás de todo, llega hasta la línea de arriba (62 dp) y sube junto con la lista
    // con el partido o el canal al costado se corre hacia el centro; sin nada ahí, llega al borde derecho
    val aside = panelMatch != null || sideTeam != null || (panelChan != null && (panelCont != null || heroTitle != null))
    if (wide) com.danilo.fluxiptv.ui.moderna.CineImage(heroImg, Modifier.align(Alignment.TopEnd)
        .wrapContentSize(Alignment.TopEnd, unbounded = true).offset(x = if (aside) (-96).dp else 0.dp, y = (-62).dp).size(620.dp, 349.dp)
        .graphicsLayer {
            val panel = listState.layoutInfo.visibleItemsInfo.firstOrNull { it.key == "panel" }
            if (panel == null) alpha = 0f else translationY = panel.offset.toFloat()
        }, bothSides = aside)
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
        if (panelMatch != null || panelCont != null || panelChan != null || heroTitle != null) item(key = "panel", contentType = "panel") {
            Row(
                Modifier.fillMaxWidth().padding(start = 20.dp, end = 24.dp).height(204.dp).then(heroTop).focusProperties {
                    // desde el menú o las pestañas: a «Continuar» (por cercanía caía en el partido)
                    enter = { d ->
                        if (heroOn && vm.homeReturn == null && (d == androidx.compose.ui.focus.FocusDirection.Right || d == androidx.compose.ui.focus.FocusDirection.Down)) heroFocus
                        else androidx.compose.ui.focus.FocusRequester.Default
                    }
                    exit = { d ->
                        when (d) {
                            androidx.compose.ui.focus.FocusDirection.Left ->
                                com.danilo.fluxiptv.ui.moderna.RailFocus.selected ?: androidx.compose.ui.focus.FocusRequester.Cancel
                            androidx.compose.ui.focus.FocusDirection.Right -> androidx.compose.ui.focus.FocusRequester.Cancel
                            else -> androidx.compose.ui.focus.FocusRequester.Default
                        }
                    }
                }.focusGroup(),
                horizontalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                val hero = Modifier.weight(1f)
                val chanHero = panelCont == null && heroTitle == null && panelChan != null
                fun play(c: Stream) = PlayerActivity.startStream(ctx, c, VirtualCat.RECENT)
                when {
                    panelCont != null -> {
                        val w = panelCont.progress
                        val (name, detail) = com.danilo.fluxiptv.player.PlayerLook.vodTitle(w.title)
                        com.danilo.fluxiptv.ui.moderna.HomeHero(
                            tag = "Sigue viendo", title = heroInfo?.title ?: VodName.of(name).title,
                            detail = detail?.let(com.danilo.fluxiptv.ui.moderna.HomePanel::shortEpisode), plot = null,
                            progress = if (w.durationMs > 0) w.positionMs.toFloat() / w.durationMs else null,
                            left = com.danilo.fluxiptv.ui.moderna.HomePanel.left(w.positionMs, w.durationMs)?.replaceFirstChar { it.uppercase() },
                            action = "Continuar", actionModifier = Modifier.focusRequester(heroFocus), onAction = { resume(ctx, w.playlistId, panelCont) }, onLong = { contMenu = panelCont },
                            second = heroStream?.let { "Ver ficha" }, secondModifier = back("hero"),
                            onSecond = { heroStream?.let { vm.homeReturn = "hero"; CrossCatalog.open(vm, it) } }, modifier = hero,
                        )
                    }
                    heroTitle != null -> com.danilo.fluxiptv.ui.moderna.HomeHero(
                        tag = heroTitle.first, title = heroInfo?.title ?: VodName.of(heroTitle.second.title).title,
                        detail = heroInfo?.let { com.danilo.fluxiptv.ui.moderna.DetailModel.facts(it.year, it.rating, null, it.genres) },
                        plot = heroInfo?.overview, progress = null, left = null,
                        action = "Ver ficha", actionModifier = Modifier.focusRequester(heroFocus).then(back("hero")),
                        onAction = { vm.homeReturn = "hero"; CrossCatalog.openTitle(vm, heroTitle.second) },
                        second = null, secondModifier = Modifier, onSecond = {}, modifier = hero,
                    )
                    panelChan != null -> com.danilo.fluxiptv.ui.moderna.HomeHero(
                        tag = "Tu último canal", title = channelParts(panelChan.name).title, detail = panelChan.epgId?.let { now[it] }?.title,
                        plot = null, progress = null, left = null, action = "Ver canal", actionModifier = Modifier.focusRequester(heroFocus), onAction = { play(panelChan) },
                        second = null, secondModifier = Modifier, onSecond = {}, modifier = hero,
                    )
                    else -> Spacer(hero)
                }
                Column(Modifier.width(310.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(10.dp, Alignment.CenterVertically)) {
                    if (panelMatch != null) {
                        val game = gameOf(panelMatch); val m = withGuide(panelMatch, game); val day = dayLabel(m.start)
                        com.danilo.fluxiptv.ui.moderna.MatchPanel(m, game, isLive(m, game), if (day == "Hoy") null else day, channelText(m),
                            Modifier.fillMaxWidth().height(136.dp)) { teamDetail = m to game }
                    }
                    val low = Modifier.fillMaxWidth().height(58.dp)
                    if (sideTeam != null) {
                        val game = gameOf(sideTeam); val m = withGuide(sideTeam, game)
                        com.danilo.fluxiptv.ui.moderna.TeamPanel(m, game, isLive(m, game), dayLabel(m.start).lowercase(), low) { teamDetail = m to game }
                    } else if (panelChan != null && !chanHero) com.danilo.fluxiptv.ui.moderna.ChannelPanel(panelChan, panelChan.epgId?.let { now[it] }, low) { play(panelChan) }
                }
            }
        }
        // ⚽ partidos de mi equipo (hoy y mañana)
        blocks["team"] = {
            val next = nextTeam
            if (team.isEmpty() && next != null && panelMatch !== nextItem && sideTeam == null) item(key = "team", contentType = "row") {
                HomeRow("Tu equipo", "próximo partido · tus listas todavía no traen el canal") {
                    item(key = "tm_next") {
                        val day = dayLabel(next.start)
                        com.danilo.fluxiptv.ui.moderna.MatchCard(
                            title = next.title, start = next.start, live = next.live, game = next,
                            channel = "sin canal todavía · OK para la ficha",
                            onClick = {
                                teamDetail = com.danilo.fluxiptv.data.AgendaItem(next.title, next.start, next.start + 2 * 3_600_000L, emptyList(), isMatch = true) to next
                            },
                            dateLabel = if (day == "Hoy") null else day,
                        )
                    }
                }
            }
            val team = team.filter { it != panelMatch && it != sideTeam }
            if (team.isNotEmpty()) item(key = "team", contentType = "row") {
                HomeRow("Tu equipo", "próximos 7 días · te avisamos 10 min antes y al empezar") {
                    items(team.size, key = { "tm_$it" }) { i ->
                        val m0 = team[i]
                        val t = System.currentTimeMillis()
                        val game = androidx.compose.runtime.remember(m0, espnTeam) { com.danilo.fluxiptv.data.MatchArt.find(espnTeam, m0.title, m0.start) }
                        val m = withGuide(m0, game)
                        val live = com.danilo.fluxiptv.data.SportsBoard.liveNow(m, game, t)
                        val day = dayLabel(m.start)
                        com.danilo.fluxiptv.ui.moderna.MatchCard(
                            title = m.title, start = m.start, live = live, game = game,
                            channel = channelText(m),
                            // la ficha: todos los canales de cada lista, estadísticas, tabla, aviso y grabar
                            onClick = { teamDetail = m to game },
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
        val contRow = if (panelCont != null) cont.drop(1) else cont
        blocks["favs"] = {
            if (favs.isNotEmpty()) item(key = "favs", contentType = "row") {
                HomeRow("Favoritos", "OK para ver · mantén OK para opciones") {
                    items(favs, key = { "f_" + it.streamId }, contentType = { "ch" }) { s ->
                        LiveCard(s, com.danilo.fluxiptv.ui.moderna.rememberNow(vm, s, now)) { PlayerActivity.startStream(ctx, s, VirtualCat.FAV) }
                    }
                }
            }
        }
        blocks["cont"] = {
            if (contRow.isNotEmpty()) item(key = "cont", contentType = "row") {
                HomeRow("Continuar viendo", note = "Mantén OK para más opciones") {
                    items(contRow, key = { "c_${it.progress.playlistId}_" + it.progress.key }, contentType = { "cont" }) { c ->
                        ContinueCard(c, onLong = { contMenu = c }) { resume(ctx, c.progress.playlistId, c) } }
                }
            }
        }
        val todayLeft = todayMatches.filter { it.stop > minute && it != panelMatch && it != sideTeam }
        blocks["matches"] = {
            if (todayLeft.isNotEmpty()) item(key = "matches") {
                HomeRow("Partidos de hoy", "OK: la ficha con todos los canales, estadísticas y tabla") {
                    items(todayLeft.size, key = { "pm_$it" }) { i -> val m0 = todayLeft[i]
                        val t = System.currentTimeMillis()
                        val game = androidx.compose.runtime.remember(m0, espnToday) { com.danilo.fluxiptv.data.MatchArt.find(espnToday, m0.title, m0.start) }
                        val m = withGuide(m0, game)
                        val live = com.danilo.fluxiptv.data.SportsBoard.liveNow(m, game, t)
                        com.danilo.fluxiptv.ui.moderna.MatchCard(
                            title = m.title, start = m.start, live = live, game = game,
                            channel = cardChannel(bestChannel(m)),
                            onClick = { teamDetail = m to game },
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
                        LiveCard(s, com.danilo.fluxiptv.ui.moderna.rememberNow(vm, s, now)) { PlayerActivity.startStream(ctx, s, s.categoryId) }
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
                        LiveCard(s, com.danilo.fluxiptv.ui.moderna.rememberNow(vm, s, now)) { PlayerActivity.startStream(ctx, s, VirtualCat.RECENT) }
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
                        TitlePoster(vm, g, back(k)) { vm.homeReturn = k; CrossCatalog.openTitle(vm, g) } }
                }
            }
        }
        blocks["trs"] = {
            if (trendSeries.isNotEmpty()) item(key = "trs") {
                HomeRow("Series en tendencia", "en todas tus listas · OK: elige dónde verla") {
                    items(trendSeries.size, key = { "trs_${it}_" + trendSeries[it].title }) { i -> val g = trendSeries[i]; val k = "trs_$i"
                        TitlePoster(vm, g, back(k)) { vm.homeReturn = k; CrossCatalog.openTitle(vm, g) } }
                }
            }
        }
        blocks["newEp"] = {
            if (newEps.isNotEmpty()) item(key = "newEp") {
                HomeRow("Episodios nuevos") {
                    items(newEps, key = { "nep_${it.first.playlistId}_${it.first.streamId}" }) { (s, n) -> val k = "nep_${s.playlistId}_${s.streamId}"
                        PosterMini(vm, s, true, back(k), badge = newEpText(n)) { vm.homeReturn = k; vm.openSeries(s) } }
                }
            }
        }
        blocks["news"] = {
            if (newSeries.isNotEmpty()) item(key = "news") {
                HomeRow("Series nuevas", "estrenadas en los últimos 3 meses · en todas tus listas") {
                    items(newSeries.size, key = { "news_${it}_" + newSeries[it].title }) { i -> val g = newSeries[i]; val k = "news_$i"
                        TitlePoster(vm, g, back(k)) { vm.homeReturn = k; CrossCatalog.openTitle(vm, g) } }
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
            if (forYouAll.isNotEmpty()) item(key = "parati", contentType = "row") {
                HomeRow("Para ti") {
                    items(forYouAll.size, key = { "py_${it}_" + forYouAll[it].title }) { i -> val g = forYouAll[i]; val k = "py_$i"
                        TitlePoster(vm, g, back(k)) { vm.homeReturn = k; CrossCatalog.openTitle(vm, g) } }
                }
            } else if (forYou.isNotEmpty()) item(key = "parati", contentType = "row") {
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
private fun HomeRow(title: String, hint: String? = null, note: String? = null, content: androidx.compose.foundation.lazy.LazyListScope.() -> Unit) {
    // mientras espera su turno, la fila mide apenas el margen + 2 dp: arma solo su primera tarjeta (para tener el alto)
    val ready = com.danilo.fluxiptv.ui.rememberStaggerReady()
    Column {
        // encabezado al estilo Flux 2: MAYÚSCULAS chicas en gris
        Row(Modifier.padding(start = 20.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Text(title.uppercase(), color = com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim,
                fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 14.sp, letterSpacing = 1.sp)
            if (note != null) Text(note, color = com.danilo.fluxiptv.ui.moderna.ModernColors.TextDim.copy(alpha = 0.7f),
                fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontSize = 12.sp, maxLines = 1, modifier = Modifier.padding(start = 12.dp))
        }
        // padding vertical: deja espacio para que la tarjeta con foco crezca sin cortarse
        androidx.compose.runtime.CompositionLocalProvider(
            androidx.compose.foundation.gestures.LocalBringIntoViewSpec provides (LocalRowSpec.current ?: androidx.compose.foundation.gestures.LocalBringIntoViewSpec.current),
        ) {
            LazyRow(
                // al final de la fila → no hace nada (antes el foco saltaba a otra fila o a la portada)
                Modifier.focusProperties {
                    exit = { dir ->
                        when (dir) {
                            // ← en la primera tarjeta: al menú de la izquierda
                            androidx.compose.ui.focus.FocusDirection.Left ->
                                com.danilo.fluxiptv.ui.moderna.RailFocus.selected ?: androidx.compose.ui.focus.FocusRequester.Cancel
                            androidx.compose.ui.focus.FocusDirection.Right -> androidx.compose.ui.focus.FocusRequester.Cancel
                            else -> androidx.compose.ui.focus.FocusRequester.Default
                        }
                    }
                }.focusGroup().then(if (ready) Modifier else Modifier.width(18.dp)),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp), content = content,
            )
        }
    }
}

@Composable
private fun ContinueCard(c: MainViewModel.ContinueItem, onLong: () -> Unit, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    val frac = if (c.progress.durationMs > 0) c.progress.positionMs.toFloat() / c.progress.durationMs else 0f
    FocusBox(onClick = onClick, onLongClick = onLong, shape = shape, scaleOnFocus = 1.05f, modifier = Modifier.width(220.dp)) { _ ->
        Column(Modifier.padding(4.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).glass(shape)) {
                Logo(c.info.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = c.progress.title)
                if (frac > 0) ProgressLine(frac, Modifier.align(Alignment.BottomStart))
            }
            Spacer(Modifier.height(6.dp))
            val name = androidx.compose.runtime.remember(c.progress.title) {
                val (t, d) = com.danilo.fluxiptv.player.PlayerLook.vodTitle(c.progress.title)
                listOfNotNull(VodName.of(t).title, d?.let(com.danilo.fluxiptv.ui.moderna.HomePanel::shortEpisode)).joinToString(" · ")
            }
            Text(name, color = Color.White, fontSize = 12.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Mantener OK en algo a medias: qué hacer con eso */
@Composable
private fun ContinueMenu(c: MainViewModel.ContinueItem, onClose: () -> Unit, onFile: () -> Unit, onMark: (watched: Boolean) -> Unit) {
    val first = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose) {
        Column(Modifier.background(Color(0xF2101722), RoundedCornerShape(20.dp)).padding(24.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            val (t, d) = com.danilo.fluxiptv.player.PlayerLook.vodTitle(c.progress.title)
            Text(VodName.of(t).title, color = Color.White, fontFamily = com.danilo.fluxiptv.ui.moderna.ModernFonts.Inter, fontWeight = FontWeight.Bold,
                fontSize = 20.sp, lineHeight = 25.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            d?.let { Text(it, color = FluxColors.TextDim, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            Spacer(Modifier.height(4.dp))
            com.danilo.fluxiptv.ui.moderna.DetailButton("Quitar de Continuar viendo", modifier = Modifier.focusRequester(first)) { onMark(false) }
            com.danilo.fluxiptv.ui.moderna.DetailButton("Marcar como visto") { onMark(true) }
            com.danilo.fluxiptv.ui.moderna.DetailButton("Ver ficha") { onFile() }
        }
        androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } }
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
private fun PosterMini(vm: MainViewModel, s: Stream, series: Boolean, modifier: Modifier = Modifier, badge: String? = null, onClick: () -> Unit) {
    val meta by produceState(com.danilo.fluxiptv.data.Tmdb.cached(s.name, series), s.name) { value = vm.meta(s.name, series) }
    val shape = RoundedCornerShape(14.dp)
    FocusBox(onClick = onClick, shape = shape, scaleOnFocus = 1.05f, modifier = modifier.width(120.dp)) { _ ->
        Column(Modifier.padding(3.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).glass(shape)) {
                Logo(meta?.poster ?: s.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = s.name)
                badge?.let { NewEpBadge(it, Modifier.align(Alignment.TopEnd).padding(5.dp)) }
            }
            Spacer(Modifier.height(4.dp))
            Text(meta?.title ?: androidx.compose.runtime.remember(s.name) { VodName.of(s.name).title }, color = Color.White, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/**
 * Lo chileno que ESPN no trae, de 365Scores: la Primera B y el básquetbol (Liga Nacional). Va después
 * de ESPN, así que un partido que está en los dos usa el de ESPN.
 */
private suspend fun chileExtra(from: Long, to: Long) = com.danilo.fluxiptv.data.Leagues.chileGames(from, to)
