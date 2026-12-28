package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.danilo.fluxiptv.data.Diagnostics
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.ListHealth
import com.danilo.fluxiptv.data.LiveFormat
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.VideoProbe
import com.danilo.fluxiptv.data.XtreamApi
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.isWide
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/** Lo último medido: al volver a entrar no se prueba todo de nuevo */
private object LastHealth {
    val checks = mutableStateMapOf<Long, ListHealth.Check>()
    var at by mutableStateOf(0L)
    var net by mutableStateOf<Double?>(null)
}

private suspend fun check(vm: MainViewModel, p: Playlist, net: Double?): ListHealth.Check = withContext(Dispatchers.IO) {
    val ctx = vm.getApplication<android.app.Application>()
    val (opened, failed) = ListHealth.week(ctx, p.id)
    val t0 = android.os.SystemClock.elapsedRealtime()
    val account = p.type == PlaylistType.XTREAM || p.type == PlaylistType.STALKER
    val info = if (account) withTimeoutOrNull(15_000) { vm.repo.accountInfo(p) } else null
    val answered = if (account) info != null else !p.url.trim().startsWith("http") ||
        withTimeoutOrNull(20_000) { runCatching { Diagnostics.ping(p.url.trim(), vm.repo.userAgentFor(p, null)) }.isSuccess } == true
    val ms = if (answered) android.os.SystemClock.elapsedRealtime() - t0 else null
    val busy = info != null && info.maxConnections > 0 && info.activeConnections >= info.maxConnections
    suspend fun test(kind: String): ListHealth.Test? {
        val lib = vm.repo.library
        val l = (if (kind == Kind.LIVE) lib.listFavorites(p.id, kind, vm.store.activeProfile).take(1) +
            lib.listByIds(p.id, kind, vm.store.recents(p.id).take(2)) else emptyList()) + lib.listNewest(p.id, kind, 3)
        val some = l.distinctBy { it.streamId }.take(3).ifEmpty { return null }
        for (s in some) {
            val r = try {
                withTimeoutOrNull(16_000) {
                    VideoProbe.open(vm.repo.realUrl(vm.repo.playUrl(p, s, LiveFormat.TS)), vm.repo.userAgentFor(p, s), if (kind == Kind.LIVE) 0 else 3_000)
                }
            } catch (e: CancellationException) { throw e } catch (_: Exception) { null }
            if (r != null) return ListHealth.Test(true, r.startMs, r.mbps,
                if (kind == Kind.MOVIE && r.bytes > 0) ListHealth.need(r.bytes, withTimeoutOrNull(6_000) { vm.repo.vodInfo(p, s) }?.durationMin) else null)
        }
        return ListHealth.Test(false)
    }
    val go = answered && !busy && info?.error == null
    ListHealth.Check(answered, ms, info?.error, info?.expires, busy, if (go) test(Kind.LIVE) else null, if (go) test(Kind.MOVIE) else null, opened, failed, net)
}

