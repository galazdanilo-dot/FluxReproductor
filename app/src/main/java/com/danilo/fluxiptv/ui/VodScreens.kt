package com.danilo.fluxiptv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.focus.focusRequester

import android.widget.Toast
import androidx.compose.foundation.background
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.VirtualCat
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
        val source by b.source.collectAsState()
        // de otra lista, la pantalla parte de cero
        androidx.compose.runtime.key(source?.id) {
            val none by androidx.compose.runtime.produceState(false, source?.lastUpdated) {
                value = source?.let { it.type == com.danilo.fluxiptv.data.PlaylistType.STALKER && vm.repo.library.countOfKind(it.id, b.kind) == 0 } == true
            }
            if (none) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("Ninguna de tus listas trae ${if (isSeries) "series" else "películas"}", color = FluxColors.TextDim, fontSize = 16.sp)
            } else VodBrowse(vm, b, isSeries, favIds, progress, onOpen, onFav)
        }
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
    /** se acerca al final: traer más (portales) */
    onNearEnd: (() -> Unit)? = null,
) {
    val tv = isTv()
    val grid = androidx.compose.foundation.lazy.grid.rememberLazyGridState()
    val size = streams?.size ?: 0
    if (onNearEnd != null) androidx.compose.runtime.LaunchedEffect(size) {
        androidx.compose.runtime.snapshotFlow { grid.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0 }.collect { if (size > 0 && it >= size - 15) onNearEnd() }
    }
    Box(modifier.fillMaxHeight()) {
        when {
            streams == null -> com.danilo.fluxiptv.ui.moderna.SkeletonRow(150.dp, 225.dp, gap = 10.dp, modifier = Modifier.padding(start = 14.dp, top = 4.dp))
            streams.isEmpty() -> Text("Nada por aquí", color = FluxColors.TextDim, modifier = Modifier.align(Alignment.Center))
            else -> LazyVerticalGrid(
                state = grid,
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
    /** otro texto en vez del nombre (la búsqueda le pone el año) */
    label: String? = null,
) {
    val inProgress = progress != null && progress < 1f
    val shape = RoundedCornerShape(16.dp)
    FocusBox(
        modifier = modifier,
        onClick = { onOpen(s) }, onLongClick = { onFav(s) }, scaleOnFocus = 1.06f, shape = shape,
        onFocus = if (onFocus != null) ({ onFocus(s) }) else null,
    ) { _ ->
        // carátula con el título sobre un degradado, estilo streaming
        // el recorte se queda: el degradado de abajo necesita las esquinas redondeadas (la grilla no se desplaza tanto)
        Box(Modifier.fillMaxWidth().aspectRatio(2f / 3f).clip(shape)) {
            VodPoster(s, Modifier.fillMaxSize(), corner = 16.dp)
            Box(
                Modifier.align(Alignment.BottomCenter).fillMaxWidth().fillMaxHeight(0.5f)
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(listOf(Color.Transparent, Color(0xF005060A))))
            )
            Text(
                label ?: remember(s.name) { VodName.of(s.name).title }, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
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
            if (s.kind == com.danilo.fluxiptv.data.Kind.SERIES) com.danilo.fluxiptv.data.NewEpisodes.badges["${s.playlistId}:${s.streamId}"]?.let {
                NewEpBadge(newEpText(it), Modifier.align(Alignment.TopStart).padding(start = 6.dp, top = if (s.rating != null) 26.dp else 6.dp))
            }
            if (progress == 1f) WatchedBadge(Modifier.align(Alignment.TopEnd).padding(top = if (fav) 28.dp else 6.dp, end = 6.dp))
            else if (inProgress) WatchBar(progress!!, Modifier.align(Alignment.BottomStart))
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

