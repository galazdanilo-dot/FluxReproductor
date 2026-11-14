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
import androidx.compose.ui.input.key.onPreviewKeyEvent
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
    // marcadores de ESPN (solo hoy): cada minuto si hay partidos en juego, si no cada 5 min
    val tags by vm.scoreTags.collectAsState()
    LaunchedEffect(items, day) {
        val list = items ?: return@LaunchedEffect
        if (day != 0) return@LaunchedEffect
        while (true) {
            vm.updateScores(list, 55_000)
            val anyLive = com.danilo.fluxiptv.data.LiveScores.cached().any { it.live }
            kotlinx.coroutines.delay(if (anyLive) 60_000 else 300_000)
        }
    }
    // lo que ESPN tiene a otra hora es repetición: fuera
    val byType = items?.filter { (!onlyMatches || it.isMatch || it.isEvent) && (day != 0 || tags[vm.agendaKey(it)]?.replay != true) }
    // deportes que hay este día, para los chips (el más frecuente primero)
    val sports = remember(byType) { byType.orEmpty().groupingBy { it.sport }.eachCount().entries.sortedByDescending { it.value } }
    val shown = byType?.filter { sport == null || it.sport == sport }
    // mosaico deportivo: elegir hasta 4 partidos en vivo y verlos juntos
    var mosaic by remember { mutableStateOf(false) }
    val settingsS by vm.settings.collectAsState()
    val teams = remember(settingsS.myTeams) { vm.myTeamList() }
    val picked = remember { androidx.compose.runtime.mutableStateListOf<String>() }
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = rememberCoroutineScope()
    val askNotif = rememberNotificationPermission()
    // avisos puestos (una lectura por cambio, no una por tarjeta)
    val remTick by Reminders.changes.collectAsState()
    val remKeys = remember(remTick) { Reminders.all(ctx).filter { it.lead == Reminders.LEAD_MIN }.map { it.streamId + "|" + it.start }.toSet() }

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
                    val best = bestChannel(m)
                    val sid = best.sStreamId
                    val live = m.start <= t && m.stop > t
                    val tag = tags[vm.agendaKey(m)]
                    MatchCard(
                        m, pickMark = if (mosaic) (if (sid in picked) "✓" else if (live) "+" else "") else null, mine = mine,
                        score = tag?.text, scoreLive = tag?.live == true, reminded = "$sid|${m.start}" in remKeys,
                        onLongClick = { if (!mosaic) detail = m },
                    ) {
                        if (!mosaic) {
                            if (live) {
                                // en vivo: OK abre directo el mejor canal (mantener OK = todos los canales)
                                scope.launch {
                                    val st = vm.repo.library.listByIds(best.program.playlistId, Kind.LIVE, listOf(sid)).firstOrNull()
                                    if (st != null) PlayerActivity.startStream(ctx, st, st.categoryId) else detail = m
                                }
                            } else {
                                // todavía no empieza: OK pone o quita el aviso
                                askNotif()
                                val on = Reminders.toggle(ctx, Reminder(best.program.playlistId, sid, best.sCategoryId, m.start, m.title, best.sName))
                                android.widget.Toast.makeText(ctx,
                                    if (on) "🔔 Te aviso ${Reminders.LEAD_MIN} min antes: ${m.title}" else "Aviso quitado",
                                    android.widget.Toast.LENGTH_SHORT).show()
                            }
                        }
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
private fun MatchCard(
    m: AgendaItem, pickMark: String? = null, mine: Boolean = false,
    score: String? = null, scoreLive: Boolean = false, reminded: Boolean = false,
    onLongClick: (() -> Unit)? = null, onClick: () -> Unit,
) {
    val t = System.currentTimeMillis()
    val live = m.start <= t && m.stop > t
    val shape = RoundedCornerShape(16.dp)
    // mantener OK: el control repite la tecla mientras se mantiene; a la primera repetición se abre el
    // detalle y se ignora el soltar (si no, contaría además como OK normal)
    var longFired by remember { mutableStateOf(false) }
    FocusBox(
        onClick = onClick, onLongClick = onLongClick, shape = shape,
        modifier = Modifier.fillMaxWidth()
            .onPreviewKeyEvent { e ->
                val n = e.nativeKeyEvent
                val ok = n.keyCode == android.view.KeyEvent.KEYCODE_DPAD_CENTER || n.keyCode == android.view.KeyEvent.KEYCODE_ENTER
                when {
                    onLongClick == null || !ok -> false
                    n.action == android.view.KeyEvent.ACTION_DOWN && n.repeatCount >= 1 -> {
                        if (!longFired) { longFired = true; onLongClick() }
                        true
                    }
                    n.action == android.view.KeyEvent.ACTION_UP && longFired -> { longFired = false; true }
                    else -> false
                }
            }
            .glass(shape)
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
            Column(Modifier.width(60.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Text(hhmm(m.start), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                if (live) { Spacer(Modifier.height(4.dp)); LiveBadge(compact = true) }
            }
            Spacer(Modifier.width(10.dp))
            // el logo del canal que abre OK (el mejor), no el primero de la lista
            val logoCh = remember(m) { bestChannel(m) }
            Logo(logoCh.sLogo, Modifier.size(width = 54.dp, height = 36.dp), fallback = logoCh.sName)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(m.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    if (score != null) {
                        Spacer(Modifier.width(10.dp))
                        Text(
                            score, color = if (scoreLive) Color.Black else Color.White, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                            modifier = Modifier.background(if (scoreLive) FluxColors.Accent else FluxColors.GlassHi, RoundedCornerShape(8.dp))
                                .padding(horizontal = 8.dp, vertical = 2.dp),
                        )
                    }
                    if (reminded) { Spacer(Modifier.width(8.dp)); Text("🔔", fontSize = 14.sp) }
                }
                val names = m.channels.map { channelName(it.sName) }.distinct()
                Text(
                    names.take(3).joinToString(" · ") + if (names.size > 3) "  +${names.size - 3}" else "",
                    color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
                if (live) {
                    Spacer(Modifier.height(4.dp))
                    ProgressLine((t - m.start).toFloat() / (m.stop - m.start).coerceAtLeast(1))
                }
                if (pickMark == null) Text(
                    if (live) "OK: ver ahora · mantén OK: más canales"
                    else if (reminded) "OK: quitar aviso · mantén OK: canales" else "OK: avisarme · mantén OK: canales",
                    color = FluxColors.TextDim.copy(alpha = 0.7f), fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                )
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
    val first = bestChannel(m)
    val remTick by Reminders.changes.collectAsState()
    val hasRem = remember(remTick) { Reminders.has(ctx, first.program.playlistId, first.sStreamId, m.start) }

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
                m.channels.sortedByDescending { channelScore(it) }.groupBy { Variants.base(it.sName) }.values.take(10).forEach { versions ->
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
                    Reminders.toggle(ctx, Reminder(first.program.playlistId, first.sStreamId, first.sCategoryId, m.start, m.title, first.sName))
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
    return name.uppercase().split(com.danilo.fluxiptv.data.Rx.versionSplit).filter { it.isNotEmpty() && it !in base }
        .joinToString(" ") { if (it.startsWith("OP")) it.lowercase() else it }.ifEmpty { "Ver" }
}

// países que no son Chile, al principio o al final del nombre ("ESPN 4 CO", "AR: TNT SPORTS")
private val otherCountryRx = Regex("(^|\\s)(AR|ARG|MX|MEX|CO|COL|PE|PER|UY|URU|UR|EC|VE|BO|PY|BR|US|USA|ES|ESP|SP|UK|CA|PT|DE|IT|FR)(\\s|$)")
private val opRx = Regex("(?i)\\bop\\s*\\d")
private val chileRx = Regex("(^|\\s)(CL|CHI|CHILE)(\\s|$)")

/**
 * Qué tan buena es una señal para ver el partido: la de Chile primero (la de otro país puede tener
 * otro partido o publicidad bloqueada), luego las confirmadas por la página y por calidad: FHD
 * antes que 4K (pesa menos y se corta menos), op2/op3 al final.
 */
internal fun channelScore(h: ProgramHit): Int {
    val b = Variants.base(h.sName)
    var sc = 0
    if (chileRx.containsMatchIn(b)) sc += 100 else if (!otherCountryRx.containsMatchIn(b)) sc += 50
    if (h.program.channelEpgId == com.danilo.fluxiptv.data.Agenda.WEB_EPG) sc += 20
    sc += when (Variants.rank(h.sName)) { 3 -> 8; 4 -> 6; 2 -> 4; else -> 0 }
    if (opRx.containsMatchIn(h.sName)) sc -= 3
    return sc
}

/** La mejor señal del partido (la que abre OK) */
internal fun bestChannel(m: AgendaItem): ProgramHit = m.channels.maxBy { channelScore(it) }
