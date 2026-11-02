package com.danilo.fluxiptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.ProgramHit
import com.danilo.fluxiptv.data.Reminder
import com.danilo.fluxiptv.data.Reminders
import com.danilo.fluxiptv.player.PlayerActivity
import kotlinx.coroutines.launch

/** Partidos y eventos deportivos de hoy y mañana, sacados de la guía */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun AgendaScreen(vm: MainViewModel) {
    var day by remember { mutableIntStateOf(0) }
    var onlyMatches by remember { mutableStateOf(true) }
    var items by remember { mutableStateOf<List<AgendaItem>?>(null) }
    var detail by remember { mutableStateOf<AgendaItem?>(null) }
    val sync by vm.sync.collectAsState()
    val active by vm.active.collectAsState()
    LaunchedEffect(day, active?.id, sync.epgRunning) { items = null; items = vm.agenda(day) }
    val shown = items?.filter { !onlyMatches || it.isMatch }
    // mosaico deportivo: elegir hasta 4 partidos en vivo y verlos juntos
    var mosaic by remember { mutableStateOf(false) }
    val settingsS by vm.settings.collectAsState()
    val teams = remember(settingsS.myTeams) { vm.myTeamList() }
    val picked = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val ctx = androidx.compose.ui.platform.LocalContext.current

    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp)) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(vertical = 6.dp)) {
            Chip("Hoy", day == 0) { day = 0 }
            Chip("Mañana", day == 1) { day = 1 }
            Spacer(Modifier.width(8.dp))
            Chip("⚽ Solo partidos", onlyMatches) { onlyMatches = true }
            Chip("Todo el deporte", !onlyMatches) { onlyMatches = false }
            Spacer(Modifier.width(8.dp))
            Chip(if (mosaic) "✕ Cancelar mosaico" else "🔲 Mosaico deportivo", mosaic) { mosaic = !mosaic; picked.clear(); day = 0 }
        }
        if (mosaic) Row(
            Modifier.fillMaxWidth().padding(vertical = 6.dp).glass(RoundedCornerShape(14.dp)).padding(horizontal = 14.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                if (picked.isEmpty()) "Elige hasta 4 partidos EN VIVO (OK para marcar)" else "${picked.size} de 4 elegidos",
                color = Color.White, fontSize = 14.sp, modifier = Modifier.weight(1f),
            )
            if (picked.isNotEmpty()) TvButton(onClick = {
                val pid = active?.id ?: return@TvButton
                ctx.startActivity(android.content.Intent(ctx, com.danilo.fluxiptv.player.MultiViewActivity::class.java).apply {
                    putExtra(com.danilo.fluxiptv.player.PlayerActivity.EXTRA_PLAYLIST, pid)
                    putStringArrayListExtra(com.danilo.fluxiptv.player.MultiViewActivity.EXTRA_STREAM_IDS, ArrayList(picked))
                })
                mosaic = false; picked.clear()
            }) { Text("▶ Ver ${picked.size} juntos", fontWeight = FontWeight.Bold) }
        }
        when {
            shown == null -> Row(Modifier.padding(20.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(20.dp), color = FluxColors.Accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp)); Text("Buscando partidos en la guía…", color = FluxColors.TextDim)
            }
            shown.isEmpty() -> Text(
                if (onlyMatches) "No encontré partidos en la guía. Prueba \"Todo el deporte\" o actualiza la guía en Ajustes."
                else "No hay eventos deportivos en la guía para este día.",
                color = FluxColors.TextDim, fontSize = 14.sp, modifier = Modifier.padding(16.dp),
            )
            else -> LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = navInset()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                var lastHour = ""
                shown.forEachIndexed { idx, m ->
                    val hour = hhmm(m.start).take(2) + ":00"
                    if (hour != lastHour) {
                        lastHour = hour
                        item(key = "h_${idx}_$hour") {
                            Text(hour, color = FluxColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                                modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                        }
                    }
                    item(key = "m_$idx") {
                        val sid = m.channels.first().sStreamId
                        val t = System.currentTimeMillis()
                        val live = m.start <= t && m.stop > t
                        MatchCard(m, pickMark = if (mosaic) (if (sid in picked) "✓" else if (live) "+" else "") else null,
                            mine = vm.isMyTeam(m.title, teams)) {
                            if (!mosaic) detail = m
                            else if (live) {
                                if (sid in picked) picked.remove(sid)
                                else if (picked.size < 4) picked.add(sid)
                                else android.widget.Toast.makeText(ctx, "Máximo 4 partidos", android.widget.Toast.LENGTH_SHORT).show()
                            } else android.widget.Toast.makeText(ctx, "Ese partido todavía no empieza", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    }
    detail?.let { m -> MatchDialog(vm, m) { detail = null } }
}

@Composable
private fun MatchCard(m: AgendaItem, pickMark: String? = null, mine: Boolean = false, onClick: () -> Unit) {
    val t = System.currentTimeMillis()
    val live = m.start <= t && m.stop > t
    val shape = RoundedCornerShape(16.dp)
    FocusBox(
        onClick = onClick, shape = shape,
        modifier = Modifier.fillMaxWidth().glass(shape)
            .then(if (mine) Modifier.background(FluxColors.Accent.copy(alpha = 0.14f), shape)
                .border(1.5.dp, FluxColors.Accent, shape) else Modifier),
    ) { _ ->
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            if (mine) { Text("⭐", fontSize = 18.sp); Spacer(Modifier.width(8.dp)) }
            if (pickMark != null) {
                Box(
                    Modifier.size(30.dp).background(
                        if (pickMark == "✓") FluxColors.Accent else FluxColors.GlassHi, RoundedCornerShape(9.dp)),
                    contentAlignment = Alignment.Center,
                ) { Text(pickMark, color = if (pickMark == "✓") Color.Black else Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold) }
                Spacer(Modifier.width(10.dp))
            }
            Column(Modifier.width(56.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(hhmm(m.start), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (live) LiveBadge()
            }
            Spacer(Modifier.width(10.dp))
            Logo(m.channels.first().sLogo, Modifier.size(width = 54.dp, height = 36.dp), fallback = m.channels.first().sName)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(m.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text(
                    m.channels.take(3).joinToString(" · ") { it.sName } + if (m.channels.size > 3) "  +${m.channels.size - 3}" else "",
                    color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (live) {
                    Spacer(Modifier.height(4.dp))
                    ProgressLine((t - m.start).toFloat() / (m.stop - m.start).coerceAtLeast(1))
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun MatchDialog(vm: MainViewModel, m: AgendaItem, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val askNotif = rememberNotificationPermission()
    val t = System.currentTimeMillis()
    val live = m.start <= t && m.stop > t
    val first = m.channels.first()
    val remTick by Reminders.changes.collectAsState()
    val hasRem = remember(remTick) { Reminders.has(ctx, first.program.playlistId, first.sStreamId, first.program.start) }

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
        title = { Text(m.title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("${dayLabel(m.start)} ${hhmm(m.start)} - ${hhmm(m.stop)}", color = FluxColors.Accent, fontSize = 13.sp)
                if (hasRem) Text("🔔 Te avisaremos ${Reminders.LEAD_MIN} min antes", color = FluxColors.Good, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Text(if (live) "Ver ahora en:" else "Se transmite en:", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.height(6.dp))
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    m.channels.take(12).forEach { h -> TvButton(onClick = { play(h) }) { Text("${h.sNum} · ${h.sName}", fontSize = 13.sp) } }
                }
                first.program.desc?.let { Spacer(Modifier.height(10.dp)); Text(it, color = FluxColors.TextDim, fontSize = 13.sp) }
            }
        },
        confirmButton = {
            Row {
                RecordButton(first.program.playlistId, first.sStreamId, first.sName, m.title, m.start, m.stop)
                if (!live) TvButton(onClick = {
                    askNotif()
                    Reminders.toggle(ctx, Reminder(first.program.playlistId, first.sStreamId, first.sCategoryId, first.program.start, m.title, first.sName))
                }) { Text(if (hasRem) "Quitar aviso" else "🔔 Recordarme") }
            }
        },
        dismissButton = { TvButton(onClick = onClose) { Text("Cerrar") } },
    )
}
