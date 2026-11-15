package com.danilo.fluxiptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.ProgramHit
import com.danilo.fluxiptv.player.PlayerActivity
import kotlinx.coroutines.launch

/**
 * Ligas: eliges una liga y salen todos sus partidos de hoy (o mañana), cada uno con los canales que
 * lo dan en TODAS tus listas. Al elegir un partido, "¿Dónde verlo?" muestra cada lista y su canal.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun LeaguesScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    val sp = remember { ctx.getSharedPreferences("leagues", android.content.Context.MODE_PRIVATE) }
    val leagues = remember { vm.leagues() }
    var league by remember { mutableStateOf(leagues.firstOrNull { it.id == sp.getString("last", null) } ?: leagues.first()) }
    var day by remember { mutableIntStateOf(0) }
    var matches by remember { mutableStateOf<List<MainViewModel.LeagueMatch>?>(null) }
    var detail by remember { mutableStateOf<MainViewModel.LeagueMatch?>(null) }
    var tick by remember { mutableIntStateOf(0) }
    LaunchedEffect(league, day, tick) {
        matches = null
        matches = try { vm.leagueMatches(league, day) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyList() }
    }
    // hoy, con partidos en juego: el marcador se actualiza cada minuto
    LaunchedEffect(matches, day) {
        if (day != 0 || matches.orEmpty().none { it.game.live || (it.game.start in 0..System.currentTimeMillis() && !it.game.done) }) return@LaunchedEffect
        kotlinx.coroutines.delay(60_000); tick++
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) { runCatching { first.requestFocus() } }

    Row(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp)) {
        // ligas
        LazyColumn(Modifier.width(260.dp).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp),
            contentPadding = PaddingValues(vertical = 4.dp)) {
            items(leagues, key = { it.id }) { l ->
                val shape = RoundedCornerShape(12.dp)
                FocusBox(
                    onClick = { league = l; sp.edit().putString("last", l.id).apply() },
                    selected = l == league, shape = shape, bar = true,
                    modifier = Modifier.fillMaxWidth().then(if (l == league) Modifier.focusRequester(first) else Modifier),
                ) { _ ->
                    Text(l.name, color = if (l == league) FluxColors.Accent else Color.White, fontSize = 14.sp,
                        fontWeight = if (l == league) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp))
                }
            }
        }
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f).fillMaxHeight()) {
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.padding(vertical = 4.dp)) {
                // hoy, mañana y los 5 días siguientes ("mar 17"): los amistosos de la fecha FIFA caen casi todos el martes
                val fmt = remember { java.text.SimpleDateFormat("EEE d", java.util.Locale("es", "CL")) }
                for (d in 0..6) {
                    val label = when (d) { 0 -> "Hoy"; 1 -> "Mañana"; else -> fmt.format(java.util.Date(System.currentTimeMillis() + d * 86_400_000L)) }
                    Chip(label, day == d) { day = d }
                }
            }
            Text(league.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(vertical = 6.dp))
            val list = matches
            when {
                list == null -> Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = FluxColors.Accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp)); Text("Buscando partidos y canales en tus listas…", color = FluxColors.TextDim)
                }
                list.isEmpty() -> Text(
                    if (day == 0) "No hay partidos de esta liga hoy (o no hay internet para consultar el calendario)."
                    else "No hay partidos de esta liga ese día.",
                    color = FluxColors.TextDim, modifier = Modifier.padding(12.dp),
                )
                else -> LazyColumn(verticalArrangement = Arrangement.spacedBy(6.dp), contentPadding = PaddingValues(bottom = 20.dp)) {
                    items(list, key = { it.game.id + it.game.start }) { m -> MatchRow(vm, m) { detail = m } }
                }
            }
        }
    }
    detail?.let { m -> WhereToWatch(vm, m) { detail = null } }
}

@Composable
private fun MatchRow(vm: MainViewModel, m: MainViewModel.LeagueMatch, onClick: () -> Unit) {
    val g = m.game
    val shape = RoundedCornerShape(14.dp)
    val lists = m.channels.distinctBy { it.program.playlistId }.size
    FocusBox(onClick = onClick, shape = shape, bar = true, modifier = Modifier.fillMaxWidth().glass(shape)) { _ ->
        Row(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.width(92.dp)) {
                when {
                    g.live -> Text("EN VIVO", color = FluxColors.Live, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                    g.done -> Text("Terminado", color = FluxColors.TextDim, fontSize = 13.sp)
                    else -> Text(hhmm(g.start), color = FluxColors.Accent, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                }
                if (g.live && g.detail.isNotBlank()) Text(g.detail, color = FluxColors.TextDim, fontSize = 11.sp, maxLines = 1)
            }
            Column(Modifier.weight(1f)) {
                val score = if ((g.live || g.done) && g.scoreHome != null && g.scoreAway != null) "  ${g.scoreHome} - ${g.scoreAway}" else ""
                Text("${g.home.first()} vs ${g.away.first()}$score", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text(
                    when {
                        m.channels.isEmpty() -> "Sin canal en tus listas por ahora"
                        lists == 1 -> "${m.channels.size} canal${if (m.channels.size > 1) "es" else ""} en ${vm.playlistName(m.channels[0].program.playlistId)}"
                        else -> "${m.channels.size} canales en $lists listas"
                    },
                    color = if (m.channels.isEmpty()) FluxColors.TextDim else FluxColors.Good, fontSize = 12.sp, maxLines = 1,
                )
            }
        }
    }
}

/** "¿Dónde verlo?": cada lista con sus canales para el partido (la mejor señal de cada una primero) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WhereToWatch(vm: MainViewModel, m: MainViewModel.LeagueMatch, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val first = remember { FocusRequester() }
    fun play(h: ProgramHit) {
        scope.launch {
            val s = vm.repo.library.listByIds(h.program.playlistId, Kind.LIVE, listOf(h.sStreamId)).firstOrNull()
            if (s != null) PlayerActivity.startStream(ctx, s, s.categoryId)
        }
        onClose()
    }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = FluxColors.Surface,
        title = {
            Column {
                Text("¿Dónde verlo?", fontWeight = FontWeight.Bold)
                Text("${m.game.title} · ${dayLabel(m.game.start)} ${hhmm(m.game.start)}", color = FluxColors.TextDim, fontSize = 13.sp,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        },
        text = {
            if (m.channels.isEmpty()) Text(
                "Ninguna de tus listas tiene todavía un canal para este partido. Los canales suelen aparecer en la guía o como canal-evento el mismo día.",
                color = FluxColors.TextDim, fontSize = 14.sp,
            ) else LazyColumn(Modifier.heightIn(max = 400.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                val byList = m.channels.groupBy { it.program.playlistId }.entries.toList()
                items(byList, key = { it.key }) { (pid, hits) ->
                    Column {
                        Text(vm.playlistName(pid), color = FluxColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(4.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            hits.take(8).forEach { h ->
                                val isFirst = pid == byList.first().key && h === hits.first()
                                TvButton(onClick = { play(h) }, modifier = if (isFirst) Modifier.focusRequester(first) else Modifier) {
                                    Text(h.sName.trim(), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    videoQuality(0, 0, h.sName)?.let { QualityBadge(it, Modifier.padding(start = 6.dp), fontSize = 11) }
                                }
                            }
                        }
                    }
                }
            }
            LaunchedEffect(Unit) { runCatching { first.requestFocus() } }
        },
        confirmButton = {},
        dismissButton = { TvButton(onClick = onClose) { Text("Cerrar") } },
    )
}
