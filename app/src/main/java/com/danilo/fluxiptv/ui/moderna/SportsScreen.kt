package com.danilo.fluxiptv.ui.moderna

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.GridView
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.Reminder
import com.danilo.fluxiptv.data.Reminders
import com.danilo.fluxiptv.data.SportsBoard
import com.danilo.fluxiptv.player.PlayerActivity
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.bestChannel
import com.danilo.fluxiptv.ui.dayLabel
import com.danilo.fluxiptv.ui.navInset
import com.danilo.fluxiptv.ui.rememberNotificationPermission
import kotlinx.coroutines.launch
import kotlinx.coroutines.async

private enum class SportsDay(val label: String) { YESTERDAY("Ayer"), TODAY("Hoy"), UPCOMING("Próximamente") }

private fun dayStart(offset: Int): Long = java.util.Calendar.getInstance().apply {
    set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0)
    set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
    add(java.util.Calendar.DAY_OF_YEAR, offset)
}.timeInMillis

/** Próximamente: fútbol chileno, Champions y tus ligas en tu orden; después lo que tiene canal en tus listas; al final el resto */
private fun upcomingRank(c: SportsBoard.Card, order: List<String>): Int {
    val lg = c.game?.league
    return when { lg != null -> SportsBoard.leagueRank(lg, order); c.item != null -> 30_000; else -> 40_000 }
}

/**
 * Deportes al estilo de Flux 2: Ayer / Hoy / Próximamente, "Tus equipos" arriba y una fila por liga con
 * las tarjetas de partido. Hoy: OK en vivo abre el mejor canal, OK en uno que viene pone el aviso,
 * mantener OK = todos los canales. Próximamente: una fila por día.
 */
