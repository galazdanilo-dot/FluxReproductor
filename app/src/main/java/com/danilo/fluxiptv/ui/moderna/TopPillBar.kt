package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.ExperimentalComposeUiApi
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.ui.Perf
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/**
 * Píldora flotante superior de la TV: 🔍 · Inicio · Películas · Serie · TV en directo · Deportes · ⚙.
 * La pestaña activa es una píldora blanca con texto oscuro. Como en Flux, la sección cambia al
 * quedarse un momento sobre una pestaña (pasar rápido no carga cada sección).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun TopPillBar(selected: ModernTab, onSelect: (ModernTab) -> Unit, modifier: Modifier = Modifier, backdrop: Backdrop = Backdrop.BLUE) {
    val tabs = tvTabs()
    val focus = remember { tabs.associateWith { FocusRequester() } }
    val scope = rememberCoroutineScope()
    var dwell by remember { mutableStateOf<Job?>(null) }
    // al abrir, el foco parte en la pestaña activa; si la sección cambia desde una pantalla, el foco la sigue
    val tv = com.danilo.fluxiptv.ui.isTv()
    val view = androidx.compose.ui.platform.LocalView.current
    val window = androidx.compose.ui.platform.LocalWindowInfo.current
    LaunchedEffect(selected) {
        // si la TV quedó en modo táctil no se puede enfocar nada, y la primera flecha caía en la lupa (y abría el
        // buscador): se sale de ese modo, que solo se puede con la ventana ya al frente
        if (tv && view.isInTouchMode) {
            androidx.compose.runtime.snapshotFlow { window.isWindowFocused }.first { it }
            view.requestFocusFromTouch()
        }
        runCatching { focus.getValue(selected).requestFocus() }
    }
    // Atrás desde el contenido sube a la pestaña activa (ver MainBack en AppRoot)
    androidx.compose.runtime.SideEffect { TopBarFocus.selected = focus.getValue(selected) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { TopBarFocus.selected = null; TopBarFocus.inBar = false } }
    Row(
        modifier
            .clip(RoundedCornerShape(28.dp))
            .background(ModernColors.surface(Perf.lite, backdrop))
            // al subir desde el contenido, o con la primera flecha si no había nada enfocado, el foco cae en la
            // pestaña activa y no en la que quede más cerca
            .focusProperties {
                enter = { dir -> if (dir == FocusDirection.Left || dir == FocusDirection.Right) FocusRequester.Default else focus.getValue(selected) }
            }
            .onFocusChanged { TopBarFocus.inBar = it.hasFocus }
            .focusGroup()
            .height(56.dp)
            .padding(horizontal = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        tabs.forEach { tab ->
            PillTab(
                tab = tab,
                active = tab == selected,
                modifier = Modifier.focusRequester(focus.getValue(tab)).focusProperties {
                    // en TV en directo, ↓ va directo al menú de categorías de la izquierda
                    if (selected == ModernTab.LIVE && LiveFocus.attached) down = LiveFocus.categories
                    // en Deportes, ↓ va a la pestaña del deporte (Fútbol, NBA, F1…)
                    if (selected == ModernTab.SPORTS && SubTabsFocus.attached) down = SubTabsFocus.selected
                },
                onClick = { dwell?.cancel(); onSelect(tab) },
                onFocus = {
                    dwell?.cancel()
                    if (tab != selected) dwell = scope.launch { delay(450); onSelect(tab) }
                },
            )
        }
    }
}

@Composable
private fun PillTab(tab: ModernTab, active: Boolean, modifier: Modifier, onClick: () -> Unit, onFocus: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    if (focused) LaunchedEffect(Unit) { onFocus() }
    val bg = when {
        active -> ModernColors.SurfaceFocused
        focused -> Color(0x40FFFFFF)
        else -> Color.Transparent
    }
    val fg = if (active) ModernColors.OnFocused else ModernColors.Text
    val iconOnly = tab == ModernTab.SEARCH || tab == ModernTab.SETTINGS
    Box(
        modifier
            .clip(if (iconOnly) CircleShape else RoundedCornerShape(22.dp))
            .background(bg)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .then(if (iconOnly) Modifier.size(44.dp) else Modifier.height(44.dp).padding(horizontal = 18.dp)),
        contentAlignment = Alignment.Center,
    ) {
        when (tab) {
            ModernTab.SEARCH -> Icon(Icons.Default.Search, tab.label, tint = fg, modifier = Modifier.size(24.dp))
            ModernTab.SETTINGS -> Icon(Icons.Default.Settings, tab.label, tint = fg, modifier = Modifier.size(24.dp))
            else -> Text(tab.label, color = fg, fontSize = 17.sp, fontWeight = FontWeight.SemiBold, fontFamily = ModernFonts.Inter, maxLines = 1)
        }
    }
}

@Preview(widthDp = 960, heightDp = 120, backgroundColor = 0xFF0B1A33, showBackground = true)
@Composable
private fun TopPillBarPreview() {
    ModernTheme { TopPillBar(selected = ModernTab.LIVE, onSelect = {}) }
}

/** Dónde está el foco respecto de la barra de pestañas (para que Atrás suba a ella) */
object TopBarFocus {
    var inBar by mutableStateOf(false)
    var selected: FocusRequester? = null
    /** Lleva el foco a la pestaña activa; false si la barra no está */
    fun focusSelected(): Boolean = selected?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
}
