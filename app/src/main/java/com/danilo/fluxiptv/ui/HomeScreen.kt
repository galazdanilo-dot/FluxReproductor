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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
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
    val todayMatches by produceState<List<com.danilo.fluxiptv.data.AgendaItem>>(emptyList(), active?.id, sync.epgRunning) {
        value = vm.agenda(0).filter { it.isMatch }.take(12)
    }
    val recTick by com.danilo.fluxiptv.data.Recorder.changes.collectAsState()
    val recFiles = androidx.compose.runtime.remember(recTick) { com.danilo.fluxiptv.data.Recorder.recordings(ctx).take(10) }
    val recActive by com.danilo.fluxiptv.data.Recorder.active.collectAsState()

    val teamAll by vm.teamMatches.collectAsState()
    // la lista se arma cada 30 min: los partidos que ya terminaron se quitan solos cada minuto
    val minute by produceState(System.currentTimeMillis()) { while (true) { kotlinx.coroutines.delay(60_000); value = System.currentTimeMillis() } }
    val team = androidx.compose.runtime.remember(teamAll, minute) { teamAll.filter { it.stop > minute } }
    var teamDetail by androidx.compose.runtime.remember { androidx.compose.runtime.mutableStateOf<com.danilo.fluxiptv.data.AgendaItem?>(null) }
    teamDetail?.let { m -> MatchDialog(vm, m) { teamDetail = null } }
    val storeTick by vm.store.changes.collectAsState()
    val nextEp = androidx.compose.runtime.remember(storeTick, active?.id) { active?.id?.let { vm.store.nextEp(it) } }

    val empty = cont.isEmpty() && favs.isEmpty() && recents.isEmpty() && sports.isEmpty() && movieFavs.isEmpty() && seriesFavs.isEmpty()

    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(top = 4.dp, bottom = navInset() + 12.dp),
        verticalArrangement = Arrangement.spacedBy(22.dp),
    ) {
        // portada: el último canal en vivo (o la última película/serie si no hay canales vistos)
        val lastLive = recents.firstOrNull()
        if (lastLive != null) {
            item(key = "hero", contentType = "hero") {
                LiveHero(vm, lastLive, favs.any { it.streamId == lastLive.streamId }) {
                    PlayerActivity.startStream(ctx, lastLive, VirtualCat.RECENT)
                }
            }
        } else cont.firstOrNull()?.let { first ->
            item(key = "hero", contentType = "hero") { Hero(vm, first) { resume(ctx, active?.id, first) } }
        }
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
        if (team.isNotEmpty()) item(key = "team", contentType = "row") {
            HomeRow("⚽ Tu equipo", "próximos 7 días · te avisamos 10 min antes y al empezar") {
                items(team.size, key = { "tm_$it" }) { i ->
                    val m = team[i]
                    val t = System.currentTimeMillis()
                    val live = m.start <= t && m.stop > t
                    val h = m.channels.first()
                    val shape = RoundedCornerShape(18.dp)
                    FocusBox(
                        onClick = {
                            val pid = active?.id
                            // en vivo: directo al canal; si no, el detalle (otros canales, recordatorio, grabar)
                            if (live && pid != null) ctx.startActivity(PlayerActivity.intentFor(ctx, pid, com.danilo.fluxiptv.data.Kind.LIVE, h.sCategoryId, h.sStreamId))
                            else teamDetail = m
                        },
                        shape = shape, scaleOnFocus = 1.05f,
                        modifier = Modifier.width(260.dp).height(118.dp)
                            .background(FluxColors.Surface, shape)
                            .border(1.dp, FluxColors.Accent.copy(alpha = 0.5f), shape),
                    ) { _ ->
                        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text((if (dayLabel(m.start) == "Hoy") "" else dayLabel(m.start) + " ") + hhmm(m.start),
                                    color = FluxColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(8.dp))
                                if (live) LiveBadge()
                            }
                            Text(m.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Logo(h.sLogo, Modifier.size(width = 38.dp, height = 24.dp), fallback = h.sName)
                                Spacer(Modifier.width(8.dp))
                                Text(h.sName, color = FluxColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
        // 🎬 próximo episodio de la serie que estabas viendo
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
        val contRow = if (lastLive != null) cont else cont.drop(1)
        if (favs.isNotEmpty()) item(key = "favs", contentType = "row") {
            HomeRow("Favoritos", "OK para ver · mantén OK para opciones") {
                items(favs, key = { "f_" + it.streamId }, contentType = { "ch" }) { s ->
                    LiveCard(s, s.epgId?.let { now[it] }) { PlayerActivity.startStream(ctx, s, VirtualCat.FAV) }
                }
            }
        }
        if (contRow.isNotEmpty()) item(key = "cont", contentType = "row") {
            HomeRow("Continuar viendo", "películas y series") {
                items(contRow, key = { "c_" + it.progress.key }, contentType = { "cont" }) { c -> ContinueCard(c) { resume(ctx, active?.id, c) } }
            }
        }
        if (todayMatches.isNotEmpty()) item(key = "matches") {
            HomeRow("Partidos de hoy", "abre la agenda deportiva") {
                items(todayMatches.size, key = { "pm_$it" }) { i -> val m = todayMatches[i]
                    val t = System.currentTimeMillis()
                    val live = m.start <= t && m.stop > t
                    val shape = RoundedCornerShape(16.dp)
                    FocusBox(onClick = { vm.section.value = Section.AGENDA }, shape = shape, modifier = Modifier.width(220.dp).height(104.dp).glass(shape)) { _ ->
                        Column(Modifier.padding(10.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(hhmm(m.start), color = FluxColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                Spacer(Modifier.width(8.dp))
                                if (live) LiveBadge()
                            }
                            Text(m.title, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            Text(m.channels.first().sName, color = FluxColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
        if (sports.isNotEmpty()) item(key = "sports") {
            HomeRow("Deportes en vivo ahora") {
                items(sports, key = { "s_" + it.first.streamId }) { (s, p) ->
                    LiveCard(s, p) { PlayerActivity.startStream(ctx, s, s.categoryId) }
                }
            }
        }
        if (most.isNotEmpty()) item(key = "most") {
            HomeRow("Tus más vistos") {
                items(most, key = { "mw_" + it.streamId }) { s ->
                    LiveCard(s, s.epgId?.let { now[it] }) { PlayerActivity.startStream(ctx, s, s.categoryId) }
                }
            }
        }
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
        if (recents.size > 1) item(key = "rec", contentType = "row") {
            HomeRow("Vistos recientemente") {
                items(recents.drop(1), key = { "r_" + it.streamId }, contentType = { "ch" }) { s ->
                    LiveCard(s, s.epgId?.let { now[it] }) { PlayerActivity.startStream(ctx, s, VirtualCat.RECENT) }
                }
            }
        }
        if (movieFavs.isNotEmpty()) item(key = "mfav") {
            HomeRow("Películas favoritas") {
                items(movieFavs, key = { "m_" + it.streamId }) { s -> PosterMini(vm, s, false) { vm.openMovie(s) } }
            }
        }
        if (seriesFavs.isNotEmpty()) item(key = "sfav") {
            HomeRow("Series favoritas") {
                items(seriesFavs, key = { "sr_" + it.streamId }) { s -> PosterMini(vm, s, true) { vm.openSeries(s) } }
            }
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
        SectionTitle(title, Modifier.padding(start = 18.dp, bottom = 10.dp), hint = if (isWide()) hint else null)
        // padding vertical: deja espacio para que la tarjeta con foco crezca sin cortarse
        LazyRow(
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(14.dp), content = content,
        )
    }
}

/** Portada con el último canal en vivo: programa actual, progreso, botones y lo que viene después */
@Composable
private fun LiveHero(vm: MainViewModel, s: Stream, isFav: Boolean, onPlay: () -> Unit) {
    val wide = isWide()
    val progs by produceState<List<Program>>(emptyList(), s.streamId) {
        val epg = s.epgId
        value = if (epg == null) emptyList() else vm.repo.epg.upcoming(s.playlistId, epg, System.currentTimeMillis(), 2)
    }
    val t = System.currentTimeMillis()
    val cur = progs.firstOrNull { it.start <= t && it.stop > t }
    val next = progs.firstOrNull { it.start >= (cur?.stop ?: t) && it !== cur }
    var fav by androidx.compose.runtime.remember(isFav) { androidx.compose.runtime.mutableStateOf(isFav) }
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.padding(horizontal = 16.dp).fillMaxWidth().height(if (wide) 236.dp else 250.dp)
            .clip(shape)
            .background(FluxColors.Surface),
    ) {
        Column(Modifier.align(Alignment.CenterStart).padding(horizontal = 26.dp).fillMaxWidth(if (wide) 0.62f else 1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("En vivo", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.background(FluxColors.Live, RoundedCornerShape(4.dp)).padding(horizontal = 8.dp, vertical = 3.dp))
                Spacer(Modifier.width(10.dp))
                Eyebrow("Seguir viendo", color = FluxColors.TextSoft)
            }
            Spacer(Modifier.height(8.dp))
            Text(s.name, color = Color.White, fontSize = if (wide) 50.sp else 32.sp, fontFamily = FluxFonts.Display,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, lineHeight = 52.sp)
            Text(cur?.let { "${it.title}, ${hhmm(it.start)} a ${hhmm(it.stop)}" } ?: "Sin guía de programación",
                color = FluxColors.TextSoft, fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (cur != null) {
                Spacer(Modifier.height(12.dp))
                ProgressLine((t - cur.start).toFloat() / (cur.stop - cur.start).coerceAtLeast(1), Modifier.widthIn(max = 380.dp))
            }
            Spacer(Modifier.height(14.dp))
            Row {
                TvButton(onClick = onPlay) { Text("Ver ahora", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                TvButton(onClick = { vm.section.value = Section.GUIDE }) { Text("Guía", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
                TvButton(onClick = { vm.toggleFavorite(s) { fav = it } }) { Text(if (fav) "★ Favorito" else "☆ Favorito", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
            }
        }
        if (wide) Column(
            Modifier.align(Alignment.CenterEnd).padding(end = 36.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Logo(s.logo, Modifier.size(width = 200.dp, height = 124.dp), fallback = s.name)
            next?.let {
                Spacer(Modifier.height(12.dp))
                Text("Después, ${hhmm(it.start)}", color = FluxColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.Medium)
                Text(it.title, color = FluxColors.Text.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.width(220.dp), textAlign = androidx.compose.ui.text.style.TextAlign.Center)
            }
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
    FocusBox(onClick = onClick, shape = shape, scaleOnFocus = 1.06f, modifier = Modifier.width(196.dp).height(118.dp).glass(shape)) { _ ->
        Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Row(verticalAlignment = Alignment.Top) {
                Logo(s.logo, Modifier.size(width = 72.dp, height = 40.dp), fallback = s.name)
                Spacer(Modifier.weight(1f))
                if (s.num > 0) Text(s.num.toString(), color = FluxColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            }
            Column {
                Text(s.name, color = Color.White, fontSize = 17.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.SemiBold,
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
private fun PosterMini(vm: MainViewModel, s: Stream, series: Boolean, onClick: () -> Unit) {
    val meta by produceState(com.danilo.fluxiptv.data.Tmdb.cached(s.name, series), s.name) { value = vm.meta(s.name, series) }
    val shape = RoundedCornerShape(14.dp)
    FocusBox(onClick = onClick, shape = shape, scaleOnFocus = 1.05f, modifier = Modifier.width(120.dp)) { _ ->
        Column(Modifier.padding(3.dp)) {
            Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).glass(shape)) {
                Logo(meta?.poster ?: s.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = s.name)
            }
            Spacer(Modifier.height(4.dp))
            Text(meta?.title ?: s.name, color = Color.White, fontSize = 11.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}
