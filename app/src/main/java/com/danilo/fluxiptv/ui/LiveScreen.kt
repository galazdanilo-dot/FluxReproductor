package com.danilo.fluxiptv.ui

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.VirtualCat
import com.danilo.fluxiptv.player.PlayerActivity

@Composable
fun LiveScreen(vm: MainViewModel) {
    val b = vm.live
    val cats by b.categories.collectAsState()
    val selected by b.selected.collectAsState()
    val streams by b.streams.collectAsState()
    val favIds by b.favIds.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    // OJO: el canal enfocado y su guía NO se leen aquí, sino dentro del panel derecho
    // (LiveDetailHost). Leerlos aquí redibujaba TODA la pantalla en cada movimiento del control.
    val wide = isWide()
    // panel derecho con vista previa + guía: en TV (960 dp a 1080p) o pantallas grandes
    val veryWide = LocalConfiguration.current.screenWidthDp >= 900
    val settings by vm.settings.collectAsState()
    val ctx = LocalContext.current

    val scan by vm.scan.collectAsState()
    val storeTick by vm.store.changes.collectAsState()
    val pl by vm.active.collectAsState()
    // canales que fallaron (al verlos o en una revisión): se marcan en la lista
    val fails = remember(storeTick, pl?.id) { pl?.id?.let { vm.store.failureTimes(it) } ?: emptyMap() }
    val recents by vm.recentLive.collectAsState()
    val hasRecents = recents.isNotEmpty()
    val allCats = remember(cats, hasRecents) {
        listOf(
            Category(0, "", VirtualCat.ALL, "Todos", -3, 0),
            Category(0, "", VirtualCat.FAV, "★ Favoritos", -2, 0),
        ) + (if (hasRecents) listOf(Category(0, "", VirtualCat.RECENT, "🕘 Recientes", -1, 0)) else emptyList()) + cats
    }

    val onPlay: (Stream) -> Unit = { s -> PlayerActivity.startStream(ctx, s, selected) }
    val onFav: (Stream) -> Unit = { s ->
        vm.toggleFavorite(s) { added ->
            Toast.makeText(ctx, if (added) "Agregado a favoritos" else "Quitado de favoritos", Toast.LENGTH_SHORT).show()
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            CategoryColumn(allCats, selected, Modifier.width(if (veryWide) 210.dp else 250.dp), onFocusSelect = { b.selectIfOpen(it) }) { b.select(it) }
            ChannelList(streams, favIds, now, onPlay, onFav, Modifier.weight(1f), onFocus = { vm.focusedChannel.value = it },
                fails = fails, scan = scan?.takeIf { it.catId == selected })
            if (veryWide) LiveDetailHost(
                vm, now,
                catName = allCats.firstOrNull { it.categoryId == selected }?.name ?: "",
                // la vista previa usa otra conexión: se apaga mientras se revisan canales
                preview = settings.preview && scan?.running != true, favIds = favIds, first = streams?.firstOrNull(),
                catId = selected, catStreams = streams,
                onPlay = onPlay, onFav = onFav,
                modifier = Modifier.width(340.dp).fillMaxHeight().padding(end = 16.dp, bottom = 14.dp),
            )
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            CategoryChips(allCats, selected) { b.select(it) }
            val header: (@Composable () -> Unit)? =
                if (selected == VirtualCat.ALL && recents.isNotEmpty()) ({
                    RecentStrip(recents) { s -> PlayerActivity.startStream(ctx, s, VirtualCat.RECENT) }
                }) else null
            ChannelList(streams, favIds, now, onPlay, onFav, Modifier.weight(1f), onFocus = null, header = header, fails = fails)
        }
    }
}

