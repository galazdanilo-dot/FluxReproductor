package com.danilo.fluxiptv.ui.moderna

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.foundation.focusable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.MatchDetail
import com.danilo.fluxiptv.data.MyTeam
import com.danilo.fluxiptv.data.ProgramHit
import com.danilo.fluxiptv.data.Reminder
import com.danilo.fluxiptv.data.Reminders
import com.danilo.fluxiptv.player.PlayerActivity
import com.danilo.fluxiptv.ui.FluxColors
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.RecordButton
import com.danilo.fluxiptv.ui.TvButton
import com.danilo.fluxiptv.ui.Section
import com.danilo.fluxiptv.ui.bestChannel
import com.danilo.fluxiptv.ui.channelName
import com.danilo.fluxiptv.ui.channelRows
import com.danilo.fluxiptv.ui.dayLabel
import com.danilo.fluxiptv.ui.hhmm
import com.danilo.fluxiptv.ui.rememberNotificationPermission
import com.danilo.fluxiptv.ui.sourceLabel
import com.danilo.fluxiptv.ui.versionLabel
import kotlinx.coroutines.launch
import androidx.lifecycle.viewModelScope

/**
 * Ficha del partido de pantalla completa (como la de Lume): cabecera con escudos, récord y racha;
 * "En tus canales" con todos los canales de todas las listas y su programa de la guía; y las pestañas
 * Estadísticas, Alineación y Tabla (solo las que tienen datos). Reemplaza a la ventanita MatchDialog.
 * [item]: lo que se sabe de las listas (canales); [game]: el partido de ESPN/365 (escudos, datos). Uno de
 * los dos puede faltar.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MatchScreen(vm: MainViewModel, item: AgendaItem?, game: Leagues.Game?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val askNotif = rememberNotificationPermission()
    val title = game?.title ?: item?.title.orEmpty()
    val start = game?.start ?: item?.start ?: 0L
    val stop = item?.stop ?: (start + 2 * 3_600_000L)
    var channels by remember(item) { mutableStateOf(item?.channels.orEmpty()) }
    var detail by remember(game?.id) { mutableStateOf<MatchDetail.Detail?>(null) }
    // la pestaña elegida sobrevive a los refrescos en vivo
    var tab by remember { mutableStateOf("") }
    val firstFocus = remember { FocusRequester() }
    // «Buscar» con el foco y llegan canales: el botón desaparece, el foco pasa al mejor canal
    var searchFocused by remember { mutableStateOf(false) }
    LaunchedEffect(channels.isEmpty()) {
        if (channels.isNotEmpty() && searchFocused) { kotlinx.coroutines.delay(100); runCatching { firstFocus.requestFocus() } }
    }
    val active by vm.active.collectAsState()
    val lists by vm.playlists.collectAsState()
    // elegir el canal a mano (Flux lo recuerda)
    var picking by remember { mutableStateOf(false) }
    val canPick = game != null && !game.done

    // más canales: la guía de todas las listas (la misma búsqueda de las tarjetas)
    LaunchedEffect(game?.id) {
        val g = game ?: return@LaunchedEffect
        if (g.done) return@LaunchedEffect
        // Inicio o Deportes lo buscaron hace poco: se usa eso (en la onn cada búsqueda son segundos)
        val memo = vm.sportsChannels
        if (memo.searchedWithin(g.id, 90_000L)) {
            val all = (channels + memo.get()[g.id].orEmpty()).distinctBy { it.program.playlistId to it.sStreamId }
            if (all.size > channels.size) channels = all
            return@LaunchedEffect
        }
        val today0 = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
            set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val d = ((g.start - today0) / 86_400_000L).toInt().coerceAtLeast(0)
        val more = runCatching { vm.gamesChannels(listOf(g), d, guide = true)[g.id] }.getOrNull().orEmpty()
        memo.put(mapOf(g.id to more), mapOf(g.id to g.start))
        val all = (channels + more).distinctBy { it.program.playlistId to it.sStreamId }
        if (all.size > channels.size) channels = all
    }
    // el partido al día: en vivo, el marcador y el minuto del scoreboard de ESPN (el summary viene atrasado:
    // 06/12/2026 decía 5' con el partido en el 25'); los de 365 traen su marcador en la ficha
    var liveGame by remember(game?.id) { mutableStateOf(game) }
    // datos de ESPN/365; en vivo, de nuevo cada minuto
    LaunchedEffect(game?.id) {
        val g = game ?: return@LaunchedEffect
        while (true) {
            MatchDetail.load(g)?.let { new ->
                val d = MatchDetail.keep(detail, new)
                detail = d
                // la pestaña que se ve queda elegida: si después llegan estadísticas, no salta a ellas
                if (tab.isEmpty()) tab = MatchDetail.tabsOf(d).firstOrNull().orEmpty()
            }
            // desde poco antes del pitazo hasta el final (antes: solo si se abría en vivo)
            if (!MatchDetail.keepRefreshing(liveGame ?: g)) break
            kotlinx.coroutines.delay(60_000)
            if (!g.id.startsWith("365:")) runCatching {
                Leagues.allGames(g.start - 3 * 3_600_000L, g.start + 3 * 3_600_000L).firstOrNull { it.id == g.id }
            }.getOrNull()?.let { liveGame = it }
        }
    }
    // al abrir, el foco en el mejor canal (OK de nuevo y se ve)
    val listState = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(Unit) {
        kotlinx.coroutines.delay(150); runCatching { firstFocus.requestFocus() }
        // el foco baja la lista hasta el botón: que la cabecera se siga viendo
        kotlinx.coroutines.delay(100); runCatching { listState.scrollToItem(0) }
    }

    fun play(h: ProgramHit) {
        // en el alcance del ViewModel: al cerrar la ficha se cancelaba antes de abrir el canal en cajas lentas
        vm.viewModelScope.launch {
            val s = vm.repo.library.listByIds(h.program.playlistId, Kind.LIVE, listOf(h.sStreamId)).firstOrNull()
            if (s != null) PlayerActivity.startStream(ctx, s, s.categoryId)
        }
        onClose()
    }

    if (picking && game != null) ChannelPicker(vm, title, onPick = { pid, s ->
        val hit = vm.chooseChannel(game, pid, s)
        channels = listOf(hit) + channels.filter { it.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.PICK_EPG }
    }, onClose = { picking = false })

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(FluxColors.Bg)) {
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 56.dp, vertical = 28.dp),
                verticalArrangement = Arrangement.spacedBy(18.dp)) {
                item(key = "head") { Header(vm, title, start, liveGame, detail) }
                item(key = "chans") {
                    Column(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(FluxColors.Surface).padding(18.dp)) {
                        Text("En tus canales", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(10.dp))
                        val rows = remember(channels, active?.id, lists) {
                            channelRows(channels, active?.id, lists.orEmpty().withIndex().associate { (i, p) -> p.id to i })
                        }
                        if (rows.isEmpty()) {
                            Text("No le encontré canal en tus listas", color = FluxColors.TextDim, fontSize = 14.sp)
                            Spacer(Modifier.height(8.dp))
                            if (game != null && !game.done) TvButton(onClick = {
                                vm.query.value = com.danilo.fluxiptv.data.SportsBoard.searchTerm(game)
                                vm.section.value = Section.SEARCH
                                onClose()
                            }, modifier = Modifier.focusRequester(firstFocus).onFocusChanged { searchFocused = it.isFocused }) { Text("Buscar") }
                            if (canPick) TvButton(onClick = { picking = true }) { IconText(Icons.Outlined.Tv, "Elegir canal") }
                        }
                        var firstSet = false
                        rows.forEach { (pid, groups) ->
                            if (rows.size > 1) Text(vm.playlistName(pid), color = FluxColors.Accent, fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 6.dp, bottom = 4.dp))
                            // con clave: si llegan canales de la guía arriba, el foco se queda en el canal elegido
                            // (sin clave Compose reusa por posición y OK daba otro canal)
                            groups.take(if (rows.size > 1) 12 else 24).forEach { versions ->
                                val head = versions.first()
                                androidx.compose.runtime.key(pid, head.sStreamId) {
                                Column(Modifier.fillMaxWidth().padding(vertical = 6.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Box(Modifier.size(44.dp).clip(RoundedCornerShape(8.dp)).background(FluxColors.GlassHi), contentAlignment = Alignment.Center) {
                                            if (!head.sLogo.isNullOrBlank()) AsyncImage(model = head.sLogo, contentDescription = null, modifier = Modifier.size(38.dp))
                                        }
                                        Spacer(Modifier.width(12.dp))
                                        Column(Modifier.weight(1f)) {
                                            Text(channelName(head.sName), color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                                            val guide = head.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.WEB_EPG &&
                                                head.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.EVENT_EPG &&
                                                head.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.PICK_EPG
                                            Text(if (guide) "${hhmm(head.program.start)} · ${head.program.title}" else sourceLabel(head),
                                                color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                        }
                                    }
                                    // las versiones del canal (la mejor primero) debajo, a lo ancho
                                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp),
                                        modifier = Modifier.padding(start = 56.dp, top = 6.dp)) {
                                        versions.forEach { h ->
                                            val mod = if (!firstSet) { firstSet = true; Modifier.focusRequester(firstFocus) } else Modifier
                                            // canal-evento: el nombre trae fecha y partido, no versiones («12 06», «F TBOL»)
                                            val label = if (h.program.channelEpgId == com.danilo.fluxiptv.data.Agenda.EVENT_EPG) "Ver" else versionLabel(h.sName)
                                            androidx.compose.runtime.key(h.program.playlistId, h.sStreamId) {
                                                TvButton(onClick = { play(h) }, modifier = mod) { Text(label, fontSize = 13.sp) }
                                            }
                                        }
                                    }
                                }
                                }
                            }
                        }
                        if (channels.isNotEmpty()) {
                            val best = remember(channels) { bestChannel(AgendaItem(title, start, stop, channels, isMatch = true)) }
                            val remTick by Reminders.changes.collectAsState()
                            val hasRem = remember(remTick, best) { Reminders.has(ctx, best.program.playlistId, best.sStreamId, start) }
                            val live = start <= System.currentTimeMillis() && stop > System.currentTimeMillis()
                            Spacer(Modifier.height(10.dp))
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                RecordButton(best.program.playlistId, best.sStreamId, best.sName, title, start, stop)
                                if (canPick) TvButton(onClick = { picking = true }) { IconText(Icons.Outlined.Tv, "Elegir canal") }
                                if (!live && game?.done != true) TvButton(onClick = {
                                    askNotif()
                                    Reminders.toggle(ctx, Reminder(best.program.playlistId, best.sStreamId, best.sCategoryId, start, title, best.sName))
                                }) { IconText(if (hasRem) Icons.Outlined.NotificationsOff else Icons.Outlined.NotificationsNone, if (hasRem) "Quitar aviso" else "Recordarme") }
                            }
                        }
                    }
                }
                val d = detail
                if (d != null) {
                    val tabs = MatchDetail.tabsOf(d)
                    if (tabs.isNotEmpty()) {
                        val cur = if (tab in tabs) tab else tabs.first()
                        item(key = "tabs") {
                            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) { tabs.forEach { t -> Pill(t, t == cur) { tab = t } } }
                        }
                        item(key = "tab_$cur") {
                            Box(Modifier.fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(FluxColors.Surface).padding(18.dp)) {
                                when (cur) {
                                    "Estadísticas" -> StatsTab(d.stats)
                                    "Alineación" -> LineupTab(d, game)
                                    else -> TableTab(d)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun Header(vm: MainViewModel, title: String, start: Long, game: Leagues.Game?, d: MatchDetail.Detail?) {
    Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(18.dp)).background(FluxColors.Surface).padding(horizontal = 24.dp, vertical = 20.dp),
        verticalAlignment = Alignment.CenterVertically) {
        if (game == null) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                Text("${dayLabel(start)} ${hhmm(start)}", color = FluxColors.Accent, fontSize = 15.sp)
            }
            return@Row
        }
        TeamSide(vm, game.home.first(), game.homeLogo, d?.home, Modifier.weight(1f))
        Column(Modifier.width(260.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Leagues.leagueLogo(game.league)?.let { AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(40.dp)) }
            com.danilo.fluxiptv.data.SportsBoard.leagueName(game.league, game.leagueSlug).takeIf { it.isNotBlank() }?.let {
                Text(it, color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // ESPN: el marcador del scoreboard (al día); 365: el de la ficha
            val own = game.id.startsWith("365:")
            val sh = (if (own) d?.scoreHome else null) ?: game.scoreHome
            val sa = (if (own) d?.scoreAway else null) ?: game.scoreAway
            if (game.state != "pre" && sh != null && sa != null) {
                Text("$sh - $sa", color = Color.White, fontSize = 40.sp, fontWeight = FontWeight.Bold)
                Text(if (game.live) ((if (own) d?.clock else null) ?: game.detail) else "Final", color = if (game.live) FluxColors.Live else FluxColors.TextDim, fontSize = 14.sp)
            } else {
                Text(hhmm(start), color = Color.White, fontSize = 36.sp, fontWeight = FontWeight.Bold)
                Text(dayLabel(start), color = FluxColors.TextDim, fontSize = 14.sp)
            }
        }
        TeamSide(vm, game.away.first(), game.awayLogo, d?.away, Modifier.weight(1f))
    }
}

@Composable
private fun TeamSide(vm: MainViewModel, name: String, logo: String?, side: MatchDetail.Side?, modifier: Modifier) {
    val settings by vm.settings.collectAsState()
    val following = remember(settings.myTeams, name) { MyTeam.matches("$name vs ·", MyTeam.parse(settings.myTeams)) }
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Box(Modifier.size(84.dp), contentAlignment = Alignment.Center) {
            if (!logo.isNullOrBlank()) AsyncImage(model = logo, contentDescription = null, modifier = Modifier.size(80.dp))
        }
        Text(name, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2)
        side?.record?.let { Text(it, color = FluxColors.TextDim, fontSize = 13.sp) }
        if (!side?.form.isNullOrEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
            side!!.form.forEach { r ->
                Box(Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)).background(when (r) {
                    'G' -> FluxColors.Good; 'P' -> FluxColors.Live; else -> Color(0xFF5A6270)
                }), contentAlignment = Alignment.Center) { Text("$r", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Pill(if (following) "✓ Siguiendo" else "Seguir", following) {
            val list = settings.myTeams.split(',').map { it.trim() }.filter { it.isNotEmpty() }
            val next = if (following) list.filterNot { MyTeam.norm(it) == MyTeam.norm(name) || MyTeam.matches("$name vs ·", MyTeam.parse(it)) } else list + name
            vm.prefs.update { it.copy(myTeams = next.joinToString(", ")) }
        }
    }
}

/** Un renglón que recibe el foco (sin acción): el control puede bajar por listas más largas que la pantalla */
@Composable
private fun Modifier.focusRow(): Modifier {
    var f by remember { mutableStateOf(false) }
    return this.clip(RoundedCornerShape(6.dp)).background(if (f) FluxColors.SurfaceHi else Color.Transparent)
        .onFocusChanged { f = it.isFocused }.focusable()
}

