package com.danilo.fluxiptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.UserStore

val ProfileColors = listOf(
    Color(0xFF00D4FF), Color(0xFF8B5CF6), Color(0xFFFF4D5A), Color(0xFF00E68A), Color(0xFFFFC233), Color(0xFFFF4FD8),
)

@Composable
fun Avatar(p: UserStore.Profile, size: Int = 64) {
    Box(
        Modifier.size(size.dp).background(ProfileColors[p.color % ProfileColors.size], RoundedCornerShape((size / 4).dp)),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (p.kids) "🧸" else p.name.take(1).uppercase(), color = Color.Black, fontSize = (size * 0.45f).sp, fontWeight = FontWeight.Black)
    }
}

/** "¿Quién está viendo?" al abrir la app (solo si hay más de un perfil) */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfilePickerScreen(vm: MainViewModel, onPicked: () -> Unit) {
    val tick by vm.store.changes.collectAsState()
    val profiles = remember(tick) { vm.store.profiles() }
    val first = remember { FocusRequester() }
    LaunchedEffect(Unit) {
        runCatching { first.requestFocus() }
        kotlinx.coroutines.delay(350); runCatching { first.requestFocus() }   // si recién se cierra el cuadro de entrar a la cuenta
    }
    Column(
        Modifier.fillMaxSize().statusBarsPadding().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.Center,
    ) {
        BrandLogo(26)
        Spacer(Modifier.height(18.dp))
        Text("¿Quién está viendo?", color = Color.White, fontSize = 26.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(24.dp))
        FlowRow(horizontalArrangement = Arrangement.spacedBy(18.dp), verticalArrangement = Arrangement.spacedBy(18.dp)) {
            profiles.forEachIndexed { i, p ->
                FocusBox(
                    onClick = { vm.switchProfile(p, onPicked) },
                    scaleOnFocus = 1.08f, shape = RoundedCornerShape(20.dp),
                    modifier = if (p.id == vm.store.activeProfile) Modifier.focusRequester(first) else Modifier,
                ) { _ ->
                    Column(Modifier.padding(12.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Avatar(p, 88)
                        Spacer(Modifier.height(8.dp))
                        Text(p.name, color = Color.White, fontSize = 15.sp)
                    }
                }
            }
        }
    }
}

/** Ajustes → Perfiles */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ProfilesSettings(vm: MainViewModel) {
    val tick by vm.store.changes.collectAsState()
    val profiles = remember(tick) { vm.store.profiles() }
    var editing by remember { mutableStateOf<UserStore.Profile?>(null) }
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        profiles.forEach { p ->
            FocusBox(onClick = { editing = p }, shape = RoundedCornerShape(16.dp), selected = p.id == vm.store.activeProfile) { _ ->
                Column(Modifier.padding(10.dp).widthIn(min = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                    Avatar(p, 54)
                    Spacer(Modifier.height(6.dp))
                    Text(p.name + if (p.id == vm.store.activeProfile) " ✓" else "", color = Color.White, fontSize = 13.sp)
                    if (p.kids) Text("Infantil", color = FluxColors.TextDim, fontSize = 11.sp)
                }
            }
        }
        FocusBox(onClick = { editing = UserStore.Profile(-1, "", false, profiles.size % ProfileColors.size) }, shape = RoundedCornerShape(16.dp)) { _ ->
            Column(Modifier.padding(10.dp).widthIn(min = 80.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                Box(Modifier.size(54.dp).background(FluxColors.Glass, RoundedCornerShape(14.dp)), contentAlignment = Alignment.Center) {
                    Text("+", color = Color.White, fontSize = 28.sp)
                }
                Spacer(Modifier.height(6.dp))
                Text("Nuevo perfil", color = Color.White, fontSize = 13.sp)
            }
        }
    }
    editing?.let { p -> ProfileDialog(vm, p) { editing = null } }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ProfileDialog(vm: MainViewModel, p: UserStore.Profile, onClose: () -> Unit) {
    var name by remember { mutableStateOf(p.name) }
    var kids by remember { mutableStateOf(p.kids) }
    var color by remember { mutableStateOf(p.color) }
    val isNew = p.id < 0
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = FluxColors.Surface,
        title = { Text(if (isNew) "Nuevo perfil" else "Perfil", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = name, onValueChange = { name = it.take(20) }, singleLine = true, label = { Text("Nombre") },
                    modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent),
                )
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    ProfileColors.forEachIndexed { i, c ->
                        FocusBox(onClick = { color = i }, shape = CircleShape, selected = color == i) { _ ->
                            Box(Modifier.padding(4.dp).size(26.dp).background(c, CircleShape))
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                if (p.id != 0L) FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("Adulto", !kids) { kids = false }
                    Chip("🧸 Infantil", kids) { kids = true }
                }
                if (kids) Text(
                    "En el perfil infantil las categorías con 🔒 nunca se muestran, y para salir del perfil o entrar a Ajustes se pide el PIN.",
                    color = FluxColors.TextDim, fontSize = 12.sp, modifier = Modifier.padding(top = 6.dp),
                )
            }
        },
        confirmButton = {
            Row {
                if (!isNew && p.id != vm.store.activeProfile) TvButton(onClick = {
                    vm.switchProfile(p) {}; onClose()
                }) { Text("Usar") }
                TvButton(onClick = {
                    if (name.isNotBlank()) {
                        val saved = vm.store.upsertProfile(p.copy(name = name.trim(), kids = kids, color = color))
                        if (kids && !vm.store.hasPin()) vm.pinPrompt.value = PinPrompt(PinMode.CREATE) {}
                        if (isNew) vm.switchProfile(saved) {}
                        onClose()
                    }
                }) { Text("Guardar") }
            }
        },
        dismissButton = {
            Row {
                if (!isNew && p.id != 0L) TvButton(onClick = { vm.requirePin { vm.store.deleteProfile(p.id) }; onClose() }) { Text("Eliminar") }
                TvButton(onClick = onClose) { Text("Cancelar") }
            }
        },
    )
}
