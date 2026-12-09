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
import com.danilo.fluxiptv.ui.moderna.ModernColors
import com.danilo.fluxiptv.ui.moderna.ModernFonts
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.type
import androidx.compose.foundation.horizontalScroll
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
    androidx.compose.runtime.CompositionLocalProvider(
        androidx.compose.material3.LocalTextStyle provides androidx.compose.material3.LocalTextStyle.current.copy(fontFamily = ModernFonts.Inter),
    ) {
    // Atrás dentro de un panel: Compose lo usaba solo para quitar el foco (la fila quedaba sin marcar y
    // el panel seguía abierto). Aquí se manda directo a la lógica de Atrás del reproductor.
    Box(Modifier.fillMaxSize().onPreviewKeyEvent { e ->
        if (e.key != androidx.compose.ui.input.key.Key.Back) return@onPreviewKeyEvent false
        if (e.type == androidx.compose.ui.input.key.KeyEventType.KeyUp) a.onBackPressedDispatcher.onBackPressed()
        true
    }) {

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

        // ---- 4K que no responde: preguntar antes de pasar a otra versión
        a.ask4k?.let { q ->
            if (!a.showList) Column(
                Modifier.align(Alignment.BottomEnd).padding(28.dp).widthIn(max = 420.dp)
                    .clip(RoundedCornerShape(20.dp)).background(panelColor()).padding(18.dp),
            ) {
                Text("El 4K no responde bien", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 18.sp)
                Text("Cambia solo a ${q.target} en ${q.left} s", color = ModernColors.TextDim, fontSize = 14.sp,
                    modifier = Modifier.padding(top = 2.dp))
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    PPill("Cambiar a ${q.target} (OK)", primary = true) { a.accept4k() }
                    PPill("Seguir esperando (Atrás)") { a.wait4k() }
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
    PlayerPanel("Opciones", onDismiss = { a.closeOptions() }, maxWidth = 500) {
        // la app cambió sola a otra versión del canal: ofrecer volver a la que estabas viendo
        a.variantFrom?.let { o -> PRow("Volver a ${o.name}", icon = "↩") { a.closeOptions(); a.backToOriginal() } }
        if (a.items.getOrNull(a.index)?.stream != null)
            PRow(if (a.currentIsFav) "Quitar de favoritos" else "Agregar a favoritos", Modifier.focusRequester(focus),
                icon = if (a.currentIsFav) "★" else "☆") {
                a.toggleFavoriteCurrent(); a.closeOptions()
            }
        PRow("Enviar a la TV", if (a.items.getOrNull(a.index)?.stream == null) Modifier.focusRequester(focus) else Modifier, icon = "📺") {
            a.closeOptions(); a.openCast()
        }
        val sc by com.danilo.fluxiptv.data.ChannelScanner.state.collectAsState()
        if (live && a.items.count { it.stream != null } > 1) {
            val s = sc
            when {
                s?.running == true -> PRow("Detener revisión de canales", icon = "⏹", value = "${s.done} de ${s.total}") { com.danilo.fluxiptv.data.ChannelScanner.cancel() }
                s != null && s.dead.isNotEmpty() -> PRow("Ocultar los ${s.dead.size} canales caídos", icon = "🚫") { a.closeOptions(); a.hideDeadChannels() }
                else -> PRow("Revisar canales caídos de esta categoría", icon = "🔎") { a.closeOptions(); a.scanCategory() }
            }
        }
        if (live) {
            PSection("En directo")
            PRow("Multi-vista", icon = "🔲") { a.closeOptions(); a.openMultiView() }
            PRow("Pausar / retroceder el vivo", icon = "⏸") { a.closeOptions(); a.openTsBar(togglePause = !a.isPausedNow) }
            a.lastChannelName?.let { n -> PRow("Canal anterior", icon = "↩", value = n) { a.closeOptions(); a.lastChannel() } }
            PRow("Ir al vivo", icon = "⏩") { a.closeOptions(); a.goLive() }
            PRow("Grabar este programa", icon = "⏺") { a.closeOptions(); a.recordCurrent() }
        }
        PSection("Imagen y sonido")
        a.channelFormat?.let { f ->
            val other = if (f == "HLS") "MPEG-TS" else "HLS"
            PRow("Formato de este canal", icon = "🔁", value = "$f → $other") { a.closeOptions(); a.toggleChannelFormat() }
        }
        PRow("Formato de imagen", icon = "🖼") { a.cycleResize() }
        PRow("Audio y subtítulos", icon = "🔊") { a.closeOptions(); a.openTracks() }
        if (!live) PRow("Velocidad", icon = "⏩", value = a.fmtSpeed(a.speed)) { a.cycleSpeed() }
        PRow("Estadísticas de conexión", icon = "📶", check = a.statsOn) { a.statsOn = !a.statsOn; a.closeOptions() }
        if (a.items.getOrNull(a.index)?.stream != null) {
            PSection("Canal")
            PRow("Editar canal (nombre, logo, número)", icon = "✏️") { a.closeOptions(); a.openEdit() }
            if (live) PRow("Ocultar este canal", icon = "🚫") { a.closeOptions(); a.hideCurrentChannel() }
            if (live && a.reserveLearned) PRow("Reserva ampliada para este canal", icon = "🛟", value = "Volver a normal") {
                a.forgetReserve(); a.closeOptions()
            }
        }
        if (a.hasVlc) {
            PSection("Otro reproductor")
            val xtreamLive = live && a.items.getOrNull(a.index)?.let { it.stream != null && it.directUrl == null } == true
            if (xtreamLive) {
                PRow("Abrir en VLC", icon = "🔶", value = "TS") { a.closeOptions(); a.openInVlc(com.danilo.fluxiptv.data.LiveFormat.TS) }
                PRow("Abrir en VLC", icon = "🔶", value = "HLS") { a.closeOptions(); a.openInVlc(com.danilo.fluxiptv.data.LiveFormat.HLS) }
            } else PRow("Abrir en VLC", icon = "🔶") { a.closeOptions(); a.openInVlc() }
        }
        PRow("Ajustes de la app", icon = "⚙") { a.closeOptions(); a.openAppSettings() }
        PSection(if (a.sleepEndAt > 0) "Temporizador: se apaga en ${a.sleepLeftMin} min" else "Temporizador para dormir")
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(0 to "No", 15 to "15", 30 to "30", 60 to "60", 90 to "90").forEach { (m, label) ->
                PPill(if (m == 0) label else "$label min", selected = m == 0 && a.sleepEndAt == 0L) { a.setSleep(m) }
            }
        }
        PNote("En la tele: mantén presionado OK para abrir este menú")
    }
}

@Composable
private fun CastPanel(a: PlayerActivity) {
    val focus = remember { FocusRequester() }
    PlayerPanel("Enviar a la TV", onDismiss = { a.closeCast() }, maxWidth = 460) {
        PNote("El celular y la TV deben estar en la misma red Wi-Fi")
        if (a.castScanning) {
            Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(Modifier.size(18.dp), color = ModernColors.Accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
                Text("Buscando televisores…", color = Color.White, fontSize = 15.sp)
            }
        } else if (a.castDevices.isEmpty()) {
            PNote(
                "No se encontró ninguna TV. Mi Box / Android TV: abre Flux en la TV. LG: revisa que \"LG Connect Apps\" / " +
                    "\"Compartir pantalla y DLNA\" esté activo.",
            )
        }
        a.castDevices.forEachIndexed { i, d ->
            PRow(d.name, if (i == 0) Modifier.focusRequester(focus) else Modifier, icon = "📺") { a.castTo(d) }
        }
        LaunchedEffect(a.castDevices) { if (a.castDevices.isNotEmpty()) runCatching { focus.requestFocus() } }
        Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PPill("Buscar de nuevo", enabled = !a.castScanning) { a.scanCast() }
            if (a.castTarget != null) PPill("Detener en la TV") { a.stopCast(); a.closeCast() }
            PPill("Cerrar") { a.closeCast() }
        }
    }
}

@Composable
private fun ChannelBanner(a: PlayerActivity, item: PlayItem) {
    val now = a.nowNext.firstOrNull()
    val next = a.nowNext.getOrNull(1)
    val wide = com.danilo.fluxiptv.ui.isWide()
    // barra translúcida redondeada abajo: logo, nombre, «● EN DIRECTO», programa con su avance y lo que sigue
    Box(
        Modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000))))
            .padding(start = if (wide) 40.dp else 10.dp, end = if (wide) 40.dp else 10.dp, top = 48.dp, bottom = if (wide) 30.dp else 16.dp),
    ) {
        Row(
            Modifier.fillMaxWidth().clip(RoundedCornerShape(24.dp)).background(barColor())
                .padding(horizontal = if (wide) 24.dp else 14.dp, vertical = if (wide) 18.dp else 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    Modifier.size(width = if (wide) 112.dp else 72.dp, height = if (wide) 70.dp else 46.dp)
                        .clip(RoundedCornerShape(14.dp)).background(Color(0x14FFFFFF)).padding(8.dp),
                    contentAlignment = Alignment.Center,
                ) { Logo(item.logo, Modifier.fillMaxSize(), fallback = item.title) }
                Spacer(Modifier.height(6.dp))
                Text(item.num.toString(), color = ModernColors.TextDim, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            }
            Spacer(Modifier.width(if (wide) 22.dp else 12.dp))
            Column(Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    // en vivo: nombre limpio y la bandera del país (la calidad la dan las etiquetas del video)
                    val parts = remember(item.title, item.isLive) { if (item.isLive) com.danilo.fluxiptv.ui.channelParts(item.title) else null }
                    Text(parts?.title ?: item.title, color = Color.White, fontSize = if (wide) 28.sp else 19.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f, fill = false))
                    parts?.flag?.let { Spacer(Modifier.width(10.dp)); Text(it, fontSize = if (wide) 22.sp else 16.sp) }
                    if (wide) a.qualityTags.forEach { t -> Spacer(Modifier.width(8.dp)); QualityTag(t) }
                }
                // de qué lista y sección es el canal
                a.sourceLabel?.let { src ->
                    Spacer(Modifier.height(2.dp))
                    Text(src, color = ModernColors.TextDim, fontSize = if (wide) 15.sp else 12.sp, fontWeight = FontWeight.Medium,
                        maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    LiveBadge(a)
                    if (now != null) {
                        Spacer(Modifier.width(12.dp))
                        Text(now.title, color = Color.White, fontSize = if (wide) 18.sp else 15.sp, fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                a.variantFrom?.let { o ->
                    Spacer(Modifier.height(4.dp))
                    Text("Versión alternativa por cortes. Original: ${o.name} (volver desde Opciones)",
                        color = ModernColors.Accent, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                Spacer(Modifier.height(8.dp))
                if (now != null) {
                    val t = System.currentTimeMillis()
                    Row(Modifier.widthIn(max = 640.dp), verticalAlignment = Alignment.CenterVertically) {
                        Text(hhmm(now.start), color = ModernColors.TextDim, fontSize = 13.sp, maxLines = 1)
                        PBar(PlayerLook.progress(now.start, now.stop, t), Modifier.weight(1f).padding(horizontal = 10.dp))
                        Text(hhmm(now.stop), color = ModernColors.TextDim, fontSize = 13.sp, maxLines = 1)
                        Spacer(Modifier.width(14.dp))
                        Text(PlayerLook.left(now.stop, t), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1)
                    }
                    next?.let {
                        Spacer(Modifier.height(6.dp))
                        Text("A continuación  ·  ${hhmm(it.start)}  ${it.title}", color = ModernColors.TextDim, fontSize = 14.sp,
                            maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                } else {
                    Text("Sin guía de programación", color = ModernColors.TextDim, fontSize = 14.sp)
                }
                a.signalLevel?.let { lv ->
                    Spacer(Modifier.height(6.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(Modifier.size(8.dp).background(
                            when (lv) { 0 -> Color(0xFF3DDC84); 1 -> Color(0xFFF5C044); else -> Color(0xFFFF5A5A) },
                            RoundedCornerShape(50),
                        ))
                        Spacer(Modifier.width(8.dp))
                        Text(a.signalText, color = ModernColors.TextDim, fontSize = 12.sp, maxLines = 1)
                    }
                }
            }
            if (wide) {
                // reloj: la hora local, grande, siempre a la vista en el cartel
                val clock by androidx.compose.runtime.produceState(System.currentTimeMillis()) {
                    while (true) { value = System.currentTimeMillis(); kotlinx.coroutines.delay(1000) }
                }
                Spacer(Modifier.width(20.dp))
                Column(horizontalAlignment = Alignment.End) {
                    Text(hhmm(clock), color = Color.White, fontSize = 30.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                    Text(
                        java.text.SimpleDateFormat("EEE d MMM", java.util.Locale("es")).format(java.util.Date(clock))
                            .replaceFirstChar { it.uppercase() },
                        color = ModernColors.TextDim, fontSize = 13.sp, maxLines = 1,
                    )
                    // todo lo demás (favorito, multivista, grabar, audio, formato…) está en este menú
                    Spacer(Modifier.height(10.dp))
                    Text("Opciones  OK", color = ModernColors.OnFocused, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White)
                            .clickable { a.showBanner = false; a.openOptions() }
                            .padding(horizontal = 12.dp, vertical = 5.dp))
                    a.lastChannelName?.let {
                        Spacer(Modifier.height(6.dp))
                        Text("→  $it", color = ModernColors.TextDim, fontSize = 12.sp, maxLines = 1,
                            overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 200.dp))
                    }
                }
            } else {
                Spacer(Modifier.width(8.dp))
                Text("⋯", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clip(RoundedCornerShape(50)).clickable { a.showBanner = false; a.openOptions() }.padding(8.dp))
            }
        }
    }
}

/** Barra de pausa / retroceso del vivo. */
@Composable
private fun TimeshiftBar(a: PlayerActivity, modifier: Modifier) {
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(80); runCatching { focus.requestFocus() } }
    Box(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x99000000))))
            .padding(start = 24.dp, end = 24.dp, top = 40.dp, bottom = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.clip(RoundedCornerShape(24.dp)).background(barColor()).padding(horizontal = 24.dp, vertical = 16.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(a.items.getOrNull(a.index)?.title ?: "", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
            Spacer(Modifier.height(4.dp))
            Text(
                a.tsInfo.ifEmpty { if (a.isPausedNow) "En pausa" else "●  EN DIRECTO" },
                color = if (a.liveLagSec >= 5 || a.tsPaused) ModernColors.Accent else ModernColors.Live, fontSize = 14.sp, fontWeight = FontWeight.SemiBold,
            )
            Spacer(Modifier.height(14.dp))
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(10.dp), verticalAlignment = Alignment.CenterVertically) {
                PPill("−5 min", big = true) { a.tsSeek(-300_000L) }
                PPill("⏪  30 s", big = true) { a.tsSeek(-30_000L) }
                PPill(if (a.isPausedNow) "▶  Seguir" else "⏸  Pausa", Modifier.focusRequester(focus), big = true) { a.tsTogglePause() }
                PPill("30 s  ⏩", big = true) { a.tsSeek(30_000L) }
                PPill("●  En vivo", big = true) { a.goLive(); a.closeTsBar() }
            }
            Spacer(Modifier.height(10.dp))
            Text("Atrás: ocultar esta barra (sigue en pausa o en diferido)", color = ModernColors.TextDim, fontSize = 12.sp)
        }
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
        Modifier.fillMaxHeight().width(620.dp).padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(24.dp)).background(channelPanelColor())
            .padding(vertical = 14.dp),
    ) {
        // categorías (← desde los canales)
        Column(Modifier.width(210.dp).fillMaxHeight()) {
            Text("CATEGORÍAS", color = ModernColors.TextDim, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, letterSpacing = 1.sp,
                modifier = Modifier.padding(horizontal = 22.dp, vertical = 10.dp))
            val selReq = remember { FocusRequester() }
            LazyColumn(state = catState, modifier = Modifier.categoryEnter(catState, "c_", a.listCat, selReq).fillMaxSize()) {
                itemsIndexed(a.listCats, key = { _, c -> "c_" + c.categoryId }) { ci, c ->
                    val sel = c.categoryId == a.listCat
                    FocusBox(
                        onClick = { a.browseListCategory(c.categoryId, immediate = true) },
                        onFocus = { a.browseListCategory(c.categoryId) },
                        shape = RowShape,
                        modifier = Modifier.wrapNav(catWrap, ci, a.listCats.size)
                            .then(if (sel) Modifier.focusRequester(selReq) else Modifier)
                            .fillMaxWidth().padding(horizontal = 8.dp, vertical = 1.dp),
                    ) { f ->
                        Text(com.danilo.fluxiptv.ui.cleanCategoryName(c.name),
                            color = if (f) ModernColors.OnFocused else if (sel) Color.White else ModernColors.TextDim, fontSize = 15.sp,
                            fontWeight = if (sel || f) FontWeight.SemiBold else FontWeight.Normal,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.fillMaxWidth().clip(RowShape).background(rowBg(f, sel)).padding(horizontal = 14.dp, vertical = 10.dp))
                    }
                }
            }
        }
        // canales de la categoría elegida
        Column(Modifier.weight(1f).fillMaxHeight()) {
            Text(a.listCats.firstOrNull { it.categoryId == a.listCat }?.name?.let { com.danilo.fluxiptv.ui.cleanCategoryName(it) } ?: "Canales",
                color = Color.White, fontSize = 22.sp,
                fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, top = 6.dp))
            Text(
                if (scan != null) "${a.listStreams.size} canales · " + when {
                    scan.paused -> "revisión en pausa (${scan.done} de ${scan.total})"
                    scan.running -> "revisando ${scan.done} de ${scan.total}" + if (scan.dead.isNotEmpty()) ", ${scan.dead.size} caídos" else ""
                    scan.dead.isEmpty() -> "revisados: todos funcionan 👍"
                    else -> "${scan.dead.size} caídos (Opciones → ocultarlos)"
                } else "${a.listStreams.size} canales. Flecha izquierda: categorías. Atrás: cerrar",
                color = if (scan?.running == true) ModernColors.Accent else ModernColors.TextDim, fontSize = 13.sp,
                modifier = Modifier.padding(start = 14.dp, end = 14.dp, bottom = 6.dp))
            if (a.listStreams.isEmpty()) Text("No hay canales aquí", color = FluxColors.TextDim, fontSize = 13.sp,
                modifier = Modifier.padding(14.dp))
            LazyColumn(state = chState, modifier = Modifier.fillMaxSize()) {
                itemsIndexed(a.listStreams, key = { i, s -> s.streamId + "#" + i }) { i, s ->
                    val prog = s.epgId?.let { id -> a.nowPlayingMap[id] }
                    val isPlaying = s.streamId == playingId
                    FocusBox(
                        onClick = { a.playFromList(s) },
                        shape = RowShape,
                        modifier = Modifier.wrapNav(chWrap, i, a.listStreams.size).fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                            .then(if (isPlaying || (playingId == null && i == 0)) Modifier.focusRequester(focus) else Modifier),
                    ) { f ->
                        val fg = if (f) ModernColors.OnFocused else Color.White
                        val dim = if (f) ModernColors.OnFocused.copy(alpha = 0.6f) else ModernColors.TextDim
                        Row(Modifier.fillMaxWidth().clip(RowShape).background(rowBg(f, isPlaying)).padding(horizontal = 10.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically) {
                            Text(s.num.toString(), color = if (isPlaying && !f) ModernColors.Accent else dim, fontSize = 12.sp,
                                fontWeight = FontWeight.Bold, modifier = Modifier.width(40.dp))
                            Logo(s.logo, Modifier.size(width = 52.dp, height = 34.dp), fallback = s.name)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(s.name, color = fg, fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                        fontWeight = if (isPlaying || f) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f, fill = false))
                                    if (isPlaying) {
                                        Spacer(Modifier.width(8.dp))
                                        Text("● VIENDO", color = ModernColors.Live, fontSize = 9.sp, fontWeight = FontWeight.ExtraBold, letterSpacing = 1.sp)
                                    }
                                    fails[s.streamId]?.let { t ->
                                        Spacer(Modifier.width(8.dp))
                                        val recent = t > 0 && System.currentTimeMillis() - t < 20 * 3_600_000L
                                        Text(if (recent) "⚠ caído ${com.danilo.fluxiptv.ui.hhmm(t)}" else "⚠ falló", color = Color(0xFFFF8A65),
                                            fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                                    }
                                }
                                if (prog != null) {
                                    Text(prog.title, color = dim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    Spacer(Modifier.height(4.dp))
                                    PBar(PlayerLook.progress(prog.start, prog.stop, System.currentTimeMillis()), height = 3,
                                        color = if (f) ModernColors.OnFocused else ModernColors.Accent)
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private val RowShape = RoundedCornerShape(12.dp)
/** Fondo de una fila de lista: blanca con el foco, apenas marcada si es la elegida */
private fun rowBg(focused: Boolean, selected: Boolean) =
    if (focused) ModernColors.SurfaceFocused else if (selected) Color(0x1FFFFFFF) else Color.Transparent

@Composable
private fun SimpleChannelList(a: PlayerActivity) {
    val state = rememberLazyListState(initialFirstVisibleItemIndex = (a.index - 4).coerceAtLeast(0))
    val focus = remember { FocusRequester() }
    val wrap = com.danilo.fluxiptv.ui.rememberWrapNav(state)
    LaunchedEffect(Unit) { runCatching { focus.requestFocus() } }
    Column(
        Modifier.fillMaxHeight().width(400.dp).padding(start = 12.dp, top = 12.dp, bottom = 12.dp)
            .clip(RoundedCornerShape(24.dp)).background(channelPanelColor()).padding(vertical = 14.dp),
    ) {
        Text(if (a.items.firstOrNull()?.isLive == false) "Episodios" else "Canales", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 8.dp))
        LazyColumn(state = state, modifier = Modifier.fillMaxSize()) {
            itemsIndexed(a.items, key = { i, it -> "${it.stream?.streamId ?: it.directUrl}#$i" }) { i, it ->
                FocusBox(
                    onClick = { a.closeList(); a.play(i) },
                    shape = RowShape,
                    modifier = Modifier.wrapNav(wrap, i, a.items.size).fillMaxWidth().padding(horizontal = 8.dp, vertical = 2.dp)
                        .then(if (i == a.index) Modifier.focusRequester(focus) else Modifier),
                ) { f ->
                    Row(Modifier.fillMaxWidth().clip(RowShape).background(rowBg(f, i == a.index)).padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically) {
                        Text(it.num.toString(), color = if (f) ModernColors.OnFocused.copy(alpha = 0.6f) else ModernColors.TextDim, fontSize = 13.sp,
                            modifier = Modifier.width(44.dp))
                        Logo(it.logo, Modifier.size(width = 52.dp, height = 34.dp), fallback = it.title)
                        Spacer(Modifier.width(12.dp))
                        Text(it.title, color = if (f) ModernColors.OnFocused else Color.White, fontSize = 15.sp, maxLines = 2, overflow = TextOverflow.Ellipsis,
                            fontWeight = if (f || i == a.index) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
                        if (i == a.index) Text("▶", color = if (f) ModernColors.OnFocused else ModernColors.Accent, fontSize = 14.sp,
                            modifier = Modifier.padding(start = 8.dp))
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
    PlayerPanel("Audio y subtítulos", onDismiss = { a.closeTracks() }) {
        PSection("Audio")
        if (audio.isEmpty()) PNote("Este canal tiene una sola pista de audio")
        audio.forEachIndexed { i, t ->
            PRow(t.label, if (i == 0) Modifier.focusRequester(focus) else Modifier, check = t.selected) {
                a.selectTrack(t, androidx.media3.common.C.TRACK_TYPE_AUDIO)
            }
        }
        PSection("Subtítulos")
        if (subs.isEmpty()) PNote("No hay subtítulos disponibles aquí")
        subs.forEachIndexed { i, t ->
            PRow(t.label, if (audio.isEmpty() && i == 0) Modifier.focusRequester(focus) else Modifier, check = t.selected) {
                a.selectTrack(t, androidx.media3.common.C.TRACK_TYPE_TEXT)
            }
        }
        val auto = remember(tick) { a.autoSubsOn }
        PRow("Automáticos con audio en inglés", check = auto) { a.setAutoSubs(!auto) }
        // películas y series: buscar subtítulos en internet
        if (a.items.getOrNull(a.index)?.isLive == false) {
            PRow("Buscar subtítulos en español (internet)", icon = "🔎") { a.searchSubs() }
            a.subsMsg?.let { PNote(it) }
            a.subsResults?.forEach { r ->
                PRow(r.release.take(60), icon = "⬇", value = "${r.downloads} descargas") { a.useSub(r) }
            }
        }
        PSection("Tamaño de subtítulos")
        Row(Modifier.padding(horizontal = 8.dp, vertical = 4.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("Normal", "Grande", "Muy grande").forEachIndexed { i, label ->
                PPill(label, selected = size == i,
                    modifier = if (audio.isEmpty() && subs.isEmpty() && i == 0) Modifier.focusRequester(focus) else Modifier) { a.setSubSize(i) }
            }
        }
        PNote("El idioma que elijas se recuerda para los próximos canales y películas.")
    }
}

/** Pide el código de 4 dígitos que muestra Flux en la TV (Ajustes → Control remoto desde el celular). */
@Composable
private fun CodePanel(a: PlayerActivity, d: DlnaDevice) {
    var code by remember { mutableStateOf("") }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }
    PlayerPanel("Conectar con ${d.name}", onDismiss = { a.submitCode("") }, maxWidth = 440) {
        PNote(
            "Escribe el código de 4 dígitos que aparece en la TV: Flux → Ajustes → Control remoto desde el celular. " +
                "Solo se pide la primera vez.",
        )
        androidx.compose.material3.OutlinedTextField(
            value = code, onValueChange = { code = it.filter(Char::isDigit).take(6) }, singleLine = true,
            label = { Text("Código") },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(
                keyboardType = androidx.compose.ui.text.input.KeyboardType.NumberPassword,
            ),
            colors = fieldColors(),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 6.dp).focusRequester(focus),
        )
        Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PPill("Conectar", primary = code.length >= 4, enabled = code.length >= 4) { a.submitCode(code) }
            PPill("Cancelar") { a.submitCode("") }
        }
    }
}

@Composable
private fun fieldColors() = androidx.compose.material3.OutlinedTextFieldDefaults.colors(
    focusedBorderColor = ModernColors.Accent, cursorColor = ModernColors.Accent,
    focusedTextColor = Color.White, unfocusedTextColor = Color.White,
)

/** Menú rápido con OK: todas las opciones a la vista; se recorren con ← → y se eligen con OK */
private class QuickAction(val icon: String, val label: String, val run: () -> Unit)

/** Avance de la película o el episodio: lo visto (azul), lo ya cargado (gris claro) y los tiempos */
@Composable
private fun VodProgress(a: PlayerActivity) {
    data class Pos(val pos: Long, val buf: Long, val dur: Long)
    fun read() = a.player?.let { Pos(it.currentPosition, it.bufferedPosition, a.vodDuration) } ?: Pos(0, 0, 0)
    val p by androidx.compose.runtime.produceState(read()) { while (true) { value = read(); delay(500) } }
    val (seen, loaded) = PlayerLook.vodBar(p.pos, p.buf, p.dur)
    Column(Modifier.widthIn(max = 720.dp)) {
        if (p.dur > 0) androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
            val w = maxWidth
            Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(5.dp).background(Color(0x33FFFFFF), RoundedCornerShape(3.dp)))
            Box(Modifier.align(Alignment.CenterStart).width(w * loaded).height(5.dp).background(Color(0x80FFFFFF), RoundedCornerShape(3.dp)))
            Box(Modifier.align(Alignment.CenterStart).width(w * seen).height(5.dp).background(ModernColors.Accent, RoundedCornerShape(3.dp)))
            Box(Modifier.align(Alignment.CenterStart).padding(start = (w * seen - 6.dp).coerceAtLeast(0.dp)).size(12.dp)
                .background(Color.White, androidx.compose.foundation.shape.CircleShape))
        }
        Spacer(Modifier.height(4.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(PlayerActivity.fmt(p.pos), color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.width(12.dp))
            Text(PlayerLook.bufferLabel(p.buf - p.pos), color = ModernColors.TextDim, fontSize = 13.sp)
            Spacer(Modifier.weight(1f))
            if (p.dur > 0) Text(PlayerActivity.fmt(p.dur), color = ModernColors.TextDim, fontSize = 13.sp)
        }
    }
}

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
    val wide = com.danilo.fluxiptv.ui.isWide()
    Column(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(listOf(Color.Transparent, Color(0xB3000000), Color(0xE6000000))))
            .padding(start = if (wide) 48.dp else 16.dp, end = if (wide) 48.dp else 16.dp, top = 56.dp, bottom = if (wide) 30.dp else 18.dp),
    ) {
        Text(a.items.getOrNull(a.index)?.title ?: "", color = ModernColors.TextDim, fontSize = 15.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Row(verticalAlignment = Alignment.Bottom) {
            Text(PlayerActivity.fmt(target), color = Color.White, fontSize = if (wide) 40.sp else 30.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.width(14.dp))
            Text(PlayerLook.jump(target - now), color = ModernColors.Accent, fontSize = 18.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.padding(bottom = 6.dp))
            Spacer(Modifier.weight(1f))
            if (dur > 0) Text("${PlayerActivity.fmt(now)} / ${PlayerActivity.fmt(dur)}", color = ModernColors.TextDim, fontSize = 15.sp,
                modifier = Modifier.padding(bottom = 6.dp))
        }
        Spacer(Modifier.height(12.dp))
        if (dur > 0) {
            val fNow = (now.toFloat() / dur).coerceIn(0f, 1f)
            val fTo = (target.toFloat() / dur).coerceIn(0f, 1f)
            androidx.compose.foundation.layout.BoxWithConstraints(Modifier.fillMaxWidth().height(20.dp)) {
                val w = maxWidth
                Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(6.dp).background(Color(0x33FFFFFF), RoundedCornerShape(3.dp)))
                // lo ya visto, en azul
                Box(Modifier.align(Alignment.CenterStart).width(w * fNow).height(6.dp).background(ModernColors.Accent, RoundedCornerShape(3.dp)))
                // el tramo que se va a saltar
                val from = minOf(fNow, fTo); val len = kotlin.math.abs(fTo - fNow)
                Box(Modifier.align(Alignment.CenterStart).padding(start = w * from).width(w * len).height(6.dp)
                    .background(Color.White.copy(alpha = 0.45f), RoundedCornerShape(3.dp)))
                // el punto elegido
                Box(Modifier.align(Alignment.CenterStart).padding(start = (w * fTo - 10.dp).coerceAtLeast(0.dp)).size(20.dp)
                    .background(Color.White, androidx.compose.foundation.shape.CircleShape))
            }
        }
        Spacer(Modifier.height(14.dp))
        // ayuda en botones redondos (no se enfocan: el control remoto mueve la barra)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf("← →" to "mover", "↑ ↓" to "10 min", "1-9" to "10 %…90 %", "OK" to "ir ahora", "Atrás" to "cancelar").forEach { (k, t) ->
                Row(Modifier.clip(RoundedCornerShape(50)).background(Color(0x26FFFFFF)).padding(start = 4.dp, end = 12.dp, top = 4.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text(k, color = ModernColors.OnFocused, fontSize = 12.sp, fontWeight = FontWeight.Bold,
                        modifier = Modifier.clip(RoundedCornerShape(50)).background(Color.White).padding(horizontal = 8.dp, vertical = 3.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(t, color = Color.White, fontSize = 13.sp)
                }
            }
        }
    }
}

@Composable
private fun QuickMenu(a: PlayerActivity, modifier: Modifier) {
    val item = a.items.getOrNull(a.index)
    val live = item?.isLive == true
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { focus.requestFocus() } }
    val paused = a.tsPaused || a.isPausedNow
    val wide = com.danilo.fluxiptv.ui.isWide()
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
    // en películas y series el fondo es más transparente: que se siga viendo la imagen
    val shade = if (live) listOf(Color.Transparent, Color(0xB3000000), Color(0xE6000000))
        else listOf(Color.Transparent, Color(0x40000000), Color(0x80000000))
    Column(
        modifier.fillMaxWidth()
            .background(Brush.verticalGradient(shade))
            .padding(top = 48.dp, bottom = if (wide) 24.dp else 14.dp),
    ) {
        if (item != null) {
            Row(Modifier.padding(horizontal = if (wide) 48.dp else 16.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier.size(width = if (wide) 96.dp else 64.dp, height = if (wide) 60.dp else 40.dp)
                        .clip(RoundedCornerShape(12.dp)).background(Color(0x14FFFFFF)).padding(6.dp),
                    contentAlignment = Alignment.Center,
                ) { Logo(item.logo, Modifier.fillMaxSize(), fallback = item.title) }
                Spacer(Modifier.width(16.dp))
                Column(Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        if (live) {
                            Text(item.num.toString(), color = ModernColors.TextDim, fontSize = if (wide) 20.sp else 16.sp, fontWeight = FontWeight.SemiBold)
                            Spacer(Modifier.width(10.dp))
                        }
                        Text(if (live) com.danilo.fluxiptv.ui.channelParts(item.title).let { p -> p.title + (p.flag?.let { "  $it" } ?: "") } else item.title,
                            color = Color.White, fontSize = if (wide) 22.sp else 17.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f, fill = false))
                        if (live) { Spacer(Modifier.width(12.dp)); LiveBadge(a) }
                    }
                    val now = a.nowNext.firstOrNull()
                    if (live && now != null) {
                        val t = System.currentTimeMillis()
                        Spacer(Modifier.height(4.dp))
                        Text(now.title, color = Color.White.copy(alpha = 0.85f), fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Spacer(Modifier.height(6.dp))
                        Row(Modifier.widthIn(max = 560.dp), verticalAlignment = Alignment.CenterVertically) {
                            PBar(PlayerLook.progress(now.start, now.stop, t), Modifier.weight(1f))
                            Spacer(Modifier.width(12.dp))
                            Text(PlayerLook.left(now.stop, t), color = ModernColors.TextDim, fontSize = 12.sp, maxLines = 1)
                        }
                    } else if (!live) {
                        Spacer(Modifier.height(6.dp))
                        VodProgress(a)
                    }
                    // la calidad real del video que se está viendo (resolución, fps, códec, audio)
                    if (!live && (a.qualityTags.isNotEmpty() || a.videoRes.isNotEmpty())) {
                        Spacer(Modifier.height(6.dp))
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            a.qualityTags.forEachIndexed { i, t -> if (i > 0) Spacer(Modifier.width(6.dp)); QualityTag(t) }
                            if (a.videoRes.isNotEmpty()) {
                                Spacer(Modifier.width(10.dp))
                                Text(a.videoRes, color = ModernColors.TextDim, fontSize = 13.sp)
                            }
                        }
                    }
                }
            }
            Spacer(Modifier.height(18.dp))
        }
        LazyRow(
            contentPadding = PaddingValues(horizontal = if (wide) 40.dp else 10.dp, vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 2.dp),
        ) {
            items(actions.size) { i ->
                val q = actions[i]
                var f by remember { mutableStateOf(false) }
                Column(Modifier.width(if (wide) 92.dp else 76.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    // botón redondo: blanco con el foco
                    FocusBox(
                        onClick = q.run, shape = androidx.compose.foundation.shape.CircleShape, scaleOnFocus = 1.1f,
                        modifier = Modifier.onFocusChanged { f = it.isFocused }.size(if (wide) 64.dp else 54.dp)
                            .then(if (i == 0) Modifier.focusRequester(focus) else Modifier),
                    ) { focused ->
                        Box(
                            Modifier.fillMaxSize().clip(androidx.compose.foundation.shape.CircleShape)
                                .background(if (focused) ModernColors.SurfaceFocused else Color(0x26FFFFFF)),
                            contentAlignment = Alignment.Center,
                        ) { Text(q.icon, fontSize = if (wide) 24.sp else 20.sp, color = if (focused) ModernColors.OnFocused else Color.White) }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(q.label, color = if (f) Color.White else ModernColors.TextDim, fontSize = 12.sp,
                        maxLines = 1, overflow = TextOverflow.Ellipsis, fontWeight = if (f) FontWeight.SemiBold else FontWeight.Normal)
                }
            }
        }
        if (wide) {
            Spacer(Modifier.height(8.dp))
            Text("← → para moverte · OK para elegir · Atrás para cerrar", color = ModernColors.TextDim, fontSize = 12.sp,
                modifier = Modifier.padding(horizontal = 48.dp))
        }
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
    val colors = fieldColors()
    val field = Modifier.fillMaxWidth().padding(horizontal = 6.dp, vertical = 4.dp)
    PlayerPanel("Editar canal", onDismiss = { a.closeEdit() }) {
        PNote("Original: ${item?.stream?.name ?: ""}")
        androidx.compose.material3.OutlinedTextField(
            value = name, onValueChange = { name = it }, singleLine = true, label = { Text("Nombre (vacío = el original)") },
            modifier = field.focusRequester(focus), colors = colors,
        )
        androidx.compose.material3.OutlinedTextField(
            value = logo, onValueChange = { logo = it }, singleLine = true, label = { Text("URL del logo (vacío = el original)") },
            modifier = field, colors = colors,
        )
        androidx.compose.material3.OutlinedTextField(
            value = num, onValueChange = { num = it.filter(Char::isDigit).take(4) }, singleLine = true,
            label = { Text("Número en Favoritos (opcional)") },
            keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(keyboardType = androidx.compose.ui.text.input.KeyboardType.Number),
            modifier = field, colors = colors,
        )
        Row(Modifier.padding(horizontal = 8.dp, vertical = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PPill("Guardar", primary = true) { a.saveEdit(name, logo, num) }
            PPill("Restaurar original") { a.saveEdit("", "", "") }
            PPill("Cancelar") { a.closeEdit() }
        }
    }
}
