package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.VideoLibrary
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch

/** Ancho que el contenido deja libre a la izquierda para el menú (cerrado) */
val RAIL_SPACE = 80.dp

private val RailShape = RoundedCornerShape(30.dp)

private fun ModernTab.icon(): ImageVector = when (this) {
    ModernTab.SEARCH -> Icons.Default.Search
    ModernTab.HOME -> Icons.Default.Home
    ModernTab.MOVIES -> Icons.Default.Movie
    ModernTab.SERIES -> Icons.Default.VideoLibrary
    ModernTab.LIVE -> Icons.Default.LiveTv
    ModernTab.SPORTS -> Icons.Default.SportsSoccer
    else -> Icons.Default.Settings
}

/**
 * Menú neón de la TV, a la izquierda: solo íconos; con el foco se abre (por encima del contenido, que no se
 * mueve) y muestra los nombres. La sección cambia al quedarse un momento sobre una pestaña (pasar rápido no
 * carga cada sección).
 */
@OptIn(ExperimentalComposeUiApi::class)
@Composable
fun SideRail(selected: ModernTab, onSelect: (ModernTab) -> Unit, modifier: Modifier = Modifier) {
    val tabs = tvTabs()
    val focus = remember { tabs.associateWith { FocusRequester() } }
    val scope = rememberCoroutineScope()
    var dwell by remember { mutableStateOf<Job?>(null) }
    var open by remember { mutableStateOf(false) }
    // al arrancar el foco ya está aquí: se queda cerrado para no tapar el Inicio, y se abre al moverse por él
    val visited = remember { booleanArrayOf(false) }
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
    // Atrás desde el contenido va a la pestaña activa (ver MainBack en AppRoot)
    androidx.compose.runtime.SideEffect { RailFocus.selected = focus.getValue(selected) }
    androidx.compose.runtime.DisposableEffect(Unit) { onDispose { RailFocus.selected = null; RailFocus.inBar = false } }
    Column(
        modifier
            .fillMaxHeight()
            .width(if (open) 196.dp else 60.dp)
            .clip(RailShape)
            .background(Neon.Panel)
            .border(1.dp, Neon.Line, RailShape)
            // al entrar desde el contenido el foco cae en la pestaña activa, no en la que quede más cerca
            .focusProperties { enter = { focus.getValue(selected) } }
            .onFocusChanged {
                open = it.hasFocus && (visited[0] || open)
                if (it.hasFocus) visited[0] = true else dwell?.cancel()
                RailFocus.inBar = it.hasFocus
            }
            .focusGroup()
            .padding(vertical = 8.dp),
        verticalArrangement = Arrangement.SpaceEvenly,
    ) {
        tabs.forEach { tab ->
            RailItem(
                tab = tab, active = tab == selected, open = open,
                modifier = Modifier.focusRequester(focus.getValue(tab)).focusProperties {
                    // en TV en directo, → va directo a las categorías; en Deportes, a la pestaña del deporte
                    if (selected == ModernTab.LIVE && LiveFocus.attached) right = LiveFocus.categories
                    if (selected == ModernTab.SPORTS && SubTabsFocus.attached) right = SubTabsFocus.selected
                },
                onClick = { dwell?.cancel(); onSelect(tab) },
                onFocus = {
                    dwell?.cancel()
                    if (tab != selected) open = true
                    if (tab != selected) dwell = scope.launch { delay(450); onSelect(tab) }
                },
            )
        }
    }
}

@Composable
private fun RailItem(tab: ModernTab, active: Boolean, open: Boolean, modifier: Modifier, onClick: () -> Unit, onFocus: () -> Unit) {
    val interaction = remember { MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    if (focused) LaunchedEffect(Unit) { onFocus() }
    val shape = RoundedCornerShape(22.dp)
    Row(
        modifier
            .padding(horizontal = 8.dp)
            .fillMaxWidth()
            .height(44.dp)
            .clip(shape)
            .then(if (focused) Modifier.background(Neon.Soft).border(1.5.dp, Neon.Cyan, shape) else Modifier)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(Modifier.size(44.dp).then(if (active) Modifier.padding(3.dp).clip(CircleShape).background(Neon.Cyan) else Modifier), contentAlignment = Alignment.Center) {
            Icon(tab.icon(), tab.label, tint = if (active) Neon.OnCyan else if (focused) Color.White else Neon.IconDim, modifier = Modifier.size(22.dp))
        }
        if (open) Text(tab.label, color = if (focused || active) Color.White else ModernColors.TextDim, fontSize = 15.sp,
            fontWeight = FontWeight.SemiBold, fontFamily = ModernFonts.Inter, maxLines = 1, modifier = Modifier.padding(start = 8.dp))
    }
}

@Preview(widthDp = 220, heightDp = 540, backgroundColor = 0xFF05080F, showBackground = true)
@Composable
private fun SideRailPreview() {
    ModernTheme { SideRail(selected = ModernTab.LIVE, onSelect = {}) }
}

/** Dónde está el foco respecto del menú (para que Atrás y ← lleguen a él) */
object RailFocus {
    var inBar by mutableStateOf(false)
    var selected: FocusRequester? = null
    /** Lleva el foco a la pestaña activa; false si el menú no está */
    fun focusSelected(): Boolean = selected?.let { runCatching { it.requestFocus() }.isSuccess } ?: false
}
