package com.danilo.fluxiptv.ui

import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.material.icons.filled.Star
import kotlinx.coroutines.launch
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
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
)

/** Título enfocado y su posición dentro de la fila (para el contador "2 / 563") */
data class VodFocus(val stream: Stream, val index: Int, val total: Int)

private fun fmtDuration(min: Int?): String? = when {
    min == null || min <= 0 -> null
    min >= 60 -> "${min / 60} h ${min % 60} min"
    else -> "$min min"
}

private fun fmtRating(r: String?): String? =
    r?.replace(',', '.')?.toDoubleOrNull()?.takeIf { it > 0 }?.let { String.format(java.util.Locale.US, "%.1f", it) }

/** Ficha del título: primero lo básico de la lista; luego el panel y TMDB a medida que llegan */
@Composable
fun rememberVodCard(vm: MainViewModel, s: Stream?, isSeries: Boolean): VodCard? {
    val card by produceState<VodCard?>(null, s?.streamId) {
        if (s == null) { value = null; return@produceState }
        val basic = VodCard(s.name, null, fmtRating(s.rating), null, null, null, null, s.plot, s.logo)
        value = basic
        val p = vm.active.value
        val prov = if (p != null) vm.repo.vodInfo(p, s) else null
        val tm = try { vm.meta(s.name, isSeries) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
        value = VodCard(
            title = tm?.title ?: prov?.title?.takeIf { it.isNotBlank() } ?: s.name,
            year = prov?.year ?: tm?.year,
            rating = fmtRating(prov?.rating) ?: tm?.rating?.let { fmtRating(it.toString()) } ?: basic.rating,
            duration = fmtDuration(prov?.durationMin ?: tm?.runtime),
            genres = prov?.genre ?: tm?.genres?.take(2)?.joinToString(", ")?.ifBlank { null },
            cast = prov?.cast ?: tm?.cast?.take(5)?.joinToString(", ")?.ifBlank { null },
            director = prov?.director,
            plot = tm?.overview?.ifBlank { null } ?: prov?.plot ?: s.plot,
            backdrop = tm?.backdrop ?: prov?.backdrop ?: tm?.poster ?: prov?.poster ?: s.logo,
        )
    }
    return card
}

/**
 * Películas y Series en TV: arriba la portada del título enfocado (imagen, datos, reparto,
 * sinopsis) y abajo filas por categoría que se recorren de lado. OK abre el título.
 */
@Composable
fun VodBrowse(
    vm: MainViewModel,
    b: MainViewModel.Browse,
    isSeries: Boolean,
    favIds: Set<String>,
    progress: Set<String>,
    onOpen: (Stream) -> Unit,
    onFav: (Stream) -> Unit,
) {
    val active by vm.active.collectAsState()
    val cats by b.categories.collectAsState()
    val favs by b.favorites.collectAsState()
    val tick by vm.store.changes.collectAsState()
    val pid = active?.id ?: return
    // categorías visibles (sin las ocultas ni las bloqueadas con PIN)
    val rowCats = remember(cats, tick, pid) {
        val hidden = vm.store.hidden(pid, b.kind)
        cats.filter { it.categoryId !in hidden && !it.name.startsWith("🔒") }
    }
    var focus by remember { mutableStateOf<VodFocus?>(null) }
    var firstLoaded by remember { mutableStateOf<VodFocus?>(null) }
    // la portada cambia cuando te detienes en un título (no en cada uno que pasa)
    val shown by produceState<VodFocus?>(null, focus) { kotlinx.coroutines.delay(250); value = focus }
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val favOffset = if (favs.isNotEmpty()) 1 else 0
    val rowCount = rowCats.size + favOffset

    // ↑/↓ entre filas los maneja la pantalla: así nunca salta a la barra de arriba por estar la
    // fila anterior fuera de la vista. Cada fila recuerda en qué póster quedaste.
    var focusedRow by remember { mutableStateOf(-1) }
    var pendingRow by remember { mutableStateOf(-1) }      // fila que debe tomar el foco
    var pendingDir by remember { mutableStateOf(0) }       // -1 subiendo, +1 bajando (para saltar filas vacías)
    val lastIdx = remember { androidx.compose.runtime.mutableStateMapOf<Int, Int>() }

    // al entrar a una fila, la lista se acomoda para mostrarla ENTERA (con su nombre arriba)
    fun rowFocus(row: Int): (Stream, Int, Int) -> Unit = { s, i, n ->
        focus = VodFocus(s, i, n)
        focusedRow = row
        lastIdx[row] = i
        if (listState.firstVisibleItemIndex != row || listState.firstVisibleItemScrollOffset != 0) {
            scope.launch { listState.animateScrollToItem(row) }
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

    Column(Modifier.fillMaxSize()) {
        VodHero(vm, shown ?: firstLoaded, isSeries, Modifier.fillMaxWidth().height(224.dp))
        LazyColumn(
            Modifier.fillMaxSize().onPreviewKeyEvent { e ->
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
                VodRow("Favoritos", favs, favIds, progress, onOpen, onFav, rowFocus(0),
                    wantFocus = pendingRow == 0, focusIndex = lastIdx[0] ?: 0, onEmpty = { skipEmpty(0) }, onFocused = focusDone)
            }
            itemsIndexed(rowCats, key = { _, c -> c.categoryId }) { ci, c ->
                // cada fila carga sus títulos recién cuando aparece en pantalla
                val list by produceState<List<Stream>?>(null, pid, c.categoryId, tick) {
                    value = vm.store.decorate(pid, vm.repo.library.listByCategory(pid, b.kind, c.categoryId))
                }
                // la portada parte mostrando el primer título disponible (nunca vacía)
                androidx.compose.runtime.LaunchedEffect(list) {
                    val l = list
                    if (firstLoaded == null && !l.isNullOrEmpty()) firstLoaded = VodFocus(l.first(), 0, l.size)
                }
                val row = ci + favOffset
                VodRow(cleanCategoryName(c.name), list, favIds, progress, onOpen, onFav, rowFocus(row),
                    wantFocus = pendingRow == row, focusIndex = lastIdx[row] ?: 0, onEmpty = { skipEmpty(row) }, onFocused = focusDone)
            }
        }
    }
}

@Composable
private fun VodRow(
    title: String,
    list: List<Stream>?,
    favIds: Set<String>,
    progress: Set<String>,
    onOpen: (Stream) -> Unit,
    onFav: (Stream) -> Unit,
    onFocus: (Stream, Int, Int) -> Unit,
    wantFocus: Boolean = false,
    focusIndex: Int = 0,
    onEmpty: () -> Unit = {},
    onFocused: () -> Unit = {},
) {
    if (list != null && list.isEmpty()) {
        // categoría vacía: no ocupa lugar; si le tocaba el foco, se lo pasa a la siguiente
        if (wantFocus) androidx.compose.runtime.LaunchedEffect(Unit) { onEmpty() }
        return
    }
    val rowState = androidx.compose.foundation.lazy.rememberLazyListState()
    val target = remember { FocusRequester() }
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
    Column(Modifier.padding(top = 6.dp)) {
        Row(Modifier.padding(start = 36.dp, end = 36.dp), verticalAlignment = Alignment.Bottom) {
            Text(title, color = Color.White, fontSize = 22.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Bold,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
            if (list != null) {
                Spacer(Modifier.width(10.dp))
                Text(String.format(java.util.Locale("es", "CL"), "%,d", list.size), color = FluxColors.TextDim, fontSize = 14.sp,
                    modifier = Modifier.padding(bottom = 3.dp))
            }
        }
        if (list == null) {
            Box(Modifier.fillMaxWidth().height(196.dp).padding(start = 36.dp), contentAlignment = Alignment.CenterStart) {
                Text("Cargando…", color = FluxColors.TextDim, fontSize = 14.sp)
            }
        } else {
            LazyRow(
                state = rowState,
                contentPadding = PaddingValues(start = 36.dp, end = 36.dp, top = 8.dp, bottom = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                itemsIndexed(list, key = { _, s -> s.streamId }, contentType = { _, _ -> 0 }) { i, s ->
                    RowPoster(s, s.streamId in favIds, "${s.kind}:${s.streamId}" in progress, onOpen, onFav,
                        onFocus = { onFocus(s, i, list.size) },
                        modifier = if (i == idx) Modifier.focusRequester(target) else Modifier)
                }
            }
        }
    }
}

/** Portada: imagen de fondo a la derecha, datos y sinopsis a la izquierda, contador abajo */
@Composable
private fun VodHero(vm: MainViewModel, pos: VodFocus?, isSeries: Boolean, modifier: Modifier) {
    val s = pos?.stream
    val card = rememberVodCard(vm, s, isSeries)
    Box(modifier) {
        val img = card?.backdrop ?: s?.logo
        if (img != null) Box(Modifier.align(Alignment.TopEnd).fillMaxHeight().fillMaxWidth(0.62f)) {
            Logo(img, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = s?.name ?: "")
            // velos para que el texto se lea sobre cualquier imagen
            Box(Modifier.fillMaxSize().background(Brush.horizontalGradient(
                0f to FluxColors.Bg, 0.35f to FluxColors.Bg.copy(alpha = 0.55f), 1f to Color.Transparent)))
            Box(Modifier.fillMaxSize().background(Brush.verticalGradient(
                0.55f to Color.Transparent, 1f to FluxColors.Bg)))
        }
        Column(Modifier.align(Alignment.CenterStart).padding(start = 36.dp, end = 24.dp, top = 12.dp).widthIn(max = 620.dp)) {
            if (card == null) {
                Text(if (isSeries) "Elige una serie" else "Elige una película", color = FluxColors.TextDim, fontSize = 16.sp)
            } else {
                Text(card.title, color = Color.White, fontSize = 40.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Bold,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 42.sp)
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    card.rating?.let {
                        Text(it, color = FluxColors.Bg, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                            modifier = Modifier.background(FluxColors.Accent, RoundedCornerShape(4.dp)).padding(horizontal = 7.dp, vertical = 1.dp))
                        Spacer(Modifier.width(12.dp))
                    }
                    val facts = listOfNotNull(card.year, card.duration, card.genres).joinToString("     ")
                    if (facts.isNotBlank()) Text(facts, color = FluxColors.TextSoft, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                card.cast?.let { HeroLine("Reparto", it) }
                card.director?.let { HeroLine("Director", it) }
                card.plot?.let {
                    Spacer(Modifier.height(8.dp))
                    Text(it, color = FluxColors.TextSoft, fontSize = 15.sp, lineHeight = 21.sp, maxLines = 3, overflow = TextOverflow.Ellipsis)
                }
            }
        }
        pos?.let {
            Text("${it.index + 1} / ${it.total}", color = FluxColors.TextDim, fontSize = 15.sp,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 36.dp, bottom = 6.dp))
        }
    }
}

@Composable
private fun HeroLine(label: String, value: String) {
    Row(Modifier.padding(top = 4.dp)) {
        Text("$label  ", color = FluxColors.TextDim, fontSize = 14.sp)
        Text(value, color = FluxColors.TextSoft, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}


/** Póster de las filas: la imagen limpia (sin texto encima) y el título debajo */
@Composable
private fun RowPoster(
    s: Stream, fav: Boolean, inProgress: Boolean, onOpen: (Stream) -> Unit, onFav: (Stream) -> Unit,
    onFocus: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(8.dp)
    FocusBox(
        onClick = { onOpen(s) }, onLongClick = { onFav(s) }, scaleOnFocus = 1.06f, shape = shape,
        onFocus = onFocus, modifier = modifier.width(112.dp),
    ) { focused ->
        Column {
            Box(Modifier.fillMaxWidth().height(168.dp).clip(shape).background(FluxColors.Surface)) {
                Logo(s.logo, Modifier.fillMaxSize(), contentScale = ContentScale.Crop, fallback = s.name)
                fmtRating(s.rating)?.let {
                    Text(it, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.align(Alignment.TopStart).padding(5.dp)
                            .background(Color(0xB30B0E14), RoundedCornerShape(4.dp)).padding(horizontal = 5.dp, vertical = 1.dp))
                }
                if (fav) androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Filled.Star, "Favorito",
                    tint = FluxColors.Accent, modifier = Modifier.align(Alignment.TopEnd).padding(5.dp).width(16.dp).height(16.dp))
                if (inProgress) Box(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(3.dp).background(FluxColors.Accent))
            }
            Text(
                s.name, color = if (focused) Color.White else FluxColors.TextSoft, fontSize = 13.sp, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp, start = 2.dp, end = 2.dp),
            )
        }
    }
}
