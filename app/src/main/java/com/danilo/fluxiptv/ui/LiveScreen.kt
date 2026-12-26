package com.danilo.fluxiptv.ui

import androidx.compose.runtime.getValue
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Stream

@Composable
fun CategoryColumn(
    cats: List<Category>, selected: String, modifier: Modifier,
    onFocusSelect: (String) -> Unit = {}, wrap: Boolean = true, counts: Map<String, Int> = emptyMap(), onSelect: (String) -> Unit,
) {
    val state = rememberLazyListState()
    val wrapNav = rememberWrapNav(state)
    // al volver desde los canales (←), el foco entra en la categoría abierta y no en la que quede al lado
    val selReq = remember { androidx.compose.ui.focus.FocusRequester() }
    LazyColumn(
        modifier.categoryEnter(state, "c", selected, selReq).fillMaxHeight().drawBehind { drawRect(FluxColors.Line, topLeft = androidx.compose.ui.geometry.Offset(size.width - 1.dp.toPx(), 0f), size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height)) },
        state = state, contentPadding = PaddingValues(vertical = 12.dp),
    ) {
        itemsIndexed(cats, key = { _, c -> c.categoryId }) { i, c ->
            FocusBox(
                onClick = { onSelect(c.categoryId) },
                selected = c.categoryId == selected,
                bar = true,
                shape = androidx.compose.ui.graphics.RectangleShape,
                modifier = (if (wrap) Modifier.wrapNav(wrapNav, i, cats.size) else Modifier)
                    .then(if (c.categoryId == selected) Modifier.focusRequester(selReq) else Modifier)
                    .fillMaxWidth().padding(end = 1.dp),
                onFocus = { onFocusSelect(c.categoryId) }, // como TiviMate: al recorrer las categorías cambia la lista (las bloqueadas no)
            ) { f ->
                val sel = c.categoryId == selected
                Row(Modifier.padding(start = 16.dp, end = 12.dp, top = 10.dp, bottom = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        displayCategoryName(c.name), color = if (f) Color.White else if (sel) FluxColors.Accent else FluxColors.TextSoft,
                        fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        fontWeight = if (sel) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f),
                    )
                    counts[c.categoryId]?.let {
                        Spacer(Modifier.width(8.dp))
                        Text(String.format(java.util.Locale("es", "CL"), "%,d", it), color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
        }
    }
}

/**
 * Al entrar con el control a una lista de categorías, el foco va a la categoría elegida (si está en
 * pantalla) en vez de a la más cercana a donde estabas en la lista de canales.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
fun Modifier.categoryEnter(
    state: androidx.compose.foundation.lazy.LazyListState, keyPrefix: String, selected: String,
    req: androidx.compose.ui.focus.FocusRequester,
): Modifier = this.focusProperties {
    enter = {
        val key: Any = if (keyPrefix == "c") selected else keyPrefix + selected
        if (state.layoutInfo.visibleItemsInfo.any { it.key == key }) req else androidx.compose.ui.focus.FocusRequester.Default
    }
}

@Composable
fun CategoryChips(cats: List<Category>, selected: String, onSelect: (String) -> Unit) {
    LazyRow(
        contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 6.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(cats, key = { it.categoryId }) { c -> Chip(displayCategoryName(c.name), c.categoryId == selected) { onSelect(c.categoryId) } }
    }
}

@Composable
internal fun ChannelList(
    streams: List<Stream>?,
    favIds: Set<String>,
    now: Map<String, Program>,
    onPlay: (Stream) -> Unit,
    onFav: (Stream) -> Unit,
    modifier: Modifier,
    onFocus: ((Stream) -> Unit)?,
    header: (@Composable () -> Unit)? = null,
    fails: Map<String, Long> = emptyMap(),
    scan: com.danilo.fluxiptv.data.ChannelScanner.Scan? = null,
    /** Fila propia (las tres columnas de la TV); null = la fila de siempre */
    row: (@Composable (Stream, Modifier) -> Unit)? = null,
) {
    val compact = row != null
    val listState = rememberLazyListState()
    val wrap = rememberWrapNav(listState)
    // al cambiar de categoría vuelve arriba (la lista se anclaba al canal de antes)
    androidx.compose.runtime.LaunchedEffect(streams?.firstOrNull()?.streamId) { if (streams != null) listState.scrollToItem(0) }
    Box(modifier.fillMaxHeight()) {
        when {
            streams == null -> com.danilo.fluxiptv.ui.moderna.SkeletonList()
            streams.isEmpty() -> Text("No hay canales aquí", color = FluxColors.TextDim, modifier = Modifier.align(Alignment.Center))
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(top = if (compact) 0.dp else 6.dp, bottom = navInset()),
            ) {
                if (header != null) item(key = "__header") { Box(Modifier.padding(horizontal = 16.dp)) { header() } }
                // en la TV el número ya está en el menú de categorías: aquí solo el avance de la revisión
                item(key = "__count") {
                    if (compact && scan == null) Spacer(Modifier.height(1.dp)) else Text(
                        String.format(java.util.Locale("es", "CL"), "%,d canales", streams.size) +
                            (scan?.let { "  ·  " + scanText(it) } ?: ""),
                        color = if (scan?.running == true) FluxColors.Accent else FluxColors.TextDim, fontSize = 14.sp,
                        modifier = Modifier.padding(start = 28.dp, top = if (compact) 0.dp else 4.dp, bottom = if (compact) 2.dp else 8.dp),
                    )
                }
                itemsIndexed(streams, key = { _, s -> s.streamId }, contentType = { _, _ -> 0 }) { i, s ->
                    val nav = Modifier.wrapNav(wrap, i, streams.size, offset = if (header != null) 2 else 1)
                    if (row != null) row(s, nav)
                    else ChannelRow(s, s.streamId in favIds, s.epgId?.let { now[it] }, onPlay, onFav, onFocus, nav, down = fails[s.streamId])
                }
            }
        }
    }
}

