package com.danilo.fluxiptv.player

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AspectRatio
import androidx.compose.material.icons.outlined.Cast
import androidx.compose.material.icons.outlined.Dns
import androidx.compose.material.icons.outlined.FastForward
import androidx.compose.material.icons.outlined.FastRewind
import androidx.compose.material.icons.outlined.MoreHoriz
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Settings
import androidx.compose.material.icons.outlined.Speed
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material.icons.outlined.Subtitles
import androidx.compose.material.icons.outlined.VideoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.isWide
import com.danilo.fluxiptv.ui.moderna.ModernColors
import kotlinx.coroutines.delay

/** Celeste del menú de películas y series, y el texto oscuro que va encima */
internal val VodNeon = Color(0xFF22D3FF)
private val Neon = VodNeon
private val OnNeon = Color(0xFF04222C)

private class VodAction(val icon: ImageVector, val label: String, val run: () -> Unit)

/** De qué lista viene lo que se ve */
@Composable
private fun SourceChip(name: String) {
    Row(
        Modifier.clip(CircleShape).background(Color(0xCC0A2530)).border(1.dp, Neon.copy(alpha = 0.45f), CircleShape)
            .padding(horizontal = 11.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.Outlined.Dns, null, tint = Neon, modifier = Modifier.size(14.dp))
        Spacer(Modifier.width(6.dp))
        Text("Lista: $name", color = Color(0xFFBDEFFF), fontSize = 13.sp, fontWeight = FontWeight.Medium, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 320.dp))
    }
}

