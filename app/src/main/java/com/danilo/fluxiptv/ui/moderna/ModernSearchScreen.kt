package com.danilo.fluxiptv.ui.moderna

import android.content.Context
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
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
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
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.ProgramHit
import com.danilo.fluxiptv.data.Reminders
import com.danilo.fluxiptv.player.PlayerActivity
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.LiveBadge
import com.danilo.fluxiptv.ui.Logo
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.PosterCard
import com.danilo.fluxiptv.ui.ProgramHitDialog
import com.danilo.fluxiptv.ui.TvIconButton
import com.danilo.fluxiptv.ui.dayLabel
import com.danilo.fluxiptv.ui.hhmm
import com.danilo.fluxiptv.ui.navInset
import com.danilo.fluxiptv.ui.posterW

/** Búsquedas recientes, guardadas en el equipo */
private object RecentSearches {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("search", Context.MODE_PRIVATE)
    fun load(ctx: Context): List<String> = sp(ctx).getString("recent", "")!!.split('\n').filter { it.isNotBlank() }
    fun push(ctx: Context, q: String) = sp(ctx).edit().putString("recent", DetailModel.pushRecent(load(ctx), q).joinToString("\n")).apply()
    fun clear(ctx: Context) = sp(ctx).edit().remove("recent").apply()
}

/** Lo último que abriste: al volver de la ficha o del reproductor, el foco vuelve ahí (y no al campo, que abría el teclado) */
private object SearchMemory { var last: String? = null }

/** Buscar: campo grande y resultados en filas por tipo (canales, películas, series y la guía) */
@Composable
fun ModernSearchScreen(vm: MainViewModel) {
    val q by vm.query.collectAsState()
    val ctx = LocalContext.current
    val focusManager = LocalFocusManager.current
    val field = remember { FocusRequester() }
    // búsqueda por voz (Google): el texto reconocido va al buscador
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r -> r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.query.value = it } }
    val startVoice: () -> Unit = {
        val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "es-CL")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Di un canal, película, serie o equipo")
        // directo al de Google de la TV: con dos servicios instalados Android preguntaba con cuál cada vez (Mi Box, 26/12/2026)
        try {
            try { voice.launch(android.content.Intent(i).setPackage("com.google.android.katniss")) }
            catch (_: android.content.ActivityNotFoundException) { voice.launch(i) }
        } catch (_: Exception) {
            android.widget.Toast.makeText(ctx, "Este equipo no tiene reconocimiento de voz", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val voiceReq by vm.voiceRequest.collectAsState()
    LaunchedEffect(voiceReq) { if (voiceReq > 0) startVoice() }

    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 6.dp)) {
        OutlinedTextField(
            value = q, onValueChange = { vm.query.value = it; SearchMemory.last = null }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null, tint = ModernColors.TextDim) },
            trailingIcon = {
                Row {
                    if (q.isNotEmpty()) TvIconButton(onClick = { vm.query.value = ""; SearchMemory.last = null; runCatching { field.requestFocus() } }) {
                        Icon(Icons.Default.Close, "Borrar", tint = ModernColors.TextDim)
                    }
                    TvIconButton(onClick = startVoice) { Icon(Icons.Default.Mic, "Buscar por voz", tint = ModernColors.Accent) }
                }
            },
            placeholder = { Text("Canales, películas, series, equipos…", fontFamily = ModernFonts.Inter) },
            textStyle = androidx.compose.ui.text.TextStyle(fontFamily = ModernFonts.Inter, fontSize = 18.sp, color = Color.White),
            // con el control, ↓ baja a los resultados y ↑ sube a la barra (si no, las flechas solo movían el cursor)
            modifier = Modifier.fillMaxWidth().widthIn(max = 900.dp).focusRequester(field).onPreviewKeyEvent { e ->
                val dir = when (e.key) { Key.DirectionDown -> FocusDirection.Down; Key.DirectionUp -> FocusDirection.Up; else -> null }
                if (dir != null) { if (e.type == KeyEventType.KeyDown) focusManager.moveFocus(dir); true } else false
            },
            shape = RoundedCornerShape(28.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = ModernColors.Accent, unfocusedBorderColor = Color.Transparent, cursorColor = ModernColors.Accent,
                focusedContainerColor = ModernColors.Surface, unfocusedContainerColor = ModernColors.Surface,
            ),
        )
        if (q.trim().length < 2) EmptyState(vm) { vm.query.value = it } else Results(vm, q)
    }
}