@Composable
fun ChannelRow(
    s: Stream,
    fav: Boolean,
    prog: Program?,
    onPlay: (Stream) -> Unit,
    onFav: (Stream) -> Unit,
    onFocus: ((Stream) -> Unit)? = null,
    modifier: Modifier = Modifier,
    down: Long? = null,
) {
    FocusBox(
        onClick = { onPlay(s) },
        onLongClick = { onFav(s) },
        bar = true,
        shape = androidx.compose.ui.graphics.RectangleShape,
        modifier = modifier.fillMaxWidth(),
        onFocus = if (onFocus != null) ({ onFocus(s) }) else null,
    ) { focused ->
        Row(Modifier.padding(start = 20.dp, end = 20.dp, top = 9.dp, bottom = 9.dp), verticalAlignment = Alignment.CenterVertically) {
            // número del canal, grande y condensado como en una guía de TV
            Text(
                s.num.toString(), color = if (focused) FluxColors.Accent else FluxColors.TextDim,
                fontSize = 22.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.SemiBold,
                textAlign = androidx.compose.ui.text.style.TextAlign.End, maxLines = 1,
                modifier = Modifier.width(52.dp),
            )
            Spacer(Modifier.width(16.dp))
            Logo(s.logo, Modifier.size(width = 64.dp, height = 40.dp), fallback = s.name)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(s.name, color = if (focused) Color.White else FluxColors.Text, fontSize = 21.sp,
                        fontFamily = FluxFonts.Display, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (fav) {
                        Spacer(Modifier.width(8.dp))
                        Icon(Icons.Default.Star, "Favorito", tint = FluxColors.Accent, modifier = Modifier.size(15.dp))
                    }
                    if (down != null) {
                        Spacer(Modifier.width(10.dp))
                        // con hora si es de hoy: un canal caído puede volver en un rato
                        val recent = down > 0 && System.currentTimeMillis() - down < 20 * 3_600_000L
                        Text(if (recent) "⚠ caído ${hhmm(down)}" else "⚠ falló", color = DownColor, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1)
                    }
                }
                if (prog != null) {
                    Spacer(Modifier.height(3.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(prog.title, color = FluxColors.TextSoft, fontSize = 14.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        Spacer(Modifier.width(12.dp))
                        val t = System.currentTimeMillis()
                        // sin barra en el relleno de 24 h (no dice nada)
                        if (!com.danilo.fluxiptv.ui.moderna.LiveTv.isFiller(prog)) ProgressLine(
                            (t - prog.start).toFloat() / (prog.stop - prog.start).coerceAtLeast(1),
                            Modifier.width(120.dp),
                        )
                    }
                }
            }
        }
    }
}

private val DownColor = Color(0xFFFF8A65)

private fun scanText(sc: com.danilo.fluxiptv.data.ChannelScanner.Scan): String = when {
    sc.paused -> "revisión en pausa mientras ves un canal (${sc.done} de ${sc.total})"
    sc.running -> "revisando ${sc.done} de ${sc.total}" + if (sc.dead.isNotEmpty()) ", ${sc.dead.size} caídos" else ""
    sc.dead.isEmpty() -> "revisados ${sc.done}: todos funcionan 👍"
    else -> "revisados ${sc.done}: ${sc.dead.size} caídos"
}

