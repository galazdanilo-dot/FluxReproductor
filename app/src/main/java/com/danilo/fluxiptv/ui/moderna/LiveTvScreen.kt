package com.danilo.fluxiptv.ui.moderna

import android.widget.Toast
import androidx.compose.foundation.background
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
import com.danilo.fluxiptv.ui.cleanCategoryName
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

    /** Relleno de horas («Programación exclusiva 24/7»): el tiempo que queda no dice nada */
    fun isFiller(p: Program): Boolean = p.stop - p.start > 6 * 3_600_000L

    fun progress(p: Program, t: Long): Float = ((t - p.start).toFloat() / (p.stop - p.start).coerceAtLeast(1)).coerceIn(0f, 1f)
}

/**
 * TV en vivo: categorías a la izquierda, arriba el canal enfocado (vista previa o logo grande) y abajo la
 * guía en cuadrícula o la lista de canales. Mantener OK en un canal abre Favorito / Multi-vista.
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

    val bottom: @Composable (Modifier) -> Unit = { m ->
        if (guide) GuideGrid(vm, streams, m, play, replay, onProgram = { s, p -> detail = s to p },
            onFocusChannel = if (wide) focus else null, onChannelLong = { menu = it })
        else ChannelList(streams, favIds, now, play, onFav = { menu = it }, modifier = m, onFocus = if (wide) focus else null,
            scan = scan?.takeIf { it.catId == selected }, compact = wide)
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
            Box(Modifier.width(230.dp).fillMaxHeight().clip(panel).background(if (Perf.lite) Color(0xFF161C26) else ModernColors.Surface)) {
                // sin dar la vuelta: ↑ en la primera categoría sube a Guía · Lista
                androidx.compose.runtime.DisposableEffect(Unit) { LiveFocus.attached = true; onDispose { LiveFocus.attached = false } }
                CategoryColumn(allCats, selected, Modifier.fillMaxWidth().focusRequester(LiveFocus.categories), onFocusSelect = { b.selectIfOpen(it) }, wrap = false) { b.select(it) }
            }
            Spacer(Modifier.width(14.dp))
            Column(Modifier.weight(1f).fillMaxHeight()) {
                ChannelHeader(vm, streams?.firstOrNull(), preview, Modifier.fillMaxWidth().height(110.dp))
                Spacer(Modifier.height(2.dp))
                bottom(Modifier.weight(1f).fillMaxWidth())
            }
        }
    } else {
        Column(Modifier.fillMaxSize()) {
            CategoryChips(allCats, selected) { b.select(it) }
            ChannelCard(vm, streams?.firstOrNull(), Modifier.padding(horizontal = 14.dp).fillMaxWidth())
            Spacer(Modifier.height(6.dp))
            bottom(Modifier.weight(1f).fillMaxWidth())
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

/** Canal enfocado; se lee aquí para que sólo esta parte se redibuje al recorrer la lista */
@Composable
private fun rememberShownChannel(vm: MainViewModel, first: Stream?): Stream? {
    val focused by vm.focusedChannel.collectAsState()
    LaunchedEffect(first?.streamId) { if (vm.focusedChannel.value == null && first != null) vm.focusedChannel.value = first }
    // se actualiza cuando te detienes en un canal, no en cada uno que pasa
    val shown by produceState(focused, focused) { kotlinx.coroutines.delay(200); value = focused }
    return shown ?: first
}

@Composable
private fun ChannelHeader(vm: MainViewModel, first: Stream?, preview: Boolean, modifier: Modifier) {
    val ch = rememberShownChannel(vm, first)
    val schedule by vm.focusedSchedule.collectAsState()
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
            val (cur, next) = LiveTv.nowNext(schedule, ch.epgId?.let { now[it] }, t)
            Text(ch.name, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 22.sp,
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
            } else Text("Sin guía de programación", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 15.sp)
        }
    }
}

/** Celular: el canal en una tarjeta chica (el último que tocaste o el primero de la categoría) */
@Composable
private fun ChannelCard(vm: MainViewModel, first: Stream?, modifier: Modifier) {
    val ch = rememberShownChannel(vm, first) ?: return
    val schedule by vm.focusedSchedule.collectAsState()
    val now by vm.nowPlaying.collectAsState()
    val t = System.currentTimeMillis()
    val (cur, next) = LiveTv.nowNext(schedule, ch.epgId?.let { now[it] }, t)
    Row(
        modifier.clip(RoundedCornerShape(16.dp)).background(ModernColors.Surface).padding(12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Logo(ch.logo, Modifier.size(width = 72.dp, height = 46.dp), fallback = ch.name)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(ch.name, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 16.sp,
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
            } else Text("Sin guía de programación", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp)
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
