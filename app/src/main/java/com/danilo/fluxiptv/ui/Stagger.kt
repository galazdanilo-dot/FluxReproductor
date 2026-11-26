package com.danilo.fluxiptv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.withFrameNanos

/**
 * Al entrar a una sección se armaban todas las filas visibles en un solo cuadro (~150 ms en la Mi Box,
 * la pantalla se sentía trabada). Con esto la primera fila sale al tiro y las demás de a una por cuadro.
 * Solo durante el primer momento de la sección: las filas que aparecen después al bajar salen normales.
 */
class Stagger(val start: Long) {
    var next = 0
    companion object {
        const val WINDOW_MS = 700L

        /** Turno de una fila que se arma ahora: 0 = de inmediato, n = esperar n cuadros */
        fun order(st: Stagger?, now: Long): Int =
            if (st == null || now - st.start >= WINDOW_MS) 0 else st.next++
    }
}

val LocalStagger = staticCompositionLocalOf<Stagger?> { null }

/** true cuando la fila ya puede armar todas sus tarjetas */
@Composable
fun rememberStaggerReady(): Boolean {
    val st = LocalStagger.current
    val order = remember { Stagger.order(st, android.os.SystemClock.uptimeMillis()) }
    var ready by remember { mutableStateOf(order == 0) }
    if (!ready) LaunchedEffect(Unit) {
        repeat(order) { withFrameNanos { } }
        ready = true
    }
    return ready
}