@Composable
fun CategoryColumn(
    cats: List<Category>, selected: String, modifier: Modifier,
    onFocusSelect: (String) -> Unit = {}, wrap: Boolean = true, onSelect: (String) -> Unit,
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
                Text(
                    cleanCategoryName(c.name), color = if (f || c.categoryId == selected) Color.White else FluxColors.TextSoft,
                    fontSize = 16.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                    fontWeight = if (c.categoryId == selected) FontWeight.SemiBold else FontWeight.Normal,
                    modifier = Modifier.padding(start = 24.dp, end = 14.dp, top = 10.dp, bottom = 10.dp),
                )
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
        items(cats, key = { it.categoryId }) { c -> Chip(c.name, c.categoryId == selected) { onSelect(c.categoryId) } }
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
) {
    val listState = rememberLazyListState()
    val wrap = rememberWrapNav(listState)
    // al cambiar de categoría vuelve arriba (la lista se anclaba al canal de antes)
    androidx.compose.runtime.LaunchedEffect(streams?.firstOrNull()?.streamId) { if (streams != null) listState.scrollToItem(0) }
    Box(modifier.fillMaxHeight()) {
        when {
            streams == null -> CircularProgressIndicator(Modifier.align(Alignment.Center), color = FluxColors.Accent)
            streams.isEmpty() -> Text("No hay canales aquí", color = FluxColors.TextDim, modifier = Modifier.align(Alignment.Center))
            else -> LazyColumn(
                Modifier.fillMaxSize(),
                state = listState,
                contentPadding = PaddingValues(top = 6.dp, bottom = navInset()),
            ) {
                if (header != null) item(key = "__header") { Box(Modifier.padding(horizontal = 16.dp)) { header() } }
                item(key = "__count") {
                    Text(
                        String.format(java.util.Locale("es", "CL"), "%,d canales", streams.size) +
                            (scan?.let { "  ·  " + scanText(it) } ?: ""),
                        color = if (scan?.running == true) FluxColors.Accent else FluxColors.TextDim, fontSize = 14.sp,
                        modifier = Modifier.padding(start = 28.dp, top = 4.dp, bottom = 8.dp),
                    )
                }
                itemsIndexed(streams, key = { _, s -> s.streamId }, contentType = { _, _ -> 0 }) { i, s ->
                    ChannelRow(s, s.streamId in favIds, s.epgId?.let { now[it] }, onPlay, onFav, onFocus,
                        Modifier.wrapNav(wrap, i, streams.size, offset = if (header != null) 2 else 1), down = fails[s.streamId])
                }
            }
        }
    }
}

