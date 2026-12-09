package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.Section

/** Selector segmentado (estilo "Ayer · Hoy · Próximamente") para las secciones dentro de una pestaña. */
@Composable
fun SubTabs(options: List<Section>, selected: Section, onSelect: (Section) -> Unit, modifier: Modifier = Modifier, backdrop: Backdrop = Backdrop.BLUE) {
    androidx.compose.runtime.DisposableEffect(Unit) { SubTabsFocus.attached = true; onDispose { SubTabsFocus.attached = false } }
    Row(modifier.clip(RoundedCornerShape(12.dp)).background(ModernColors.surface(Perf.lite, backdrop)).padding(3.dp)) {
        options.forEach { s ->
            val interaction = remember { MutableInteractionSource() }
            val focused by interaction.collectIsFocusedAsState()
            val active = s == selected
            Box(
                Modifier.then(if (active) Modifier.focusRequester(SubTabsFocus.selected) else Modifier)
                    .clip(RoundedCornerShape(10.dp))
                    .background(
                        when {
                            focused -> ModernColors.SurfaceFocused
                            active -> Color(0x40FFFFFF)
                            else -> Color.Transparent
                        }
                    )
                    .clickable(interactionSource = interaction, indication = null) { onSelect(s) }
                    .padding(horizontal = 16.dp, vertical = 7.dp),
            ) {
                Text(
                    subLabel(s), fontSize = 15.sp, fontFamily = ModernFonts.Inter,
                    fontWeight = if (active) FontWeight.SemiBold else FontWeight.Medium,
                    color = if (focused) ModernColors.OnFocused else ModernColors.Text,
                )
            }
        }
    }
}

/** La sub-pestaña elegida: en Deportes, ↓ desde la barra de arriba cae aquí (si no, saltaba a «Mosaico») */
object SubTabsFocus {
    val selected = FocusRequester()
    @Volatile var attached = false
}
