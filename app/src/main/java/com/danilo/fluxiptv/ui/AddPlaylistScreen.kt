package com.danilo.fluxiptv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.StalkerApi
import kotlinx.coroutines.launch

@Composable
fun AddPlaylistScreen(vm: MainViewModel, editing: Playlist?, canCancel: Boolean, onReceive: () -> Unit, onDone: () -> Unit) {
    var type by remember { mutableStateOf(editing?.type ?: PlaylistType.XTREAM) }
    var name by remember { mutableStateOf(editing?.name ?: "") }
    var url by remember { mutableStateOf(editing?.url ?: "") }
    var user by remember { mutableStateOf(editing?.username ?: "") }
    var pass by remember { mutableStateOf(editing?.password ?: "") }
    var epg by remember { mutableStateOf(editing?.epgUrl ?: "") }
    var ua by remember { mutableStateOf(editing?.userAgent ?: "") }
    var busy by remember { mutableStateOf(false) }
    var pluginsOpen by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    val scope = rememberCoroutineScope()

    fun build() = Playlist(
        id = editing?.id ?: 0,
        name = name.trim().ifEmpty { if (type == PlaylistType.XTREAM) "Xtream" else "Lista M3U" },
        type = type, url = url.trim(), username = user.trim(), password = pass.trim(),
        epgUrl = epg.trim(), userAgent = ua.trim(),
        lastUpdated = 0, lastEpgUpdated = 0,
    )

    Box(Modifier.fillMaxSize().statusBarsPadding().imePadding(), contentAlignment = Alignment.TopCenter) {
        Column(
            Modifier.widthIn(max = 560.dp).fillMaxWidth().verticalScroll(rememberScrollState()).padding(24.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            BrandLogo(30)
            Text(if (editing == null) "Agregar lista" else "Editar lista", color = Color.White, fontSize = 22.sp,
                fontWeight = FontWeight.Bold)

            if (editing == null) {
                Chip("🧩 No tengo lista: ver canales gratis", false) { pluginsOpen = true }
                if (pluginsOpen) PluginsDialog(vm) { pluginsOpen = false }
                Chip("📱 Escribir desde el celular (QR)", false, onReceive)
                Text("Ideal en TV: escaneas un código y escribes el usuario y la clave en el celular.",
                    color = FluxColors.TextDim, fontSize = 12.sp)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Xtream Codes", type == PlaylistType.XTREAM) { type = PlaylistType.XTREAM }
                Chip("M3U / M3U8", type == PlaylistType.M3U) { type = PlaylistType.M3U }
                Chip("Portal (MAC)", type == PlaylistType.STALKER) { type = PlaylistType.STALKER }
            }

            Field("Nombre (opcional)", name) { name = it }
            if (type == PlaylistType.XTREAM) {
                Field("Servidor (ej: http://dominio.com:8080)", url, KeyboardType.Uri) { url = it }
                Field("Usuario", user) { user = it }
                Field("Contraseña", pass, password = true) { pass = it }
            } else if (type == PlaylistType.STALKER) {
                Field("Dirección del portal", url, KeyboardType.Uri) { url = it }
                Field("MAC (ej. 00:1A:79:…)", user) { user = it }
                Text("La MAC que te dio el proveedor. Se guarda solo en este equipo.",
                    color = FluxColors.TextDim, fontSize = 12.sp)
            } else {
                Field("URL de la lista M3U", url, KeyboardType.Uri) { url = it }
            }
            Field(
                if (type == PlaylistType.XTREAM) "URL de EPG (opcional, se usa la del servidor)" else "URL de EPG XMLTV (opcional)",
                epg, KeyboardType.Uri,
            ) { epg = it }
            if (type != PlaylistType.STALKER) Field("User-Agent propio (opcional)", ua) { ua = it }

            error?.let { Text(it, color = FluxColors.Accent, fontSize = 14.sp) }

            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                TvButton(
                    enabled = !busy && url.isNotBlank() && (type == PlaylistType.M3U || (type == PlaylistType.STALKER && user.isNotBlank()) ||
                        (user.isNotBlank() && pass.isNotBlank())),
                    onClick = {
                        busy = true; error = null
                        scope.launch {
                            val p = if (type == PlaylistType.STALKER) {
                                StalkerApi.playlistFromForm(name, url, user, epg, editing?.id ?: 0).getOrElse {
                                    error = it.message; busy = false; return@launch
                                }
                            } else build()
                            val err = vm.repo.test(p)
                            if (err != null) { error = err; busy = false; return@launch }
                            if (editing == null) vm.repo.addPlaylist(p)
                            else {
                                vm.repo.updatePlaylist(p)
                                vm.setActive(p.id)
                                vm.repo.refreshIfNeeded(p.id, force = true)
                            }
                            busy = false
                            onDone()
                        }
                    },
                ) { Text(if (editing == null) "Conectar" else "Guardar") }
                if (canCancel) TvButton(onClick = onDone, enabled = !busy) { Text("Cancelar") }
                if (busy) CircularProgressIndicator(Modifier.size(22.dp), color = FluxColors.Accent, strokeWidth = 2.dp)
            }
            Spacer(Modifier.height(8.dp))
            Text(
                "La lista se guarda en el dispositivo y se abre al instante las próximas veces; se actualiza sola en segundo plano.",
                color = FluxColors.TextDim, fontSize = 13.sp,
            )
        }
    }
}

