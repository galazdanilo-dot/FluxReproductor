package com.danilo.fluxiptv.ui

import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.ScrollState
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Reminder
import com.danilo.fluxiptv.data.Reminders
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.VirtualCat
import com.danilo.fluxiptv.player.PlayerActivity
import kotlinx.coroutines.delay

private const val PAST_HOURS = 6     // horas hacia atrás (para repeticiones)
private const val GUIDE_HOURS = 14   // ancho total de la cuadrícula
private const val SLOT_MIN = 30

/** Guía de programación en cuadrícula: canales en filas, horas en columnas (estilo TiviMate) */
@Composable
fun GuideScreen(vm: MainViewModel) {
    val b = vm.live
    val cats by b.categories.collectAsState()
    val selected by b.selected.collectAsState()
    val streams by b.streams.collectAsState()
    val recents by vm.recentLive.collectAsState()
    val ctx = LocalContext.current
    val wide = isWide()
    var detail by remember { mutableStateOf<Pair<Stream, Program>?>(null) }
    val askNotif = rememberNotificationPermission()

    val allCats = listOf(
        Category(0, "", VirtualCat.ALL, "Todos", -3, 0),
        Category(0, "", VirtualCat.FAV, "★ Favoritos", -2, 0),
    ) + (if (recents.isNotEmpty()) listOf(Category(0, "", VirtualCat.RECENT, "🕘 Recientes", -1, 0)) else emptyList()) + cats

    val play: (Stream) -> Unit = { s -> PlayerActivity.startStream(ctx, s, selected) }
    val active by vm.active.collectAsState()
    val replay: (Stream, Program) -> Unit = { s, p ->
        val pl = active
        if (pl != null) {
            val (url, alt) = vm.repo.catchupUrls(pl, s, p)
            PlayerActivity.startQueue(
                ctx, pl.id,
                titles = listOf("${p.title} · ${s.name} ${hhmm(p.start)}"),
                urls = listOf(url), keys = listOf("cu:${s.streamId}:${p.start}"),
                index = 0, logo = s.logo, altUrls = listOf(alt),
            )
        }
    }

    if (wide) {
        Row(Modifier.fillMaxSize()) {
            CategoryColumn(allCats, selected, Modifier.width(220.dp), onFocusSelect = { b.selectIfOpen(it) }) { b.select(it) }
            GuideGrid(vm, streams, Modifier.weight(1f), play, replay, onProgram = { s, p -> detail = s to p })
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            CategoryChips(allCats, selected) { b.select(it) }
            GuideGrid(vm, streams, Modifier.weight(1f), play, replay, onProgram = { s, p -> detail = s to p })
        }
    }

    detail?.let { (s, p) -> GuideDetail(vm, s, p, onDismiss = { detail = null }, play = play, replay = replay) }
}

/** Detalle de un programa de la guía: grabar, recordar, repetición o ir al canal */
@Composable
internal fun GuideDetail(vm: MainViewModel, s: Stream, p: Program, onDismiss: () -> Unit, play: (Stream) -> Unit, replay: (Stream, Program) -> Unit) {
    val ctx = LocalContext.current
    val active by vm.active.collectAsState()
    val askNotif = rememberNotificationPermission()
        val t = System.currentTimeMillis()
        val live = p.start <= t && p.stop > t
        val canReplay = vm.repo.canCatchup(active, s, p, t)
        val future = p.start > t
        val remTick by Reminders.changes.collectAsState()
        val hasRem = remember(remTick, p.id) { Reminders.has(ctx, s.playlistId, s.streamId, p.start) }
        AlertDialog(
            onDismissRequest = onDismiss,
            containerColor = FluxColors.Surface,
            title = { Text(p.title, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("${s.name} · ${hhmm(p.start)} - ${hhmm(p.stop)}", color = FluxColors.Accent, fontSize = 13.sp)
                    if (live) Text(minutesLeft(p.stop), color = FluxColors.TextDim, fontSize = 12.sp)
                    if (canReplay) Text("↺ Disponible en repetición", color = FluxColors.Good, fontSize = 12.sp)
                    if (hasRem) Text("🔔 Te avisaremos ${Reminders.LEAD_MIN} min antes", color = FluxColors.Good, fontSize = 12.sp)
                    p.desc?.let {
                        Spacer(Modifier.height(10.dp))
                        Text(it, color = FluxColors.Text, fontSize = 14.sp)
                    }
                }
            },
            confirmButton = {
                Row {
                    RecordButton(s.playlistId, s.streamId, s.name, p.title, p.start, p.stop)
                    if (future) TvButton(onClick = {
                        askNotif()
                        Reminders.toggle(ctx, Reminder(s.playlistId, s.streamId, s.categoryId, p.start, p.title, s.name))
                    }) { Text(if (hasRem) "Quitar aviso" else "🔔 Recordarme") }
                    if (canReplay) TvButton(onClick = { onDismiss(); replay(s, p) }) {
                        Text(if (live) "Ver desde el inicio" else "Ver repetición")
                    }
                    TvButton(onClick = { onDismiss(); play(s) }) { Text(if (live) "Ver en vivo" else "Ir al canal") }
                }
            },
            dismissButton = { TvButton(onClick = { onDismiss() }) { Text("Cerrar") } },
        )
}

