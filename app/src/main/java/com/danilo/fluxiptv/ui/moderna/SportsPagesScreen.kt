package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import coil.compose.AsyncImage
import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.MyTeam
import com.danilo.fluxiptv.data.ProgramHit
import com.danilo.fluxiptv.data.SportsBoard
import com.danilo.fluxiptv.data.SportsPages
import com.danilo.fluxiptv.data.TeamCrests
import com.danilo.fluxiptv.ui.FluxColors
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.bestChannel
import com.danilo.fluxiptv.ui.matchChannelName
import com.danilo.fluxiptv.ui.dayLabel
import com.danilo.fluxiptv.ui.hhmm
import com.danilo.fluxiptv.ui.isWide
import com.danilo.fluxiptv.ui.rememberNotificationPermission

/** Una liga para abrir su página: [key] es la de las filas de Deportes («740», «365f:622») */
data class LeagueRef(val key: String, val name: String)

private const val ROWS = 5
private const val DAY = 86_400_000L

// ---------------------------------------------------------------- liga

/** Página de una liga: la tabla a la izquierda; a la derecha los próximos partidos y los últimos resultados, todo junto */
@Composable
fun LeagueScreen(vm: MainViewModel, league: LeagueRef, onClose: () -> Unit) {
    var page by remember(league) { mutableStateOf<SportsPages.LeaguePage?>(null) }
    var failed by remember(league) { mutableStateOf(false) }
    var round by remember(league) { mutableStateOf(0) }
    LaunchedEffect(league, round) {
        failed = false
        while (true) {
            val p = SportsPages.league(league.key, ROWS)
            if (p != null) page = p else if (page == null) failed = true
            // con partidos en juego, el marcador al día
            if (p == null || p.next.none { it.live }) break
            kotlinx.coroutines.delay(60_000)
        }
    }
    val channels = rememberMatchChannels(vm, page?.next)
    var game by remember { mutableStateOf<Leagues.Game?>(null) }
    var team by remember { mutableStateOf<SportsPages.TeamRef?>(null) }
    val settings by vm.settings.collectAsState()
    val favs = remember(settings.myTeams) { MyTeam.parse(settings.myTeams) }
    val first = remember { FocusRequester() }
    PageDialog(vm, onClose) { wide ->
        val p = page
        LaunchedEffect(p != null) { if (p != null) focusSoon(first) }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Leagues.leagueLogo(league.key)?.let { AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(52.dp)); Spacer(Modifier.width(16.dp)) }
            Column {
                PageTitle(league.name)
                val played = p?.tables?.singleOrNull()?.takeIf { it.head.first() == "PJ" }?.rows?.maxOfOrNull { it.cells.first().toIntOrNull() ?: 0 } ?: 0
                PageNote(when {
                    p == null -> if (failed) "" else "Cargando…"
                    played > 0 -> "$played ${if (played == 1) "fecha jugada" else "fechas jugadas"}"
                    p.tables.size > 1 -> "${p.tables.size} grupos"
                    else -> ""
                })
            }
        }
        if (p == null) { if (failed) Retry { round++ }; return@PageDialog }
        val path = when (Leagues.uidToId[league.key]) { "nba" -> "basketball/nba"; "nfl" -> "football/nfl"; else -> "soccer/all" }
        Board(wide, left = { m ->
            Panel("Tabla", m) {
                if (p.tables.isEmpty()) Empty("Esta liga no publica su tabla")
                else TableRows(p.tables, wide, highlight = { MyTeam.matches("${it.team} vs ·", favs) },
                    first = first.takeIf { p.next.isEmpty() }) { r -> r.teamId?.let { team = SportsPages.TeamRef(it, r.team, r.logo, path) } }
            }
        }, top = { m ->
            Panel("Próximos", m) {
                if (p.next.isEmpty()) Empty("Sin partidos programados por ahora")
                p.next.forEachIndexed { i, g ->
                    GameLine(g, if (i == 0) Modifier.focusRequester(first) else Modifier, "${shortName(g.home)} – ${shortName(g.away)}",
                        channelText(g, channels), live = g.live) { game = g }
                }
            }
        }, bottom = { m ->
            Panel("Últimos resultados", m) {
                if (p.last.isEmpty()) Empty("Todavía no hay resultados")
                p.last.forEach { g -> ResultLine(g, null) { game = g } }
            }
        })
    }
    game?.let { g -> MatchScreen(vm, itemOf(g, channels), g) { game = null } }
    team?.let { t -> TeamScreen(vm, t) { team = null } }
}