/** Unos segundos al empezar: qué se está viendo y de qué lista */
@Composable
internal fun VodIntro(a: PlayerActivity, item: PlayItem, modifier: Modifier) {
    val (title, detail) = remember(item.title) { PlayerLook.vodTitle(item.title) }
    val wide = isWide()
    Column(
        modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color(0xB3000000), Color.Transparent)))
            .padding(start = if (wide) 48.dp else 16.dp, end = 48.dp, top = if (wide) 32.dp else 16.dp, bottom = 56.dp),
    ) {
        Text(title, color = Color.White, fontSize = if (wide) 24.sp else 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
        detail?.let { Text(it, color = Color(0xCCFFFFFF), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
        a.sourceLabel?.let { Spacer(Modifier.height(8.dp)); SourceChip(it) }
    }
}

/**
 * Menú de películas y series: lista, título, avance y una cápsula de botones. Solo el marcado dice su nombre.
 * Se recorre con ← → y se elige con OK; parte en Pausar.
 */
@Composable
internal fun VodMenu(a: PlayerActivity, modifier: Modifier) {
    val item = a.items.getOrNull(a.index) ?: return
    val wide = isWide()
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(60); runCatching { focus.requestFocus() } }
    // el reproductor no avisa a la pantalla cuando se pausa: se le pregunta
    var paused by remember { mutableStateOf(a.isPausedNow) }
    LaunchedEffect(Unit) { while (true) { paused = a.isPausedNow; delay(300) } }
    val (title, detail) = remember(item.title) { PlayerLook.vodTitle(item.title) }
    val actions = buildList {
        add(VodAction(Icons.Outlined.FastRewind, "Retroceder") { a.quick { a.vodSeekStep(-1, 0) } })
        add(VodAction(if (paused) Icons.Outlined.PlayArrow else Icons.Outlined.Pause, if (paused) "Seguir" else "Pausar") {
            a.togglePlayVod(); paused = a.isPausedNow
        })
        add(VodAction(Icons.Outlined.FastForward, "Adelantar") { a.quick { a.vodSeekStep(+1, 0) } })
        if (a.items.size > 1) add(VodAction(Icons.Outlined.VideoLibrary, if (item.stream == null) "Episodios" else "Películas") { a.quick { a.openList() } })
        add(VodAction(Icons.Outlined.Subtitles, "Audio y subtítulos") { a.quick { a.openTracks() } })
        add(VodAction(Icons.Outlined.Speed, "Velocidad ${a.fmtSpeed(a.speed)}") { a.cycleSpeed() })
        add(VodAction(Icons.Outlined.AspectRatio, "Imagen") { a.cycleResize() })
        if (item.stream != null) add(VodAction(if (a.currentIsFav) Icons.Outlined.Star else Icons.Outlined.StarBorder,
            if (a.currentIsFav) "Quitar favorito" else "Favorito") { a.toggleFavoriteCurrent() })
        add(VodAction(Icons.Outlined.Cast, "Enviar a TV") { a.quick { a.openCast() } })
        add(VodAction(Icons.Outlined.Settings, "Ajustes") { a.quick { a.openAppSettings() } })
        add(VodAction(Icons.Outlined.MoreHoriz, "Más") { a.quick { a.openOptions() } })
    }
    Column(
        // fondo suave: que se siga viendo la imagen
        modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, Color(0x73000000), Color(0xB3000000))))
            .padding(start = if (wide) 48.dp else 14.dp, end = if (wide) 48.dp else 14.dp, top = 56.dp, bottom = if (wide) 28.dp else 14.dp),
    ) {
        a.sourceLabel?.let { SourceChip(it); Spacer(Modifier.height(8.dp)) }
        Row(verticalAlignment = Alignment.Bottom) {
            Column(Modifier.weight(1f)) {
                Text(title, color = Color.White, fontSize = if (wide) 26.sp else 18.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                detail?.let { Text(it, color = Color(0xCCFFFFFF), fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) }
            }
            // la calidad real del video que se está viendo
            if (wide && a.qualityTags.isNotEmpty()) Text(a.qualityTags.joinToString("  ·  "), color = Color(0xB3FFFFFF), fontSize = 13.sp,
                maxLines = 1, modifier = Modifier.padding(start = 24.dp, bottom = 2.dp))
        }
        Spacer(Modifier.height(10.dp))
        Progress(a)
        Spacer(Modifier.height(14.dp))
        Row(
            Modifier.align(Alignment.CenterHorizontally).clip(CircleShape)
                .background(if (Perf.lite) Color(0xFF111C24) else Color(0xD9111C24))
                .border(1.dp, Color(0x3322D3FF), CircleShape)
                .horizontalScroll(rememberScrollState()).padding(6.dp),
            horizontalArrangement = Arrangement.spacedBy(if (wide) 8.dp else 2.dp), verticalAlignment = Alignment.CenterVertically,
        ) {
            actions.forEachIndexed { i, q ->
                FocusBox(onClick = q.run, shape = CircleShape, modifier = if (i == 1) Modifier.focusRequester(focus) else Modifier) { f ->
                    Row(
                        Modifier.clip(CircleShape).background(if (f) Neon else Color.Transparent)
                            .then(if (Perf.lite) Modifier else Modifier.animateContentSize(tween(140)))
                            .height(48.dp).padding(horizontal = if (f) 18.dp else 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(q.icon, q.label, tint = if (f) OnNeon else Color(0xE6FFFFFF), modifier = Modifier.size(24.dp))
                        if (f) {
                            Spacer(Modifier.width(9.dp))
                            Text(q.label, color = OnNeon, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
                        }
                    }
                }
            }
        }
    }
}

/** Avance: lo visto (celeste), lo ya cargado (gris claro) y los tiempos */
@Composable
private fun Progress(a: PlayerActivity) {
    data class Pos(val pos: Long, val buf: Long, val dur: Long)
    fun read() = a.player?.let { Pos(it.currentPosition, it.bufferedPosition, a.vodDuration) } ?: Pos(0, 0, 0)
    val p by produceState(read()) { while (true) { value = read(); delay(500) } }
    val (seen, loaded) = PlayerLook.vodBar(p.pos, p.buf, p.dur)
    val round = RoundedCornerShape(3.dp)
    if (p.dur > 0) BoxWithConstraints(Modifier.fillMaxWidth().height(14.dp)) {
        val w = maxWidth
        Box(Modifier.align(Alignment.CenterStart).fillMaxWidth().height(4.dp).background(Color(0x40FFFFFF), round))
        Box(Modifier.align(Alignment.CenterStart).width(w * loaded).height(4.dp).background(Color(0x73FFFFFF), round))
        Box(Modifier.align(Alignment.CenterStart).width(w * seen).height(4.dp).background(Neon, round))
        Box(Modifier.align(Alignment.CenterStart).offset(x = (w * seen - 7.dp).coerceAtLeast(0.dp)).size(14.dp)
            .background(Color.White, CircleShape))
    }
    Spacer(Modifier.height(4.dp))
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(PlayerActivity.fmt(p.pos), color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        Spacer(Modifier.width(12.dp))
        Text(PlayerLook.bufferLabel(p.buf - p.pos), color = ModernColors.TextDim, fontSize = 13.sp)
        Spacer(Modifier.weight(1f))
        if (p.dur > 0) Text("${PlayerLook.left(p.dur, p.pos)}  ·  ${PlayerActivity.fmt(p.dur)}", color = Color(0xCCFFFFFF), fontSize = 13.sp)
    }
}
