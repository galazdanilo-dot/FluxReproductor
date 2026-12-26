package com.danilo.fluxiptv.ui.moderna

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.NotificationsNone
import androidx.compose.material.icons.outlined.NotificationsOff
import androidx.compose.material.icons.outlined.Tv
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.outlined.SportsSoccer
import androidx.compose.material.icons.outlined.SwapVert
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.widthIn
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.ChannelLang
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
    // las páginas de los equipos y de la liga se abren encima de la ficha
    var teamPage by remember { mutableStateOf<com.danilo.fluxiptv.data.SportsPages.TeamRef?>(null) }
    var leaguePage by remember { mutableStateOf<LeagueRef?>(null) }
    CloseOnSection(vm, onClose)

    // terminada la búsqueda sin ningún canal: quién lo da, aunque no esté en las listas
    var searched by remember(game?.id) { mutableStateOf(false) }
    var whoHasIt by remember(game?.id) { mutableStateOf<String?>(null) }
    LaunchedEffect(searched, channels.isEmpty()) {
        whoHasIt = if (searched && channels.isEmpty() && game != null)
            runCatching { com.danilo.fluxiptv.data.Broadcasts.textFor(ctx.applicationContext, title, start) }.getOrNull() else null
    }
    // más canales: la guía de todas las listas (la misma búsqueda de las tarjetas)
    LaunchedEffect(game?.id) {
        val g = game ?: return@LaunchedEffect
        if (g.done) return@LaunchedEffect
        // Inicio o Deportes lo buscaron hace poco: se usa eso (en la onn cada búsqueda son segundos)
        val memo = vm.sportsChannels
        if (memo.searchedWithin(g.id, 90_000L)) {
            val all = (channels + memo.get()[g.id].orEmpty()).distinctBy { it.program.playlistId to it.sStreamId }
            if (all.size > channels.size) channels = all
            searched = true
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
        searched = true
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
        Box(Modifier.fillMaxSize().background(Backdrop.BLUE.bottom)) {
            val side = if (com.danilo.fluxiptv.ui.isWide()) 56.dp else 16.dp
            // idioma del relato: se recuerda el último que elegiste; si este partido no lo tiene, salen todos
            var langs by remember(item) { mutableStateOf<Map<Pair<Long, String>, ChannelLang>>(emptyMap()) }
            LaunchedEffect(channels) { langs = vm.channelLangs(channels) }
            fun langOf(h: ProgramHit) = langs[h.program.playlistId to h.sStreamId]
            val want = com.danilo.fluxiptv.ui.MatchLang.current
            val byLang = remember(channels, langs) { channels.mapNotNull { langOf(it) }.groupingBy { it }.eachCount() }
            val lang = want?.takeIf { it in byLang }
            val shown = remember(channels, langs, lang) { if (lang == null) channels else channels.filter { langOf(it) == lang } }
            val rows = remember(shown, langs, active?.id, lists) {
                channelRows(shown, active?.id, lists.orEmpty().withIndex().associate { (i, p) -> p.id to i }) { langOf(it) }
            }
            // el canal del botón grande no cambia solo: si llegan otros mientras lo miras, OK abre el que decía
            var main by remember(item, lang) { mutableStateOf<ProgramHit?>(null) }
            val top = main?.takeIf { m -> shown.any { it.program.playlistId == m.program.playlistId && it.sStreamId == m.sStreamId } }
                ?: rows.firstOrNull()?.second?.firstOrNull()?.firstOrNull()
            LaunchedEffect(top) { main = top }
            LazyColumn(Modifier.fillMaxSize(), state = listState, contentPadding = androidx.compose.foundation.layout.PaddingValues(bottom = 28.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp)) {
                item(key = "head") { Header(vm, title, start, liveGame, detail, side, onTeam = { teamPage = it }, onLeague = { leaguePage = it }) }
                item(key = "actions") {
                    FlowRow(Modifier.fillMaxWidth().padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        // al mismo centro: si no, ↓ desde el botón grande se iba al del lado y no a los canales
                        val mid = Modifier.align(Alignment.CenterVertically)
                        val live = start <= System.currentTimeMillis() && stop > System.currentTimeMillis()
                        if (top != null) {
                            val q = versionLabel(top.sName).takeIf { it != "Ver" && top.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.EVENT_EPG }
                            DetailButton((if (live) "Ver en " else "Ir a ") + channelName(top.sName) + (q?.let { " · $it" } ?: ""), primary = true,
                                modifier = mid.focusRequester(firstFocus)) { play(top) }
                            val best = remember(shown) { bestChannel(AgendaItem(title, start, stop, shown.ifEmpty { channels }, isMatch = true)) }
                            val remTick by Reminders.changes.collectAsState()
                            val hasRem = remember(remTick, best) { Reminders.has(ctx, best.program.playlistId, best.sStreamId, start) }
                            if (!live && game?.done != true) TvButton(onClick = {
                                askNotif()
                                Reminders.toggle(ctx, Reminder(best.program.playlistId, best.sStreamId, best.sCategoryId, start, title, best.sName))
                            }) { IconText(if (hasRem) Icons.Outlined.NotificationsOff else Icons.Outlined.NotificationsNone, if (hasRem) "Quitar aviso" else "Recordarme") }
                            RecordButton(best.program.playlistId, best.sStreamId, best.sName, title, start, stop)
                        } else if (game != null && !game.done) DetailButton("Buscar canal", primary = true,
                            modifier = mid.focusRequester(firstFocus).onFocusChanged { searchFocused = it.hasFocus }) {
                            vm.query.value = com.danilo.fluxiptv.data.SportsBoard.searchTerm(game)
                            vm.section.value = Section.SEARCH
                            onClose()
                        }
                        if (canPick) TvButton(onClick = { picking = true }) { IconText(Icons.Outlined.Tv, "Elegir canal") }
                    }
                }
                item(key = "chans") {
                    Column(Modifier.fillMaxWidth().padding(horizontal = side)) {
                        if (rows.isEmpty()) {
                            Text("No le encontré canal en tus listas", color = ModernColors.TextDim, fontSize = 14.sp, lineHeight = 20.sp)
                            whoHasIt?.let { Text(it, color = ModernColors.Text, fontSize = 15.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 4.dp)) }
                        }
                        else SmallTitle("En tus canales")
                        if (byLang.size > 1) FlowRow(Modifier.padding(top = 4.dp, bottom = 4.dp), horizontalArrangement = Arrangement.spacedBy(10.dp),
                            verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            fun choose(l: ChannelLang?) = com.danilo.fluxiptv.ui.MatchLang.choose(ctx, l)
                            Pill("Todos (${channels.size})", lang == null) { choose(null) }
                            ChannelLang.entries.forEach { l -> byLang[l]?.let { n -> Pill("${l.label} ($n)", lang == l) { choose(l) } } }
                        }
                        rows.forEach { (pid, groups) ->
                            if (rows.size > 1 || pid != active?.id) Text(vm.playlistName(pid), color = Neon.Cyan, fontSize = 13.sp,
                                fontWeight = FontWeight.SemiBold, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp))
                            // con clave: si llegan canales de la guía arriba, el foco se queda en el canal elegido
                            // (sin clave Compose reusa por posición y OK daba otro canal)
                            groups.take(if (rows.size > 1) 12 else 24).forEach { versions ->
                                androidx.compose.runtime.key(pid, versions.first().sStreamId) { ChannelLine(versions, langOf(versions.first())) { play(it) } }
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
                            Row(Modifier.padding(horizontal = side), horizontalArrangement = Arrangement.spacedBy(10.dp)) { tabs.forEach { t -> Pill(t, t == cur) { tab = t } } }
                        }
                        item(key = "tab_$cur") {
                            Box(Modifier.padding(horizontal = side).fillMaxWidth().clip(RoundedCornerShape(16.dp)).background(Neon.Panel)
                                .border(1.dp, Neon.Line, RoundedCornerShape(16.dp)).padding(18.dp)) {
                                when (cur) {
                                    "Resumen" -> SummaryTab(d, game)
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
    teamPage?.let { t -> TeamScreen(vm, t) { teamPage = null } }
    leaguePage?.let { l -> LeagueScreen(vm, l) { leaguePage = null } }
}

@Composable
private fun SmallTitle(t: String) = Text(t.uppercase(), color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold,
    fontSize = 14.sp, letterSpacing = 1.sp, modifier = Modifier.padding(bottom = 4.dp))

/** Un canal: logo, nombre y lo que anuncia su guía; a la derecha, un botón por calidad (la mejor primero) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ChannelLine(versions: List<ProgramHit>, lang: ChannelLang?, play: (ProgramHit) -> Unit) {
    val head = versions.first()
    val wide = com.danilo.fluxiptv.ui.isWide()
    val shape = RoundedCornerShape(14.dp)
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp).background(Neon.Panel, shape).border(1.dp, Neon.Line, shape).padding(horizontal = 14.dp, vertical = 9.dp),
        verticalAlignment = Alignment.CenterVertically) {
        com.danilo.fluxiptv.ui.Logo(head.sLogo, Modifier.size(width = 64.dp, height = 40.dp), fallback = head.sName)
        Spacer(Modifier.width(14.dp))
        Column(Modifier.weight(1f)) {
            Text(channelName(head.sName), color = Color.White, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
            val guide = head.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.WEB_EPG &&
                head.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.EVENT_EPG &&
                head.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.PICK_EPG &&
                head.program.channelEpgId != com.danilo.fluxiptv.data.Agenda.TWIN_EPG
            Text((if (guide) "${hhmm(head.program.start)} · ${head.program.title}" else sourceLabel(head)).let { t -> if (lang == null) t else "${lang.label} · $t" },
                color = ModernColors.TextDim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp, Alignment.End), verticalArrangement = Arrangement.spacedBy(6.dp),
            modifier = Modifier.padding(start = 12.dp).widthIn(max = if (wide) 400.dp else 150.dp)) {
            val labels = remember(versions) { com.danilo.fluxiptv.ui.versionLabels(versions.map { it.sName }) }
            versions.forEachIndexed { i, h ->
                // canal-evento: el nombre trae fecha y partido, no versiones («12 06», «F TBOL»)
                val label = if (h.program.channelEpgId == com.danilo.fluxiptv.data.Agenda.EVENT_EPG) "Ver" else labels[i]
                androidx.compose.runtime.key(h.program.playlistId, h.sStreamId) {
                    val b = RoundedCornerShape(10.dp)
                    FocusBox(onClick = { play(h) }, shape = b) { focused ->
                        Text(label, color = if (focused) Neon.OnCyan else Color.White, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                            modifier = Modifier.background(if (focused) Neon.Cyan else Neon.Soft, b).widthIn(min = 58.dp).padding(horizontal = 14.dp, vertical = 9.dp))
                    }
                }
            }
        }
    }
}

/** Cabecera: los colores de los dos equipos de lado a lado, que se pierden hacia abajo, y los escudos grandes */
@Composable
private fun Header(vm: MainViewModel, title: String, start: Long, game: Leagues.Game?, d: MatchDetail.Detail?, pad: androidx.compose.ui.unit.Dp,
                   onTeam: (com.danilo.fluxiptv.data.SportsPages.TeamRef) -> Unit, onLeague: (LeagueRef) -> Unit) {
    val crests = com.danilo.fluxiptv.data.TeamCrests.index
    val refs = remember(game?.id, crests) { game?.let { g -> com.danilo.fluxiptv.data.SportsPages.refOf(g, true) to com.danilo.fluxiptv.data.SportsPages.refOf(g, false) } }
    val sides = remember(title) { com.danilo.fluxiptv.data.Agenda.matchSides(title) }
    val home = game?.home?.first() ?: sides?.getOrNull(0)?.trim()
    val away = game?.away?.first() ?: sides?.getOrNull(1)?.trim()
    val (hc, ac) = rememberCrests(game, home.orEmpty(), away.orEmpty())
    val tones = remember(game?.id, home, away, hc, ac) { matchTones(game, home ?: title, away.orEmpty(), hc, ac) }
    val night = Backdrop.BLUE.bottom
    Row(Modifier.fillMaxWidth().background(Brush.horizontalGradient(listOf(tones[0], androidx.compose.ui.graphics.lerp(tones[0], night, 0.55f),
        androidx.compose.ui.graphics.lerp(tones[1], night, 0.55f), tones[1])))
        .background(Brush.verticalGradient(0f to Color(0x2205080F), 0.45f to Color(0x4405080F), 1f to night))
        .padding(horizontal = pad).padding(top = 22.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
        if (home == null || away == null) {
            Column(Modifier.weight(1f).padding(vertical = 30.dp)) {
                Text(title, color = Color.White, fontSize = 28.sp, lineHeight = 34.sp, fontWeight = FontWeight.Bold)
                Text("${dayLabel(start)} ${hhmm(start)}", color = Neon.Cyan, fontSize = 16.sp)
            }
            return@Row
        }
        TeamSide(vm, home, game?.homeLogo ?: hc?.logo, d?.home, Modifier.weight(1f), refs?.first, onTeam)
        Column(Modifier.widthIn(min = 120.dp, max = 260.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Leagues.leagueLogo(game?.league)?.let { AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(40.dp)) }
            game?.let { com.danilo.fluxiptv.data.SportsBoard.leagueName(it.league, it.leagueSlug) }?.takeIf { it.isNotBlank() }?.let {
                Text(it, color = Color(0xCCFFFFFF), fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            // ESPN: el marcador del scoreboard (al día); 365: el de la ficha
            val own = game?.id?.startsWith("365:") == true
            val sh = (if (own) d?.scoreHome else null) ?: game?.scoreHome
            val sa = (if (own) d?.scoreAway else null) ?: game?.scoreAway
            if (game != null && game.state != "pre" && sh != null && sa != null) {
                Text("$sh – $sa", color = Color.White, fontSize = 52.sp, lineHeight = 60.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                if (game.live) Row(verticalAlignment = Alignment.CenterVertically) {
                    LivePill()
                    Text((if (own) d?.clock else null) ?: game.detail, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold,
                        maxLines = 1, modifier = Modifier.padding(start = 8.dp))
                } else Text("Final", color = Color(0xCCFFFFFF), fontSize = 15.sp, lineHeight = 19.sp)
            } else {
                Text(hhmm(start), color = Color.White, fontSize = 48.sp, lineHeight = 56.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false)
                Text(dayLabel(start), color = Color(0xCCFFFFFF), fontSize = 15.sp, lineHeight = 19.sp)
            }
            game?.league?.takeIf { com.danilo.fluxiptv.data.SportsPages.hasPage(it) }?.let { k ->
                Spacer(Modifier.height(8.dp))
                Pill("Ver liga", false) { onLeague(LeagueRef(k, com.danilo.fluxiptv.data.SportsBoard.leagueName(k, game.leagueSlug))) }
            }
        }
        TeamSide(vm, away, game?.awayLogo ?: ac?.logo, d?.away, Modifier.weight(1f), refs?.second, onTeam)
    }
}

@Composable
private fun TeamSide(vm: MainViewModel, name: String, logo: String?, side: MatchDetail.Side?, modifier: Modifier,
                     ref: com.danilo.fluxiptv.data.SportsPages.TeamRef?, onTeam: (com.danilo.fluxiptv.data.SportsPages.TeamRef) -> Unit) {
    val follow = rememberFollow(vm, name)
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Crest(logo, name, 96.dp)
        Text(name, color = Color.White, fontSize = 20.sp, lineHeight = 25.sp, fontWeight = FontWeight.Bold, textAlign = TextAlign.Center, maxLines = 2,
            modifier = Modifier.padding(top = 6.dp))
        side?.record?.let { Text(it, color = Color(0xCCFFFFFF), fontSize = 13.sp, lineHeight = 17.sp) }
        if (!side?.form.isNullOrEmpty()) Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.padding(top = 4.dp)) {
            side!!.form.forEach { r ->
                Box(Modifier.size(22.dp).clip(RoundedCornerShape(5.dp)).background(when (r) {
                    'G' -> FluxColors.Good; 'P' -> FluxColors.Live; else -> Color(0xFF5A6270)
                }), contentAlignment = Alignment.Center) { Text("$r", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold) }
            }
        }
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (ref != null) Pill("Ver equipo", false) { onTeam(ref) }
            Pill(if (follow.on) "✓ Siguiendo" else "Seguir", follow.on) { follow.toggle() }
        }
    }
}

/** Un renglón que recibe el foco (sin acción): el control puede bajar por listas más largas que la pantalla */
@Composable
private fun Modifier.focusRow(): Modifier {
    var f by remember { mutableStateOf(false) }
    return this.clip(RoundedCornerShape(6.dp)).background(if (f) Neon.Soft else Color.Transparent)
        .onFocusChanged { f = it.isFocused }.focusable()
}

/** Goles, tarjetas y cambios, minuto a minuto: el local a la izquierda y la visita a la derecha */
@Composable
private fun SummaryTab(d: MatchDetail.Detail, game: Leagues.Game?) {
    Column {
        Row(Modifier.fillMaxWidth().padding(bottom = 6.dp)) {
            Text(game?.home?.first() ?: "Local", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.End, modifier = Modifier.weight(1f))
            Spacer(Modifier.width(84.dp))
            Text(game?.away?.first() ?: "Visita", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
        }
        d.events.forEach { e ->
            Row(Modifier.fillMaxWidth().focusRow().padding(vertical = 5.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterEnd) { if (e.home) EventText(e, end = true) }
                Text(e.minute, color = Neon.Cyan, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, textAlign = TextAlign.Center,
                    maxLines = 1, softWrap = false, modifier = Modifier.width(84.dp))
                Box(Modifier.weight(1f)) { if (!e.home) EventText(e, end = false) }
            }
        }
    }
}

@Composable
private fun EventText(e: MatchDetail.Event, end: Boolean) {
    val goal = MatchDetail.isGoal(e.kind)
    val icon: @Composable () -> Unit = {
        when (e.kind) {
            MatchDetail.EventKind.YELLOW, MatchDetail.EventKind.RED -> Box(Modifier.width(11.dp).height(15.dp).clip(RoundedCornerShape(2.dp))
                .background(if (e.kind == MatchDetail.EventKind.RED) Color(0xFFFF4D4D) else Color(0xFFFFCC33)))
            MatchDetail.EventKind.CHANGE -> androidx.compose.material3.Icon(Icons.Outlined.SwapVert, "Cambio", tint = Neon.IconDim, modifier = Modifier.size(18.dp))
            else -> androidx.compose.material3.Icon(Icons.Outlined.SportsSoccer, "Gol", tint = Color.White, modifier = Modifier.size(18.dp))
        }
    }
    val text: @Composable () -> Unit = {
        Column(horizontalAlignment = if (end) Alignment.End else Alignment.Start) {
            Text(e.player + when (e.kind) { MatchDetail.EventKind.PENALTY -> " (penal)"; MatchDetail.EventKind.OWN_GOAL -> " (autogol)"; else -> "" },
                color = if (e.kind == MatchDetail.EventKind.CHANGE) FluxColors.TextSoft else Color.White, fontSize = 15.sp, lineHeight = 19.sp,
                fontWeight = if (goal) FontWeight.Bold else FontWeight.Normal, maxLines = 1, overflow = TextOverflow.Ellipsis)
            e.other?.let { Text(if (goal) "Pase de $it" else "Sale $it", color = FluxColors.TextDim, fontSize = 12.sp, lineHeight = 15.sp,
                maxLines = 1, overflow = TextOverflow.Ellipsis) }
        }
    }
    val score: @Composable () -> Unit = {
        e.score?.let { Text(it, color = Neon.OnCyan, fontSize = 13.sp, lineHeight = 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
            modifier = Modifier.clip(RoundedCornerShape(6.dp)).background(Neon.Cyan).padding(horizontal = 7.dp, vertical = 1.dp)) }
    }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(9.dp)) {
        if (end) { score(); Box(Modifier.weight(1f, fill = false)) { text() }; icon() } else { icon(); Box(Modifier.weight(1f, fill = false)) { text() }; score() }
    }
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
                    Box(Modifier.weight(1f - share).fillMaxHeight().background(Color(0xB3FFFFFF)))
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
                .background(when { focused -> Neon.Cyan.copy(alpha = 0.28f); r.highlight -> FluxColors.AccentSoft; else -> Color.Transparent })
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