// ---------------------------------------------------------------- equipo

/** Página de un equipo: sus próximos partidos con canal; a la derecha los últimos resultados y su lugar en la tabla */
@Composable
fun TeamScreen(vm: MainViewModel, ref: SportsPages.TeamRef, onClose: () -> Unit) {
    var page by remember(ref) { mutableStateOf<SportsPages.TeamPage?>(null) }
    var failed by remember(ref) { mutableStateOf(false) }
    var round by remember(ref) { mutableStateOf(0) }
    LaunchedEffect(ref, round) {
        failed = false
        val p = SportsPages.team(ref, ROWS)
        if (p != null) page = p else failed = true
    }
    val channels = rememberMatchChannels(vm, page?.next)
    var game by remember { mutableStateOf<Leagues.Game?>(null) }
    var team by remember { mutableStateOf<SportsPages.TeamRef?>(null) }
    val follow = rememberFollow(vm, ref.name)
    val first = remember { FocusRequester() }
    val next = remember { FocusRequester() }
    PageDialog(vm, onClose) { wide ->
        val p = page
        LaunchedEffect(Unit) { focusSoon(first) }
        val info = when {
            p == null -> if (failed) "" else "Cargando…"
            p.row != null && p.league != null -> "${p.row.pos}° en ${p.league.substringAfter("· ")}" +
                (if (p.table?.head?.last() == "Pts") " · ${p.row.cells.last()} puntos" else " · ${p.row.cells[0]} ganados, ${p.row.cells[1]} perdidos")
            else -> p.league?.substringAfter("· ").orEmpty()
        }
        val button: @Composable () -> Unit = {
            DetailButton(if (follow.on) "✓ Te aviso de sus partidos" else "Avisarme de todos sus partidos", primary = true,
                // el botón está a la derecha: ↓ iría a los resultados, y lo primero son los próximos partidos
                modifier = Modifier.focusRequester(first).focusProperties { if (!p?.next.isNullOrEmpty()) down = next }) { follow.toggle() }
        }
        Row(verticalAlignment = Alignment.CenterVertically) {
            Crest(ref.logo, ref.name, 64.dp)
            Spacer(Modifier.width(16.dp))
            Column(Modifier.weight(1f)) { PageTitle(ref.name); PageNote(info) }
            if (wide) button()
        }
        if (!wide) button()
        if (p == null) { if (failed) Retry { round++ }; return@PageDialog }
        Board(wide, left = { m ->
            Panel("Próximos partidos", m) {
                if (p.next.isEmpty()) Empty("Sin partidos programados por ahora")
                p.next.forEachIndexed { i, g -> NextLine(g, ref, channelText(g, channels), if (i == 0) Modifier.focusRequester(next) else Modifier) { game = g } }
            }
        }, top = { m ->
            Panel("Últimos resultados", m) {
                if (p.last.isEmpty()) Empty("Todavía no hay resultados")
                p.last.forEach { g -> ResultLine(g, ref) { game = g } }
            }
        }, bottom = { m ->
            Panel("Tabla", m) {
                val t = p.table
                val row = p.row
                if (t == null || row == null) Empty("Sin tabla para este equipo")
                else TableRows(listOf(t.copy(rows = SportsPages.around(t.rows, row.teamId.orEmpty(), ROWS))), wide, highlight = { it === row }, first = null) { r ->
                    if (r !== row) r.teamId?.let { team = SportsPages.TeamRef(it, r.team, r.logo, ref.path) }
                }
            }
        })
    }
    game?.let { g -> MatchScreen(vm, itemOf(g, channels), g) { game = null } }
    team?.let { t -> TeamScreen(vm, t) { team = null } }
}