@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
internal fun GuideGrid(
    vm: MainViewModel,
    streams: List<Stream>?,
    modifier: Modifier,
    onPlay: (Stream) -> Unit,
    onReplay: (Stream, Program) -> Unit,
    onProgram: (Stream, Program) -> Unit,
    onFocusChannel: ((Stream) -> Unit)? = null,
    onChannelLong: ((Stream) -> Unit)? = null,
) {
    val wide = isWide()
    val start = remember { floor30(System.currentTimeMillis()) - PAST_HOURS * 3_600_000L }
    val end = start + GUIDE_HOURS * 3_600_000L
    val perMin: Dp = if (wide) 5.dp else 4.dp
    val chanW: Dp = if (wide) 200.dp else 118.dp
    val active by vm.active.collectAsState()
    // compartido: todas las filas se desplazan juntas; arranca mostrando la hora actual
    val density = LocalDensity.current
    val initialPx = remember {
        val mins = (System.currentTimeMillis() - start) / 60_000f - 20f
        with(density) { (perMin * mins).toPx().toInt() }
    }
    val hScroll = rememberScrollState(initialPx)
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(30_000); now = System.currentTimeMillis() } }
    val ctx = LocalContext.current
    val remTick by Reminders.changes.collectAsState()
    val remKeys = remember(remTick) { Reminders.all(ctx).map { "${it.streamId}|${it.start}" }.toHashSet() }
    // al cambiar de categoría vuelve arriba (si no, la lista se queda anclada al canal de antes y el primero queda oculto)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(streams?.firstOrNull()?.streamId) { if (streams != null) listState.scrollToItem(0) }

    Column(modifier.fillMaxHeight().padding(start = 10.dp, end = 4.dp)) {
        TimeHeader(start, end, perMin, chanW, hScroll)
        when {
            streams == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = FluxColors.Accent)
            }
            streams.isEmpty() -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                Text("No hay canales aquí", color = FluxColors.TextDim)
            }
            // → al final de una fila (canal sin programación, o el último programa) no sale de la Guía:
            // antes saltaba a la barra de arriba y cada → cambiaba de sección
            else -> LazyColumn(
                Modifier.fillMaxSize()
                    .focusProperties {
                        exit = { dir ->
                            if (dir == androidx.compose.ui.focus.FocusDirection.Right) androidx.compose.ui.focus.FocusRequester.Cancel
                            else androidx.compose.ui.focus.FocusRequester.Default
                        }
                    }
                    .focusGroup(),
                state = listState,
                contentPadding = PaddingValues(bottom = navInset()),
            ) {
                items(streams, key = { it.streamId }, contentType = { 0 }) { s ->
                    GuideRow(
                        vm, s, start, end, now, perMin, chanW, hScroll,
                        canReplay = { p -> vm.repo.canCatchup(active, s, p, now) },
                        hasReminder = { p -> "${s.streamId}|${p.start}" in remKeys },
                        onChannel = { onPlay(s) },
                        onReplay = { p -> onReplay(s, p) },
                        onProgram = { p -> onProgram(s, p) },
                        onFocus = onFocusChannel?.let { f -> { f(s) } },
                        onChannelLong = onChannelLong?.let { f -> { f(s) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeHeader(start: Long, end: Long, perMin: Dp, chanW: Dp, hScroll: ScrollState) {
    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(chanW), verticalAlignment = Alignment.CenterVertically) {
            Text("Hoy", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(8.dp))
            Text(hhmm(System.currentTimeMillis()), color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.background(com.danilo.fluxiptv.ui.moderna.ModernColors.Accent, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
        }
        Row(Modifier.horizontalScroll(hScroll)) {
            val slots = ((end - start) / (SLOT_MIN * 60_000L)).toInt()
            repeat(slots) { i ->
                val t = start + i * SLOT_MIN * 60_000L
                Box(Modifier.width(perMin * SLOT_MIN.toFloat()).height(32.dp), contentAlignment = Alignment.CenterStart) {
                    Text(hhmm(t), color = FluxColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 6.dp))
                }
            }
        }
    }
}

@Composable
private fun GuideRow(
    vm: MainViewModel,
    s: Stream,
    start: Long,
    end: Long,
    now: Long,
    perMin: Dp,
    chanW: Dp,
    hScroll: ScrollState,
    canReplay: (Program) -> Boolean,
    hasReminder: (Program) -> Boolean,
    onChannel: () -> Unit,
    onReplay: (Program) -> Unit,
    onProgram: (Program) -> Unit,
    onFocus: (() -> Unit)? = null,
    onChannelLong: (() -> Unit)? = null,
) {
    val epg = s.epgId
    val progs by produceState<List<Program>?>(initialValue = vm.guideCached(epg), epg) {
        value = vm.guidePrograms(epg)
    }
    val cell = RoundedCornerShape(10.dp)
    Row(Modifier.fillMaxWidth().height(60.dp).padding(vertical = 2.dp)) {
        // canal (fijo a la izquierda)
        FocusBox(
            onClick = onChannel, onLongClick = onChannelLong, onFocus = onFocus, shape = cell,
            modifier = Modifier.width(chanW).fillMaxHeight().padding(end = 4.dp).glass(cell),
        ) { _ ->
            Row(Modifier.fillMaxSize().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(s.logo, Modifier.size(width = 42.dp, height = 30.dp), fallback = s.name)
                Spacer(Modifier.width(6.dp))
                Column {
                    Text(s.num.toString(), color = FluxColors.TextDim, fontSize = 9.sp)
                    Text(s.name, color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, lineHeight = 13.sp)
                }
            }
        }
        // programas (se desplazan horizontalmente junto con la línea de tiempo)
        Box(Modifier.fillMaxHeight().horizontalScroll(hScroll)) {
            Box(Modifier.width(perMin * ((end - start) / 60_000f)).fillMaxHeight()) {
                val list = progs
                if (list == null) {
                    Box(Modifier.fillMaxSize().padding(1.dp).glass(cell))
                } else if (list.isEmpty()) {
                    // empieza un poco antes de ahora: al enfocarla, la cuadrícula no se va 6 horas atrás (y se ve la línea de ahora)
                    val from = (now - 20 * 60_000L).coerceIn(start, end)
                    FocusBox(onClick = onChannel, onLongClick = onChannelLong, onFocus = onFocus, shape = cell,
                        modifier = Modifier.offset(x = perMin * ((from - start) / 60_000f)).width(perMin * ((end - from) / 60_000f))
                            .fillMaxHeight().padding(1.dp).glass(cell)) { _ ->
                        Text("Sin guía · toca para ver el canal", color = FluxColors.TextDim, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp))
                    }
                } else {
                    list.forEach { p ->
                        val ps = maxOf(p.start, start)
                        val pe = minOf(p.stop, end)
                        if (pe > ps) {
                            val live = p.start <= now && p.stop > now
                            val past = p.stop <= now
                            val replayable = past && canReplay(p)
                            FocusBox(
                                onClick = { if (live) onChannel() else if (replayable) onReplay(p) else onProgram(p) },
                                onLongClick = { onProgram(p) },
                                onFocus = onFocus,
                                shape = cell,
                                modifier = Modifier
                                    .offset(x = perMin * ((ps - start) / 60_000f))
                                    .width(perMin * ((pe - ps) / 60_000f))
                                    .fillMaxHeight()
                                    .padding(1.dp)
                                    .then(
                                        if (live) Modifier.background(FluxColors.AccentSoft, cell)
                                            .border(1.dp, FluxColors.Accent.copy(alpha = 0.55f), cell)
                                        else Modifier.glass(cell)
                                    ),
                            ) { _ ->
                                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                    Text(
                                        (if (replayable) "↺ " else if (hasReminder(p)) "🔔 " else "") + p.title,
                                        color = if (past && !replayable) FluxColors.TextDim else Color.White, fontSize = 12.sp,
                                        fontWeight = if (live) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Text("${hhmm(p.start)} - ${hhmm(p.stop)}", color = FluxColors.TextDim, fontSize = 10.sp,
                                        maxLines = 1)
                                }
                                // programa en curso: barra de progreso abajo
                                if (live) ProgressLine(
                                    (now - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1),
                                    Modifier.align(Alignment.BottomStart).padding(horizontal = 8.dp, vertical = 4.dp),
                                )
                            }
                        }
                    }
                }
                // línea azul de "ahora"
                if (now in start until end) {
                    Box(
                        Modifier.offset(x = perMin * ((now - start) / 60_000f)).width(2.dp).fillMaxHeight()
                            .background(com.danilo.fluxiptv.ui.moderna.ModernColors.Accent)
                    )
                }
            }
        }
    }
}
