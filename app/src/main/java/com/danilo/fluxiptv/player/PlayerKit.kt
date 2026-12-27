package com.danilo.fluxiptv.player

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.Icon
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.moderna.ModernColors
import com.danilo.fluxiptv.ui.moderna.ModernFonts

/** Textos del reproductor (sin pantalla, se prueban aparte) */
object PlayerLook {
    /** «Lista · Sección» del canal que se ve; sin sección conocida, solo la lista */
    fun sourceLabel(playlist: String, category: String?): String {
        fun clean(x: String) = x.trim().replace(Regex("\\s+"), " ")
        val c = category?.let(::clean).orEmpty()
        return if (c.isEmpty()) clean(playlist) else "${clean(playlist)} · $c"
    }

    private val EPISODE = Regex("^(.+?) · T(\\d+)E(\\d+)(?:\\s+(.*))?$")
    private val MARK = Regex("(?i)^.*?S\\d{1,2}\\s*E\\d{1,4}")
    private val PLAIN_EPISODE = Regex("(?i)^(episodio|episode|cap[ií]tulo|cap\\.?|ep\\.?)\\s*\\d+$")
    private val YEAR_END = Regex("^(.+?)\\s*[(\\[]((?:19|20)\\d{2})[)\\]]$")

    /**
     * Título y detalle sin repetir: «Harry Potter · T1E1 Harry Potter - S01E01 - Episodio 1» ->
     * («Harry Potter», «Temporada 1 · Episodio 1»); «Duna (2021)» -> («Duna», «2021»)
     */
    fun vodTitle(raw: String): Pair<String, String?> {
        val s = raw.trim()
        val e = EPISODE.find(s)
        if (e == null) return YEAR_END.find(s)?.let { it.groupValues[1] to it.groupValues[2] } ?: (s to null)
        val (show, season, number, rest) = e.destructured
        val own = rest.replace(MARK, "").trim(' ', '-', ':', '·', '.')
        val name = own.takeUnless { it.isEmpty() || it.equals(show, ignoreCase = true) || PLAIN_EPISODE.matches(it) }
        return show to listOfNotNull("Temporada $season", "Episodio $number", name).joinToString(" · ")
    }

    /** «Harry Potter · T1E2 …» -> (serie, temporada, número); null si no es un episodio */
    fun episodeOf(raw: String): Triple<String, Int, Int>? = EPISODE.find(raw.trim())?.let { m ->
        Triple(m.groupValues[1], m.groupValues[2].toIntOrNull() ?: return null, m.groupValues[3].toIntOrNull() ?: return null)
    }

    /** Lista maestra: a cuál de las listas (nombre, servidor) pertenece la dirección de un episodio */
    fun sourceByUrl(url: String?, lists: List<Pair<String, String>>): String? = url?.let { u ->
        lists.firstOrNull { (_, server) -> server.isNotBlank() && u.startsWith(server.trimEnd('/') + "/") }?.first
    }

    /**
     * La película llegó al final (o a los créditos: hasta 5 min antes). Sin duración conocida se da
     * por terminada. Si el servidor corta antes, no: el reproductor no se cierra solo.
     */
    fun reachedEnd(pos: Long, dur: Long): Boolean = dur <= 0 || pos >= dur - 5 * 60_000L

    /** «Quedan 25 min» / «Quedan 1 h 5 min» hasta [stop] */
    fun left(stop: Long, t: Long): String {
        val m = ((stop - t) / 60_000).coerceAtLeast(0)
        return if (m >= 60) "Quedan ${m / 60} h ${m % 60} min" else "Quedan $m min"
    }

    /** Barra de películas y series: (fracción vista, fracción ya cargada). Sin duración, nada. */
    fun vodBar(pos: Long, buffered: Long, dur: Long): Pair<Float, Float> {
        if (dur <= 0) return 0f to 0f
        val seen = (pos.toFloat() / dur).coerceIn(0f, 1f)
        return seen to (buffered.toFloat() / dur).coerceIn(seen, 1f)
    }

    /** «Cargado: 45 s más» / «Cargado: 2 min 05 s más»: lo que ya está bajado por delante */
    fun bufferLabel(aheadMs: Long): String {
        val s = aheadMs / 1000
        return when {
            s < 1 -> "Cargando…"
            s >= 60 -> "Cargado: %d min %02d s más".format(s / 60, s % 60)
            else -> "Cargado: $s s más"
        }
    }

    /** Cuánto se va a saltar: «+45 s», «−2 min 05 s», «+1 h 02 min» */
    fun jump(diffMs: Long): String {
        val sign = if (diffMs >= 0) "+" else "−"
        val s = kotlin.math.abs(diffMs) / 1000
        return sign + when {
            s >= 3600 -> "%d h %02d min".format(s / 3600, s % 3600 / 60)
            s >= 60 -> "%d min %02d s".format(s / 60, s % 60)
            else -> "$s s"
        }
    }

    /** Avance de un programa entre 0 y 1 */
    fun progress(start: Long, stop: Long, t: Long): Float =
        if (stop <= start) 0f else ((t - start).toFloat() / (stop - start)).coerceIn(0f, 1f)
}

/** Fondo de paneles y barras: vidrio oscuro (sólido en modo liviano) */
internal fun panelColor() = if (Perf.lite) Color(0xFF1C2230) else Color(0xF01C2230)
/** Lista de canales sobre el video (Atrás): se ve el canal detrás. Igual en equipos lentos: es una sola capa sobre el video */
internal fun channelPanelColor() = Color(0xA61C2230)
internal fun barColor() = if (Perf.lite) Color(0xFF151A24) else Color(0xE6151A24)

