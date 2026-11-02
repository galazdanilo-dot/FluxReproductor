package com.danilo.fluxiptv.ui

import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.launch

/**
 * Lista circular con el control remoto (como TiviMate):
 * ARRIBA en el primer elemento salta al último y ABAJO en el último vuelve al primero.
 *
 * Sólo reacciona a una pulsación nueva: si mantienes apretado el botón, la lista se detiene
 * en el borde (no da vueltas sin control); suelta y vuelve a apretar para saltar al otro extremo.
 */
class WrapNav internal constructor(
    private val state: LazyListState,
    private val scope: CoroutineScope,
) {
    internal val first = FocusRequester()
    internal val last = FocusRequester()

    internal fun jump(absoluteIndex: Int, target: FocusRequester) {
        scope.launch {
            state.scrollToItem(absoluteIndex)
            // el elemento recién aparece en pantalla en el siguiente cuadro: reintentar unos pocos
            repeat(6) {
                withFrameNanos { }
                if (runCatching { target.requestFocus() }.isSuccess) return@launch
            }
        }
    }
}

@Composable
fun rememberWrapNav(state: LazyListState): WrapNav {
    val scope = rememberCoroutineScope()
    return remember(state) { WrapNav(state, scope) }
}

/**
 * Se pone en cada elemento enfocable de la lista.
 * @param index posición del elemento dentro de los datos (0..count-1)
 * @param count cantidad de elementos
 * @param offset elementos de la LazyColumn que van ANTES de los datos (encabezados, contador…)
 */
fun Modifier.wrapNav(nav: WrapNav, index: Int, count: Int, offset: Int = 0): Modifier {
    if (count < 2) return this
    val isFirst = index == 0
    val isLast = index == count - 1
    if (!isFirst && !isLast) return this
    return this
        .then(if (isFirst) Modifier.focusRequester(nav.first) else Modifier)
        .then(if (isLast) Modifier.focusRequester(nav.last) else Modifier)
        .onPreviewKeyEvent { e ->
            if (e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
            val held = e.nativeKeyEvent.repeatCount > 0
            when {
                // botón mantenido: se queda en el borde (no se sale de la lista ni da vueltas)
                isFirst && e.key == Key.DirectionUp -> { if (!held) nav.jump(offset + count - 1, nav.last); true }
                isLast && e.key == Key.DirectionDown -> { if (!held) nav.jump(offset, nav.first); true }
                else -> false
            }
        }
}
