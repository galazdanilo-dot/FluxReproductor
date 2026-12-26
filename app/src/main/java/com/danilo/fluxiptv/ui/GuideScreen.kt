package com.danilo.fluxiptv.ui

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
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
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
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
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Reminder
import com.danilo.fluxiptv.data.Reminders
import com.danilo.fluxiptv.data.Stream
import kotlinx.coroutines.delay

private const val PAST_HOURS = 6     // horas hacia atrás (para repeticiones)
private const val GUIDE_HOURS = 14   // ancho total de la cuadrícula
private const val SLOT_MIN = 30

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
            containerColor = com.danilo.fluxiptv.ui.moderna.Neon.Panel,
            title = { Text(p.title, fontWeight = FontWeight.Bold) },
            text = {
                Column {
                    Text("${s.name} · ${hhmm(p.start)} - ${hhmm(p.stop)}", color = FluxColors.Accent, fontSize = 13.sp)
                    if (live) Text(minutesLeft(p.stop), color = FluxColors.TextDim, fontSize = 12.sp)
                    if (canReplay) Text("↺ Disponible en repetición", color = FluxColors.Good, fontSize = 12.sp)
                    if (hasRem) Text("Te avisaremos ${Reminders.LEAD_MIN} min antes", color = FluxColors.Good, fontSize = 12.sp)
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
                    }) { com.danilo.fluxiptv.ui.moderna.IconText(if (hasRem) Icons.Outlined.NotificationsOff else Icons.Outlined.NotificationsNone, if (hasRem) "Quitar aviso" else "Recordarme") }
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
    /** programa con el foco; null: el canal (o un canal sin guía) */
    onFocusProgram: ((Stream, Program?) -> Unit)? = null,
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
        TimeHeader(start, end, now, perMin, chanW, hScroll)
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
                        onFocus = { p -> onFocusChannel?.invoke(s); onFocusProgram?.invoke(s, p) },
                        onChannelLong = onChannelLong?.let { f -> { f(s) } },
                    )
                }
            }
        }
    }
}