/** Seguir a un equipo: queda en «Mis equipos», que es lo que pone los avisos de cada partido con canal */
internal class Follow(val on: Boolean, val toggle: () -> Unit)

@Composable
internal fun rememberFollow(vm: MainViewModel, name: String): Follow {
    val settings by vm.settings.collectAsState()
    val askNotif = rememberNotificationPermission()
    val on = remember(settings.myTeams, name) { MyTeam.matches("$name vs ·", MyTeam.parse(settings.myTeams)) }
    return Follow(on) {
        if (!on) askNotif()
        val list = settings.myTeams.split(',').map { it.trim() }.filter { it.isNotEmpty() }
        val next = if (on) list.filterNot { MyTeam.norm(it) == MyTeam.norm(name) || MyTeam.matches("$name vs ·", MyTeam.parse(it)) } else list + name
        vm.prefs.update { it.copy(myTeams = next.joinToString(", ")) }
    }
}

// ---------------------------------------------------------------- elegir

/** «Ligas y equipos»: tus equipos y las ligas de Deportes, en tu orden */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SportsPicker(vm: MainViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { TeamCrests.load(ctx) }
    val settings by vm.settings.collectAsState()
    val idx = TeamCrests.index
    val teams = remember(settings.myTeams, idx) {
        if (idx == null) null else settings.myTeams.split(',').map { it.trim() }.filter { it.isNotEmpty() }.mapNotNull { SportsPages.refOf(it) }.distinctBy { it.path + it.id }
    }
    val leagues = remember(SportsPrefs.order) { SportsPrefs.order.filter { SportsPages.hasPage(it) }.map { LeagueRef(it, SportsBoard.leagueName(it, null)) } }
    var league by remember { mutableStateOf<LeagueRef?>(null) }
    var team by remember { mutableStateOf<SportsPages.TeamRef?>(null) }
    val first = remember { FocusRequester() }
    PageDialog(vm, onClose) { wide ->
        LaunchedEffect(teams != null) { if (teams != null) focusSoon(first) }
        PageTitle("Ligas y equipos")
        val w = if (wide) 268.dp else 164.dp
        Column(Modifier.weight(1f).verticalScroll(rememberScrollState())) {
            if (teams == null) return@Column
            PickTitle("Tus equipos")
            if (teams.isEmpty()) Empty("Sigue a un equipo desde la ficha de un partido o en Gestionar y sale aquí")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                teams.forEachIndexed { i, t -> PickCard(t.name, t.logo, w, if (i == 0) Modifier.focusRequester(first) else Modifier) { team = t } }
            }
            PickTitle("Ligas")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                leagues.forEachIndexed { i, l ->
                    PickCard(l.name, Leagues.leagueLogo(l.key), w, if (i == 0 && teams.isEmpty()) Modifier.focusRequester(first) else Modifier) { league = l }
                }
            }
            Spacer(Modifier.height(12.dp))
        }
    }
    league?.let { l -> LeagueScreen(vm, l) { league = null } }
    team?.let { t -> TeamScreen(vm, t) { team = null } }
}

@Composable
private fun PickTitle(t: String) = Text(t, color = Neon.Cyan, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold,
    modifier = Modifier.padding(top = 10.dp, bottom = 8.dp))

