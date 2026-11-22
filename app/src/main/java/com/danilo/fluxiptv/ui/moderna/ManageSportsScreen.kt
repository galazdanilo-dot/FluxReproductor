package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.SportsBoard
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.navInset
import com.danilo.fluxiptv.ui.rememberNotificationPermission

/**
 * Gestionar Deportes: tus equipos (★ para quitar, campo para agregar) y las ligas: OK = mostrar u ocultar
 * su fila (★), mantener OK = moverla (arriba/abajo con el control o las flechas; OK para soltar).
 */
@Composable
fun ManageSportsScreen(vm: MainViewModel) {
    val ctx = LocalContext.current
    LaunchedEffect(Unit) { SportsPrefs.load(ctx) }
    val settings by vm.settings.collectAsState()
    val teams = remember(settings.myTeams) { settings.myTeams.split(',').map { it.trim() }.filter { it.isNotEmpty() } }
    var newTeam by remember { mutableStateOf("") }
    var moving by remember { mutableStateOf<String?>(null) }
    val askNotif = rememberNotificationPermission()
    fun saveTeams(list: List<String>) { askNotif(); vm.prefs.update { it.copy(myTeams = list.joinToString(", ")) } }
    var adding by remember { mutableStateOf(false) }
    fun add() {
        val more = newTeam.split(',').map { it.trim() }.filter { it.isNotEmpty() && it !in teams }
        if (more.isNotEmpty()) saveTeams(teams + more)
        newTeam = ""; adding = false
    }

    LazyColumn(
        Modifier.widthIn(max = 900.dp).padding(horizontal = 24.dp),
        contentPadding = PaddingValues(top = 6.dp, bottom = navInset() + 24.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        item(key = "h_teams") { Header("Tus equipos") }
        items(teams, key = { "t_$it" }) { t ->
            ManageRow(onClick = { saveTeams(teams - t) }) {
                Text("★", color = Color(0xFFFFCC00), fontSize = 18.sp)
                Spacer(Modifier.width(12.dp))
                Text(t, color = Color.White, fontFamily = ModernFonts.Inter, fontSize = 16.sp, modifier = Modifier.weight(1f))
                Text("OK para quitar", color = ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 12.sp)
            }
        }
        item(key = "add") {
            // en la tele el campo abre el teclado apenas recibe el foco: se muestra solo al pedirlo
            if (!adding) Pill("+ Agregar equipo", false) { adding = true }
            else Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                val fr = remember { androidx.compose.ui.focus.FocusRequester() }
                LaunchedEffect(Unit) { runCatching { fr.requestFocus() } }
                OutlinedTextField(
                    value = newTeam, onValueChange = { newTeam = it }, singleLine = true,
                    label = { Text("Equipo (ej: Colo-Colo, Chile)") }, modifier = Modifier.weight(1f).focusRequester(fr),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = ModernColors.Accent, cursorColor = ModernColors.Accent,
                        focusedTextColor = Color.White, unfocusedTextColor = Color.White),
                    keyboardOptions = androidx.compose.foundation.text.KeyboardOptions(imeAction = androidx.compose.ui.text.input.ImeAction.Done),
                    keyboardActions = androidx.compose.foundation.text.KeyboardActions(onDone = { add() }),
                )
                Spacer(Modifier.width(10.dp))
                Pill("Agregar", false) { add() }
                Spacer(Modifier.width(6.dp))
                Pill("Cancelar", false) { adding = false; newTeam = "" }
            }
        }
        item(key = "h_leagues") {
            Header("Ligas")
            Text("OK: mostrar u ocultar en Deportes · mantén OK para moverla", color = ModernColors.TextDim,
                fontFamily = ModernFonts.Inter, fontSize = 12.sp, modifier = Modifier.padding(start = 4.dp, bottom = 4.dp))
        }
        items(SportsPrefs.order, key = { "l_$it" }) { k ->
            val shown = k !in SportsPrefs.hidden
            val isMoving = moving == k
            val name = SportsBoard.leagueName(k, null)
            ManageRow(
                highlight = isMoving,
                onClick = { if (isMoving) moving = null else SportsPrefs.toggleHidden(ctx, k) },
                onLongClick = { moving = if (isMoving) null else k },
                modifier = Modifier.onPreviewKeyEvent { e ->
                    if (!isMoving || e.type != KeyEventType.KeyDown) return@onPreviewKeyEvent false
                    val by = when (e.key) { Key.DirectionUp -> -1; Key.DirectionDown -> 1; else -> 0 }
                    if (by == 0) return@onPreviewKeyEvent false
                    SportsPrefs.setOrder(ctx, SportsBoard.move(SportsPrefs.order, k, by)); true
                },
            ) {
                Text(if (isMoving) "☰" else "≡", color = ModernColors.TextDim, fontSize = 18.sp)
                Spacer(Modifier.width(12.dp))
                Leagues.leagueLogo(k)?.let { AsyncImage(model = it, contentDescription = null, modifier = Modifier.size(24.dp)) }
                    ?: Spacer(Modifier.size(24.dp))
                Spacer(Modifier.width(12.dp))
                Text(name, color = if (shown) Color.White else ModernColors.TextDim, fontFamily = ModernFonts.Inter, fontSize = 16.sp,
                    modifier = Modifier.weight(1f))
                if (isMoving) {
                    // en el celular no hay flechas: botones para subir y bajar
                    Pill("↑", false) { SportsPrefs.setOrder(ctx, SportsBoard.move(SportsPrefs.order, k, -1)) }
                    Spacer(Modifier.width(6.dp))
                    Pill("↓", false) { SportsPrefs.setOrder(ctx, SportsBoard.move(SportsPrefs.order, k, 1)) }
                    Spacer(Modifier.width(10.dp))
                }
                Text(if (shown) "★" else "☆", color = if (shown) Color(0xFFFFCC00) else ModernColors.TextDim, fontSize = 20.sp)
            }
        }
    }
}

@Composable
private fun Header(text: String) = Text(text.uppercase(), color = ModernColors.TextDim, fontFamily = ModernFonts.Inter,
    fontWeight = FontWeight.SemiBold, fontSize = 13.sp, letterSpacing = 1.sp, modifier = Modifier.padding(start = 4.dp, top = 14.dp, bottom = 4.dp))

@Composable
internal fun ManageRow(
    onClick: () -> Unit, modifier: Modifier = Modifier, onLongClick: (() -> Unit)? = null, highlight: Boolean = false,
    content: @Composable androidx.compose.foundation.layout.RowScope.() -> Unit,
) {
    val shape = RoundedCornerShape(14.dp)
    FocusBox(onClick = onClick, onLongClick = onLongClick, shape = shape, modifier = modifier.fillMaxWidth()) { focused ->
        Box(Modifier.fillMaxWidth().clip(shape).background(
            when { focused -> Color(0x33FFFFFF); highlight -> Color(0x330A84FF); Perf.lite -> Color(0xFF1C2430); else -> ModernColors.Surface }
        ).padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, content = content)
        }
    }
}