@Composable
private fun EmptyState(vm: MainViewModel, onPick: (String) -> Unit) {
    val ctx = LocalContext.current
    var recents by remember { mutableStateOf(RecentSearches.load(ctx)) }
    val tick by Reminders.changes.collectAsState()
    val reminders = remember(tick) { Reminders.all(ctx) }
    LazyColumn(contentPadding = PaddingValues(top = 8.dp, bottom = navInset())) {
        if (recents.isNotEmpty()) {
            item(key = "h_rec") { RowHeader("Búsquedas recientes") }
            item(key = "rec") {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp), contentPadding = PaddingValues(vertical = 4.dp)) {
                    items(recents) { r -> Pill(r, false) { onPick(r) } }
                    item { Pill("Borrar", false) { RecentSearches.clear(ctx); recents = emptyList() } }
                }
            }
        }
        item(key = "hint") {
            Text("Escribe al menos 2 letras. También busca en la guía: un equipo o un programa te dice en qué canal y a qué hora lo dan.",
                color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp, modifier = Modifier.padding(top = 16.dp, start = 4.dp))
        }
        if (reminders.isNotEmpty()) {
            item(key = "h_rem") { RowHeader("Tus recordatorios") }
            items(reminders, key = { "rem_" + it.key }) { r ->
                SRow(r.title, sub = "${dayLabel(r.start)} ${hhmm(r.start)} · ${r.channel}", value = "Quitar") { Reminders.remove(ctx, r) }
            }
        }
    }
}

@Composable
private fun Results(vm: MainViewModel, q: String) {
    val ctx = LocalContext.current
    val all by vm.results.collectAsState()
    val channels = remember(all) { all.filter { it.kind == Kind.LIVE } }
    val groups by vm.crossResults.collectAsState()
    val movies = remember(groups) { groups.filter { it.kind == Kind.MOVIE } }
    val series = remember(groups) { groups.filter { it.kind == Kind.SERIES } }
    val hits by vm.guideResults.collectAsState()
    val active by vm.active.collectAsState()
    var detail by remember { mutableStateOf<ProgramHit?>(null) }
    val back = remember { FocusRequester() }
    val last = remember { SearchMemory.last }
    fun open(key: String) { RecentSearches.push(ctx, q); SearchMemory.last = key }
    fun mark(key: String) = if (key == last) Modifier.focusRequester(back) else Modifier
    LaunchedEffect(Unit) { if (last != null) { kotlinx.coroutines.delay(250); runCatching { back.requestFocus() } } }
    // las filas parten donde estaba lo último que abriste
    fun <T> startAt(list: List<T>, key: (T) -> String) = list.indexOfFirst { key(it) == last }.coerceAtLeast(0)

    if (channels.isEmpty() && groups.isEmpty() && hits.isEmpty()) {
        val done by vm.crossDone.collectAsState()
        Text(if (done == q.trim()) "Sin resultados para «${q.trim()}»" else "Buscando «${q.trim()}»…", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 15.sp,
            modifier = Modifier.padding(top = 24.dp, start = 4.dp))
        return
    }
    LazyColumn(contentPadding = PaddingValues(top = 4.dp, bottom = navInset())) {
        if (channels.isNotEmpty()) {
            item(key = "h_ch") { RowHeader("Canales", channels.size) }
            item(key = "ch") {
                LazyRow(state = rememberLazyListState(startAt(channels) { "c:" + it.streamId }),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(channels, key = { it.streamId }) { s ->
                        ChannelTile(remember(s.name) { com.danilo.fluxiptv.ui.channelLabel(s.name) }, s.logo, mark("c:" + s.streamId)) { open("c:" + s.streamId); PlayerActivity.startStream(ctx, s, s.categoryId) }
                    }
                }
            }
        }
        listOf("Películas" to movies, "Series" to series).forEach { (title, list) ->
            if (list.isNotEmpty()) {
                item(key = "h_$title") { RowHeader(title, list.size) }
                item(key = "r_$title") {
                    val gk: (com.danilo.fluxiptv.ui.TitleGroup) -> String = { "g:${it.sources[0].playlistId}:${it.sources[0].streamId}" }
                    LazyRow(state = rememberLazyListState(startAt(list, gk)),
                        horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 8.dp)) {
                        items(list, key = { gk(it) }) { g ->
                            PosterCard(g.sources[0], fav = false, progress = null,
                                onOpen = { open(gk(g)); com.danilo.fluxiptv.ui.CrossCatalog.openTitle(vm, g) }, onFav = { vm.toggleFavorite(it) { } },
                                modifier = mark(gk(g)).width(posterW()), label = remember(g) { g.label })
                        }
                    }
                }
            }
        }
        if (hits.isNotEmpty()) {
            item(key = "h_guide") { RowHeader("En la guía", hits.size) }
            item(key = "guide") {
                LazyRow(state = rememberLazyListState(startAt(hits) { "h:" + it.program.id }),
                    horizontalArrangement = Arrangement.spacedBy(12.dp), contentPadding = PaddingValues(vertical = 6.dp)) {
                    items(hits, key = { "h_" + it.program.id }) { h -> GuideTile(h, mark("h:" + h.program.id)) { open("h:" + h.program.id); detail = h } }
                }
            }
        }
    }
    detail?.let { h -> ProgramHitDialog(vm, h, active) { detail = null } }
}