/** Fila horizontal de canales vistos recientemente */
@Composable
fun RecentStrip(recents: List<Stream>, onPlay: (Stream) -> Unit) {
    Column {
        Text("Vistos recientemente", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, bottom = 8.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            items(recents, key = { "r_" + it.streamId }) { s ->
                val shape = RoundedCornerShape(16.dp)
                FocusBox(onClick = { onPlay(s) }, shape = shape, modifier = Modifier.width(118.dp).glass(shape)) { _ ->
                    Column(Modifier.padding(8.dp)) {
                        Logo(s.logo, Modifier.fillMaxWidth().height(62.dp), fallback = s.name)
                        Spacer(Modifier.height(6.dp))
                        Text(s.name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Medium, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
        Spacer(Modifier.height(6.dp))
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
                        ProgressLine(
                            (t - prog.start).toFloat() / (prog.stop - prog.start).coerceAtLeast(1),
                            Modifier.width(120.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun EpgPanel(ch: Stream?, schedule: List<Program>, now: Map<String, Program>, modifier: Modifier, compact: Boolean = false) {
    Column(modifier.fillMaxHeight().padding(18.dp)) {
        if (ch == null) {
            Text("Recorre los canales para ver la programación", color = FluxColors.TextDim, fontSize = 13.sp)
            return@Column
        }
        if (!compact) {
            Logo(ch.logo, Modifier.size(width = 120.dp, height = 72.dp), fallback = ch.name)
            Spacer(Modifier.height(10.dp))
        }
        Text(ch.name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        Spacer(Modifier.height(10.dp))
        Eyebrow("Programación")
        Spacer(Modifier.height(8.dp))
        if (schedule.isEmpty()) {
            Text("Sin guía para este canal", color = FluxColors.TextDim, fontSize = 13.sp)
        } else {
            val t = System.currentTimeMillis()
            LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                items(schedule, key = { it.id }) { p ->
                    val live = p.start <= t && p.stop > t
                    Column {
                        Text("${hhmm(p.start)} - ${hhmm(p.stop)}", color = if (live) FluxColors.Accent else FluxColors.TextDim,
                            fontSize = 12.sp, fontWeight = if (live) FontWeight.Bold else FontWeight.Normal)
                        Text(p.title, color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        if (live) {
                            p.desc?.let {
                                Text(it, color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 4, overflow = TextOverflow.Ellipsis)
                            }
                            Spacer(Modifier.height(4.dp))
                            ProgressLine((t - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1))
                        }
                    }
                }
            }
        }
    }
}

/** Lee el canal enfocado y su guía: sólo este panel se redibuja al recorrer la lista. */
@Composable
private fun LiveDetailHost(
    vm: MainViewModel, now: Map<String, Program>, catName: String, preview: Boolean, favIds: Set<String>,
    first: Stream?, onPlay: (Stream) -> Unit, onFav: (Stream) -> Unit, modifier: Modifier,
    catId: String = "", catStreams: List<Stream>? = null,
) {
    val focused by vm.focusedChannel.collectAsState()
    val schedule by vm.focusedSchedule.collectAsState()
    // el panel se actualiza cuando te detienes en un canal (no en cada canal que pasa)
    val shown by androidx.compose.runtime.produceState(focused, focused) { kotlinx.coroutines.delay(200); value = focused }
    // nunca vacío: si todavía no recorres la lista, muestra el primer canal
    androidx.compose.runtime.LaunchedEffect(first?.streamId) {
        if (vm.focusedChannel.value == null && first != null) vm.focusedChannel.value = first
    }
    LiveDetailPanel(
        vm, shown ?: first, schedule, now, catName = catName, preview = preview,
        isFav = shown?.streamId?.let { it in favIds } == true,
        onPlay = onPlay, onFav = onFav, modifier = modifier, catId = catId, catStreams = catStreams,
    )
}

/**
 * Panel de detalle (derecha): logo grande o vista previa, programa actual con progreso, lo que
 * viene después, botones y la programación. Se actualiza cuando te detienes en un canal.
 */
@Composable
private fun LiveDetailPanel(
    vm: MainViewModel, ch: Stream?, schedule: List<Program>, now: Map<String, Program>, catName: String,
    preview: Boolean, isFav: Boolean, onPlay: (Stream) -> Unit, onFav: (Stream) -> Unit, modifier: Modifier,
    catId: String = "", catStreams: List<Stream>? = null,
) {
    Column(
        modifier.drawBehind { drawRect(FluxColors.Line, size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height)) }
            .padding(start = 20.dp, top = 14.dp),
    ) {
        if (ch == null) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Text("Recorre los canales para ver su información", color = FluxColors.TextDim, fontSize = 14.sp)
            }
            return@Column
        }
        // arte: vista previa en video (si está activada) o el logo en grande sobre un degradado
        if (preview) PreviewPlayer(vm, ch, Modifier)
        else Box(
            Modifier.fillMaxWidth().height(170.dp).clip(RoundedCornerShape(10.dp)).background(FluxColors.Surface),
            contentAlignment = Alignment.Center,
        ) {
            Logo(ch.logo, Modifier.size(width = 170.dp, height = 104.dp), fallback = ch.name)
        }
        val t = System.currentTimeMillis()
        val cur = ch.epgId?.let { now[it] } ?: schedule.firstOrNull { it.start <= t && it.stop > t }
        val next = schedule.firstOrNull { it.start >= (cur?.stop ?: t) }
        Column(Modifier.padding(end = 4.dp, top = 14.dp)) {
            Text(
                "Canal ${ch.num}" + if (catName.isNotBlank()) " en ${cleanCategoryName(catName)}" else "",
                color = FluxColors.TextDim, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.height(2.dp))
            Text(ch.name, color = Color.White, fontSize = 28.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Bold,
                maxLines = 2, overflow = TextOverflow.Ellipsis, lineHeight = 30.sp)
            Spacer(Modifier.height(10.dp))
            if (cur != null) {
                Text(cur.title, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                    overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(2.dp))
                Text("${hhmm(cur.start)} a ${hhmm(cur.stop)}, ${minutesLeft(cur.stop).replaceFirstChar { it.lowercase() }}",
                    color = FluxColors.TextDim, fontSize = 14.sp, maxLines = 1)
                Spacer(Modifier.height(8.dp))
                ProgressLine((t - cur.start).toFloat() / (cur.stop - cur.start).coerceAtLeast(1))
            } else Text("Sin guía de programación", color = FluxColors.TextDim, fontSize = 15.sp)
            next?.let {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(FluxColors.Line))
                Spacer(Modifier.height(10.dp))
                Text("Después, ${hhmm(it.start)}  ${it.title}", color = FluxColors.TextDim, fontSize = 14.sp, maxLines = 1,
                    overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.height(12.dp))
            Row {
                TvButton(onClick = { onPlay(ch) }) { Text("Ver ahora", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.Bold) }
                TvButton(onClick = { onFav(ch) }) { Text(if (isFav) "★ Favorito" else "☆ Favorito", fontFamily = FluxFonts.Display, fontSize = 19.sp, fontWeight = FontWeight.SemiBold) }
            }
            ScanControls(vm, catId, catStreams)
        }
        // resto de la programación
        val rest = schedule.filter { it.start >= (next?.stop ?: Long.MAX_VALUE) }.take(8)
        if (rest.isNotEmpty()) {
            LazyColumn(
                Modifier.fillMaxWidth().weight(1f).padding(end = 4.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
                contentPadding = PaddingValues(top = 6.dp, bottom = 12.dp),
            ) {
                items(rest, key = { it.id }) { p ->
                    Row {
                        Text(hhmm(p.start), color = FluxColors.Accent, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.width(48.dp))
                        Text(p.title, color = FluxColors.Text.copy(alpha = 0.85f), fontSize = 13.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis)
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

/**
 * Revisar los canales de la categoría abierta: abre cada uno un momento, sin mostrarlo, y marca
 * los caídos. No se ofrece en "Todos" (serían miles de conexiones seguidas al proveedor).
 */
@Composable
private fun ScanControls(vm: MainViewModel, catId: String, streams: List<Stream>?) {
    val scan by vm.scan.collectAsState()
    val sc = scan?.takeIf { it.catId == catId }
    if (catId == VirtualCat.ALL || streams.isNullOrEmpty()) return
    val ctx = LocalContext.current
    Row(verticalAlignment = Alignment.CenterVertically) {
        when {
            sc == null -> TvButton(onClick = {
                val err = vm.scanChannels(catId, streams)
                val secs = streams.size * 3
                Toast.makeText(ctx, err ?: "Revisando ${streams.size} canales (unos ${if (secs < 90) "$secs s" else "${secs / 60} min"})…", Toast.LENGTH_LONG).show()
            }) { Text("🔎 Revisar canales caídos", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
            sc.running -> {
                Text("${sc.done}/${sc.total}", color = FluxColors.Accent, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                TvButton(onClick = { vm.cancelScan() }) { Text("Detener revisión", fontSize = 16.sp) }
            }
            sc.dead.isNotEmpty() -> {
                TvButton(onClick = {
                    val n = vm.hideDead()
                    Toast.makeText(ctx, "$n canales ocultos (se recuperan en Ajustes → Canales ocultos)", Toast.LENGTH_LONG).show()
                }) { Text("Ocultar ${sc.dead.size} caídos", fontSize = 16.sp, fontWeight = FontWeight.SemiBold) }
                TvButton(onClick = { vm.closeScan() }) { Text("Dejarlos", fontSize = 16.sp) }
            }
            else -> TvButton(onClick = { vm.closeScan() }) { Text("Todos funcionan 👍", fontSize = 16.sp) }
        }
    }
}