/** Cuáles de tus listas responden, cuáles fallan, qué tan rápidas son y cuándo vencen */
@Composable
fun ListHealthScreen(vm: MainViewModel, onClose: () -> Unit) {
    val all by vm.playlists.collectAsState()
    val lists = remember(all) { all.orEmpty().filter { it.type != PlaylistType.MASTER } }
    var round by remember { mutableIntStateOf(0) }
    var testing by remember { mutableStateOf<Long?>(null) }
    var only by remember { mutableStateOf<Playlist?>(null) }
    var noInternet by remember { mutableStateOf(false) }
    val scroll = androidx.compose.foundation.lazy.rememberLazyListState()
    LaunchedEffect(round) {
        val fresh = System.currentTimeMillis() - LastHealth.at < 10 * 60_000L && lists.all { it.id in LastHealth.checks }
        if (round == 0 && fresh) return@LaunchedEffect
        val todo = only?.let { listOf(it) } ?: lists.also { LastHealth.checks.clear() }
        noInternet = false
        // de a una: medirlas juntas repartiría la velocidad de tu internet
        testing = todo.firstOrNull()?.id
        LastHealth.net = runCatching { Diagnostics.measure(Diagnostics.INTERNET_TEST_URL, "Mozilla/5.0", 4) {}.mbps }.getOrNull()
        for (p in todo) { testing = p.id; LastHealth.checks[p.id] = check(vm, p, LastHealth.net) }
        testing = null
        // recién ahora se ordenan: se muestra desde la mejor
        if (only == null) { kotlinx.coroutines.delay(50); scroll.scrollToItem(0) }
        if (only == null) LastHealth.at = System.currentTimeMillis()
        only = null
        if (LastHealth.checks.values.none { it.answered })
            noInternet = runCatching { Diagnostics.ping("https://speed.cloudflare.com/__down?bytes=1000", "Mozilla/5.0") }.isFailure
    }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        val pad = if (isWide()) 44.dp else 16.dp
        val first = remember { FocusRequester() }
        LaunchedEffect(Unit) { repeat(6) { kotlinx.coroutines.delay(100); if (runCatching { first.requestFocus() }.isSuccess) return@LaunchedEffect } }
        val now = System.currentTimeMillis()
        val done = ListHealth.ranked(lists.mapNotNull { p -> LastHealth.checks[p.id]?.let { Triple(p, it, ListHealth.verdict(it, now)) } })
        // mientras se prueban, en el orden de siempre: las tarjetas no saltan de lugar bajo el control
        val shown = if (testing != null || done.size < lists.size) lists.map { p -> done.firstOrNull { it.first.id == p.id } ?: Triple(p, null, null) } else done
        LazyColumn(Modifier.fillMaxSize().background(Backdrop.BLUE.bottom), state = scroll, contentPadding = PaddingValues(start = pad, end = pad, top = 22.dp, bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)) {
            item(key = "t") {
                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        PageTitle("Salud de tus listas")
                        val good = done.count { it.third.level == ListHealth.Level.GOOD }
                        PageNote(when {
                            testing != null && only == null -> "Probando ${lists.indexOfFirst { it.id == testing } + 1} de ${lists.size}. Puede tardar un par de minutos."
                            testing != null -> "Probando de nuevo…"
                            noInternet -> "Ninguna respondió y tampoco hay internet: revisa tu conexión."
                            done.isEmpty() -> "Todavía no tienes listas."
                            good == 0 -> "Ninguna anda del todo bien ahora mismo."
                            else -> "$good de ${lists.size} andan bien. La mejor ahora: ${done[0].first.name.trim()}."
                        })
                        LastHealth.net?.let { PageNote("Tu internet ahora: ${it.toInt()} Mbps" + if (it < 12) ". Está bajo: las películas bajan lento en todas las listas por eso." else "") }
                    }
                    Box(Modifier.focusRequester(first)) { Pill(if (testing != null) "Probando…" else "Probar todas", false) { if (testing == null) { only = null; round++ } } }
                }
            }
            items(shown, key = { it.first.id }) { (p, c, v) ->
                HealthCard(p, c, v, testing == p.id) { if (testing == null) { only = p; round++ } }
            }
            item(key = "n") { PageNote("OK en una lista la prueba de nuevo. Los canales y películas de prueba se abren solo unos segundos.") }
        }
    }
}

@Composable
private fun HealthCard(p: Playlist, c: ListHealth.Check?, v: ListHealth.Verdict?, testing: Boolean, onClick: () -> Unit) {
    val shape = RoundedCornerShape(16.dp)
    val color = when (v?.level) {
        ListHealth.Level.GOOD -> Color(0xFF3DDC84); ListHealth.Level.FAIR -> Color(0xFFFFC24B); ListHealth.Level.BAD -> ModernColors.Live; ListHealth.Level.UNTESTED -> Neon.Cyan; null -> ModernColors.TextDim
    }
    FocusBox(onClick = onClick, shape = shape, modifier = Modifier.fillMaxWidth()) { _ ->
        Row(Modifier.fillMaxWidth().background(Color(0x14FFFFFF), shape).padding(horizontal = 16.dp, vertical = 11.dp), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.size(12.dp).background(if (testing) Color.White else color, CircleShape))
            Column(Modifier.weight(1f).padding(start = 14.dp, end = 12.dp)) {
                Line(p.name.trim(), Color.White, 16, FontWeight.SemiBold)
                Line(if (testing) "Probando…" else v?.title ?: "En espera", if (testing) Color.White else color, 13, FontWeight.Medium)
                v?.notes?.forEach { Line(it, ModernColors.TextDim, 12) }
                v?.advice?.let { Line(it, Color.White, 12) }
            }
            if (c != null && v != null) Column(horizontalAlignment = Alignment.End) {
                v.daysLeft?.let { d ->
                    Line(ListHealth.expiryText(d) + if (d in 0..60) " · " + XtreamApi.expiryText(c.expires) else "", if (d <= 7) Color(0xFFFFC24B) else ModernColors.TextDim, 12, FontWeight.Medium)
                }
                c.ms?.let { Line("Servidor: ${secs(it)}", ModernColors.TextDim, 12) }
                c.live?.takeIf { it.ok }?.let { Line("Canal: parte en ${secs(it.startMs)}", ModernColors.TextDim, 12) }
                c.movie?.takeIf { it.ok }?.let { Line("Película: ${mb(it.mbps)} Mbps" + (it.need?.let { n -> " (pide ${mb(n)})" } ?: ""), ModernColors.TextDim, 12) }
            }
        }
    }
}

@Composable
private fun Line(t: String, c: Color, size: Int, w: FontWeight = FontWeight.Normal) = Text(t, color = c, fontFamily = ModernFonts.Inter, fontWeight = w,
    fontSize = size.sp, lineHeight = (size + 4).sp, maxLines = 2, overflow = TextOverflow.Ellipsis)

private fun mb(v: Double) = if (v >= 10) "${v.toInt()}" else "%.1f".format(java.util.Locale("es", "CL"), v)

private fun secs(ms: Long) = "%.1f s".format(java.util.Locale("es", "CL"), ms / 1000.0)
