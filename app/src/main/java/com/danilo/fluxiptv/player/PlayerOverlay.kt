package com.danilo.fluxiptv.player

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.List
import androidx.compose.material.icons.filled.AspectRatio
import androidx.compose.material.icons.filled.Cast
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.automirrored.filled.VolumeDown
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.material.icons.filled.KeyboardArrowUp
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.collectAsState
import com.danilo.fluxiptv.ui.categoryEnter
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import com.danilo.fluxiptv.ui.wrapNav
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.ui.FluxColors
import kotlinx.coroutines.delay
import com.danilo.fluxiptv.ui.TvButton
import com.danilo.fluxiptv.ui.TvIconButton
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.Logo
import com.danilo.fluxiptv.ui.ProgressLine
import com.danilo.fluxiptv.ui.hhmm

@Composable
fun PlayerOverlay(a: PlayerActivity) {
    val item = a.items.getOrNull(a.index)
    Box(Modifier.fillMaxSize()) {

        // ---- barra superior táctil (visible junto con los controles del reproductor)
        val topFocus = remember { FocusRequester() }
        LaunchedEffect(a.topBarFocusRequest) { if (a.topBarFocusRequest > 0) { delay(50); runCatching { topFocus.requestFocus() } } }
        AnimatedVisibility((a.controllerVisible || a.topBarActive) && !a.showList, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.TopCenter)) {
            Row(
                Modifier.fillMaxWidth()
                    .background(Brush.verticalGradient(listOf(Color(0xCC000000), Color.Transparent)))
                    .padding(horizontal = 16.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(item?.title ?: "", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
                if (a.techInfo.isNotEmpty()) Text(a.techInfo, color = FluxColors.TextDim, fontSize = 12.sp)
                if (a.sleepEndAt > 0) Text("  🌙 ${a.sleepLeftMin} min", color = FluxColors.Accent, fontSize = 12.sp)
                TvIconButton(onClick = { a.openOptions() }, modifier = Modifier.focusRequester(topFocus)) {
                    Icon(Icons.Default.MoreVert, "Opciones", tint = Color.White)
                }
                TvIconButton(onClick = { a.cycleResize() }) { Icon(Icons.Default.AspectRatio, "Formato", tint = Color.White) }
                TvIconButton(onClick = { a.openCast() }) {
                    Icon(Icons.Default.Cast, "Enviar a la TV", tint = if (a.castTarget != null) FluxColors.Accent else Color.White)
                }
                if (item?.isLive == true) {
                    LiveChip(a)
                    TvIconButton(onClick = { a.openMultiView() }) { Icon(Icons.Default.GridView, "Multi-vista", tint = Color.White) }
                    TvIconButton(onClick = { a.zap(-1) }) { Icon(Icons.Default.KeyboardArrowUp, "Anterior", tint = Color.White) }
                    TvIconButton(onClick = { a.zap(+1) }) { Icon(Icons.Default.KeyboardArrowDown, "Siguiente", tint = Color.White) }
                    TvIconButton(onClick = { a.openList() }) { Icon(Icons.AutoMirrored.Filled.List, "Canales", tint = Color.White) }
                }
            }
        }

        // ---- banner de canal (estilo TiviMate)
        val bannerItem = a.items.getOrNull(if (a.zapPreview >= 0) a.zapPreview else a.index)
        AnimatedVisibility(a.showBanner && bannerItem?.isLive == true && !a.showList && !a.tsBarOpen && !a.quickOpen && !a.optionsOpen, enter = fadeIn(), exit = fadeOut(),
            modifier = Modifier.align(Alignment.BottomCenter)) {
            if (bannerItem != null) ChannelBanner(a, bannerItem)
        }

        // ---- series: saltar intro / siguiente episodio
        if (a.introVisible && a.nextEpSec < 0 && !a.showList) {
            Text(
                "⏭ Saltar intro (OK)", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.align(Alignment.BottomEnd).padding(28.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(12.dp))
                    .clickable { a.skipIntro() }
                    .padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
        if (a.nextEpSec >= 0 && !a.showList) {
            Column(
                Modifier.align(Alignment.BottomEnd).padding(28.dp).widthIn(max = 360.dp)
                    .background(Color(0xE6101420), RoundedCornerShape(16.dp)).padding(16.dp),
            ) {
                Text("Siguiente episodio en ${a.nextEpSec} s", color = FluxColors.Accent, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                Text(a.nextEpisodeTitle ?: "", color = Color.White, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text("▶ Ver ahora (OK)", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(Color.White, RoundedCornerShape(10.dp)).clickable { a.playNextEpisode() }
                            .padding(horizontal = 12.dp, vertical = 8.dp))
                    Text("Cancelar (Atrás)", color = Color.White, fontSize = 13.sp,
                        modifier = Modifier.background(Color(0x33FFFFFF), RoundedCornerShape(10.dp)).clickable { a.cancelNextEpisode() }
                            .padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }

        // ---- aviso de partido
        a.kickoff?.let { r ->
            if (!a.showList) Column(
                Modifier.align(Alignment.TopEnd).padding(28.dp).widthIn(max = 380.dp)
                    .background(Color(0xE6101420), RoundedCornerShape(16.dp)).padding(16.dp),
            ) {
                Text(a.kickoffHeader ?: if (r.lead > 0) "⚽ Empieza en ${r.lead} min" else "⚽ ¡Empieza ahora!",
                    color = FluxColors.Accent, fontSize = if (a.kickoffHeader != null) 18.sp else 13.sp, fontWeight = FontWeight.Bold)
                Text(r.title, color = Color.White, fontSize = 16.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (r.channel.isNotEmpty()) Text(r.channel, color = Color(0xB3FFFFFF), fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (r.streamId.isNotEmpty()) Text(if (a.kickoffHeader != null) "▶ Ir al partido (OK)" else "▶ Ver ahora (OK)", color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.background(Color.White, RoundedCornerShape(10.dp)).clickable { a.watchKickoff() }
                            .padding(horizontal = 12.dp, vertical = 8.dp))
                    Text("Cerrar (Atrás)", color = Color.White, fontSize = 13.sp,
                        modifier = Modifier.background(Color(0x33FFFFFF), RoundedCornerShape(10.dp)).clickable { a.dismissKickoff() }
                            .padding(horizontal = 12.dp, vertical = 8.dp))
                }
            }
        }

        // ---- pausar TV en vivo
        if (a.tsBarOpen) TimeshiftBar(a, Modifier.align(Alignment.BottomCenter))
        if (a.quickOpen) QuickMenu(a, Modifier.align(Alignment.BottomCenter))
        if (a.seekTarget >= 0) VodSeekBar(a, Modifier.align(Alignment.BottomCenter))

        // ---- estadísticas
        if (a.statsOn && a.statsText.isNotEmpty()) {
            Text(
                a.statsText, color = Color.White, fontSize = 12.sp, lineHeight = 16.sp,
                modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
                    .background(Color(0xB3000000), RoundedCornerShape(10.dp)).padding(10.dp),
            )
        }

        // ---- número tecleado
        if (a.numberInput.isNotEmpty()) {
            Text(
                a.numberInput, color = Color.White, fontSize = 48.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.align(Alignment.TopEnd).padding(32.dp)
                    .background(Color(0xAA000000), RoundedCornerShape(12.dp)).padding(horizontal = 20.dp, vertical = 8.dp),
            )
        }

        // ---- estado (reconectando…)
        a.status?.let { msg ->
            Row(
                Modifier.align(Alignment.TopCenter).padding(top = 24.dp)
                    .background(Color(0xCC000000), RoundedCornerShape(20.dp)).padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (msg.startsWith("Reconectando") || msg.startsWith("Probando")) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = FluxColors.Accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                }
                Text(msg, color = Color.White, fontSize = 14.sp)
            }
        }

        // ---- error definitivo
        a.fatalError?.let { err ->
            Column(
                Modifier.align(Alignment.Center).background(Color(0xE6000000), RoundedCornerShape(16.dp)).padding(24.dp)
                    .widthIn(max = 420.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(err, color = Color.White, fontSize = 16.sp)
                Spacer(Modifier.height(16.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    TvButton(onClick = { a.retryNow() }) { Text("Reintentar") }
                    if (item?.isLive == true) TvButton(onClick = { a.zap(+1) }) { Text("Siguiente canal") }
                    if (item?.isLive == true && item.stream != null) TvButton(onClick = { a.hideCurrentChannel() }) { Text("Ocultar canal") }
                }
            }
        }

        // ---- enviando a la TV
        a.castTarget?.let { d ->
            Row(
                Modifier.align(Alignment.BottomCenter).padding(bottom = 28.dp)
                    .background(Color(0xE60E1119), RoundedCornerShape(24.dp)).padding(start = 18.dp, end = 6.dp, top = 6.dp, bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Default.Cast, null, tint = FluxColors.Accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(10.dp))
                Text("En ${d.name}", color = Color.White, fontSize = 14.sp, maxLines = 1)
                Spacer(Modifier.width(6.dp))
                TvIconButton(onClick = { a.toggleCastPause() }) {
                    Icon(if (a.castPaused) Icons.Default.PlayArrow else Icons.Default.Pause, "Pausa", tint = Color.White)
                }
                TvIconButton(onClick = { a.castVolumeStep(-4) }) { Icon(Icons.AutoMirrored.Filled.VolumeDown, "Bajar volumen", tint = Color.White) }
                TvIconButton(onClick = { a.castVolumeStep(+4) }) { Icon(Icons.AutoMirrored.Filled.VolumeUp, "Subir volumen", tint = Color.White) }
                TvButton(onClick = { a.stopCast() }) { Text("Detener") }
            }
        }

        // ---- elegir televisor
        if (a.castOpen) CastPanel(a)

        // ---- menú de opciones
        if (a.optionsOpen) OptionsPanel(a)
        if (a.tracksOpen) TracksPanel(a)
        a.askCodeFor?.let { d -> CodePanel(a, d) }
        if (a.editOpen) EditChannelPanel(a)

        // ---- lista de canales lateral
        AnimatedVisibility(a.showList, enter = slideInHorizontally { -it }, exit = slideOutHorizontally { -it }) {
            ChannelListPanel(a)
        }
        if (a.showList) {
            // tocar fuera cierra el panel
            Box(Modifier.fillMaxSize().padding(start = if (a.listCats.isEmpty()) 400.dp else 620.dp).clickable { a.closeList() })
        }
    }
}

/** "● EN VIVO" en rojo si estamos al día; "−25 s · Ir al vivo" si vamos atrasados (tocar = saltar). */
/** Etiqueta de calidad del cartel: 4K/FHD destacados, el resto discreto */
@Composable
private fun QualityTag(t: String) {
    val strong = t == "4K" || t == "FHD"
    Text(
        t, color = if (strong) FluxColors.Bg else Color.White, fontSize = 12.sp, fontWeight = FontWeight.Bold, maxLines = 1,
        modifier = Modifier
            .background(if (strong) Color.White else Color(0x33FFFFFF), RoundedCornerShape(5.dp))
            .padding(horizontal = 7.dp, vertical = 2.dp),
    )
}

@Composable
private fun LiveChip(a: PlayerActivity) {
    val behind = a.liveLagSec >= a.normalLagSec + 5
    Text(
        if (behind) "−${a.liveLagSec} s, ir al vivo" else "En vivo",
        color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold,
        modifier = Modifier
            .background(if (behind) Color(0xFF3A3F4B) else FluxColors.Live, RoundedCornerShape(6.dp))
            .clickable(enabled = behind) { a.goLive() }
            .padding(horizontal = 8.dp, vertical = 3.dp),
    )
}

@Composable
private fun OptionsPanel(a: PlayerActivity) {
    val focus = remember { FocusRequester() }
    val live = a.items.getOrNull(a.index)?.isLive == true
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color(0xAA000000)).clickable { a.closeOptions() }, contentAlignment = Alignment.Center) {
        // con scroll: en TV el menú es más alto que la pantalla; al bajar con ↓ se desplaza solo
        Column(
            Modifier.widthIn(max = 460.dp).fillMaxWidth(0.92f).fillMaxHeight(0.94f)
                .background(FluxColors.Surface, RoundedCornerShape(20.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text("Opciones", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            // la app cambió sola a otra versión del canal: ofrecer volver a la que estabas viendo
            a.variantFrom?.let { o -> OptionRow("↩  Volver a ${o.name}") { a.closeOptions(); a.backToOriginal() } }
            if (a.items.getOrNull(a.index)?.stream != null)
                OptionRow(if (a.currentIsFav) "★  Quitar de favoritos" else "☆  Agregar a favoritos", Modifier.focusRequester(focus)) {
                    a.toggleFavoriteCurrent(); a.closeOptions()
                }
            OptionRow("📺  Enviar a la TV", if (a.items.getOrNull(a.index)?.stream == null) Modifier.focusRequester(focus) else Modifier) {
                a.closeOptions(); a.openCast()
            }
            val sc by com.danilo.fluxiptv.data.ChannelScanner.state.collectAsState()
            if (live && a.items.count { it.stream != null } > 1) {
                val s = sc
                when {
                    s?.running == true -> OptionRow("⏹  Detener revisión de canales (${s.done} de ${s.total})") { com.danilo.fluxiptv.data.ChannelScanner.cancel() }
                    s != null && s.dead.isNotEmpty() -> OptionRow("🚫  Ocultar los ${s.dead.size} canales caídos") { a.closeOptions(); a.hideDeadChannels() }
                    else -> OptionRow("🔎  Revisar canales caídos de esta categoría") { a.closeOptions(); a.scanCategory() }
                }
            }
            if (live) OptionRow("🔲  Multi-vista") { a.closeOptions(); a.openMultiView() }
            if (live) OptionRow("⏸  Pausar / retroceder el vivo") { a.closeOptions(); a.openTsBar(togglePause = !a.isPausedNow) }
            if (live) a.lastChannelName?.let { n -> OptionRow("↩  Canal anterior: $n") { a.closeOptions(); a.lastChannel() } }
            if (live) OptionRow("⏩  Ir al vivo") { a.closeOptions(); a.goLive() }
            if (live) OptionRow("⏺  Grabar este programa") { a.closeOptions(); a.recordCurrent() }
            a.channelFormat?.let { f ->
                val other = if (f == "HLS") "MPEG-TS" else "HLS"
                OptionRow("🔁  Formato de este canal: $f → cambiar a $other") { a.closeOptions(); a.toggleChannelFormat() }
            }
            OptionRow("🖼  Formato de imagen") { a.cycleResize() }
            OptionRow("🔊  Audio y subtítulos") { a.closeOptions(); a.openTracks() }
            if (a.items.getOrNull(a.index)?.stream != null) OptionRow("✏️  Editar canal (nombre, logo, número)") { a.closeOptions(); a.openEdit() }
            if (live && a.items.getOrNull(a.index)?.stream != null) OptionRow("🚫  Ocultar este canal") { a.closeOptions(); a.hideCurrentChannel() }
            if (!live) OptionRow("⏩  Velocidad: ${a.fmtSpeed(a.speed)}") { a.cycleSpeed() }
            OptionRow(if (a.statsOn) "📶  Ocultar estadísticas" else "📶  Estadísticas de conexión") { a.statsOn = !a.statsOn; a.closeOptions() }
            OptionRow("⚙  Ajustes de la app") { a.closeOptions(); a.openAppSettings() }
            Spacer(Modifier.height(8.dp))
            Text(
                if (a.sleepEndAt > 0) "🌙 Temporizador: se apaga en ${a.sleepLeftMin} min" else "🌙 Temporizador para dormir",
                color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf(0 to "No", 15 to "15", 30 to "30", 60 to "60", 90 to "90").forEach { (m, label) ->
                    val sel = (m == 0 && a.sleepEndAt == 0L)
                    FocusBox(onClick = { a.setSleep(m) }, selected = sel, shape = RoundedCornerShape(12.dp)) { _ ->
                        Text(if (m == 0) label else "$label min", color = Color.White, fontSize = 13.sp,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("En TV: mantén presionado OK para abrir este menú", color = FluxColors.TextDim, fontSize = 11.sp)
        }
    }
}

@Composable
private fun OptionRow(text: String, modifier: Modifier = Modifier, onClick: () -> Unit) {
    FocusBox(onClick = onClick, modifier = modifier.fillMaxWidth().padding(vertical = 2.dp)) { _ ->
        Text(text, color = Color.White, fontSize = 16.sp, modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp))
    }
}

@Composable
private fun CastPanel(a: PlayerActivity) {
    val focus = remember { FocusRequester() }
    Box(Modifier.fillMaxSize().background(Color(0xAA000000)).clickable { a.closeCast() }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 440.dp).fillMaxWidth(0.9f)
                .background(FluxColors.Surface, RoundedCornerShape(20.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {} // no cerrar al tocar dentro
                .padding(20.dp),
        ) {
            Text("Enviar a la TV", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("El celular y la TV deben estar en la misma red Wi-Fi", color = FluxColors.TextDim, fontSize = 12.sp)
            Spacer(Modifier.height(14.dp))
            if (a.castScanning) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = FluxColors.Accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text("Buscando televisores…", color = Color.White, fontSize = 14.sp)
                }
            } else if (a.castDevices.isEmpty()) {
                Text(
                    "No se encontró ninguna TV. Mi Box / Android TV: abre Flux en la TV. LG: revisa que \"LG Connect Apps\" / " +
                        "\"Compartir pantalla y DLNA\" esté activo.",
                    color = FluxColors.TextDim, fontSize = 13.sp,
                )
            }
            a.castDevices.forEachIndexed { i, d ->
                FocusBox(
                    onClick = { a.castTo(d) },
                    modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp)
                        .then(if (i == 0) Modifier.focusRequester(focus) else Modifier),
                ) { _ ->
                    Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Default.Cast, null, tint = FluxColors.Accent)
                        Spacer(Modifier.width(12.dp))
                        Text(d.name, color = Color.White, fontSize = 15.sp)
                    }
                }
            }
            LaunchedEffect(a.castDevices) { if (a.castDevices.isNotEmpty()) runCatching { focus.requestFocus() } }
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton(onClick = { a.scanCast() }, enabled = !a.castScanning) { Text("Buscar de nuevo") }
                if (a.castTarget != null) TvButton(onClick = { a.stopCast(); a.closeCast() }) { Text("Detener en la TV") }
                TvButton(onClick = { a.closeCast() }) { Text("Cerrar") }
            }
        }
    }
}

@Composable
private fun ChannelBanner(a: PlayerActivity, item: PlayItem) {
    val now = a.nowNext.firstOrNull()
    val next = a.nowNext.getOrNull(1)
    val Display = com.danilo.fluxiptv.ui.FluxFonts.Display
    // zócalo de transmisión: bloque con el número en el color del tema + panel sólido con el canal
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF20B0E14))))
            .padding(start = 40.dp, end = 40.dp, top = 56.dp, bottom = 32.dp),
    ) {
        Row(Modifier.fillMaxWidth().height(androidx.compose.foundation.layout.IntrinsicSize.Min)) {
            Box(
                Modifier.width(120.dp).fillMaxHeight()
                    .background(FluxColors.Accent, RoundedCornerShape(topStart = 10.dp, bottomStart = 10.dp)),
                contentAlignment = Alignment.Center,
            ) {
                Text(item.num.toString(), color = FluxColors.Bg, fontSize = 40.sp, fontFamily = Display,
                    fontWeight = FontWeight.Bold, maxLines = 1)
            }
            Row(
                Modifier.weight(1f)
                    .background(FluxColors.Surface, RoundedCornerShape(topEnd = 10.dp, bottomEnd = 10.dp))
                    .padding(horizontal = 24.dp, vertical = 16.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Logo(item.logo, Modifier.size(width = 96.dp, height = 60.dp), fallback = item.title)
                Spacer(Modifier.width(20.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // en vivo: nombre limpio y la bandera del país (la calidad la dan las etiquetas del video)
                        val parts = androidx.compose.runtime.remember(item.title, item.isLive) { if (item.isLive) com.danilo.fluxiptv.ui.channelParts(item.title) else null }
                        Text(parts?.title ?: item.title, color = Color.White, fontSize = 32.sp, fontFamily = Display, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                        parts?.flag?.let { Spacer(Modifier.width(12.dp)); Text(it, fontSize = 24.sp) }
                        Spacer(Modifier.width(14.dp))
                        LiveChip(a)
                        a.qualityTags.forEach { t ->
                            Spacer(Modifier.width(8.dp))
                            QualityTag(t)
                        }
                    }
                    a.variantFrom?.let { o ->
                        Text("Versión alternativa por cortes. Original: ${o.name} (volver desde Opciones)",
                            color = FluxColors.Accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    Spacer(Modifier.height(4.dp))
                    if (now != null) {
                        val t = System.currentTimeMillis()
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(now.title, color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                            Spacer(Modifier.width(14.dp))
                            val left = ((now.stop - t) / 60_000).coerceAtLeast(0)
                            Text("${hhmm(now.start)} a ${hhmm(now.stop)} · " + (if (left >= 60) "quedan ${left / 60} h ${left % 60} min" else "quedan $left min"),
                                color = FluxColors.TextDim, fontSize = 15.sp, maxLines = 1)
                        }
                        Spacer(Modifier.height(6.dp))
                        ProgressLine(((t - now.start).toFloat() / (now.stop - now.start).coerceAtLeast(1)), Modifier.widthIn(max = 520.dp))
                        next?.let {
                            Spacer(Modifier.height(6.dp))
                            Text("Después, ${hhmm(it.start)}  ${it.title}", color = FluxColors.TextDim, fontSize = 15.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    } else {
                        Text("Sin guía de programación", color = FluxColors.TextDim, fontSize = 15.sp)
                    }
                    a.signalLevel?.let { lv ->
                        Spacer(Modifier.height(8.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(10.dp).background(
                                when (lv) { 0 -> Color(0xFF3DDC84); 1 -> Color(0xFFF5C044); else -> Color(0xFFFF5A5A) },
                                RoundedCornerShape(50),
                            ))
                            Spacer(Modifier.width(8.dp))
                            Text(a.signalText, color = FluxColors.TextDim, fontSize = 13.sp, maxLines = 1)
                        }
                    }
                }
                // reloj: la hora local, grande, siempre a la vista en el cartel
                val clock by androidx.compose.runtime.produceState(System.currentTimeMillis()) {
                    while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) }
                }
                Spacer(Modifier.width(20.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(hhmm(clock), color = Color.White, fontSize = 34.sp, fontFamily = Display, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(
                        java.text.SimpleDateFormat("EEE d MMM", java.util.Locale("es")).format(java.util.Date(clock))
                            .replaceFirstChar { it.uppercase() },
                        color = FluxColors.TextDim, fontSize = 13.sp, maxLines = 1,
                    )
                    // todo lo demás (favorito, multivista, grabar, audio, formato…) está en este menú
                    Spacer(Modifier.height(10.dp))
                    Text("☰  Opciones (OK)", color = FluxColors.Bg, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1,
                        modifier = Modifier.background(Color.White, RoundedCornerShape(8.dp))
                            .clickable { a.showBanner = false; a.openOptions() }
                            .padding(horizontal = 12.dp, vertical = 6.dp))
                }
                a.lastChannelName?.let {
                    Spacer(Modifier.width(16.dp))
                    Text("Flecha derecha: volver a\n$it", color = FluxColors.TextDim, fontSize = 13.sp, maxLines = 2,
                        overflow = TextOverflow.Ellipsis, textAlign = androidx.compose.ui.text.style.TextAlign.End,
                        modifier = Modifier.widthIn(max = 230.dp))
                }
            }
        }
    }
}

/** Barra de pausa / retroceso del vivo. */
@Composable
private fun TimeshiftBar(a: PlayerActivity, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { focus.requestFocus() } }
    Column(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xF0000000))))
            .padding(horizontal = 32.dp, vertical = 22.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(a.items.getOrNull(a.index)?.title ?: "", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
        Spacer(Modifier.height(4.dp))
        Text(
            a.tsInfo.ifEmpty { if (a.isPausedNow) "⏸ En pausa" else "● En vivo" },
            color = if (a.liveLagSec >= 5 || a.tsPaused) FluxColors.Accent else FluxColors.Live, fontSize = 14.sp,
        )
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
            TvButton(onClick = { a.tsSeek(-300_000L) }) { Text("−5 min") }
            TvButton(onClick = { a.tsSeek(-30_000L) }) { Text("⏪ 30 s") }
            TvButton(onClick = { a.tsTogglePause() }, modifier = Modifier.focusRequester(focus)) {
                Text(if (a.isPausedNow) "▶ Seguir" else "⏸ Pausa")
            }
            TvButton(onClick = { a.tsSeek(30_000L) }) { Text("30 s ⏩") }
            TvButton(onClick = { a.goLive(); a.closeTsBar() }) { Text("● En vivo") }
        }
        Spacer(Modifier.height(8.dp))
        Text("Atrás: ocultar esta barra (sigue en pausa o en diferido)", color = FluxColors.TextDim, fontSize = 11.sp)
    }
}

@Composable
private fun ChannelListPanel(a: PlayerActivity) {
    // lista "clásica" (episodios / cola sin categorías)
    if (a.listCats.isEmpty()) { SimpleChannelList(a); return }
    val playingId = a.items.getOrNull(a.index)?.stream?.streamId
    val scanAll by com.danilo.fluxiptv.data.ChannelScanner.state.collectAsState()
    val scan = scanAll?.takeIf { it.pid == a.playlist.id && it.catId == a.listCat }
    val failTick by a.app.userStore.changes.collectAsState()
    val fails = remember(failTick) { a.app.userStore.failureTimes(a.playlist.id) }
    val catState = rememberLazyListState(initialFirstVisibleItemIndex = (a.listCats.indexOfFirst { it.categoryId == a.listCat } - 3).coerceAtLeast(0))
    val chState = rememberLazyListState(initialFirstVisibleItemIndex = (a.listStreams.indexOfFirst { it.streamId == playingId } - 4).coerceAtLeast(0))
    val focus = remember { FocusRequester() }
    val catWrap = com.danilo.fluxiptv.ui.rememberWrapNav(catState)
    val chWrap = com.danilo.fluxiptv.ui.rememberWrapNav(chState)
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    // al cambiar de categoría, volver arriba de la lista
    LaunchedEffect(a.listCat) { if (a.listStreams.none { it.streamId == playingId }) chState.scrollToItem(0) }
    Row(
        Modifier.fillMaxHeight().width(620.dp)
            .background(Brush.horizontalGradient(listOf(Color(0xFA080A12), Color(0xF00D1020))), RoundedCornerShape(topEnd = 24.dp, bottomEnd = 24.dp))
            .padding(vertical = 14.dp),
    ) {
        // categorías (← desde los canales)
        Column(Modifier.width(210.dp).fillMaxHeight()) {
            Text("Categorías", color = FluxColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp))
            val selReq = remember { FocusRequester() }
            LazyColumn(state = catState, modifier = Modifier.categoryEnter(catState, "c_", a.listCat, selReq).fillMaxSize()) {
                itemsIndexed(a.listCats, key = { _, c -> "c_" + c.categoryId }) { ci, c ->
                    FocusBox(
                        onClick = { a.browseListCategory(c.categoryId, immediate = true) },
                        onFocus = { a.browseListCategory(c.categoryId) },
                        selected = c.categoryId == a.listCat,
                        modifier = Modifier.wrapNav(catWrap, ci, a.listCats.size)
                            .then(if (c.categoryId == a.listCat) Modifier.focusRequester(selReq) else Modifier)
                            .fillMaxWidth().padding(horizontal = 6.dp, vertical = 1.dp),
                    ) { f ->
                        if (c.categoryId == a.listCat && !f) Box(
                            Modifier.align(Alignment.CenterStart).width(3.dp).height(20.dp).background(FluxColors.Accent, RoundedCornerShape(2.dp))
                        )
                        Text(com.danilo.fluxiptv.ui.cleanCategoryName(c.name), color = if (f || c.categoryId == a.listCat) Color.White else FluxColors.TextDim, fontSize = 15.sp,
                            fontWeight = if (c.categoryId == a.listCat) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(horizontal = 14.dp, vertical = 9.dp))
                    }
                }
            }
        }
        // canales de la categoría elegida
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text(a.listCats.firstOrNull { it.categoryId == a.listCat }?.name?.let { com.danilo.fluxiptv.ui.cleanCategoryName(it) } ?: "Canales",
                color = Color.White, fontSize = 22.sp, fontFamily = com.danilo.fluxiptv.ui.FluxFonts.Display,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp))
            Text(
                if (scan != null) "${a.listStreams.size} canales · " + when {
                    scan.paused -> "revisión en pausa (${scan.done} de ${scan.total})"
                    scan.running -> "revisando ${scan.done} de ${scan.total}" + if (scan.dead.isNotEmpty()) ", ${scan.dead.size} caídos" else ""
                    scan.dead.isEmpty() -> "revisados: todos funcionan 👍"
                    else -> "${scan.dead.size} caídos (Opciones → ocultarlos)"
                } else "${a.listStreams.size} canales. Flecha izquierda: categorías. Atrás: cerrar",
                color = if (scan?.running == true) FluxColors.Accent else FluxColors.TextDim, fontSize = 13.sp,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp))
            if (a.listStreams.isEmpty()) Text("No hay canales aquí", color = FluxColors.TextDim, fontSize = 13.sp,
                modifier = Modifier.padding(14.dp))
            LazyColumn(state = chState, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(a.listStreams, key = { i, s -> s.streamId + "#" + i }) { i, s ->
                    val prog = s.epgId?.let { id -> a.nowPlayingMap[id] }
                    val isPlaying = s.streamId == playingId
                    FocusBox(
                        onClick = { a.playFromList(s) },
                        modifier = Modifier.wrapNav(chWrap, i, a.listStreams.size).fillMaxWidth().padding(horizontal = 6.dp, vertical = 2.dp)
                            .then(if (isPlaying || (playingId == null && i == 0)) Modifier.focusRequester(focus) else Modifier),
                        selected = isPlaying,
                    ) { _ ->
                        Row(Modifier.padding(horizontal = 10.dp, vertical = 7.dp), verticalAlignment = Alignment.CenterVertically) {
                            Text(s.num.toString(), color = if (isPlaying) FluxColors.Accent else FluxColors.TextDim, fontSize = 12.sp,
                                fontWeight = FontWeight.Bold, modifier = Modifier.width(40.dp))
                            Logo(s.logo, Modifier.size(width = 52.dp, height = 34.dp), fallback = s.name)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(s.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (isPlaying) FontWeight.Bold else FontWeight.Normal, modifier = Modifier.weight(1f, fill = false))
                                    if (isPlaying) {
                                        Spacer(Modifier.width(8.dp))
                                        Text("● VIENDO", color = FluxColors.Live, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                                    }
                                    fails[s.streamId]?.let { t ->
                                        Spacer(Modifier.width(8.dp))
                                        val recent = t > 0 && System.currentTimeMillis() - t < 20 * 3_600_000L
                                        Text(if (recent) "⚠ caído ${com.danilo.fluxiptv.ui.hhmm(t)}" else "⚠ falló", color = Color(0xFFFF8A65),
                                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }
                                if (prog != null) {
                                    Text(prog.title, color = FluxColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(4.dp))
                                    val t = System.currentTimeMillis()
                                    ProgressLine((t - prog.start).toFloat() / (prog.stop - prog.start).coerceAtLeast(1))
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
private fun SimpleChannelList(a: PlayerActivity) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (a.index - 4).coerceAtLeast(0))
    val focus = remember { FocusRequester() }
    val wrap = com.danilo.fluxiptv.ui.rememberWrapNav(state)
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        Modifier.fillMaxHeight().width(400.dp).background(Color(0xF00B0D12)).padding(vertical = 16.dp),
    ) {
        Text("Canales", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(a.items, key = { i, it -> "${it.stream?.streamId ?: it.directUrl}#$i" }) { i, it ->
                FocusBox(
                    onClick = { a.closeList(); a.play(i) },
                    modifier = Modifier.wrapNav(wrap, i, a.items.size).fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                        .then(if (i == a.index) Modifier.focusRequester(focus) else Modifier),
                    selected = i == a.index,
                ) { _ ->
                    Row(Modifier.padding(horizontal = 12.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(it.num.toString(), color = FluxColors.TextDim, fontSize = 13.sp, modifier = Modifier.width(44.dp))
                        Logo(it.logo, Modifier.size(width = 52.dp, height = 34.dp), fallback = it.title)
                        Spacer(Modifier.width(12.dp))
                        Text(it.title, color = Color.White, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                }
            }
        }
    }
}

/** Audio y subtítulos: lista grande, fácil de elegir con el control remoto. */
@Composable
private fun TracksPanel(a: PlayerActivity) {
    val focus = remember { FocusRequester() }
    val tick = a.tracksTick
    val audio = remember(tick) { a.trackList(androidx.media3.common.C.TRACK_TYPE_AUDIO) }
    val subs = remember(tick) { a.trackList(androidx.media3.common.C.TRACK_TYPE_TEXT) }
    val size = remember(tick) { TrackPrefs.subSize(a) }
    LaunchedEffect(Unit) { delay(80); runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color(0xAA000000)).clickable { a.closeTracks() }, contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth(0.92f).fillMaxHeight(0.94f)
                .background(FluxColors.Surface, RoundedCornerShape(20.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 12.dp),
        ) {
            Text("🔊 Audio", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            if (audio.isEmpty()) Text("Este canal tiene una sola pista de audio", color = FluxColors.TextDim, fontSize = 13.sp)
            audio.forEachIndexed { i, t ->
                OptionRow((if (t.selected) "✓  " else "     ") + t.label, if (i == 0) Modifier.focusRequester(focus) else Modifier) {
                    a.selectTrack(t, androidx.media3.common.C.TRACK_TYPE_AUDIO)
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("💬 Subtítulos", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            if (subs.isEmpty()) Text("No hay subtítulos disponibles aquí", color = FluxColors.TextDim, fontSize = 13.sp)
            subs.forEachIndexed { i, t ->
                OptionRow((if (t.selected) "✓  " else "     ") + t.label,
                    if (audio.isEmpty() && i == 0) Modifier.focusRequester(focus) else Modifier) {
                    a.selectTrack(t, androidx.media3.common.C.TRACK_TYPE_TEXT)
                }
            }
            Spacer(Modifier.height(6.dp))
            val auto = remember(tick) { a.autoSubsOn }
            OptionRow(if (auto) "✓  Automáticos con audio en inglés" else "     Automáticos con audio en inglés") {
                a.setAutoSubs(!auto)
            }
            // películas y series: buscar subtítulos en internet
            if (a.items.getOrNull(a.index)?.isLive == false) {
                OptionRow("🔎  Buscar subtítulos en español (internet)") { a.searchSubs() }
                a.subsMsg?.let { Text(it, color = FluxColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(start = 12.dp)) }
                a.subsResults?.forEach { r ->
                    OptionRow("⬇  ${r.release.take(60)}  ·  ${r.downloads} descargas") { a.useSub(r) }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("Tamaño de subtítulos", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                listOf("Normal", "Grande", "Muy grande").forEachIndexed { i, label ->
                    FocusBox(
                        onClick = { a.setSubSize(i) }, selected = size == i, shape = RoundedCornerShape(12.dp),
                        modifier = if (audio.isEmpty() && subs.isEmpty() && i == 0) Modifier.focusRequester(focus) else Modifier,
                    ) { _ ->
                        Text(label, color = Color.White, fontSize = 13.sp, modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp))
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            Text("El idioma que elijas se recuerda para los próximos canales y películas.", color = FluxColors.TextDim, fontSize = 11.sp)
        }
    }
}

/** Pide el código de 4 dígitos que muestra Flux en la TV (Ajustes → Control remoto desde el celular). */
@Composable
private fun CodePanel(a: PlayerActivity, d: DlnaDevice) {
    var code by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    Box(Modifier.fillMaxSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 420.dp).fillMaxWidth(0.9f)
                .background(FluxColors.Surface, RoundedCornerShape(20.dp)).padding(20.dp),
        ) {
            Text("Conectar con ${d.name}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Escribe el código de 4 dígitos que aparece en la TV: Flux → Ajustes → Control remoto desde el celular. " +
                    "Solo se pide la primera vez.",
                color = FluxColors.TextDim, fontSize = 13.sp,
            )
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.OutlinedTextField(
                value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) }, singleLine = true,
                label = { Text("Código") },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                    keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
                ),
                modifier = Modifier.fillMaxWidth().focusRequester(focus),
            )
            Spacer(Modifier.height(12.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton(enabled = code.length >= 4, onClick = { a.submitCode(code) }) { Text("Conectar") }
                TvButton(onClick = { a.submitCode("") }) { Text("Cancelar") }
            }
        }
    }
}

/** Menú rápido con OK: todas las opciones a la vista; se recorren con ← → y se eligen con OK */
private class QuickAction(val icon: String, val label: String, val run: () -> Unit)

/** Barra para ir a cualquier punto: la posición actual, adónde se va a saltar y cuánto */
@Composable
private fun VodSeekBar(a: PlayerActivity, modifier: Modifier) {
    val p = a.player
    // la posición actual avanza mientras se elige
    val now by androidx.compose.runtime.produceState(p?.currentPosition ?: 0L, p) {
        while (true) { value = a.player?.currentPosition ?: 0L; delay(500) }
    }
    val dur = a.vodDuration
    val target = a.seekTarget
    val diff = target - now
    Column(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000), Color(0xF5000000))))
            .padding(start = 40.dp, end = 40.dp, top = 48.dp, bottom = 26.dp),
    ) {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(PlayerActivity.fmt(target), color = Color.White, fontSize = 34.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(14.dp))
            val sign = if (diff >= 0) "+" else "−"
            val ad = kotlin.math.abs(diff) / 1000
            val txt = when {
                ad >= 3600 -> "%d h %02d min".format(ad / 3600, ad % 3600 / 60)
                ad >= 60 -> "%d min %02d s".format(ad / 60, ad % 60)
                else -> "$ad s"
            }
            Text("$sign$txt", color = FluxColors.Accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 5.dp))
            Spacer(Modifier.weight(1f))
            if (dur > 0) Text("${PlayerActivity.fmt(now)} / ${PlayerActivity.fmt(dur)}", color = FluxColors.TextDim, fontSize = 15.sp,
                modifier = Modifier.padding(bottom = 5.dp))
        }
        Spacer(Modifier.height(10.dp))
        if (dur > 0) {
            val fNow = (now.toFloat() / dur).coerceIn(0f, 1f)
            val fTo = (target.toFloat() / dur).coerceIn(0f, 1f)
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(18.dp)) {
                val w = maxWidth
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(6.dp).background(Color(0x40FFFFFF), RoundedCornerShape(3.dp)))
                // lo ya visto
                Box(Modifier.align(Alignment.CenterStart).width(w * fNow).height(6.dp).background(Color(0x99FFFFFF), RoundedCornerShape(3.dp)))
                // el tramo que se va a saltar
                val from = minOf(fNow, fTo); val len = kotlin.math.abs(fTo - fNow)
                Box(Modifier.align(Alignment.CenterStart).padding(start = w * from).width(w * len).height(6.dp)
                    .background(FluxColors.Accent.copy(alpha = 0.6f), RoundedCornerShape(3.dp)))
                // el punto elegido
                Box(Modifier.align(Alignment.CenterStart).padding(start = (w * fTo - 9.dp).coerceAtLeast(0.dp)).size(18.dp)
                    .background(FluxColors.Accent, androidx.compose.foundation.shape.CircleShape))
            }
        }
        Spacer(Modifier.height(10.dp))
        Text("← → mover (mantener: más rápido) · ↑ ↓ 10 min · 1-9: ir al 10 %…90 % · OK: ir ahora · Atrás: cancelar",
            color = FluxColors.TextDim, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun QuickMenu(a: PlayerActivity, modifier: Modifier) {
    val item = a.items.getOrNull(a.index)
    val live = item?.isLive == true
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { focus.requestFocus() } }
    val paused = a.tsPaused || a.isPausedNow
    val actions = buildList {
        if (live) {
            add(QuickAction("📋", "Canales") { a.quick { a.openList() } })
            add(QuickAction(if (paused) "▶" else "⏸", if (paused) "Seguir" else "Pausar") { a.quick { a.openTsBar(togglePause = true) } })
            add(QuickAction("⏪", "Retroceder") { a.quick { a.openTsBar(); a.tsSeek(-30_000L) } })
            if (a.lastChannelName != null) add(QuickAction("↩", "Anterior") { a.quick { a.lastChannel() } })
            add(QuickAction("⏩", "Ir al vivo") { a.quick { a.goLive() } })
        } else {
            add(QuickAction("⏪", "Retroceder") { a.quick { a.vodSeekStep(-1, 0) } })
            add(QuickAction(if (paused) "▶" else "⏸", if (paused) "Seguir" else "Pausar") { a.togglePlayVod() })
            add(QuickAction("⏩", "Adelantar") { a.quick { a.vodSeekStep(+1, 0) } })
            add(QuickAction("🏃", "Velocidad ${a.fmtSpeed(a.speed)}") { a.cycleSpeed() })
            if (a.items.size > 1) add(QuickAction("📋", "Episodios") { a.quick { a.openList() } })
        }
        if (item?.stream != null) add(QuickAction(if (a.currentIsFav) "★" else "☆", "Favorito") { a.toggleFavoriteCurrent() })
        add(QuickAction("🔊", "Audio y subt.") { a.quick { a.openTracks() } })
        add(QuickAction("🖼", "Imagen") { a.cycleResize() })
        if (live) add(QuickAction("🔲", "Multi-vista") { a.quick { a.openMultiView() } })
        if (live) add(QuickAction("⏺", "Grabar") { a.quick { a.recordCurrent() } })
        add(QuickAction("📺", "Enviar a TV") { a.quick { a.openCast() } })
        add(QuickAction("⚙", "Ajustes") { a.quick { a.openAppSettings() } })
        add(QuickAction("⋯", "Más") { a.quick { a.openOptions() } })
    }
    Column(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xE6000000), Color(0xF5000000))))
            .padding(top = 40.dp, bottom = 22.dp),
    ) {
        if (item != null) {
            Row(Modifier.padding(horizontal = 32.dp), verticalAlignment = Alignment.CenterVertically) {
                if (live) {
                    Text(item.num.toString(), color = FluxColors.Accent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(14.dp))
                }
                Logo(item.logo, Modifier.size(width = 80.dp, height = 50.dp), fallback = item.title)
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (live) com.danilo.fluxiptv.ui.channelParts(item.title).let { p -> p.title + (p.flag?.let { "  $it" } ?: "") } else item.title,
                        color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val now = a.nowNext.firstOrNull()
                    if (live && now != null) {
                        Text("${hhmm(now.start)} - ${hhmm(now.stop)}  ${now.title}", color = FluxColors.Text.copy(alpha = 0.8f), fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(5.dp))
                        ProgressLine((System.currentTimeMillis() - now.start).toFloat() / (now.stop - now.start).coerceAtLeast(1), Modifier.widthIn(max = 480.dp))
                    } else if (!live) {
                        Text(a.vodProgress, color = FluxColors.TextDim, fontSize = 13.sp)
                    }
                    // la calidad real del video que se está viendo (resolución, fps, códec, audio)
                    if (!live && (a.qualityTags.isNotEmpty() || a.videoRes.isNotEmpty())) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            a.qualityTags.forEachIndexed { i, t -> if (i > 0) Spacer(Modifier.width(6.dp)); QualityTag(t) }
                            if (a.videoRes.isNotEmpty()) {
                                Spacer(Modifier.width(10.dp))
                                Text(a.videoRes, color = FluxColors.TextDim, fontSize = 13.sp)
                            }
                        }
                    }
                }
                if (live) LiveChip(a)
            }
            Spacer(Modifier.height(16.dp))
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = 28.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(actions.size) { i ->
                val q = actions[i]
                val shape = RoundedCornerShape(16.dp)
                FocusBox(
                    onClick = q.run, shape = shape, scaleOnFocus = 1.08f,
                    modifier = Modifier.width(96.dp).height(84.dp)
                        .background(Color(0x1FFFFFFF), shape)
                        .then(if (i == 0) Modifier.focusRequester(focus) else Modifier),
                ) { f ->
                    Column(
                        Modifier.fillMaxSize().padding(6.dp), horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.Center,
                    ) {
                        Text(q.icon, fontSize = 24.sp, color = Color.White)
                        Spacer(Modifier.height(4.dp))
                        Text(q.label, color = if (f) Color.White else FluxColors.Text.copy(alpha = 0.8f), fontSize = 11.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (f) FontWeight.Bold else FontWeight.Normal)
                    }
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        Text("← → para moverte · OK para elegir · Atrás para cerrar", color = FluxColors.TextDim, fontSize = 11.sp,
            modifier = Modifier.padding(horizontal = 32.dp))
    }
}

/** Editar el canal: nombre y logo propios, y número si está en favoritos */
@Composable
private fun EditChannelPanel(a: PlayerActivity) {
    val (n0, l0, num0) = remember { a.currentEdit() }
    var name by remember { mutableStateOf(n0) }
    var logo by remember { mutableStateOf(l0) }
    var num by remember { mutableStateOf(num0) }
    val item = a.items.getOrNull(a.index)
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    val colors = androidx.compose.material3.OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent)
    Box(Modifier.fillMaxSize().background(Color(0xAA000000)), contentAlignment = Alignment.Center) {
        Column(
            Modifier.widthIn(max = 480.dp).fillMaxWidth(0.92f)
                .background(FluxColors.Surface, RoundedCornerShape(20.dp)).padding(20.dp),
        ) {
            Text("✏️ Editar canal", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
            Text("Original: ${item?.stream?.name ?: ""}", color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(12.dp))
            androidx.compose.material3.OutlinedTextField(
                value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nombre (vacío = el original)") },
                modifier = Modifier.fillMaxWidth().focusRequester(focus), colors = colors,
            )
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.OutlinedTextField(
                value = logo, onValueChange = { logo = it }, singleLine = true, label = { Text("URL del logo (vacío = el original)") },
                modifier = Modifier.fillMaxWidth(), colors = colors,
            )
            Spacer(Modifier.height(8.dp))
            androidx.compose.material3.OutlinedTextField(
                value = num, onValueChange = { num = it.filter(Char::isDigit).take(4) }, singleLine = true,
                label = { Text("Número en Favoritos (opcional)") },
                keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
                modifier = Modifier.fillMaxWidth(), colors = colors,
            )
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                TvButton(onClick = { a.saveEdit(name, logo, num) }) { Text("Guardar", fontWeight = FontWeight.Bold) }
                TvButton(onClick = { a.saveEdit("", "", "") }) { Text("Restaurar original") }
                TvButton(onClick = { a.closeEdit() }) { Text("Cancelar") }
            }
        }
    }
}