/** Panel centrado con título, como los cuadros de Ajustes. Tocar fuera lo cierra. */
@Composable
internal fun PlayerPanel(title: String, onDismiss: () -> Unit, maxWidth: Int = 480, content: @Composable ColumnScope.() -> Unit) {
    Box(
        // el fondo no toma el foco del control remoto (← → se quedan en el panel)
        Modifier.fillMaxSize().background(Color(0x99000000)).focusProperties { canFocus = false }.clickable { onDismiss() }.padding(vertical = 24.dp),
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = maxWidth.dp).fillMaxWidth(0.92f)
                .clip(RoundedCornerShape(22.dp)).background(panelColor())
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {} // no cerrar al tocar dentro
                // con scroll: en TV el menú puede ser más alto que la pantalla; al bajar con ↓ se desplaza solo
                .verticalScroll(rememberScrollState())
                .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            Text(title, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 19.sp,
                modifier = Modifier.padding(start = 10.dp, top = 6.dp, bottom = 8.dp))
            content()
        }
    }
}

/** Título chico de un grupo dentro de un panel */
@Composable
internal fun PSection(title: String) = Text(
    title.uppercase(), color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold,
    fontSize = 12.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 12.dp, top = 12.dp, bottom = 4.dp),
)

/** Nota gris suelta */
@Composable
internal fun PNote(text: String) = Text(
    text, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp, lineHeight = 17.sp,
    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
)

/** Fila de panel: ícono, texto, valor gris y ✓. Con el foco se pinta blanca con texto oscuro. */
@Composable
internal fun PRow(
    text: String, modifier: Modifier = Modifier, icon: ImageVector? = null, value: String? = null, check: Boolean = false,
    onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(12.dp)
    FocusBox(onClick = onClick, shape = shape, modifier = modifier.fillMaxWidth()) { f ->
        val fg = if (f) ModernColors.OnFocused else Color.White
        val dim = if (f) ModernColors.OnFocused.copy(alpha = 0.6f) else ModernColors.TextDim
        Row(
            Modifier.fillMaxWidth().heightIn(min = 46.dp).clip(shape).background(if (f) ModernColors.SurfaceFocused else Color.Transparent)
                .padding(horizontal = 12.dp, vertical = 9.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) {
                Icon(icon, null, tint = if (f) fg else ModernColors.Accent, modifier = Modifier.size(22.dp))
                Spacer(Modifier.width(14.dp))
            }
            Text(text, color = fg, fontFamily = ModernFonts.Inter, fontSize = 16.sp, fontWeight = FontWeight.Medium,
                maxLines = 2, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f))
            if (value != null) Text(value, color = dim, fontFamily = ModernFonts.Inter, fontSize = 15.sp, maxLines = 1,
                modifier = Modifier.padding(start = 12.dp))
            if (check) Text("✓", color = if (f) ModernColors.OnFocused else ModernColors.Accent, fontSize = 18.sp,
                fontWeight = FontWeight.Bold, modifier = Modifier.padding(start = 12.dp))
        }
    }
}

/** Botón redondo tipo píldora: blanco con el foco, azul si está elegido */
@Composable
internal fun PPill(
    text: String, modifier: Modifier = Modifier, selected: Boolean = false, primary: Boolean = false, enabled: Boolean = true,
    big: Boolean = false, icon: ImageVector? = null, onClick: () -> Unit,
) {
    val shape = RoundedCornerShape(50)
    FocusBox(onClick = { if (enabled) onClick() }, shape = shape, modifier = modifier) { f ->
        val bg = when {
            f -> ModernColors.SurfaceFocused
            primary -> Color.White.copy(alpha = 0.9f)
            selected -> ModernColors.Accent
            else -> Color(0x26FFFFFF)
        }
        val fg = when {
            f || primary -> ModernColors.OnFocused
            !enabled -> ModernColors.TextDim
            else -> Color.White
        }
        Row(
            Modifier.clip(shape).background(bg).padding(horizontal = if (big) 20.dp else 14.dp, vertical = if (big) 11.dp else 8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (icon != null) { Icon(icon, null, tint = fg, modifier = Modifier.size(20.dp)); Spacer(Modifier.width(8.dp)) }
            Text(text, color = fg, fontFamily = ModernFonts.Inter, fontSize = if (big) 16.sp else 14.sp,
                fontWeight = if (f || selected || primary) FontWeight.SemiBold else FontWeight.Medium, maxLines = 1)
        }
    }
}

/** Barra de avance fina: fondo gris, tramo hecho en [color] */
@Composable
internal fun PBar(fraction: Float, modifier: Modifier = Modifier, color: Color = ModernColors.Accent, height: Int = 4) {
    BoxWithConstraints(modifier.fillMaxWidth().height(height.dp).clip(RoundedCornerShape(50)).background(Color(0x33FFFFFF))) {
        Box(Modifier.width(maxWidth * fraction.coerceIn(0f, 1f)).height(height.dp).clip(RoundedCornerShape(50)).background(color))
    }
}

/** «● EN DIRECTO» rojo, o «−25 s · Ir al vivo» si vamos atrasados (tocar = saltar) */
@Composable
internal fun LiveBadge(a: PlayerActivity) {
    val behind = a.liveLagSec >= a.normalLagSec + 5
    Text(
        if (behind) "−${a.liveLagSec} s · Ir al vivo" else "●  EN DIRECTO",
        color = if (behind) Color.White else ModernColors.Live, fontFamily = ModernFonts.Inter, fontSize = 13.sp,
        fontWeight = FontWeight.Bold, letterSpacing = if (behind) 0.sp else 1.sp, maxLines = 1,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (behind) Color(0x33FFFFFF) else ModernColors.Live.copy(alpha = 0.16f))
            .clickable(enabled = behind) { a.goLive() }
            .padding(horizontal = 10.dp, vertical = 4.dp),
    )
}
