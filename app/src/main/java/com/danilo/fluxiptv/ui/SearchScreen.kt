package com.danilo.fluxiptv.ui

import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.layout.Arrangement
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Notifications
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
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
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.ProgramHit
import com.danilo.fluxiptv.data.Reminder
import com.danilo.fluxiptv.data.Reminders
import com.danilo.fluxiptv.player.PlayerActivity
import kotlinx.coroutines.launch

@Composable
fun SearchScreen(vm: MainViewModel) {
    val q by vm.query.collectAsState()
    var tab by remember { mutableStateOf(0) }   // 0 = canales y VOD, 1 = guía
    val ctx = LocalContext.current
    // búsqueda por voz (Google): el texto reconocido va al buscador
    val voice = androidx.activity.compose.rememberLauncherForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { r ->
        r.data?.getStringArrayListExtra(android.speech.RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.let { vm.query.value = it }
    }
    val startVoice: () -> Unit = {
        val i = android.content.Intent(android.speech.RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE_MODEL, android.speech.RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            .putExtra(android.speech.RecognizerIntent.EXTRA_LANGUAGE, "es-CL")
            .putExtra(android.speech.RecognizerIntent.EXTRA_PROMPT, "Di un canal, película, serie o equipo")
        try { voice.launch(i) } catch (_: Exception) {
            android.widget.Toast.makeText(ctx, "Este equipo no tiene reconocimiento de voz", android.widget.Toast.LENGTH_SHORT).show()
        }
    }
    val voiceReq by vm.voiceRequest.collectAsState()
    androidx.compose.runtime.LaunchedEffect(voiceReq) { if (voiceReq > 0) startVoice() }
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    Column(Modifier.fillMaxSize().padding(horizontal = 14.dp, vertical = 6.dp)) {
        OutlinedTextField(
            value = q, onValueChange = { vm.query.value = it }, singleLine = true,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            trailingIcon = {
                TvIconButton(onClick = startVoice) { Icon(Icons.Default.Mic, "Buscar por voz", tint = FluxColors.Accent) }
            },
            placeholder = { Text(if (tab == 0) "Buscar canales, películas o series" else "Buscar en la guía: equipo, programa…") },
            // con el control remoto, ↓ baja a los resultados y ↑ sube a la barra (el campo de texto se
            // quedaba con las flechas: solo movían el cursor y no se podía salir)
            modifier = Modifier.fillMaxWidth().onPreviewKeyEvent { e ->
                val dir = when (e.key) {
                    androidx.compose.ui.input.key.Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
                    androidx.compose.ui.input.key.Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
                    else -> null
                }
                if (dir != null) {
                    if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown) focusManager.moveFocus(dir)
                    true
                } else false
            },
            shape = RoundedCornerShape(18.dp),
            colors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = FluxColors.Accent, unfocusedBorderColor = FluxColors.GlassBorder,
                cursorColor = FluxColors.Accent, focusedContainerColor = FluxColors.Glass, unfocusedContainerColor = FluxColors.Glass,
            ),
        )
        Row(Modifier.padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Chip("Canales y VOD", tab == 0) { tab = 0 }
            Chip("📅 En la guía", tab == 1) { tab = 1 }
        }
        if (tab == 0) LibraryResults(vm, q) else GuideResults(vm, q)
    }
}