@Composable
private fun StatsTab(stats: List<MatchDetail.Stat>) {
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        stats.forEach { s ->
            Column(Modifier.focusRow().padding(4.dp)) {
                Row(Modifier.fillMaxWidth()) {
                    Text(s.home, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, modifier = Modifier.width(80.dp))
                    Text(s.label, color = FluxColors.TextSoft, fontSize = 14.sp, textAlign = TextAlign.Center, modifier = Modifier.weight(1f))
                    Text(s.away, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.End, modifier = Modifier.width(80.dp))
                }
                Spacer(Modifier.height(4.dp))
                Row(Modifier.fillMaxWidth().height(8.dp).clip(RoundedCornerShape(4.dp)).background(FluxColors.GlassHi)) {
                    val share = s.homeShare.coerceIn(0.02f, 0.98f)
                    Box(Modifier.weight(share).fillMaxHeight().background(FluxColors.Accent))
                    Box(Modifier.width(3.dp).fillMaxHeight())
                    Box(Modifier.weight(1f - share).fillMaxHeight().background(FluxColors.Accent2))
                }
            }
        }
    }
}

@Composable
private fun LineupTab(d: MatchDetail.Detail, game: Leagues.Game?) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        listOf(d.home to (game?.home?.first() ?: "Local"), d.away to (game?.away?.first() ?: "Visita")).forEach { (side, name) ->
            Column(Modifier.weight(1f)) {
                Text(name + (side.formation?.let { " · $it" } ?: ""), color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                listOf('G' to "Arquero", 'D' to "Defensas", 'M' to "Medios", 'F' to "Delanteros").forEach { (line, label) ->
                    val ps = side.lineup.filter { it.line == line }
                    if (ps.isNotEmpty()) {
                        Text(label, color = FluxColors.Accent, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp))
                        ps.forEach { p ->
                            Row(Modifier.fillMaxWidth().focusRow().padding(vertical = 2.dp)) {
                                Text(p.number ?: "", color = FluxColors.TextDim, fontSize = 14.sp, modifier = Modifier.width(30.dp))
                                Text(p.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TableTab(d: MatchDetail.Detail) {
    val maxZone = d.table.mapNotNull { it.zone }.maxOrNull()
    Column {
        d.tableName?.let { Text(it, color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold); Spacer(Modifier.height(8.dp)) }
        @Composable fun cells(pos: String, team: String, vararg nums: String, color: Color, bold: Boolean) {
            Text(pos, color = color, fontSize = 14.sp, modifier = Modifier.width(36.dp))
            Text(team, color = color, fontSize = 14.sp, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(280.dp))
            nums.forEach { Text(it, color = color, fontSize = 14.sp, textAlign = TextAlign.End, modifier = Modifier.width(56.dp)) }
        }
        Row(Modifier.padding(start = 10.dp, bottom = 4.dp)) { cells("#", "Equipo", "PJ", "G", "E", "P", "DG", "Pts", color = FluxColors.TextDim, bold = false) }
        d.table.forEach { r ->
            // cada fila recibe el foco: así el control baja por toda la tabla (si no, quedaba cortada en pantalla)
            var focused by remember { mutableStateOf(false) }
            Row(Modifier.fillMaxWidth().clip(RoundedCornerShape(6.dp))
                .background(when { focused -> FluxColors.SurfaceHi; r.highlight -> FluxColors.AccentSoft; else -> Color.Transparent })
                .onFocusChanged { focused = it.isFocused }.focusable()
                .padding(vertical = 3.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.width(4.dp).height(18.dp).background(when {
                    r.zone == null -> Color.Transparent
                    r.zone == maxZone && maxZone > 1 -> FluxColors.Live
                    r.zone == 1 -> FluxColors.Accent
                    else -> FluxColors.Good
                }))
                Spacer(Modifier.width(6.dp))
                cells("${r.pos}", r.team, "${r.pj}", "${r.g}", "${r.e}", "${r.p}", (if (r.dg > 0) "+" else "") + r.dg, "${r.pts}",
                    color = Color.White, bold = r.highlight)
            }
        }
    }
}