@Composable
private fun PickCard(name: String, logo: String?, w: Dp, modifier: Modifier, onClick: () -> Unit) {
    val shape = RoundedCornerShape(14.dp)
    FocusBox(onClick = onClick, shape = shape, modifier = modifier.width(w)) { focused ->
        Row(Modifier.fillMaxWidth().background(if (focused) Neon.Soft else Neon.Panel, shape).border(1.dp, if (focused) Neon.Cyan else Neon.Line, shape)
            .padding(horizontal = 14.dp, vertical = 10.dp), verticalAlignment = Alignment.CenterVertically) {
            Crest(logo, name, 34.dp)
            Spacer(Modifier.width(12.dp))
            Text(name, color = Color.White, fontSize = 15.sp, lineHeight = 19.sp, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

/** Al final de la fila de una liga en Deportes: su tabla y sus partidos */
@Composable
internal fun LeagueCard(onClick: () -> Unit) {
    val shape = RoundedCornerShape(18.dp)
    FocusBox(onClick = onClick, shape = shape) { focused ->
        Column(Modifier.size(width = 150.dp, height = 140.dp).background(if (focused) Neon.Soft else Neon.Panel, shape)
            .border(1.dp, if (focused) Neon.Cyan else Neon.Line, shape).padding(14.dp), verticalArrangement = Arrangement.Center) {
            Text("Ver la liga", color = Neon.Cyan, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.Bold)
            Text("Tabla, próximos partidos y resultados", color = ModernColors.TextDim, fontSize = 13.sp, lineHeight = 17.sp, modifier = Modifier.padding(top = 4.dp))
        }
    }
}

// ---------------------------------------------------------------- piezas

private suspend fun focusSoon(f: FocusRequester) { kotlinx.coroutines.delay(150); runCatching { f.requestFocus() } }

@Composable
private fun PageDialog(vm: MainViewModel, onClose: () -> Unit, content: @Composable androidx.compose.foundation.layout.ColumnScope.(wide: Boolean) -> Unit) {
    CloseOnSection(vm, onClose)
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val wide = isWide()
        Column(Modifier.fillMaxSize().background(Backdrop.BLUE.bottom).then(if (wide) Modifier.padding(horizontal = 44.dp, vertical = 22.dp)
            else Modifier.verticalScrollIf(true).padding(16.dp)), verticalArrangement = Arrangement.spacedBy(14.dp)) { content(wide) }
    }
}

/** «Buscar canal» en una ficha abierta desde aquí cambia de sección: se cierran todas las páginas que la tapan */
@Composable
internal fun CloseOnSection(vm: MainViewModel, onClose: () -> Unit) {
    val sec by vm.section.collectAsState()
    val opened = remember { sec }
    LaunchedEffect(sec) { if (sec != opened) onClose() }
}

@Composable
private fun Modifier.verticalScrollIf(on: Boolean): Modifier = if (on) this.verticalScroll(rememberScrollState()) else this

@Composable
internal fun PageTitle(t: String) = Text(t, color = Color.White, fontFamily = ModernFonts.Inter, fontSize = 26.sp, lineHeight = 32.sp, fontWeight = FontWeight.Bold,
    maxLines = 1, overflow = TextOverflow.Ellipsis)

@Composable
internal fun PageNote(t: String) { if (t.isNotEmpty()) Text(t, color = Color(0xCCFFFFFF), fontSize = 15.sp, lineHeight = 20.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }

@Composable
private fun Retry(onClick: () -> Unit) {
    val f = remember { FocusRequester() }
    LaunchedEffect(Unit) { focusSoon(f) }
    Text("No se pudieron cargar los datos.", color = ModernColors.TextDim, fontSize = 15.sp, lineHeight = 20.sp)
    DetailButton("Reintentar", modifier = Modifier.focusRequester(f), onClick = onClick)
}

/** El tablero: un panel alto a la izquierda y dos a la derecha (en el celular, uno bajo el otro) */
@Composable
private fun androidx.compose.foundation.layout.ColumnScope.Board(wide: Boolean, left: @Composable (Modifier) -> Unit, top: @Composable (Modifier) -> Unit, bottom: @Composable (Modifier) -> Unit) {
    if (!wide) { left(Modifier.fillMaxWidth()); top(Modifier.fillMaxWidth()); bottom(Modifier.fillMaxWidth()); return }
    Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        left(Modifier.weight(1f).fillMaxHeight())
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(14.dp)) {
            top(Modifier.weight(1f).fillMaxWidth()); bottom(Modifier.weight(1f).fillMaxWidth())
        }
    }
}

@Composable
private fun Panel(title: String, modifier: Modifier, content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    Column(modifier.clip(shape).background(Neon.Panel).border(1.dp, Neon.Line, shape).padding(horizontal = 10.dp, vertical = 10.dp)) {
        Text(title, color = Neon.Cyan, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 8.dp, bottom = 4.dp))
        content()
    }
}

@Composable
private fun Empty(t: String) = Text(t, color = ModernColors.TextDim, fontSize = 14.sp, lineHeight = 18.sp, modifier = Modifier.padding(start = 8.dp, top = 4.dp))

/** Las filas se achican hasta que la tabla entera (20 equipos) quepa sin bajar; con más, se baja */
@Composable
private fun TableRows(tables: List<SportsPages.Table>, wide: Boolean, highlight: (SportsPages.TableRow) -> Boolean, first: FocusRequester?, onTeam: (SportsPages.TableRow) -> Unit) {
    BoxWithConstraints {
        val lines = tables.sumOf { it.rows.size + 1 } + (if (tables.size > 1) tables.size else 0)
        val h = if (!wide) 32.dp else (maxHeight / lines).coerceIn(18.dp, 32.dp)
        val size = if (h < 21.dp) 12.sp else 14.sp
        @Composable fun cell(t: String, w: Dp, c: Color, b: Boolean) =
            Text(t, color = c, fontSize = size, lineHeight = size, fontWeight = if (b) FontWeight.Bold else FontWeight.Normal, textAlign = TextAlign.End, maxLines = 1, modifier = Modifier.width(w))
        Column(if (wide) Modifier.fillMaxWidth().verticalScroll(rememberScrollState()) else Modifier.fillMaxWidth()) {
            tables.forEachIndexed { ti, t ->
                if (tables.size > 1) Text(t.name.orEmpty(), color = Color.White, fontSize = size, lineHeight = size, fontWeight = FontWeight.Bold,
                    modifier = Modifier.height(h).padding(start = 8.dp, top = 4.dp))
                Row(Modifier.height(h).fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text("Equipo", color = ModernColors.TextDim, fontSize = size, lineHeight = size, modifier = Modifier.padding(start = 58.dp).weight(1f))
                    t.head.forEach { cell(it, 46.dp, ModernColors.TextDim, false) }
                }
                t.rows.forEachIndexed { i, r ->
                    val own = highlight(r)
                    val shape = RoundedCornerShape(6.dp)
                    FocusBox(onClick = { onTeam(r) }, shape = shape, modifier = if (first != null && ti == 0 && i == 0) Modifier.focusRequester(first) else Modifier) { focused ->
                        Row(Modifier.height(h).fillMaxWidth().background(when { focused -> Neon.Cyan; own -> Neon.Soft; else -> Color.Transparent }, shape).padding(horizontal = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            val c = if (focused) Neon.OnCyan else if (own) Neon.Cyan else Color.White
                            cell("${r.pos}", 22.dp, c, own)
                            Spacer(Modifier.width(10.dp))
                            Crest(r.logo, r.team, (h - 4.dp).coerceAtMost(20.dp))
                            Spacer(Modifier.width(8.dp))
                            Text(r.team, color = c, fontSize = size, lineHeight = size, fontWeight = if (own) FontWeight.Bold else FontWeight.Normal, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                            r.cells.forEachIndexed { k, v -> cell(v, 46.dp, c, own || k == r.cells.lastIndex) }
                        }
                    }
                }
            }
        }
    }
}

private fun whenText(g: Leagues.Game): String = when {
    g.live -> g.detail.ifBlank { "En vivo" }
    g.statusName == "STATUS_TBD" -> dayLabel(g.start)
    else -> "${dayLabel(g.start)} ${hhmm(g.start)}"
}

/** Un renglón con foco: el momento, el texto y lo de la derecha */
@Composable
private fun Line(onClick: () -> Unit, modifier: Modifier = Modifier, h: Dp = 31.dp, content: @Composable androidx.compose.foundation.layout.RowScope.(focused: Boolean) -> Unit) {
    val shape = RoundedCornerShape(8.dp)
    FocusBox(onClick = onClick, shape = shape, modifier = modifier) { focused ->
        Row(Modifier.fillMaxWidth().height(h).background(if (focused) Neon.Cyan else Color.Transparent, shape).padding(horizontal = 8.dp),
            verticalAlignment = Alignment.CenterVertically) { content(focused) }
    }
}

@Composable
private fun androidx.compose.foundation.layout.RowScope.Small(t: String, color: Color, w: Dp? = null, end: Boolean = false, bold: Boolean = false) =
    Text(t, color = color, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
        textAlign = if (end) TextAlign.End else TextAlign.Start, modifier = if (w != null) Modifier.width(w) else Modifier.weight(1f))

@Composable
private fun GameLine(g: Leagues.Game, modifier: Modifier, text: String, channel: String, live: Boolean, onClick: () -> Unit) = Line(onClick, modifier) { f ->
    Small(whenText(g), when { f -> Neon.OnCyan; live -> ModernColors.Live; else -> ModernColors.TextDim }, 126.dp, bold = live)
    Small(if (live && g.scoreHome != null) "${shortName(g.home)} ${g.scoreHome} – ${g.scoreAway} ${shortName(g.away)}" else text, if (f) Neon.OnCyan else Color.White, bold = true)
    Small(channel, if (f) Neon.OnCyan else channelColor(channel), 100.dp, end = true)
}

/** [ref] = null: página de liga (fecha y los dos equipos); si no, también G/E/P del equipo */
@Composable
private fun ResultLine(g: Leagues.Game, ref: SportsPages.TeamRef?, onClick: () -> Unit) = Line(onClick) { f ->
    val fg = if (f) Neon.OnCyan else Color.White
    if (ref != null) {
        val home = SportsPages.isHome(g, ref)
        val own = (if (home) g.scoreHome else g.scoreAway)?.toIntOrNull(); val other = (if (home) g.scoreAway else g.scoreHome)?.toIntOrNull()
        val r = if (own == null || other == null) null else if (own > other) "G" else if (own < other) "P" else "E"
        Box(Modifier.size(20.dp).clip(RoundedCornerShape(5.dp)).background(when (r) { "G" -> FluxColors.Good; "P" -> FluxColors.Live; null -> Color.Transparent; else -> Color(0xFF5A6270) }),
            contentAlignment = Alignment.Center) { Text(r.orEmpty(), color = Color.White, fontSize = 11.sp, lineHeight = 13.sp, fontWeight = FontWeight.Bold) }
        Spacer(Modifier.width(10.dp))
    }
    Small(dayLabel(g.start), if (f) Neon.OnCyan else ModernColors.TextDim, 76.dp)
    Small(shortName(g.home), fg, end = true)
    Text("${g.scoreHome} – ${g.scoreAway}", color = fg, fontSize = 14.sp, lineHeight = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, textAlign = TextAlign.Center, modifier = Modifier.width(66.dp))
    Small(shortName(g.away), fg)
}

@Composable
private fun NextLine(g: Leagues.Game, ref: SportsPages.TeamRef, channel: String, modifier: Modifier, onClick: () -> Unit) = Line(onClick, modifier, h = 62.dp) { f ->
    val home = SportsPages.isHome(g, ref)
    val rival = if (home) g.away else g.home
    val dim = if (f) Neon.OnCyan else ModernColors.TextDim
    Column(Modifier.width(76.dp)) {
        Text(if (g.live) "En vivo" else dayLabel(g.start), color = if (g.live && !f) ModernColors.Live else dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
        if (g.statusName != "STATUS_TBD") Text(hhmm(g.start), color = if (f) Neon.OnCyan else Color.White, fontSize = 17.sp, lineHeight = 21.sp, fontWeight = FontWeight.Bold)
    }
    Crest(if (home) g.awayLogo else g.homeLogo, rival.first(), 34.dp)
    Spacer(Modifier.width(12.dp))
    Column(Modifier.weight(1f)) {
        Text((if (home) "vs " else "en ") + shortName(rival), color = if (f) Neon.OnCyan else Color.White, fontSize = 16.sp, lineHeight = 20.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(SportsBoard.leagueName(g.league, g.leagueSlug).substringAfter("· "), color = dim, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    Text(channel, color = if (f) Neon.OnCyan else channelColor(channel), fontSize = 13.sp, lineHeight = 17.sp, textAlign = TextAlign.End, maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.width(110.dp))
}

// ---------------------------------------------------------------- canales

/** Hasta cuándo las guías y las páginas dicen el canal: más allá no es «sin canal», es que todavía no se sabe */
private const val KNOWN_DAYS = 6

private fun daysAhead(t: Long): Int {
    fun day(ms: Long) = java.util.Calendar.getInstance().apply {
        timeInMillis = ms; set(java.util.Calendar.HOUR_OF_DAY, 12); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    }.timeInMillis
    return Math.round((day(t) - day(System.currentTimeMillis())) / DAY.toDouble()).toInt().coerceAtLeast(0)
}

/** null mientras se buscan */
@Composable
private fun rememberMatchChannels(vm: MainViewModel, games: List<Leagues.Game>?): Map<String, List<ProgramHit>>? {
    var out by remember { mutableStateOf<Map<String, List<ProgramHit>>?>(null) }
    val key = games?.map { it.id }
    LaunchedEffect(key) {
        val near = games?.filter { daysAhead(it.start) <= KNOWN_DAYS } ?: return@LaunchedEffect
        val memo = vm.sportsChannels
        memo.get().takeIf { m -> near.any { it.id in m } }?.let { out = it }
        val todo = near.filter { !memo.searchedWithin(it.id, 90_000L) }
        for ((d, gs) in todo.groupBy { daysAhead(it.start) }) {
            val found = try { vm.gamesChannels(gs, d, guide = true) } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { emptyMap() }
            memo.put(found, gs.associate { it.id to it.start })
        }
        out = memo.get()
    }
    return out
}

private fun channelText(g: Leagues.Game, found: Map<String, List<ProgramHit>>?): String {
    val hits = found?.get(g.id)
    return when {
        !hits.isNullOrEmpty() -> matchChannelName(bestChannel(itemOf(g, found)!!).sName)
        daysAhead(g.start) > KNOWN_DAYS -> TBD
        found == null -> SEARCHING
        else -> NONE
    }
}

private const val TBD = "Por confirmar"
private const val SEARCHING = "Buscando…"
private const val NONE = "Sin canal"
/** Celeste solo si es un canal de verdad */
private fun channelColor(t: String) = if (t == TBD || t == SEARCHING || t == NONE) ModernColors.TextDim else Neon.Cyan

private fun itemOf(g: Leagues.Game, found: Map<String, List<ProgramHit>>?): AgendaItem? =
    found?.get(g.id)?.takeIf { it.isNotEmpty() && !g.done }?.let { AgendaItem(g.title, g.start, g.start + 2 * 3_600_000L, it, isMatch = true) }