@Composable
private fun LibraryResults(vm: MainViewModel, q: String) {
    val all by vm.results.collectAsState()
    // canales: de la lista activa. Películas y series: de TODAS las listas, una fila por título
    val results = remember(all) { all.filter { it.kind == Kind.LIVE } }
    val groups by vm.crossResults.collectAsState()
    val ctx = LocalContext.current
    if (q.length >= 2 && results.isEmpty() && groups.isEmpty()) {
        Text("Sin resultados", color = FluxColors.TextDim, modifier = Modifier.padding(16.dp))
    }
    LazyColumn(
        contentPadding = PaddingValues(top = 10.dp, bottom = navInset()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        items(results, key = { "${it.kind}:${it.streamId}" }) { s ->
            val shape = RoundedCornerShape(18.dp)
            FocusBox(
                onClick = {
                    when (s.kind) {
                        Kind.SERIES -> vm.openSeries(s)
                        Kind.MOVIE -> vm.openMovie(s)
                        else -> PlayerActivity.startStream(ctx, s, s.categoryId)
                    }
                },
                shape = shape,
                modifier = Modifier.fillMaxWidth().glass(shape),
            ) { _ ->
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Logo(s.logo, Modifier.size(width = 64.dp, height = 40.dp), fallback = s.name)
                    Spacer(Modifier.width(12.dp))
                    Text(s.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    // películas y series: la calidad de imagen (la del nombre al tiro; si no, se lee del archivo)
                    if (s.kind == Kind.MOVIE || s.kind == Kind.SERIES) {
                        val quality by androidx.compose.runtime.produceState(knownQuality(s), s.kind, s.streamId) {
                            if (value != null) return@produceState
                            kotlinx.coroutines.delay(400)   // al pasar rápido por la lista no se lee nada
                            value = probeQuality(vm, s)
                        }
                        quality?.let { QualityBadge(it, Modifier.padding(end = 10.dp), fontSize = 12) }
                    }
                    Text(kindLabel(s.kind), color = FluxColors.TextDim, fontSize = 12.sp)
                }
            }
        }
        items(groups, key = { "g:${it.kind}:${it.sources[0].playlistId}:${it.sources[0].streamId}" }) { g ->
            val s = g.sources[0]
            val shape = RoundedCornerShape(18.dp)
            FocusBox(onClick = { vm.picker.value = g }, shape = shape, modifier = Modifier.fillMaxWidth().glass(shape)) { _ ->
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Logo(s.logo, Modifier.size(width = 64.dp, height = 40.dp), fallback = s.name)
                    Spacer(Modifier.width(12.dp))
                    Text(s.name, color = Color.White, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f))
                    knownQuality(s)?.let { QualityBadge(it, Modifier.padding(end = 10.dp), fontSize = 12) }
                    val where = when {
                        g.listCount > 1 -> "en ${g.listCount} listas"
                        g.sources.size > 1 -> "${g.sources.size} versiones"
                        else -> null
                    }
                    where?.let { Text(it, color = FluxColors.Accent, fontSize = 12.sp, modifier = Modifier.padding(end = 10.dp)) }
                    Text(kindLabel(s.kind), color = FluxColors.TextDim, fontSize = 12.sp)
                }
            }
        }
    }
}

