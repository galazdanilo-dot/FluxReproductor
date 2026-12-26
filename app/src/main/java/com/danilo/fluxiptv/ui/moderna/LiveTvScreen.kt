package com.danilo.fluxiptv.ui.moderna

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.VirtualCat
import com.danilo.fluxiptv.player.MultiViewActivity
import com.danilo.fluxiptv.player.PlayerActivity
import com.danilo.fluxiptv.ui.CategoryChips
import com.danilo.fluxiptv.ui.CategoryColumn
import com.danilo.fluxiptv.ui.ChannelList
import com.danilo.fluxiptv.ui.GuideDetail
import com.danilo.fluxiptv.ui.GuideGrid
import com.danilo.fluxiptv.ui.Logo
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.PreviewPlayer
import com.danilo.fluxiptv.ui.ProgressLine
import com.danilo.fluxiptv.ui.TvButton
import com.danilo.fluxiptv.ui.ChannelTags
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.channelParts
import com.danilo.fluxiptv.ui.hhmm
import com.danilo.fluxiptv.ui.isWide
import com.danilo.fluxiptv.ui.minutesLeft

/**
 * Menú de categorías de TV en directo: ↓ desde la barra de arriba entra directo aquí (a la categoría
 * abierta), sin pasar por Lista · Guía. [attached] = el menú está en pantalla.
 */
object LiveFocus {
    val categories = FocusRequester()
    @Volatile var attached = false
}

/** Lógica sin pantalla de TV en vivo (se prueba aparte) */
object LiveTv {
    /** Visto recientemente, Favoritos, Todos y después las categorías de la lista */
    fun categories(hasRecents: Boolean, cats: List<Category>): List<Category> =
        (if (hasRecents) listOf(Category(0, "", VirtualCat.RECENT, "Visto recientemente", -3, 0)) else emptyList()) +
            listOf(Category(0, "", VirtualCat.FAV, "Favoritos", -2, 0), Category(0, "", VirtualCat.ALL, "Todos", -1, 0)) + cats

    /** Programa actual (el de la guía rápida si lo hay) y el que sigue */
    fun nowNext(schedule: List<Program>, nowPlaying: Program?, t: Long): Pair<Program?, Program?> {
        val cur = nowPlaying?.takeIf { it.start <= t && it.stop > t } ?: schedule.firstOrNull { it.start <= t && it.stop > t }
        val next = schedule.firstOrNull { it.start >= (cur?.stop ?: t) }
        return cur to next
    }

    /** Lo que viene después de [cur] (sin repetir horas: algunas guías traen el mismo programa dos veces) */
    fun later(schedule: List<Program>, cur: Program?, t: Long, n: Int): List<Program> =
        schedule.filter { it.start >= (cur?.stop ?: t) }.distinctBy { it.start }.sortedBy { it.start }.take(n)

    /** Número de canales de cada categoría, de Todos (sin las categorías ocultas) y de Favoritos */
    fun counts(byCat: Map<String, Int>, hiddenByCat: Map<String, Int>, hiddenCats: Set<String>, favorites: Int): Map<String, Int> {
        val seen = byCat.mapValues { (c, n) -> (n - (hiddenByCat[c] ?: 0)).coerceAtLeast(0) }
        return seen + mapOf(VirtualCat.ALL to seen.filterKeys { it !in hiddenCats }.values.sum(), VirtualCat.FAV to favorites)
    }

    /** Relleno de horas («Programación exclusiva 24/7»): el tiempo que queda no dice nada */
    fun isFiller(p: Program): Boolean = p.stop - p.start > 6 * 3_600_000L

    /** Cuándo es el programa elegido en la guía: «quedan 20 min», «empieza en 1 h 05 min», «ya terminó» */
    fun whenIs(p: Program, t: Long): String {
        fun span(ms: Long): String {
            val m = (ms + 59_999) / 60_000
            return if (m >= 60) "${m / 60} h ${(m % 60).toString().padStart(2, '0')} min" else "$m min"
        }
        return when {
            p.stop <= t -> "ya terminó"
            p.start > t -> if (p.start - t < 60_000) "empieza ahora" else "empieza en " + span(p.start - t)
            isFiller(p) -> "ahora"
            else -> "quedan " + span(p.stop - t)
        }
    }

