package com.danilo.fluxiptv.ui.moderna

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.draw.clip
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.clickable
import androidx.compose.foundation.background
import androidx.compose.ui.unit.sp
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.runtime.collectAsState
import androidx.compose.material3.Text
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.height
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.Section
import com.danilo.fluxiptv.ui.SyncBar
import com.danilo.fluxiptv.ui.isWide

/**
 * Armazón de la vista moderna. TV: píldora flotante arriba y el contenido debajo.
 * Celular: contenido a pantalla completa con la píldora flotante abajo; "Más" abre la lista
 * con TV en directo, Deportes y Ajustes.
 */
@Composable
fun ModernScaffold(vm: MainViewModel, section: Section, content: @Composable (Section) -> Unit) {
    val phone = !isWide()
    // la pestaña en la que ya estás no cambia de sub-sección (Guía/Lista) al volver a elegirla
    val open: (ModernTab) -> Unit = { t -> if (tabFor(section, phone) != t) defaultSection(t, phone)?.let { vm.section.value = it } }
    if (!phone) {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().padding(top = 80.dp)) {
                SyncBar(vm)
                SubTabsFor(section, onSelect = { vm.section.value = it }, modifier = Modifier.padding(start = 40.dp, top = 6.dp))
                Box(Modifier.weight(1f)) { SectionContent(section, content) }
            }
            TopPillBar(
                selected = tabFor(section, phone = false),
                onSelect = open,
                modifier = Modifier.align(Alignment.TopCenter).padding(top = 14.dp),
            )
            // en Inicio: la hora a la izquierda de la barra y la lista en uso a la derecha (con Actualizar debajo)
            if (tabFor(section, phone = false) == ModernTab.HOME) {
                val ctx = androidx.compose.ui.platform.LocalContext.current
                Box(Modifier.align(Alignment.TopStart).padding(start = 40.dp, top = 14.dp).height(56.dp), contentAlignment = Alignment.CenterStart) {
                    HomeClock()
                }
                val active by vm.active.collectAsState()
                active?.let { pl ->
                    Column(Modifier.align(Alignment.TopEnd).padding(end = 40.dp, top = 14.dp), horizontalAlignment = Alignment.End) {
                        Box(Modifier.height(56.dp), contentAlignment = Alignment.CenterEnd) {
                            Text(pl.name, color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold,
                                fontSize = 17.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 260.dp))
                        }
                        // mientras actualiza no se muestra: la franja de arriba ya dice cómo va
                        val sync by vm.sync.collectAsState()
                        if (!sync.running) RefreshListButton {
                            vm.refresh(force = true)
                            android.widget.Toast.makeText(ctx, "Actualizando la lista…", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        }
    } else {
        var moreOpen by rememberSaveable { mutableStateOf(false) }
        BackHandler(enabled = moreOpen) { moreOpen = false }
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                Box(Modifier.statusBarsPadding()) { SyncBar(vm) }
                Box(Modifier.weight(1f)) {
                    if (moreOpen) MoreScreen(onOpen = { t -> moreOpen = false; open(t) })
                    else Column(Modifier.statusBarsPadding()) {
                        SubTabsFor(section, onSelect = { vm.section.value = it }, modifier = Modifier.padding(start = 16.dp, top = 8.dp), backdrop = Backdrop.BLACK)
                        Box(Modifier.weight(1f)) { content(section) }
                    }
                }
            }
            BottomPillBar(
                selected = if (moreOpen) ModernTab.MORE else tabFor(section, phone = true),
                onSelect = { t -> if (t == ModernTab.MORE) moreOpen = true else { moreOpen = false; open(t) } },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
            )
        }
    }
}

/** Secciones pesadas que quedan armadas al salir de ellas (ver SectionContent) */
private val KEEP_ALIVE = setOf(Section.HOME, Section.MOVIES, Section.SERIES)

/**
 * Contenido de la sección en la TV. Inicio, Películas y Serie quedan armadas (ocultas, sin dibujarse
 * ni recibir foco) al pasar a otra pestaña: volver es inmediato y queda donde estabas. Medido en la
 * Mi Box 27/11: rearmarlas desde cero (filas, pósters, textos) y desarmar la anterior costaba ~10
 * cuadros de 45-95 ms por cambio. Sin fundido entre secciones: dibujaba las dos pantallas
 * semitransparentes a la vez (35-50 ms por cuadro, la GPU no da).
 */