@Composable
private fun GuideResults(vm: MainViewModel, q: String) {
    val hits by vm.guideResults.collectAsState()
    val tick by Reminders.changes.collectAsState()
    val active by vm.active.collectAsState()
    val ctx = LocalContext.current
    var detail by remember { mutableStateOf<ProgramHit?>(null) }
    val reminders = remember(tick) { Reminders.all(ctx) }

    LazyColumn(
        contentPadding = PaddingValues(top = 10.dp, bottom = navInset()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (q.trim().length < 2) {
            item(key = "__hint") {
                Text("Escribe el nombre de un equipo, liga o programa para ver en qué canal y a qué hora lo dan.",
                    color = FluxColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(4.dp))
            }
            if (reminders.isNotEmpty()) {
                item(key = "__remtitle") {
                    Text("🔔 Tus recordatorios", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.padding(top = 10.dp, start = 4.dp))
                }
                items(reminders, key = { "rem_" + it.key }) { r ->
                    val shape = RoundedCornerShape(16.dp)
                    Row(
                        Modifier.fillMaxWidth().glass(shape).padding(start = 14.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(r.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                                overflow = TextOverflow.Ellipsis)
                            Text("${dayLabel(r.start)} ${hhmm(r.start)} · ${r.channel}", color = FluxColors.TextDim, fontSize = 12.sp)
                        }
                        TvButton(onClick = { Reminders.remove(ctx, r) }) { Text("Quitar") }
                    }
                }
            }
        } else if (hits.isEmpty()) {
            item(key = "__none") {
                Text("No aparece en la guía de hoy ni mañana", color = FluxColors.TextDim, modifier = Modifier.padding(12.dp))
            }
        }
        items(hits, key = { "h_" + it.program.id }) { h ->
            val p = h.program
            val t = System.currentTimeMillis()
            val live = p.start <= t && p.stop > t
            val hasRem = reminders.any { it.pid == p.playlistId && it.streamId == h.sStreamId && it.start == p.start }
            val shape = RoundedCornerShape(16.dp)
            FocusBox(onClick = { detail = h }, shape = shape, modifier = Modifier.fillMaxWidth().glass(shape)) { _ ->
                Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Logo(h.sLogo, Modifier.size(width = 60.dp, height = 40.dp), fallback = h.sName)
                    Spacer(Modifier.width(12.dp))
                    Column(Modifier.weight(1f)) {
                        Text(p.title, color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 2,
                            overflow = TextOverflow.Ellipsis)
                        Text(
                            "${dayLabel(p.start)} ${hhmm(p.start)} - ${hhmm(p.stop)} · ${h.sName}",
                            color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    when {
                        live -> LiveBadge()
                        hasRem -> Icon(Icons.Default.Notifications, "Con recordatorio", tint = FluxColors.Accent,
                            modifier = Modifier.size(20.dp))
                    }
                }
            }
        }
    }

    detail?.let { h -> ProgramHitDialog(vm, h, active) { detail = null } }
}

@Composable
internal fun ProgramHitDialog(vm: MainViewModel, h: ProgramHit, active: com.danilo.fluxiptv.data.Playlist?, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val askNotif = rememberNotificationPermission()
    val p = h.program
    val t = System.currentTimeMillis()
    val live = p.start <= t && p.stop > t
    val future = p.start > t
    val tick by Reminders.changes.collectAsState()
    val hasRem = remember(tick) { Reminders.has(ctx, p.playlistId, h.sStreamId, p.start) }
    val canReplay = active?.let { vm.repo.resolvePlaylist(it, h.sStreamId) }?.type == com.danilo.fluxiptv.data.PlaylistType.XTREAM && h.sArchiveDays > 0 &&
        p.start < t && p.start > t - h.sArchiveDays * 86_400_000L

    fun withStream(block: (com.danilo.fluxiptv.data.Stream) -> Unit) {
        scope.launch {
            val s = vm.repo.library.listByIds(p.playlistId, Kind.LIVE, listOf(h.sStreamId)).firstOrNull()
            if (s != null) block(s)
        }
    }

    AlertDialog(
        onDismissRequest = onClose,
        containerColor = FluxColors.Surface,
        title = { Text(p.title, fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("${h.sName} · ${dayLabel(p.start)} ${hhmm(p.start)} - ${hhmm(p.stop)}", color = FluxColors.Accent, fontSize = 13.sp)
                if (live) Text(minutesLeft(p.stop), color = FluxColors.TextDim, fontSize = 12.sp)
                if (hasRem) Text("🔔 Te avisaremos ${Reminders.LEAD_MIN} min antes", color = FluxColors.Good, fontSize = 12.sp)
                p.desc?.let { Spacer(Modifier.height(10.dp)); Text(it, color = FluxColors.Text, fontSize = 14.sp) }
            }
        },
        confirmButton = {
            Row {
                RecordButton(p.playlistId, h.sStreamId, h.sName, p.title, p.start, p.stop)
                if (future) TvButton(onClick = {
                    askNotif()
                    Reminders.toggle(ctx, Reminder(p.playlistId, h.sStreamId, h.sCategoryId, p.start, p.title, h.sName))
                }) { Text(if (hasRem) "Quitar aviso" else "🔔 Recordarme") }
                if (canReplay) TvButton(onClick = {
                    val pl = active
                    if (pl != null) withStream { s ->
                        val (url, alt) = vm.repo.catchupUrls(pl, s, p)
                        PlayerActivity.startQueue(ctx, pl.id, listOf("${p.title} · ${s.name}"), listOf(url),
                            listOf("cu:${s.streamId}:${p.start}"), 0, s.logo, listOf(alt))
                    }
                    onClose()
                }) { Text(if (live) "Desde el inicio" else "Ver repetición") }
                TvButton(onClick = {
                    withStream { s -> PlayerActivity.startStream(ctx, s, s.categoryId) }
                    onClose()
                }) { Text(if (live) "Ver en vivo" else "Ir al canal") }
            }
        },
        dismissButton = { TvButton(onClick = onClose) { Text("Cerrar") } },
    )
}
