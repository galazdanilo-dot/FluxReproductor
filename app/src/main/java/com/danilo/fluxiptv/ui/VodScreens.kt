package com.danilo.fluxiptv.ui

import androidx.compose.ui.focus.focusRequester

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.VirtualCat
import com.danilo.fluxiptv.data.XtreamApi
import com.danilo.fluxiptv.player.PlayerActivity

@Composable
fun VodScreen(vm: MainViewModel, b: MainViewModel.Browse, isSeries: Boolean) {
    val favIds by b.favIds.collectAsState()
    val progress by vm.progressFrac.collectAsState()
    val ctx = LocalContext.current
    val onOpen: (Stream) -> Unit = { s ->
        if (isSeries) vm.openSeries(s) else vm.openMovie(s)
    }
    val onFav: (Stream) -> Unit = { s ->
        vm.toggleFavorite(s) { added ->
            Toast.makeText(ctx, if (added) "Agregado a favoritos" else "Quitado de favoritos", Toast.LENGTH_SHORT).show()
        }
    }

    // Flux 2: filas por categoría también en el celular (con "Mostrar todo" para la grilla)
    if (true) {
        VodBrowse(vm, b, isSeries, favIds, progress, onOpen, onFav)
    } else {
        val cats by b.categories.collectAsState()
        val selected by b.selected.collectAsState()
        val streams by b.streams.collectAsState()
        val allCats = listOf(
            Category(0, "", VirtualCat.ALL, "Todas", -2, 0),
            Category(0, "", VirtualCat.FAV, "★ Favoritos", -1, 0),
        ) + cats
        Column(Modifier.fillMaxSize()) {
            CategoryChips(allCats, selected) { b.select(it) }
            PosterGrid(streams, favIds, progress, onOpen, onFav, Modifier.weight(1f))
        }
    }
}

@Composable
fun PosterGrid(
    streams: List<Stream>?,
    favIds: Set<String>,
    progress: Map<String, Float>,
    onOpen: (Stream) -> Unit,
    onFav: (Stream) -> Unit,
    modifier: Modifier,
    onFocus: ((Stream) -> Unit)? = null,
    /** recibe el foco el primer póster (la grilla de "Mostrar todo") */
    firstFocus: androidx.compose.ui.focus.FocusRequester? = null,
) {
    val tv = isTv()
    Box(modifier.fillMaxHeight()) {
        when {
            streams == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = FluxColors.Accent)
            streams.isEmpty() -> Text("Nada por aquí", color = FluxColors.TextDim, modifier = Modifier.align(Alignment.Center))
            else -> LazyVerticalGrid(
                columns = GridCells.Adaptive(if (tv) 150.dp else 108.dp),
                contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = navInset()),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp),
                modifier = Modifier.fillMaxSize(),
            ) {
                items(streams.size, key = { streams[it].streamId }, contentType = { 0 }) { i -> val s = streams[i]
                    PosterCard(s, s.streamId in favIds, progress["${s.kind}:${s.streamId}"], onOpen, onFav, onFocus,
                        modifier = if (i == 0 && firstFocus != null) Modifier.focusRequester(firstFocus) else Modifier)
                }
            }
        }
    }
}

@Composable
internal fun PosterCard(
    s: Stream, fav: Boolean, progress: Float?, onOpen: (Stream) -> Unit, onFav: (Stream) -> Unit,
    onFocus: ((Stream) -> Unit)? = null,
    modifier: Modifier = Modifier,
) {
    val inProgress = progress != null && progress < 1f
    val shape = RoundedCornerShape(16.dp)
    FocusBox(
        modifier = modifier,
        onClick = { onOpen(s) }, onLongClick = { onFav(s) }, scaleOnFocus = 1.06f, shape = shape,
        onFocus = if (onFocus != null) ({ onFocus(s) }) else null,
    ) { _ ->
        // carátula con el título sobre un degradado, estilo streaming
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape).glass(shape)) {
            VodPoster(s, Modifier.fillMaxSize())
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.5f)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xF005060A))))
            )
            Text(
                s.name, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.align(Alignment.BottomStart).padding(start = 8.dp, end = 8.dp, bottom = if (inProgress) 10.dp else 8.dp),
            )
            if (fav) Icon(Icons.Default.Star, null, tint = Color(0xFFFFC94D),
                modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(18.dp))
            s.rating?.let {
                Text("★ $it", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.align(Alignment.TopStart).padding(6.dp)
                        .background(Color(0x99000000), RoundedCornerShape(6.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
            }
            if (progress == 1f) WatchedBadge(Modifier.align(Alignment.TopEnd).padding(top = if (fav) 28.dp else 6.dp, end = 6.dp))
            else if (inProgress) WatchBar(progress!!, Modifier.align(Alignment.BottomStart))
        }
    }
}