/** Con el teclado cerrado, arriba y abajo salen del campo. Sin esto el control queda atrapado en él */
@Composable
internal fun Modifier.leaveWithRemote(): Modifier {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    return onPreviewKeyEvent { e ->
        val way = when (e.key) {
            androidx.compose.ui.input.key.Key.DirectionDown -> androidx.compose.ui.focus.FocusDirection.Down
            androidx.compose.ui.input.key.Key.DirectionUp -> androidx.compose.ui.focus.FocusDirection.Up
            else -> return@onPreviewKeyEvent false
        }
        e.type == androidx.compose.ui.input.key.KeyEventType.KeyDown && focus.moveFocus(way)
    }
}

/** El visto del teclado pasa a lo que sigue: otro campo o el botón */
@Composable
internal fun nextOnDone(): androidx.compose.foundation.text.KeyboardActions {
    val focus = androidx.compose.ui.platform.LocalFocusManager.current
    return androidx.compose.foundation.text.KeyboardActions(onDone = { focus.moveFocus(androidx.compose.ui.focus.FocusDirection.Down) })
}

@Composable
internal fun Field(
    label: String, value: String, kb: KeyboardType = KeyboardType.Text, password: Boolean = false,
    onChange: (String) -> Unit,
) {
    OutlinedTextField(
        value = value, onValueChange = onChange, label = { Text(label) }, singleLine = true,
        modifier = Modifier.fillMaxWidth().leaveWithRemote(),
        shape = androidx.compose.foundation.shape.RoundedCornerShape(16.dp),
        keyboardActions = nextOnDone(),
        keyboardOptions = KeyboardOptions(keyboardType = if (password) KeyboardType.Password else kb, autoCorrectEnabled = false),
        visualTransformation = if (password) PasswordVisualTransformation() else androidx.compose.ui.text.input.VisualTransformation.None,
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = FluxColors.Accent, unfocusedBorderColor = FluxColors.GlassBorder,
            focusedLabelColor = FluxColors.Accent, cursorColor = FluxColors.Accent,
            focusedContainerColor = FluxColors.Glass, unfocusedContainerColor = FluxColors.Glass,
        ),
    )
}

@Composable
fun Chip(text: String, selected: Boolean, onClick: () -> Unit) {
    val shape = androidx.compose.foundation.shape.RoundedCornerShape(20.dp)
    FocusBox(onClick = onClick, shape = shape) { focused ->
        Text(
            text,
            color = if (selected) Color.Black else if (focused) Color.White else FluxColors.Text.copy(alpha = 0.75f),
            fontSize = 13.sp,
            fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
            maxLines = 1,
            modifier = Modifier
                .then(
                    if (selected) Modifier.background(FluxBrush.accentH, shape)
                    else Modifier.glass(shape)
                )
                .padding(horizontal = 16.dp, vertical = 9.dp),
        )
    }
}
