package com.danilo.fluxiptv.ui.moderna

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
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
import androidx.compose.ui.zIndex

/**
 * Armazón de la vista moderna. TV: menú neón a la izquierda y el contenido a su derecha.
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
            Column(Modifier.fillMaxSize().padding(start = RAIL_SPACE)) {
                TopLine(vm, section)
                SyncBar(vm)
                Box(Modifier.weight(1f)) { SectionContent(section, content) }
            }
            SideRail(
                selected = tabFor(section, phone = false),
                onSelect = open,
                modifier = Modifier.align(Alignment.CenterStart).padding(start = 14.dp, top = 14.dp, bottom = 14.dp),
            )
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
    // al mostrarse aparece suave; en equipos lentos, al tiro. Solo la que entra: fundir las dos ahogaba la GPU
    val soft = !com.danilo.fluxiptv.ui.Perf.lite
    val a = androidx.compose.runtime.remember(active) { androidx.compose.animation.core.Animatable(if (active && soft) 0f else 1f) }
    androidx.compose.runtime.LaunchedEffect(a) { a.animateTo(1f, androidx.compose.animation.core.tween(180)) }
    androidx.compose.ui.layout.Layout(content, Modifier.fillMaxSize()) { ms, c ->
        if (!active) return@Layout layout(0, 0) {}
        val ps = ms.map { it.measure(c) }
        layout(c.maxWidth, c.maxHeight) { ps.forEach { p ->
            if (soft) p.placeWithLayer(0, 0) { alpha = a.value; compositingStrategy = androidx.compose.ui.graphics.CompositingStrategy.ModulateAlpha }
            else p.place(0, 0)
        } }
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

/** Línea de arriba en la TV: el saludo o la sección, sus sub-pestañas, la lista en uso y la hora */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TopLine(vm: MainViewModel, section: Section) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tab = tabFor(section, phone = false)
    androidx.compose.foundation.layout.Row(
        // por encima del contenido: el fondo de cine de Películas y Series llega hasta arriba
        Modifier.zIndex(1f).fillMaxWidth().padding(start = 20.dp, end = 24.dp, top = 12.dp, bottom = 6.dp).height(44.dp)
            // ↑ desde el contenido: a las sub-pestañas, no al botón de actualizar que queda más cerca
            .focusProperties {
                enter = { d -> if (d == FocusDirection.Up && SubTabsFocus.attached) SubTabsFocus.selected else FocusRequester.Default }
            }
            .focusGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // en Deportes las sub-pestañas ocupan toda la línea
        if (tab != ModernTab.SPORTS) {
            val title = if (tab == ModernTab.HOME) HomePanel.greeting(java.util.Calendar.getInstance().get(java.util.Calendar.HOUR_OF_DAY)) else tab.label
            Text(title, color = ModernColors.Text, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold, fontSize = 22.sp, maxLines = 1)
            androidx.compose.foundation.layout.Spacer(Modifier.width(18.dp))
        }
        SubTabsFor(section, onSelect = { vm.section.value = it })
        androidx.compose.foundation.layout.Spacer(Modifier.weight(1f))
        // en Películas y Series, la lista de donde salen (puede ser otra si la que está en uso no trae)
        val active by when (section) { Section.MOVIES -> vm.movies.source; Section.SERIES -> vm.series.source; else -> vm.active }.collectAsState()
        active?.let { pl ->
            // un solo botón: el nombre de la lista con el ícono de actualizar; mientras actualiza, la
            // franja de abajo dice cómo va y el ícono se apaga
            val sync by vm.sync.collectAsState()
            ListRefreshButton(pl.name, busy = sync.running) {
                if (!sync.running) {
                    vm.repo.refreshIfNeeded(pl.id, force = true)
                    android.widget.Toast.makeText(ctx, "Actualizando la lista…", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
        androidx.compose.foundation.layout.Spacer(Modifier.width(12.dp))
        HomeClock()
    }
}

/** Hora del equipo (24 h o 12 h según su ajuste); cambia justo al pasar el minuto */
@Composable
private fun HomeClock() {
    var now by androidx.compose.runtime.remember { mutableStateOf(System.currentTimeMillis()) }
    androidx.compose.runtime.LaunchedEffect(Unit) {
        while (true) {
            kotlinx.coroutines.delay(60_000 - System.currentTimeMillis() % 60_000 + 50)
            now = System.currentTimeMillis()
        }
    }
    val text = androidx.compose.runtime.remember(now) { com.danilo.fluxiptv.ui.hhmm(now) } // siempre 24 h, como el resto de Flux
    Text(text, color = Neon.Cyan, fontFamily = androidx.compose.ui.text.font.FontFamily.Monospace, fontWeight = FontWeight.Bold, fontSize = 22.sp, maxLines = 1, softWrap = false)
}

/** Nombre de la lista en uso con el ícono de actualizar: un solo botón (blanco con el foco, como las pestañas) */
@Composable
private fun ListRefreshButton(name: String, busy: Boolean, onClick: () -> Unit) {
    val interaction = androidx.compose.runtime.remember { androidx.compose.foundation.interaction.MutableInteractionSource() }
    val focused by interaction.collectIsFocusedAsState()
    val fg = if (focused) ModernColors.OnFocused else ModernColors.TextDim
    androidx.compose.foundation.layout.Row(
        Modifier.clip(androidx.compose.foundation.shape.RoundedCornerShape(18.dp))
            .background(if (focused) ModernColors.SurfaceFocused else androidx.compose.ui.graphics.Color.Transparent)
            .clickable(interactionSource = interaction, indication = null, onClick = onClick)
            .height(36.dp).padding(horizontal = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(name, color = fg, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.SemiBold,
            fontSize = 15.sp, maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 160.dp))
        androidx.compose.foundation.layout.Spacer(Modifier.width(6.dp))
        androidx.compose.material3.Icon(androidx.compose.material.icons.Icons.Default.Refresh, "Actualizar lista",
            tint = if (busy && !focused) fg.copy(alpha = 0.35f) else fg, modifier = Modifier.size(15.dp))
    }
}
