package com.danilo.fluxiptv.ui.moderna

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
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

/** Cambio suave entre secciones (sin animación en modo liviano), igual que en Flux. */
@Composable
private fun SectionContent(section: Section, content: @Composable (Section) -> Unit) {
    AnimatedContent(
        targetState = section,
        transitionSpec = {
            if (Perf.lite) EnterTransition.None togetherWith ExitTransition.None
            else (fadeIn(tween(220, delayMillis = 60)) + slideInVertically(tween(260)) { it / 40 }) togetherWith fadeOut(tween(90))
        },
        label = "section",
    ) { s ->
        // cada vez que se entra a la sección, sus filas se arman de a una (ver Stagger)
        val stagger = androidx.compose.runtime.remember(s) { com.danilo.fluxiptv.ui.Stagger(android.os.SystemClock.uptimeMillis()) }
        androidx.compose.runtime.CompositionLocalProvider(com.danilo.fluxiptv.ui.LocalStagger provides stagger) { content(s) }
    }
}

/** Fila de sub-pestañas cuando la pestaña actual contiene más de una sección (p. ej. Canales · Guía). */
@Composable
private fun SubTabsFor(section: Section, onSelect: (Section) -> Unit, modifier: Modifier = Modifier, backdrop: Backdrop = Backdrop.BLUE) {
    val subs = subSections(tabFor(section, phone = false))
    if (subs.size > 1) SubTabs(subs, section, onSelect, modifier, backdrop)
}