    fun progress(p: Program, t: Long): Float = ((t - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1)).coerceIn(0f, 1f)
}

/**
 * TV en vivo (26/12/2026, tres columnas): categorías, canales con lo que dan ahora y, a la derecha, el canal
 * enfocado (vista previa o logo grande) con lo que sigue. En Guía, el canal va arriba de la cuadrícula. Mantener OK en un canal abre Favorito / Multi-vista.
 * En el celular: categorías como botones, el canal en una tarjeta y debajo la lista o la guía.
 */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
fun LiveTvScreen(vm: MainViewModel, guide: Boolean) {
    val b = vm.live
    val cats by b.categories.collectAsState()
    val selected by b.selected.collectAsState()
    val streams by b.streams.collectAsState()
    val favIds by b.favIds.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    val recents by vm.recentLive.collectAsState()
    val settings by vm.settings.collectAsState()
    val scan by vm.scan.collectAsState()
    val active by vm.active.collectAsState()
    val ctx = LocalContext.current
    val wide = isWide()
    val hasRecents = recents.isNotEmpty()
    val allCats = remember(cats, hasRecents) { LiveTv.categories(hasRecents, cats) }
    var detail by remember { mutableStateOf<Pair<Stream, Program>?>(null) }
    var menu by remember { mutableStateOf<Stream?>(null) }
    // el programa con el foco en la Guía: lo lee SOLO la cabecera (si no, cada flecha rearmaba la cuadrícula)
    val chosen = remember { mutableStateOf<Pair<String, Program?>?>(null) }

    // en el celular la tarjeta muestra el último canal que abriste
    val play: (Stream) -> Unit = { s -> vm.focusedChannel.value = s; PlayerActivity.startStream(ctx, s, selected) }
    val replay: (Stream, Program) -> Unit = { s, p ->
        active?.let { pl ->
            val (url, alt) = vm.repo.catchupUrls(pl, s, p)
            PlayerActivity.startQueue(
                ctx, pl.id, titles = listOf("${p.title} · ${s.name} ${hhmm(p.start)}"),
                urls = listOf(url), keys = listOf("cu:${s.streamId}:${p.start}"), index = 0, logo = s.logo, altUrls = listOf(alt),
            )
        }
    }
    val focus: (Stream) -> Unit = { vm.focusedChannel.value = it }
    // la vista previa usa otra conexión: se apaga mientras se revisan canales
    val preview = settings.preview && scan?.running != true

    val counts by b.counts.collectAsState()
    val bottom: @Composable (Modifier, Boolean) -> Unit = { m, columns ->
        if (guide) GuideGrid(vm, streams, m, play, replay, onProgram = { s, p -> detail = s to p },
            onFocusChannel = if (wide) focus else null, onChannelLong = { menu = it },
            onFocusProgram = if (wide) ({ s, p -> chosen.value = s.streamId to p }) else null)
        else ChannelList(streams, favIds, now, play, onFav = { menu = it }, modifier = m, onFocus = if (wide) focus else null,
            scan = scan?.takeIf { it.catId == selected },
            row = if (columns) { s, nav -> LiveRow(s, s.streamId in favIds, rememberNow(vm, s, now), nav, { play(s) }, { menu = s }) { focus(s) } } else null)
    }

    // al cambiar de categoría, la cabecera no se queda con un canal que ya no está en la lista
    LaunchedEffect(streams) {
        val list = streams ?: return@LaunchedEffect
        val f = vm.focusedChannel.value
        if (f == null || list.none { it.streamId == f.streamId }) vm.focusedChannel.value = list.firstOrNull()
    }

    if (wide) {
        // → sin nada a la derecha (la lista todavía cargando) no se escapa a la barra de arriba: ahí cambiaba a Inicio
        Row(
            Modifier.fillMaxSize().padding(start = 16.dp, end = 12.dp, bottom = 10.dp)
                .focusProperties { exit = { d -> if (d == FocusDirection.Right) FocusRequester.Cancel else FocusRequester.Default } }
                .focusGroup(),
        ) {
            val panel = RoundedCornerShape(18.dp)
            Box(Modifier.width(204.dp).fillMaxHeight().clip(panel).background(Neon.Panel).border(1.dp, Neon.Line, panel)) {
                // sin dar la vuelta: ↑ en la primera categoría sube a Guía · Lista
                androidx.compose.runtime.DisposableEffect(Unit) { LiveFocus.attached = true; onDispose { LiveFocus.attached = false } }
                CategoryColumn(allCats, selected, Modifier.fillMaxWidth().focusRequester(LiveFocus.categories), onFocusSelect = { b.selectIfOpen(it) }, wrap = false, counts = counts) { b.select(it) }
            }
            Spacer(Modifier.width(14.dp))
            BoxWithConstraints(Modifier.weight(1f).fillMaxHeight()) {
                // en una tablet angosta no caben tres columnas: el canal sigue arriba
                if (!guide && maxWidth >= 560.dp) Row(Modifier.fillMaxSize()) {
                    bottom(Modifier.weight(1f), true)
                    if (streams?.isEmpty() != true) {
                        Spacer(Modifier.width(12.dp))
                        ChannelSide(vm, streams?.firstOrNull(), preview, Modifier.width(288.dp).fillMaxHeight())
                    }
                } else Column(Modifier.fillMaxSize()) {
                    ChannelHeader(vm, streams?.firstOrNull(), preview, Modifier.fillMaxWidth().height(118.dp), if (guide) chosen else null)
                    Spacer(Modifier.height(4.dp))
                    bottom(Modifier.weight(1f).fillMaxWidth(), false)
                }
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            CategoryChips(allCats, selected) { b.select(it) }
            ChannelCard(vm, streams?.firstOrNull(), Modifier.padding(horizontal = 14.dp).fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            bottom(Modifier.weight(1f).fillMaxWidth(), false)
        }
    }

    detail?.let { (s, p) -> GuideDetail(vm, s, p, onDismiss = { detail = null }, play = play, replay = replay) }
    menu?.let { s ->
        val fav = s.streamId in favIds
        AlertDialog(
            onDismissRequest = { menu = null },
            containerColor = Color(0xFF1C2430),
            title = { Text(s.name, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, maxLines = 2) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    ManageRow(onClick = {
                        menu = null
                        vm.toggleFavorite(s) { added ->
                            Toast.makeText(ctx, if (added) "Agregado a favoritos" else "Quitado de favoritos", Toast.LENGTH_SHORT).show()
                        }
                    }) {
                        Text(if (fav) "★" else "☆", color = Color(0xFFFFCC00), fontSize = 18.sp)
                        Spacer(Modifier.width(12.dp))
                        Text(if (fav) "Quitar de favoritos" else "Agregar a favoritos", color = Color.White, fontFamily = ModernFonts.Inter, fontSize = 16.sp)
                    }
                    ManageRow(onClick = {
                        menu = null
                        ctx.startActivity(android.content.Intent(ctx, MultiViewActivity::class.java).apply {
                            putExtra(PlayerActivity.EXTRA_PLAYLIST, s.playlistId)
                            putExtra(PlayerActivity.EXTRA_STREAM_ID, s.streamId)
                        })
                    }) {
                        Text("⊞", color = Color.White, fontSize = 18.sp)
                        Spacer(Modifier.width(12.dp))
                        Text("Ver en multi-vista", color = Color.White, fontFamily = ModernFonts.Inter, fontSize = 16.sp)
                    }
                }
            },
            confirmButton = {},
            dismissButton = { TvButton(onClick = { menu = null }) { Text("Cancelar") } },
        )
    }
}

/** Los partidos del canal [s] entre [from] y [to], para los que no traen guía */
@Composable
internal fun rememberMatches(vm: MainViewModel, s: Stream, from: Long, to: Long): List<Program> {
    val index by vm.matchIndex.collectAsState()
    val cats by vm.live.categories.collectAsState()
    return remember(index, cats, s.streamId, s.name, from, to) {
        index.programs(s.name, cats.firstOrNull { it.categoryId == s.categoryId }?.name.orEmpty(), from, to)
    }
}

/** Lo que da ahora el canal: su guía o, si no trae, el partido que le toca */
@Composable
internal fun rememberNow(vm: MainViewModel, s: Stream, now: Map<String, Program>): Program? {
    s.epgId?.let { now[it] }?.let { return it }
    val t = remember(now) { System.currentTimeMillis() }
    return rememberMatches(vm, s, t, t + 1).firstOrNull()
}

/** La guía del canal; si ya se buscó y no trae, los partidos de las próximas 18 horas */
@Composable
private fun rememberSchedule(vm: MainViewModel, ch: Stream, guide: List<Program>, searched: Boolean): List<Program> {
    val from = remember(ch.streamId, guide) { System.currentTimeMillis() }
    val matches = rememberMatches(vm, ch, from, from + 18 * 3_600_000L)
    return if (guide.isEmpty() && searched) matches else guide
}

/** true cuando la guía del canal ya se buscó (llega un momento después que el canal) */
@Composable
private fun rememberSearched(ch: Stream): Boolean {
    val searched by produceState(ch.epgId == null, ch.streamId) { value = ch.epgId == null; if (!value) { kotlinx.coroutines.delay(900); value = true } }
    return searched
}

/** Canal enfocado; se lee aquí para que sólo esta parte se redibuje al recorrer la lista */
@Composable
private fun rememberShownChannel(vm: MainViewModel, first: Stream?): Stream? {
    val focused by vm.focusedChannel.collectAsState()
    LaunchedEffect(first?.streamId) { if (vm.focusedChannel.value == null && first != null) vm.focusedChannel.value = first }
    // se actualiza cuando te detienes en un canal, no en cada uno que pasa
    val shown by produceState(focused, focused) { kotlinx.coroutines.delay(200); value = focused }
    return shown ?: first
}

private val RowBox = RoundedCornerShape(12.dp)

/** Canal en la columna del medio: logo, nombre, lo que dan ahora y cuánto lleva */
@Composable
private fun LiveRow(s: Stream, fav: Boolean, prog: Program?, modifier: Modifier, onPlay: () -> Unit, onMenu: () -> Unit, onFocus: () -> Unit) {
    val parts = remember(s.name) { channelParts(s.name) }
    FocusBox(onClick = onPlay, onLongClick = onMenu, shape = RowBox, onFocus = onFocus, modifier = modifier.fillMaxWidth()) { focused ->
        Row(Modifier.height(56.dp).padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Logo(s.logo, Modifier.size(width = 58.dp, height = 38.dp), fallback = s.name)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(parts.title, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp,
                        // los partidos («12:00 · Spurs vs. Knicks») no caben en una línea: usan la de la guía si está libre
                        lineHeight = 19.sp, maxLines = if (prog == null) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (fav) Text("  ★", color = Neon.Cyan, fontSize = 13.sp)
                    if (parts.flag != null || parts.quality != null) { Spacer(Modifier.width(8.dp)); ChannelTags(parts) }
                }
                if (prog != null) Text(prog.title, color = if (focused) Color.White else ModernColors.TextDim, fontFamily = ModernFonts.Inter,
                    fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            Spacer(Modifier.width(10.dp))
            Column(Modifier.width(42.dp), horizontalAlignment = Alignment.End) {
                Text(s.num.toString(), color = if (focused) Neon.Cyan else ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 12.sp, maxLines = 1)
                // sin barra en el relleno de 24 h (no dice nada)
                if (prog != null && !LiveTv.isFiller(prog)) {
                    Spacer(Modifier.height(6.dp))
                    ProgressLine(LiveTv.progress(prog, System.currentTimeMillis()))
                }
            }
        }
    }
}

/** Columna de la derecha: el canal enfocado, lo que da ahora y lo que viene después */
@Composable
private fun ChannelSide(vm: MainViewModel, first: Stream?, preview: Boolean, modifier: Modifier) {
    val ch = rememberShownChannel(vm, first)
    val all by vm.focusedSchedule.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    val t by produceState(System.currentTimeMillis()) { while (true) { kotlinx.coroutines.delay(20_000); value = System.currentTimeMillis() } }
    val panel = RoundedCornerShape(18.dp)
    Column(modifier.clip(panel).background(Neon.Panel).border(1.dp, Neon.Line, panel)) {
        if (preview) PreviewPlayer(vm, ch)
        else Box(Modifier.fillMaxWidth().height(126.dp).background(Neon.Soft), contentAlignment = Alignment.Center) {
            if (ch != null) Logo(ch.logo, Modifier.size(width = 136.dp, height = 84.dp), fallback = ch.name)
        }
        if (ch == null) return@Column
        val parts = remember(ch.name) { channelParts(ch.name) }
        // la guía llega un momento después que el canal: la del canal anterior no se muestra
        // «sin guía» solo cuando ya se buscó
        val searched = rememberSearched(ch)
        val schedule = rememberSchedule(vm, ch, all.filter { it.channelEpgId == ch.epgId }, searched)
        val (cur, _) = LiveTv.nowNext(schedule, ch.epgId?.let { now[it] }, t)
        val later = LiveTv.later(schedule, cur, t, 5)
        Column(Modifier.weight(1f).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(parts.title, color = if (cur == null) Color.White else Neon.Cyan, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold,
                    fontSize = if (cur == null) 19.sp else 13.sp, lineHeight = 24.sp, maxLines = if (cur == null) 4 else 1, overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false))
                Spacer(Modifier.width(8.dp))
                ChannelTags(parts)
            }
            if (cur != null) {
                Text(cur.title, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 18.sp, lineHeight = 23.sp,
                    maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 4.dp))
                if (!LiveTv.isFiller(cur)) {
                    ProgressLine(LiveTv.progress(cur, t), Modifier.padding(top = 8.dp))
                    Side("${hhmm(cur.start)} a ${hhmm(cur.stop)} · ${minutesLeft(cur.stop)}", Modifier.padding(top = 6.dp))
                }
                cur.desc?.takeIf { it.isNotBlank() }?.let { Side(it.trim(), Modifier.padding(top = 8.dp), lines = 3) }
            } else if (searched) Side(if (later.isEmpty()) "Sin guía de programación" else "Sin guía: solo sus partidos", Modifier.padding(top = 4.dp))
            if (later.isNotEmpty()) {
                Text("A continuación", color = Neon.Cyan, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp,
                    modifier = Modifier.padding(top = 14.dp, bottom = 2.dp))
                // solo los que caben enteros
                BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                    val line = with(androidx.compose.ui.platform.LocalDensity.current) { 18.sp.toDp() } + 6.dp
                    val fit = (maxHeight / line).toInt()
                    Column {
                        later.take(fit).forEach { p ->
                            Row(Modifier.padding(top = 6.dp)) {
                                Side(hhmm(p.start), Modifier.width(48.dp))
                                Text(p.title, color = Color.White, fontFamily = ModernFonts.Inter, fontSize = 13.sp, lineHeight = 18.sp,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Side(text: String, modifier: Modifier = Modifier, lines: Int = 1) =
    Text(text, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp, lineHeight = 18.sp, maxLines = lines,
        overflow = TextOverflow.Ellipsis, modifier = modifier)

/** Guía: el programa elegido, con su canal, su hora y de qué se trata */
@Composable
private fun ChosenProgram(ch: Stream, p: Program, t: Long) {
    val live = p.start <= t && p.stop > t
    val parts = remember(ch.name) { channelParts(ch.name) }
    Text(parts.title, color = Neon.Cyan, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    Text(p.title, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 22.sp, lineHeight = 27.sp,
        maxLines = 1, overflow = TextOverflow.Ellipsis)
    Row(Modifier.padding(top = 3.dp), verticalAlignment = Alignment.CenterVertically) {
        val day = com.danilo.fluxiptv.ui.dayLabel(p.start).takeIf { it != "Hoy" }?.let { "$it " }.orEmpty()
        Text("$day${hhmm(p.start)} – ${hhmm(p.stop)}  ·  ${LiveTv.whenIs(p, t)}", color = Color(0xCCFFFFFF), fontFamily = ModernFonts.Inter,
            fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
        if (live && !LiveTv.isFiller(p)) { Spacer(Modifier.width(12.dp)); ProgressLine(LiveTv.progress(p, t), Modifier.width(120.dp)) }
    }
    if (!p.desc.isNullOrBlank()) Side(p.desc, Modifier.padding(top = 4.dp), lines = 2)
}

@Composable
private fun ChannelHeader(vm: MainViewModel, first: Stream?, preview: Boolean, modifier: Modifier,
    /** Guía: el programa con el foco (canal → programa); null en el programa = el canal mismo */
    chosen: androidx.compose.runtime.State<Pair<String, Program?>?>? = null,
) {
    val ch = rememberShownChannel(vm, first)
    val all by vm.focusedSchedule.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        // vista previa chica a la izquierda (o el logo, si la vista previa está apagada)
        Box(Modifier.width(190.dp)) {
            if (preview) PreviewPlayer(vm, ch)
            else Box(
                Modifier.fillMaxWidth().height(107.dp).clip(RoundedCornerShape(12.dp))
                    .background(if (Perf.lite) Color(0xFF161C26) else ModernColors.Surface),
                contentAlignment = Alignment.Center,
            ) { if (ch != null) Logo(ch.logo, Modifier.size(width = 120.dp, height = 70.dp), fallback = ch.name) }
        }
        Spacer(Modifier.width(18.dp))
        Column(Modifier.weight(1f)) {
            if (ch == null) {
                Text("Recorre los canales para ver su información", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 15.sp)
                return@Column
            }
            val t = System.currentTimeMillis()
            val schedule = rememberSchedule(vm, ch, all.filter { it.channelEpgId == ch.epgId }, rememberSearched(ch))
            val (cur, next) = LiveTv.nowNext(schedule, ch.epgId?.let { now[it] }, t)
            val p = chosen?.let { c -> c.value?.takeIf { it.first == ch.streamId }?.second ?: cur }
            if (p != null) { ChosenProgram(ch, p, t); return@Column }
            Text(remember(ch.name) { channelParts(ch.name).title }, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 22.sp,
                lineHeight = 26.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(4.dp))
            if (cur != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveTag()
                    Spacer(Modifier.width(10.dp))
                    Text(cur.title, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 16.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                // barra, lo que queda y lo que sigue en una sola línea; sin barra en el relleno de 24 h
                val filler = LiveTv.isFiller(cur)
                if (!filler || next != null) {
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (!filler) {
                            ProgressLine(LiveTv.progress(cur, t), Modifier.width(120.dp))
                            Spacer(Modifier.width(10.dp))
                            Text(minutesLeft(cur.stop).replaceFirstChar { it.uppercase() }, color = ModernColors.TextDim,
                                fontFamily = ModernFonts.Inter, fontSize = 13.sp, maxLines = 1)
                        }
                        next?.let {
                            Text((if (!filler) "  ·  " else "") + "${hhmm(it.start)}  ${it.title}", color = ModernColors.TextDim,
                                fontFamily = ModernFonts.Inter, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            } else Text(next?.let { "Próximo partido: ${hhmm(it.start)}  ${it.title}" } ?: "Sin guía de programación", color = ModernColors.TextDim,
                fontFamily = ModernFonts.Inter, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Celular: el canal en una tarjeta chica (el último que tocaste o el primero de la categoría) */
@Composable
private fun ChannelCard(vm: MainViewModel, first: Stream?, modifier: Modifier) {
    val ch = rememberShownChannel(vm, first) ?: return
    val all by vm.focusedSchedule.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    val schedule = rememberSchedule(vm, ch, all.filter { it.channelEpgId == ch.epgId }, rememberSearched(ch))
    val t = System.currentTimeMillis()
    val (cur, next) = LiveTv.nowNext(schedule, ch.epgId?.let { now[it] }, t)
    Row(
        modifier.clip(RoundedCornerShape(16.dp)).background(ModernColors.Surface).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Logo(ch.logo, Modifier.size(width = 72.dp, height = 46.dp), fallback = ch.name)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(remember(ch.name) { channelParts(ch.name).title }, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            if (cur != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveTag()
                    Spacer(Modifier.width(6.dp))
                    Text(cur.title, color = Color.White, fontFamily = ModernFonts.Inter, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    ProgressLine(LiveTv.progress(cur, t), Modifier.weight(1f))
                    Spacer(Modifier.width(8.dp))
                    Text(minutesLeft(cur.stop).replaceFirstChar { it.uppercase() }, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 11.sp)
                }
            } else if (next == null) Text("Sin guía de programación", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp)
            next?.let {
                Text("A continuación ${hhmm(it.start)} ${it.title}", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter,
                    fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
private fun LiveTag() = Text("● EN DIRECTO", color = ModernColors.Live, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold,
    fontSize = 11.sp, letterSpacing = 0.5.sp)