@Composable
private fun TimeHeader(start: Long, end: Long, now: Long, perMin: Dp, chanW: Dp, hScroll: ScrollState) {
    Row(Modifier.fillMaxWidth().height(32.dp), verticalAlignment = Alignment.CenterVertically) {
        Row(Modifier.width(chanW), verticalAlignment = Alignment.CenterVertically) {
            Text("Hoy", color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
        }
        Box(Modifier.horizontalScroll(hScroll)) {
            Row { val slots = ((end - start) / (SLOT_MIN * 60_000L)).toInt()
            repeat(slots) { i ->
                val t = start + i * SLOT_MIN * 60_000L
                Box(Modifier.width(perMin * SLOT_MIN.toFloat()).height(32.dp), contentAlignment = Alignment.CenterStart) {
                    Text(hhmm(t), color = FluxColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.Medium,
                        modifier = Modifier.padding(start = 6.dp))
                }
            } }
            // la hora de ahora, sobre su línea (se corre con la cuadrícula)
            if (now in start until end) Box(Modifier.offset(x = perMin * ((now - start) / 60_000f) - 23.dp).width(48.dp).height(32.dp), contentAlignment = Alignment.Center) {
                Text(hhmm(now), color = com.danilo.fluxiptv.ui.moderna.Neon.OnCyan, fontSize = 12.sp, lineHeight = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    modifier = Modifier.background(com.danilo.fluxiptv.ui.moderna.Neon.Cyan, RoundedCornerShape(6.dp)).padding(horizontal = 6.dp, vertical = 2.dp))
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
    onFocus: (Program?) -> Unit = {},
    onChannelLong: (() -> Unit)? = null,
) {
    val epg = s.epgId
    val progs by produceState<List<Program>?>(initialValue = vm.guideCached(epg), epg) {
        value = vm.guidePrograms(epg)
    }
    // sin guía: los partidos que le tocan (ESPN Premium, TNT Sports)
    val matches = com.danilo.fluxiptv.ui.moderna.rememberMatches(vm, s, start, end)
    val cell = RoundedCornerShape(10.dp)
    // solo se arman los programas cerca de lo que se ve (antes, las 14 h de cada fila: ~150 ms al entrar a la Guía
    // en la Mi Box). Cambia de a 30 min al desplazarse, así no se rearma la fila en cada cuadro del desplazamiento.
    val pxPerMin = with(LocalDensity.current) { perMin.toPx() }
    // al entrar a la Guía, los programas de cada fila llegan de a una fila por cuadro (ver Stagger)
    val ready = com.danilo.fluxiptv.ui.rememberStaggerReady()
    val win by remember(start, pxPerMin) {
        androidx.compose.runtime.derivedStateOf { GuideWindow.of(start, hScroll.value / pxPerMin) }
    }
    Row(Modifier.fillMaxWidth().height(60.dp).padding(vertical = 2.dp)) {
        // canal (fijo a la izquierda)
        FocusBox(
            onClick = onChannel, onLongClick = onChannelLong, onFocus = { onFocus(null) }, shape = cell,
            modifier = Modifier.width(chanW).fillMaxHeight().padding(end = 4.dp).background(com.danilo.fluxiptv.ui.moderna.Neon.Panel, cell),
        ) { _ ->
            Row(Modifier.fillMaxSize().padding(6.dp), verticalAlignment = Alignment.CenterVertically) {
                Logo(s.logo, Modifier.size(width = 42.dp, height = 30.dp), fallback = s.name)
                Spacer(Modifier.width(6.dp))
                Column {
                    if (s.num > 0) Text(s.num.toString(), color = FluxColors.TextDim, fontSize = 10.sp, lineHeight = 12.sp)
                    Text(remember(s.name) { channelParts(s.name).title }, color = Color.White, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, lineHeight = 15.sp)
                }
            }
        }
        // programas (se desplazan horizontalmente junto con la línea de tiempo)
        Box(Modifier.fillMaxHeight().horizontalScroll(hScroll)) {
            Box(Modifier.width(perMin * ((end - start) / 60_000f)).fillMaxHeight()) {
                val list = progs?.ifEmpty { matches }
                if (list == null || !ready) {
                    Box(Modifier.fillMaxSize().padding(1.dp).background(com.danilo.fluxiptv.ui.moderna.Neon.Panel, cell))
                } else if (list.isEmpty()) {
                    // empieza un poco antes de ahora: al enfocarla, la cuadrícula no se va 6 horas atrás (y se ve la línea de ahora)
                    val from = (now - 20 * 60_000L).coerceIn(start, end)
                    FocusBox(onClick = onChannel, onLongClick = onChannelLong, onFocus = { onFocus(null) }, shape = cell,
                        modifier = Modifier.offset(x = perMin * ((from - start) / 60_000f)).width(perMin * ((end - from) / 60_000f))
                            .fillMaxHeight().padding(1.dp).background(com.danilo.fluxiptv.ui.moderna.Neon.Panel, cell)) { _ ->
                        Text("Sin guía · toca para ver el canal", color = FluxColors.TextDim, fontSize = 11.sp,
                            modifier = Modifier.align(Alignment.CenterStart).padding(start = 10.dp))
                    }
                } else {
                    list.forEach { p ->
                        val ps = maxOf(p.start, start)
                        val pe = minOf(p.stop, end)
                        if (pe > ps && p.stop > win.first && p.start < win.second) {
                            val live = p.start <= now && p.stop > now
                            val past = p.stop <= now
                            val replayable = past && canReplay(p)
                            FocusBox(
                                onClick = { if (live) onChannel() else if (replayable) onReplay(p) else onProgram(p) },
                                onLongClick = { onProgram(p) },
                                onFocus = { onFocus(p) },
                                shape = cell,
                                modifier = Modifier
                                    .offset(x = perMin * ((ps - start) / 60_000f))
                                    .width(perMin * ((pe - ps) / 60_000f))
                                    .fillMaxHeight()
                                    .padding(1.dp)
                                    .then(
                                        if (live) Modifier.background(com.danilo.fluxiptv.ui.moderna.Neon.Soft, cell)
                                            .border(1.dp, FluxColors.Accent.copy(alpha = 0.55f), cell)
                                        else Modifier.background(com.danilo.fluxiptv.ui.moderna.Neon.Panel, cell)
                                    ),
                            ) { _ ->
                                Column(Modifier.padding(horizontal = 8.dp, vertical = 6.dp)) {
                                    val mark = if (replayable) Icons.Outlined.Replay else if (hasReminder(p)) Icons.Outlined.NotificationsNone else null
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                    if (mark != null) { androidx.compose.material3.Icon(mark, null, tint = com.danilo.fluxiptv.ui.moderna.Neon.Cyan, modifier = Modifier.size(13.dp)); Spacer(Modifier.width(4.dp)) }
                                    Text(p.title,
                                        color = if (past && !replayable) FluxColors.TextDim else Color.White, fontSize = 13.sp, lineHeight = 17.sp,
                                        fontWeight = if (live) FontWeight.Bold else FontWeight.Medium,
                                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    }
                                    Text("${hhmm(p.start)} – ${hhmm(p.stop)}", color = FluxColors.TextDim, fontSize = 11.sp, lineHeight = 15.sp,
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

/** Tramo de la guía que se arma: desde 1 h antes de lo visible hasta 6 h después de su borde izquierdo */
internal object GuideWindow {
    const val BEFORE_MIN = 60
    const val AFTER_MIN = 6 * 60

    /** [start] = inicio de la cuadrícula; [scrollMin] = minutos desplazados desde ahí */
    fun of(start: Long, scrollMin: Float): Pair<Long, Long> {
        val snapped = (scrollMin.coerceAtLeast(0f) / 30).toInt() * 30
        return (start + (snapped - BEFORE_MIN) * 60_000L) to (start + (snapped + AFTER_MIN) * 60_000L)
    }
}