@Composable
fun SportsScreen(vm: MainViewModel, kind: com.danilo.fluxiptv.data.SportKind = com.danilo.fluxiptv.data.SportKind.FUTBOL) {
    val futbol = kind == com.danilo.fluxiptv.data.SportKind.FUTBOL
    // solo las tarjetas de esta pestaña (Fútbol, NBA, F1, UFC o Tenis)
    fun mineKind(cards: List<SportsBoard.Card>) = cards.filter { SportsBoard.fitsTab(it, kind) }
    // F1 fuera de temporada: cuándo es la próxima carrera
    val nextRace by androidx.compose.runtime.produceState<String?>(null, kind) {
        if (kind == com.danilo.fluxiptv.data.SportKind.F1) value = com.danilo.fluxiptv.data.Leagues.nextRaceText()
    }
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { SportsPrefs.load(ctx) }
    var day by remember { mutableStateOf(SportsDay.TODAY) }
    var rows by remember { mutableStateOf<List<SportsBoard.Row>?>(null) }
    var detail by remember { mutableStateOf<SportsBoard.Card?>(null) }
    var league by remember { mutableStateOf<LeagueRef?>(null) }
    var picker by remember { mutableStateOf(false) }
    val active by vm.active.collectAsState()
    val sync by vm.sync.collectAsState()
    val webVer by vm.webAgendaVersion.collectAsState()
    val settings by vm.settings.collectAsState()
    val teams = remember(settings.myTeams) { vm.myTeamList() }
    val order = SportsPrefs.order
    val hidden = SportsPrefs.hidden
    // «Mis equipos» es del fútbol: en las otras pestañas se ve todo
    val onlyMine = SportsPrefs.onlyMine && futbol
    val mine: (String) -> Boolean = { vm.isMyTeam(it, teams) }

    val appCtx = androidx.compose.ui.platform.LocalContext.current.applicationContext
    LaunchedEffect(day, active?.id, sync.epgRunning, webVer, order, hidden, onlyMine, teams, kind) {
        rows = null
        var next: List<SportsBoard.Row>? = null
        while (true) {
            val round = System.currentTimeMillis()
            // partidos de la página de ligas que ESPN no trae (Primera B): con su propia fila
            val web = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                runCatching { com.danilo.fluxiptv.data.WebAgenda.all(appCtx) }.getOrDefault(emptyList())
            }
            // los de la página no traen marcador: se lo pone FotMob si ya empezaron
            // y los chilenos de 365 que ESPN no trae (Copa Chile: Colo Colo–O'Higgins el 10/12/2026 no salía)
            suspend fun withWeb(g0: List<Leagues.Game>, from: Long, to: Long): List<Leagues.Game> {
                val g = Leagues.addMissing(g0, Leagues.chileGames(from, to).filter { it.start in from until to })
                return g + com.danilo.fluxiptv.data.FotMobScores.enrich(Leagues.webGames(web, from, to, g))
            }
            // un día de los que vienen, en una fila (null = sin partidos)
            suspend fun nextDay(d: Int, max: Int = 60): SportsBoard.Row? {
                val games = withWeb(Leagues.allGames(dayStart(d), dayStart(d + 1)), dayStart(d), dayStart(d + 1))
                val items = vm.agendaShared(d, 10 * 60_000L)
                val cards = mineKind(SportsBoard.pair(items, games)).filter { c ->
                    val g = c.game
                    mine(c.title) || (!onlyMine && (g == null || (g.league ?: "?") !in hidden))
                }.sortedWith(compareBy({ c -> upcomingRank(c, order) }, { it.start }))
                return if (cards.isEmpty()) null else SportsBoard.Row("d$d", dayLabel(dayStart(d) + 12 * 3_600_000L), null, cards.take(max))
            }
            val base: List<SportsBoard.Row> = when (day) {
                SportsDay.YESTERDAY -> {
                    val games = withWeb(Leagues.allGames(dayStart(-1), dayStart(0)), dayStart(-1), dayStart(0))
                    SportsBoard.rows(mineKind(SportsBoard.pair(emptyList(), games)), order, hidden, mine, onlyMine)
                }
                SportsDay.TODAY -> {
                    val now = System.currentTimeMillis()
                    // hoy: también lo que empezó anoche y sigue en juego
                    val espnToday = Leagues.allGames(dayStart(0), dayStart(1)) +
                        Leagues.allGames(dayStart(-1), dayStart(0)).filter { it.live }
                    val games = withWeb(espnToday, dayStart(0), dayStart(1))
                    val items = vm.agendaShared(0, 2 * 60_000L).filter { it.stop > now }
                    // lo jugado en los últimos 6 días: la guía lo repite y no es en vivo
                    val past = runCatching { Leagues.recentGames(dayStart(-6), now - 2 * 3_600_000L) }.getOrDefault(emptyList())
                    SportsBoard.rows(mineKind(SportsBoard.pair(items, games.distinctBy { it.id }, past)), order, hidden, mine, onlyMine)
                }
                // los 6 días a la vez, y cada día se muestra apenas está (antes uno tras otro: ~50 s)
                SportsDay.UPCOMING -> kotlinx.coroutines.coroutineScope {
                    val t0 = android.os.SystemClock.elapsedRealtime()
                    val jobs = (1..6).map { d ->
                        async { nextDay(d) }
                    }
                    val done = ArrayList<SportsBoard.Row>()
                    val memo0 = vm.sportsChannels.get()
                    for (j in jobs) {
                        j.await()?.let { done += it }
                        if (done.isNotEmpty()) rows = done.map { r -> if (memo0.isEmpty()) r else r.copy(cards = SportsBoard.merge(r.cards, memo0)) }
                    }
                    android.util.Log.i("FluxBuf", "próximamente ($kind): ${android.os.SystemClock.elapsedRealtime() - t0} ms")
                    done
                }
            }
            // hoy con pocos partidos: debajo, los de los próximos días (los de hoy se ven mientras tanto)
            if (day == SportsDay.TODAY && next == null) {
                val room = SportsBoard.roomForNext(base)
                if (room > 0) {
                    if (base.isNotEmpty()) rows = base
                    val more = ArrayList<SportsBoard.Row>()
                    for (d in 1..3) if (more.size < room) nextDay(d, max = 20)?.let { more += it.copy(title = "Próximos · ${it.title}") }
                    next = more
                }
            }
            val built = base + next.orEmpty()
            // lo que ya se había encontrado en las otras listas sale al tiro (antes: «sin canal» al volver)
            val memo = vm.sportsChannels.get()
            rows = if (memo.isEmpty()) built else built.map { r -> r.copy(cards = SportsBoard.merge(r.cards, memo)) }
            // todos los partidos que no terminaron: sus canales en la guía de todas las listas, en canales-evento
            // y en la página (la tarjeta muestra los mismos que la ficha); la pantalla ya se ve mientras tanto
            if (day != SportsDay.YESTERDAY) {
                val t0 = android.os.SystemClock.elapsedRealtime()
                // los que el Inicio o la ficha buscaron hace poco no se repiten
                val open = built.flatMap { it.cards }.mapNotNull { c -> c.game?.takeIf { !it.done } }.distinctBy { it.id }
                    .filter { !vm.sportsChannels.searchedWithin(it.id, 90_000L) }
                val byDay = open.groupBy { g -> ((g.start - dayStart(0)) / 86_400_000L).toInt().coerceAtLeast(0) }
                val found = byDay.flatMap { (d, gs) -> runCatching { vm.gamesChannels(gs, d, guide = true) }.getOrDefault(emptyMap()).entries }
                    .associate { it.key to it.value }
                android.util.Log.i("FluxBuf", "canales de la guía: ${open.size} partidos en ${android.os.SystemClock.elapsedRealtime() - t0} ms")
                vm.sportsChannels.put(found, open.associate { it.id to it.start })
                val known = vm.sportsChannels.get()
                if (known.isNotEmpty()) rows = built.map { r -> r.copy(cards = SportsBoard.merge(r.cards, known)) }
            }
            if (day != SportsDay.TODAY) break
            val anyLive = built.any { r -> r.cards.any { it.game?.live == true } }
            // si ESPN no respondió, lo que se ve puede ser de horas antes: se vuelve a pedir en 2 min
            kotlinx.coroutines.delay(Leagues.refreshDelay(anyLive, Leagues.lastFailAt, round))
        }
    }

    // mosaico: hasta 4 partidos en vivo juntos
    var mosaic by remember { mutableStateOf(false) }
    val picked = remember { mutableStateListOf<String>() }
    val scope = rememberCoroutineScope()
    val askNotif = rememberNotificationPermission()
    val remTick by Reminders.changes.collectAsState()
    val remKeys = remember(remTick) { Reminders.all(ctx).filter { it.lead == Reminders.LEAD_MIN }.map { it.streamId + "|" + it.start }.toSet() }

    fun open(c: SportsBoard.Card) {
        val m = c.item
        val now = System.currentTimeMillis()
        if (mosaic) {
            val live = c.replayOf == null && ((c.game?.live == true) || (m != null && m.start <= now && m.stop > now))
            val best = m?.let { bestChannel(it) }
            when {
                best == null -> Toast.makeText(ctx, "No encontré este partido en tus listas", Toast.LENGTH_SHORT).show()
                c.replayOf != null -> Toast.makeText(ctx, "Es una repetición, no va en vivo", Toast.LENGTH_SHORT).show()
                !live -> Toast.makeText(ctx, "Ese partido todavía no empieza", Toast.LENGTH_SHORT).show()
                best.sStreamId in picked -> picked.remove(best.sStreamId)
                picked.size < 4 -> picked.add(best.sStreamId)
                else -> Toast.makeText(ctx, "Máximo 4 partidos", Toast.LENGTH_SHORT).show()
            }
            return
        }
        // OK: la ficha del partido (también Ayer, terminados y sin canal); la ficha busca más canales en la guía
        detail = c
    }


    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 24.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            SportsDay.values().forEach { d ->
                Pill(d.label, d == day) { day = d; mosaic = false; picked.clear() }
                Spacer(Modifier.width(8.dp))
            }
            Spacer(Modifier.weight(1f))
            if (futbol) { Pill("Ligas y equipos", false) { picker = true }; Spacer(Modifier.width(8.dp)) }
            if (futbol) Pill(if (onlyMine) "Mis equipos ⌄" else "Todos los partidos ⌄", onlyMine) { SportsPrefs.setOnlyMine(ctx, !onlyMine) }
            if (day == SportsDay.TODAY) {
                Spacer(Modifier.width(8.dp))
                Pill(if (mosaic) "Cancelar mosaico" else "Mosaico", mosaic, if (mosaic) Icons.Outlined.Close else Icons.Outlined.GridView) { mosaic = !mosaic; picked.clear() }
                if (mosaic && picked.isNotEmpty()) {
                    Spacer(Modifier.width(8.dp))
                    Pill("▶ Ver ${picked.size} juntos", true) {
                        val pid = active?.id ?: return@Pill
                        ctx.startActivity(android.content.Intent(ctx, com.danilo.fluxiptv.player.MultiViewActivity::class.java).apply {
                            putExtra(PlayerActivity.EXTRA_PLAYLIST, pid)
                            putStringArrayListExtra(com.danilo.fluxiptv.player.MultiViewActivity.EXTRA_STREAM_IDS, ArrayList(picked))
                        })
                        mosaic = false; picked.clear()
                    }
                }
            }
        }
        val list = rows
        when {
            list == null -> Column(Modifier.padding(start = 24.dp, top = 6.dp)) {
                Text("BUSCANDO PARTIDOS…", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter,
                    fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 1.sp)
                repeat(2) {
                    Spacer(Modifier.height(16.dp))
                    SkeletonRow(280.dp, 140.dp, gap = 16.dp, count = 4, shape = RoundedCornerShape(18.dp))
                }
            }
            list.isEmpty() -> Text(
                if (onlyMine) "Tus equipos no juegan estos días. Agrégalos o cámbialos en Gestionar."
                else when (kind) {
                    com.danilo.fluxiptv.data.SportKind.F1 -> "No hay carreras estos días." + (nextRace?.let { " $it" } ?: "")
                    com.danilo.fluxiptv.data.SportKind.NFL -> "No hay partidos de la NFL estos días."
                    com.danilo.fluxiptv.data.SportKind.UFC -> "No hay eventos de UFC estos días."
                    com.danilo.fluxiptv.data.SportKind.TENIS -> "No hay partidos de tenis estos días."
                    else -> "No hay partidos (o no hay internet para consultar el calendario)."
                },
                color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, modifier = Modifier.padding(24.dp),
            )
            else -> LazyColumn(contentPadding = PaddingValues(bottom = navInset() + 24.dp), verticalArrangement = Arrangement.spacedBy(14.dp)) {
                items(list, key = { it.key }) { r ->
                    Column {
                        Row(Modifier.padding(start = 24.dp, bottom = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                            r.logo?.let { AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
                            Text((if (r.key == "mine") "★ " else "") + r.title.uppercase(), color = ModernColors.TextDim, fontFamily = ModernFonts.Inter,
                                fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 1.sp)
                        }
                        LazyRow(contentPadding = PaddingValues(horizontal = 24.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(r.cards, key = { r.key + "|" + it.key }) { c ->
                                val m = c.item
                                val now = System.currentTimeMillis()
                                val live = c.replayOf == null && SportsBoard.liveNow(m, c.game, now)
                                // lo están dando según la guía, confirmado o no: se puede poner en el mosaico
                                val onAir = c.replayOf == null && (c.game?.live ?: (m != null && m.start <= now && m.stop > now))
                                val best = m?.let { bestChannel(it) }
                                val mark = when {
                                    mosaic && best != null && best.sStreamId in picked -> "✓"
                                    mosaic && onAir && m != null -> "+"
                                    !onAir && best != null && "${best.sStreamId}|${m.start}" in remKeys -> "🔔"
                                    else -> null
                                }
                                MatchCard(
                                    title = c.title, start = c.start, live = live, game = c.game, replay = c.replayOf != null,
                                    // terminado: se dice, aunque tenga canal (ya no hay nada que ver en vivo)
                                    channel = when {
                                        c.game?.done == true -> SportsBoard.doneLine(c.game)
                                        // «Jugado sáb 12/12 · ESPN 3»
                                        c.replayOf != null -> listOfNotNull(SportsBoard.playedLine(c.replayOf), best?.let { com.danilo.fluxiptv.ui.cardChannel(it) }).joinToString(" · ")
                                        best != null -> com.danilo.fluxiptv.ui.cardChannel(best)
                                        day == SportsDay.YESTERDAY -> c.game?.detail
                                        else -> "sin canal · OK para buscar"
                                    },
                                    dim = m == null && day != SportsDay.YESTERDAY, mark = mark,
                                    onClick = { open(c) },
                                    // mantener OK: la ficha, también en Mosaico (ahí OK elige)
                                    onLongClick = { detail = c },
                                )
                            }
                            if (com.danilo.fluxiptv.data.SportsPages.hasPage(r.key)) item(key = r.key + "|liga") { LeagueCard { league = LeagueRef(r.key, r.title) } }
                        }
                    }
                }
            }
        }
    }
    detail?.let { c -> MatchScreen(vm, c.item, c.game) { detail = null } }
    league?.let { l -> LeagueScreen(vm, l) { league = null } }
    if (picker) SportsPicker(vm) { picker = false }
}

/** Botón píldora de la barra de Deportes (lleno con el foco; celeste tenue si está elegido) */
@Composable
internal fun Pill(text: String, selected: Boolean, icon: androidx.compose.ui.graphics.vector.ImageVector? = null, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    FocusBox(onClick = onClick, shape = shape, scaleOnFocus = 1.05f) { focused ->
        Box(
            Modifier.clip(shape).background(
                when {
                    focused -> ModernColors.SurfaceFocused
                    selected -> Neon.Soft
                    else -> if (Perf.lite) Color(0xFF26303A) else ModernColors.Surface
                }
            ).padding(horizontal = 18.dp, vertical = 9.dp)
        ) {
            val fg = if (focused) ModernColors.OnFocused else if (selected) Neon.Cyan else Color.White
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (icon != null) { androidx.compose.material3.Icon(icon, null, tint = fg, modifier = Modifier.size(18.dp)); Spacer(Modifier.width(7.dp)) }
                Text(text, color = fg, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            }
        }
    }
}