@Composable
private fun RowHeader(t: String, n: Int? = null) = Text(
    t.uppercase() + (n?.let { "  ·  $it" } ?: ""), color = ModernColors.TextDim, fontFamily = ModernFonts.Inter,
    fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 4.dp, top = 18.dp, bottom = 4.dp),
)

private val TileShape = RoundedCornerShape(16.dp)

@Composable
private fun ChannelTile(name: String, logo: String?, modifier: Modifier, onClick: () -> Unit) {
    FocusBox(onClick = onClick, shape = TileShape, scaleOnFocus = 1.06f, modifier = modifier.width(170.dp)) { f ->
        Column(Modifier.fillMaxWidth().clip(TileShape).background(if (f) ModernColors.SurfaceFocused else ModernColors.Surface).padding(10.dp)) {
            Logo(logo, Modifier.fillMaxWidth().height(70.dp), fallback = name)
            Spacer(Modifier.height(8.dp))
            Text(name, color = if (f) ModernColors.OnFocused else Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold,
                fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun GuideTile(h: ProgramHit, modifier: Modifier, onClick: () -> Unit) {
    val p = h.program
    val t = System.currentTimeMillis()
    val live = p.start <= t && p.stop > t
    FocusBox(onClick = onClick, shape = TileShape, scaleOnFocus = 1.04f, modifier = modifier.width(300.dp)) { f ->
        Row(
            Modifier.fillMaxWidth().clip(TileShape).background(if (f) ModernColors.SurfaceFocused else ModernColors.Surface).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Logo(h.sLogo, Modifier.size(width = 56.dp, height = 38.dp), fallback = h.sName)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(p.title, color = if (f) ModernColors.OnFocused else Color.White, fontFamily = ModernFonts.Inter,
                    fontWeight = FontWeight.SemiBold, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Text("${dayLabel(p.start)} ${hhmm(p.start)} · ${h.sName}",
                    color = if (f) ModernColors.OnFocused.copy(alpha = 0.6f) else ModernColors.TextDim, fontFamily = ModernFonts.Inter,
                    fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
            if (live) Box(Modifier.padding(start = 6.dp)) { LiveBadge(compact = true) }
        }
    }
}