@Composable
fun SeriesDetailScreen(vm: MainViewModel, s: Stream) {
    val ui by vm.seriesUi.collectAsState()
    val active by vm.active.collectAsState()
    // los vistos de la lista de ESTA serie (puede no ser la activa si se eligió en "¿Dónde verla?")
    val progress by remember(s.playlistId) { vm.progressOf(s.playlistId) }.collectAsState(emptyMap())
    val ctx = LocalContext.current
    var season by remember(s.streamId) { mutableIntStateOf(-1) }
    val meta by androidx.compose.runtime.produceState(com.danilo.fluxiptv.data.Tmdb.cached(s.name, true), s.name) {
        value = vm.meta(s.name, true)
    }

    Column(Modifier.fillMaxSize().background(FluxColors.Bg).statusBarsPadding().padding(20.dp)) {
        Row {
            Logo(meta?.poster ?: s.logo, Modifier.width(120.dp).aspectRatio(2f / 3f), contentScale = ContentScale.Crop, fallback = s.name)
            Spacer(Modifier.width(18.dp))
            Column(Modifier.weight(1f)) {
                Text(meta?.title ?: s.name, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold, maxLines = 2)
                val info = listOfNotNull(meta?.year, (meta?.rating ?: s.rating?.toDoubleOrNull())?.let { "★ %.1f".format(it) },
                    meta?.genres?.take(3)?.joinToString(" · ")?.ifBlank { null }).joinToString("  ·  ")
                if (info.isNotEmpty()) Text(info, color = FluxColors.Accent, fontSize = 13.sp)
                meta?.trailerKey?.let { k ->
                    var showTrailer by remember { mutableStateOf(false) }
                    TvButton(onClick = { showTrailer = true }) { Text("🎞  Tráiler") }
                    if (showTrailer) TrailerDialog(k) { showTrailer = false }   // se ve dentro de la app
                }
                Spacer(Modifier.height(8.dp))
                val plot = meta?.overview ?: (ui as? SeriesUi.Ready)?.info?.plot ?: s.plot
                plot?.let { Text(it, color = FluxColors.TextDim, fontSize = 13.sp, maxLines = 6, overflow = TextOverflow.Ellipsis) }
            }
        }
        Spacer(Modifier.height(16.dp))
        when (val u = ui) {
            SeriesUi.Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = FluxColors.Accent)
            }
            is SeriesUi.Error -> Text(u.msg, color = FluxColors.Accent)
            is SeriesUi.Ready -> {
                val seasons = u.info.seasons
                if (seasons.isEmpty()) { Text("Esta serie no tiene episodios", color = FluxColors.TextDim); return@Column }
                // al abrir: la temporada y el episodio que tocan (el que vas viendo, o el siguiente al último visto)
                val next = remember(seasons, progress.size) {
                    val all = seasons.values.flatten()
                    val last = all.indexOfLast { progress["ep:${it.id}"] != null }
                    when {
                        last < 0 -> all.firstOrNull()
                        progress["ep:${all[last].id}"] == 1f -> all.getOrNull(last + 1) ?: all[last]
                        else -> all[last]
                    }
                }
                val current = if (season in seasons.keys) season else next?.season ?: seasons.keys.first()
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(seasons.keys.toList()) { n -> Chip("Temporada $n", n == current) { season = n } }
                }
                Spacer(Modifier.height(12.dp))
                val eps = seasons[current].orEmpty()
                // series de listas M3U: solo traen "S01E02"; nombre, sinopsis e imagen de cada episodio desde TMDB
                val m3u = s.streamId.contains("m3us:")
                val epMeta by androidx.compose.runtime.produceState<Map<Int, com.danilo.fluxiptv.data.Tmdb.EpMeta>?>(null, current, s.name) {
                    if (m3u) value = com.danilo.fluxiptv.data.Tmdb.season(ctx, s.name, current)
                }
                fun title(e: XtreamApi.Episode) = epMeta?.get(e.number)?.name?.takeIf { m3u && e.title.startsWith("Episodio ") } ?: e.title
                val epList = remember(current) {
                    androidx.compose.foundation.lazy.LazyListState(firstVisibleItemIndex = eps.indexOf(next).coerceAtLeast(0))
                }
                LazyColumn(state = epList, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(eps, key = { it.id }) { e ->
                        val key = "ep:${e.id}"
                        FocusBox(
                            onClick = {
                                val p = vm.playlistOf(s) ?: active
                                if (p != null) PlayerActivity.startQueue(
                                    ctx, p.id,
                                    titles = eps.map { "${s.name} · T${it.season}E${it.number} ${title(it)}".trim() },
                                    urls = eps.map { XtreamApi.episodeUrl(vm.repo.resolvePlaylist(p, s.streamId), it.id, it.ext) },
                                    keys = eps.map { "ep:${it.id}" },
                                    index = eps.indexOf(e),
                                    logo = s.logo,
                                )
                            },
                            modifier = Modifier.fillMaxWidth(),
                        ) { _ ->
                            Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                                // tamaño fijo: si no, la barra de avance (ancho completo) estiraba la miniatura a todo
                                // el ancho, el texto quedaba sin espacio (una letra por línea) y la fila salía gigante y vacía
                                Box(Modifier.size(width = 128.dp, height = 72.dp).clip(RoundedCornerShape(8.dp))) {
                                    Logo(e.image ?: epMeta?.get(e.number)?.still ?: s.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
                                    Icon(Icons.Default.PlayArrow, null, tint = Color.White, modifier = Modifier.align(Alignment.Center))
                                    val f = progress[key]
                                    // visto: imagen atenuada con ✓; a medias: barra con lo que llevas
                                    if (f == 1f) Box(Modifier.matchParentSize().background(Color(0x99000000)))
                                    if (f == 1f) WatchedBadge(Modifier.align(Alignment.TopEnd).padding(4.dp))
                                    else if (f != null) WatchBar(f, Modifier.align(Alignment.BottomStart))
                                }
                                Spacer(Modifier.width(14.dp))
                                Column(Modifier.weight(1f)) {
                                    Text("${e.number}. ${title(e)}", color = if (progress[key] == 1f) FluxColors.TextDim else Color.White,
                                        fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    progress[key]?.let { f ->
                                        Text(if (f == 1f) "✓ Visto" else "▶ Vas en el ${(f * 100).toInt().coerceAtLeast(1)} %  ·  OK para seguir",
                                            color = if (f == 1f) FluxColors.Good else FluxColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    }
                                    // "00:00:00" (el panel no la sabe): no se muestra
                                    e.duration?.takeIf { d -> d.any { it in '1'..'9' } }?.let { Text(it, color = FluxColors.TextDim, fontSize = 12.sp) }
                                    (e.plot ?: epMeta?.get(e.number)?.overview)?.let { Text(it, color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 2,
                                        overflow = TextOverflow.Ellipsis) }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun FavoritesScreen(vm: MainViewModel) {
    var tab by remember { mutableIntStateOf(0) }
    val liveFav by vm.live.favorites.collectAsState()
    val movieFav by vm.movies.favorites.collectAsState()
    val seriesFav by vm.series.favorites.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    val progress by vm.progressFrac.collectAsState()
    val ctx = LocalContext.current
    val onFav: (Stream) -> Unit = { s -> vm.toggleFavorite(s) { } }

    Column(Modifier.fillMaxSize().padding(top = 8.dp)) {
        Row(Modifier.padding(horizontal = 14.dp).horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("TV en vivo (${liveFav.size})", "Películas (${movieFav.size})", "Series (${seriesFav.size})")
                .forEachIndexed { i, t -> Chip(t, tab == i) { tab = i } }
        }
        Spacer(Modifier.height(6.dp))
        when (tab) {
            0 -> if (liveFav.isEmpty()) EmptyFav() else LazyColumn(
                contentPadding = PaddingValues(start = 12.dp, end = 12.dp, top = 4.dp, bottom = navInset()),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(liveFav, key = { it.streamId }) { s ->
                    ChannelRow(s, true, s.epgId?.let { now[it] }, { PlayerActivity.startStream(ctx, it, VirtualCat.FAV) }, onFav)
                }
            }
            1 -> if (movieFav.isEmpty()) EmptyFav() else PosterGrid(movieFav, movieFav.map { it.streamId }.toSet(), progress,
                { vm.openMovie(it) }, onFav, Modifier.fillMaxSize())
            else -> if (seriesFav.isEmpty()) EmptyFav() else PosterGrid(seriesFav, seriesFav.map { it.streamId }.toSet(), progress,
                { vm.openSeries(it) }, onFav, Modifier.fillMaxSize())
        }
    }
}

@Composable
private fun EmptyFav() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text("Mantén presionado un canal o película para agregarlo a favoritos", color = FluxColors.TextDim,
            fontSize = 14.sp, modifier = Modifier.padding(24.dp))
    }
}

/** Etiqueta de tipo para resultados de búsqueda */
fun kindLabel(kind: String) = when (kind) { Kind.LIVE -> "Canal"; Kind.MOVIE -> "Película"; else -> "Serie" }

/** Panel de detalle de películas y series: imagen grande (TMDB), datos, sinopsis y botones */
@Composable
private fun VodDetailPanel(
    vm: MainViewModel, s: Stream?, isSeries: Boolean, isFav: Boolean,
    onOpen: (Stream) -> Unit, onFav: (Stream) -> Unit, modifier: Modifier,
) {
    Column(
        modifier.drawBehind { drawRect(FluxColors.Line, size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height)) }
            .padding(start = 20.dp, top = 14.dp),
    ) {
        if (s == null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text(if (isSeries) "Recorre las series para ver su información" else "Recorre las películas para ver su información",
                    color = FluxColors.TextDim, fontSize = 14.sp)
            }
            return@Column
        }
        val meta by androidx.compose.runtime.produceState(com.danilo.fluxiptv.data.Tmdb.cached(s.name, isSeries), s.streamId) {
            value = vm.meta(s.name, isSeries)
        }
        Box(Modifier.fillMaxWidth().height(180.dp).clip(RoundedCornerShape(10.dp)).background(FluxColors.Surface)) {
            Logo(meta?.backdrop ?: meta?.poster ?: s.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = s.name)
        }
        Column(Modifier.padding(end = 4.dp, top = 14.dp).weight(1f)) {
            Text(if (isSeries) "Serie" else "Película", color = FluxColors.TextDim, fontSize = 14.sp)
            Spacer(Modifier.height(2.dp))
            Text(meta?.title ?: s.name, color = Color.White, fontSize = 28.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 30.sp)
            val facts = listOfNotNull(
                meta?.year,
                (meta?.rating?.let { "★ %.1f".format(it) } ?: s.rating?.let { "★ $it" }),
                meta?.genres?.take(2)?.joinToString(", ")?.ifBlank { null },
            ).joinToString("   ")
            if (facts.isNotBlank()) {
                Spacer(Modifier.height(4.dp))
                Text(facts, color = FluxColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                meta?.overview ?: s.plot ?: "Sin sinopsis. Agrega tu clave de TMDB en Ajustes para ver fichas completas.",
                color = FluxColors.TextSoft, fontSize = 14.sp, lineHeight = 20.sp,
                maxLines = 6, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.weight(1f))
            Row {
                TvButton(onClick = { onOpen(s) }) { Text(if (isSeries) "Ver episodios" else "Reproducir", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                TvButton(onClick = { onFav(s) }) { Text(if (isFav) "★ Favorito" else "☆ Favorito", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
            }
            Spacer(Modifier.height(6.dp))
        }
    }
}