@Composable
private fun SectionContent(section: Section, content: @Composable (Section) -> Unit) {
    // las que ya se visitaron (no es estado: cambia solo cuando cambia la sección, que ya recompone)
    val kept = androidx.compose.runtime.remember { LinkedHashSet<Section>() }
    if (section in KEEP_ALIVE) kept.add(section)
    val noBack = androidx.compose.runtime.remember { HiddenBackOwner() }
    Box(Modifier.fillMaxSize()) {
        // orden fijo: cambiar de sección no mueve las que quedan armadas
        for (s in Section.entries) {
            if (s != section && s !in kept) continue
            androidx.compose.runtime.key(s) {
                val active = s == section
                // al entrar por primera vez, sus filas se arman de a una (ver Stagger)
                val stagger = androidx.compose.runtime.remember { com.danilo.fluxiptv.ui.Stagger(android.os.SystemClock.uptimeMillis()) }
                // una sección oculta no se queda con el botón Atrás (una sola rama: si no, mostrarla la rearmaría)
                val back = if (active) androidx.activity.compose.LocalOnBackPressedDispatcherOwner.current ?: noBack else noBack
                ShownWhen(active) {
                    androidx.compose.runtime.CompositionLocalProvider(
                        com.danilo.fluxiptv.ui.LocalStagger provides stagger,
                        androidx.activity.compose.LocalOnBackPressedDispatcherOwner provides back,
                    ) { content(s) }
                }
            }
        }
    }
}

/** Oculta: no se mide ni se ubica (así no se dibuja ni el control remoto puede llegar a ella; medirla igual no ayudó) */
@Composable
private fun ShownWhen(active: Boolean, content: @Composable () -> Unit) {
    androidx.compose.ui.layout.Layout(content, Modifier.fillMaxSize()) { ms, c ->
        if (!active) return@Layout layout(0, 0) {}
        val ps = ms.map { it.measure(c) }
        layout(c.maxWidth, c.maxHeight) { ps.forEach { it.place(0, 0) } }
    }
}

private class HiddenBackOwner : androidx.activity.OnBackPressedDispatcherOwner {
    private val reg = androidx.lifecycle.LifecycleRegistry.createUnsafe(this).apply { currentState = androidx.lifecycle.Lifecycle.State.CREATED }
    override val lifecycle: androidx.lifecycle.Lifecycle get() = reg
    override val onBackPressedDispatcher = androidx.activity.OnBackPressedDispatcher()
}

/** Fila de sub-pestañas cuando la pestaña actual contiene más de una sección (p. ej. Canales · Guía). */
@Composable
private fun SubTabsFor(section: Section, onSelect: (Section) -> Unit, modifier: Modifier = Modifier, backdrop: Backdrop = Backdrop.BLUE) {
    val subs = subSections(tabFor(section, phone = false))
    if (subs.size > 1) SubTabs(subs, section, onSelect, modifier, backdrop)
}

/** Hora del equipo (24 h o 12 h según su ajuste); cambia justo al pasar el minuto */
@Composable
private fun HomeClock() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    var now by androidx.compose.runtime.remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
            now = System.currentTimeMillis()
        }
    }
    val text = androidx.compose.runtime.remember(now) { android.text.format.DateFormat.getTimeFormat(ctx).format(java.util.Date(now)) }
    Text(text, color = ModernColors.Text, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 26.sp, maxLines = 1)
}

/** Botón chico "Actualizar" bajo el nombre de la lista (blanco con el foco, como las pestañas) */
@Composable
private fun RefreshListButton(onClick: () -> Unit) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fg = if (focused) ModernColors.OnFocused else ModernColors.Text
    androidx.compose.foundation.layout.Row(
        Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
            .background(if (focused) ModernColors.SurfaceFocused else ModernColors.surface(Perf.lite, Backdrop.BLUE))
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .height(36.dp).padding(horizontal = 14.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Refresh, null, tint = fg, modifier = Modifier.size(18.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        Text("Actualizar", color = fg, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, maxLines = 1)
    }
}
