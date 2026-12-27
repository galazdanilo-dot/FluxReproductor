package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.ui.ProgressLine

/**
 * Portada del Inicio: lo que dejaste a medias (o, si no hay nada, un estreno o tu último canal), con su botón a mano.
 * La imagen va detrás de toda la pantalla ([CineImage]), no aquí: dentro de la lista se cortaría en su borde.
 */
@Composable
fun HomeHero(
    tag: String, title: String, detail: String?, plot: String?, progress: Float?, left: String?,
    action: String, actionModifier: Modifier, onAction: () -> Unit,
    second: String?, secondModifier: Modifier, onSecond: () -> Unit, modifier: Modifier,
    /** mantener OK en el primer botón */
    onLong: (() -> Unit)? = null,
) {
    Column(modifier.fillMaxHeight(), verticalArrangement = Arrangement.Center) {
        Text(tag, color = Neon.Cyan, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1)
        Text(title, color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 34.sp,
            maxLines = if (plot == null) 2 else 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 2.dp))
        if (!detail.isNullOrBlank()) Text(detail, color = Soft, fontFamily = ModernFonts.Inter, fontSize = 14.sp, lineHeight = 18.sp, maxLines = 1,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 3.dp))
        if (plot != null) Text(plot, color = Soft, fontFamily = ModernFonts.Inter, fontSize = 14.sp, lineHeight = 19.sp, maxLines = 2,
            overflow = TextOverflow.Ellipsis, modifier = Modifier.padding(top = 5.dp))
        if (progress != null) ProgressLine(progress, Modifier.padding(top = 10.dp).width(280.dp))
        if (left != null) Text(left, color = Soft, fontFamily = ModernFonts.Inter, fontSize = 13.sp, lineHeight = 17.sp, maxLines = 1, modifier = Modifier.padding(top = 5.dp))
        Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            DetailButton(action, primary = true, modifier = actionModifier, onLong = onLong, onClick = onAction)
            if (second != null) DetailButton(second, modifier = secondModifier, onClick = onSecond)
        }
    }
}
private val Soft = Color(0xCCFFFFFF)
