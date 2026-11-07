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
import com.danilo.fluxiptv.data.Sport
import com.danilo.fluxiptv.player.Variants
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
    var sport by remember { mutableStateOf<Sport?>(null) }
    val webVer by vm.webAgendaVersion.collectAsState()
    LaunchedEffect(day, active?.id, sync.epgRunning, webVer) { items = null; items = vm.agenda(day) }
    // los canales-evento cuentan como partido aunque no digan "vs" (UFC, F1, etc.)
    val byType = items?.filter { !onlyMatches || it.isMatch || it.isEvent }
    // deportes que hay este día, para los chips (el más frecuente primero)
    val sports = remember(byType) { byType.orEmpty().groupingBy { it.sport }.eachCount().entries.sortedByDescending { it.value } }
    val shown = byType?.filter { sport == null || it.sport == sport }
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
        if (sports.size > 1) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(bottom = 6.dp)) {
            Chip("Todos", sport == null) { sport = null }
            sports.forEach { (sp, n) -> Chip("${sp.label} $n", sport == sp) { sport = if (sport == sp) null else sp } }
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
        val note by vm.agendaNote.collectAsState()
        note?.let { Text("ℹ $it", color = FluxColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 20.dp, vertical = 4.dp)) }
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
                val t = System.currentTimeMillis()
                fun card(key: String, m: AgendaItem, mine: Boolean) = item(key = key) {
                    val sid = m.channels.first().sStreamId
                    val live = m.start <= t && m.stop > t
                    MatchCard(m, pickMark = if (mosaic) (if (sid in picked) "✓" else if (live) "+" else "") else null, mine = mine) {
                        if (!mosaic) detail = m
                        else if (live) {
                            if (sid in picked) picked.remove(sid)
                            else if (picked.size < 4) picked.add(sid)
                            else android.widget.Toast.makeText(ctx, "Máximo 4 partidos", android.widget.Toast.LENGTH_SHORT).show()
                        } else android.widget.Toast.makeText(ctx, "Ese partido todavía no empieza", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                fun header(key: String, text: String) = item(key = key) {
                    Text(text, color = FluxColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(start = 4.dp, top = 8.dp))
                }
                // tus equipos arriba de todo; el resto por hora
                val (mine, rest) = shown.partition { vm.isMyTeam(it.title, teams) }
                if (mine.isNotEmpty()) {
                    header("h_mine", "⭐ Tus equipos")
                    mine.forEachIndexed { idx, m -> card("mine_$idx", m, true) }
                }
                var lastHour = ""
                rest.forEachIndexed { idx, m ->
                    val hour = hhmm(m.start).take(2) + ":00"
                    if (hour != lastHour) { lastHour = hour; header("h_${idx}_$hour", hour) }
                    card("m_$idx", m, false)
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
                val names = m.channels.map { channelName(it.sName) }.distinct()
                Text(
                    names.take(3).joinToString(" · ") + if (names.size > 3) "  +${names.size - 3}" else "",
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

/** Detalle de un partido: canales para verlo, recordatorio y grabar (también se abre desde el Inicio) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun MatchDialog(vm: MainViewModel, m: AgendaItem, onClose: () -> Unit) {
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
                // un renglón por canal; sus versiones (4K/FHD/HD/op2) como botones, la mejor primero
                m.channels.groupBy { Variants.base(it.sName) }.values.take(10).forEach { versions ->
                    val sorted = versions.sortedByDescending { Variants.rank(it.sName) }
                    val base = channelName(sorted.first().sName)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                        modifier = Modifier.padding(bottom = 6.dp)) {
                        if (sorted.size == 1) TvButton(onClick = { play(sorted.first()) }) { Text("${sorted.first().sNum} · ${sorted.first().sName}", fontSize = 13.sp) }
                        else {
                            Text(base, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(end = 4.dp))
                            sorted.forEach { h -> TvButton(onClick = { play(h) }) { Text(versionLabel(h.sName), fontSize = 13.sp) } }
                        }
                    }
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

private val eventTimeRx = Regex("\\d{1,2}[/.]\\d{1,2}(?:[/.]\\d{2,4})?\\s*[-|,·]?\\s*\\d{1,2}[:h]\\d{2}")

/** Nombre del canal sin la fecha/hora de los canales-evento ni marcas de calidad, para mostrar */
private fun channelName(name: String): String =
    Variants.base(name.replace(eventTimeRx, " ")).split(' ').joinToString(" ") { w -> w.lowercase().replaceFirstChar { it.uppercase() } }.ifBlank { name }

/** Lo que distingue a una versión del canal: "D.SPORTS 1 *HD | op2" -> "HD op2" */
private fun versionLabel(name: String): String {
    val base = Variants.base(name).split(' ').toSet()
    return name.uppercase().split(Regex("[^A-Z0-9Ⓢʰᵈ]+")).filter { it.isNotEmpty() && it !in base }
        .joinToString(" ") { if (it.startsWith("OP")) it.lowercase() else it }.ifEmpty { "Ver" }
}
