package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.HomeRows
import com.danilo.fluxiptv.ui.MainViewModel

/**
 * Ajustes → Inicio: qué filas se ven y en qué orden. OK = mostrar u ocultar (✓), mantener OK = moverla
 * (arriba/abajo con el control o ↑ ↓ en el celular; OK para soltar).
 */
@Composable
fun HomeRowsSettings(vm: MainViewModel) {
    val settings by vm.settings.collectAsState()
    val rows = remember(settings.homeRows) { HomeRows.parse(settings.homeRows) }
    var moving by remember { mutableStateOf<String?>(null) }
    fun save(r: List<Pair<String, Boolean>>) = vm.prefs.update { it.copy(homeRows = HomeRows.encode(r)) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text("OK: mostrar u ocultar · mantén OK para moverla", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 13.sp)
        rows.forEach { (k, shown) ->
            val isMoving = moving == k
            ManageRow(
                highlight = isMoving,
                onClick = { if (isMoving) moving = null else save(HomeRows.toggle(rows, k)) },
                onLongClick = { moving = if (isMoving) null else k },
                modifier = Modifier.onPreviewKeyEvent { e ->
                    if (!isMoving || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val by = when (e.key) { Key.DirectionUp -> -1; Key.DirectionDown -> 1; else -> 0 }
                    if (by == 0) return@onPreviewKeyEvent false
                    save(HomeRows.move(rows, k, by)); true
                },
            ) {
                Text(if (isMoving) "☰" else "≡", color = ModernColors.TextDim, fontSize = 18.sp)
                Spacer(Modifier.width(12.dp))
                Text(HomeRows.label(k), color = if (shown) Color.White else ModernColors.TextDim, fontFamily = ModernFonts.Inter,
                    fontSize = 16.sp, modifier = Modifier.weight(1f))
                if (isMoving) {
                    Pill("↑", false) { save(HomeRows.move(rows, k, -1)) }
                    Spacer(Modifier.width(6.dp))
                    Pill("↓", false) { save(HomeRows.move(rows, k, 1)) }
                    Spacer(Modifier.width(10.dp))
                }
                Text(if (shown) "✓" else "", color = ModernColors.Accent, fontSize = 20.sp)
            }
        }
    }
}
