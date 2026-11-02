package com.danilo.fluxiptv.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.UserStore

enum class PinMode { VERIFY, CREATE }

/** Pedido de PIN pendiente: al acertar se ejecuta [onSuccess] */
class PinPrompt(val mode: PinMode, val onSuccess: () -> Unit)

@Composable
fun PinDialog(store: UserStore, prompt: PinPrompt, onDismiss: () -> Unit) {
    var pin by remember { mutableStateOf("") }
    var pin2 by remember { mutableStateOf("") }
    var error by remember { mutableStateOf<String?>(null) }
    val create = prompt.mode == PinMode.CREATE

    fun submit() {
        if (create) {
            when {
                pin.length < 4 -> error = "El PIN debe tener 4 dígitos o más"
                pin != pin2 -> error = "Los PIN no coinciden"
                else -> { store.setPin(pin); store.unlock(); onDismiss(); prompt.onSuccess() }
            }
        } else {
            if (store.checkPin(pin)) { store.unlock(); onDismiss(); prompt.onSuccess() }
            else { error = "PIN incorrecto"; pin = "" }
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = FluxColors.Surface,
        title = { Text(if (create) "Crear PIN de control parental" else "🔒 Contenido bloqueado", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text(
                    if (create) "Este PIN protegerá las categorías que bloquees." else "Ingresa tu PIN para continuar.",
                    color = FluxColors.TextDim, fontSize = 13.sp,
                )
                Spacer(Modifier.height(10.dp))
                PinField(pin, if (create) "Nuevo PIN" else "PIN") { pin = it.filter(Char::isDigit).take(8); error = null }
                if (create) {
                    Spacer(Modifier.height(8.dp))
                    PinField(pin2, "Repetir PIN") { pin2 = it.filter(Char::isDigit).take(8); error = null }
                }
                error?.let { Spacer(Modifier.height(6.dp)); Text(it, color = FluxColors.Live, fontSize = 13.sp) }
            }
        },
        confirmButton = { TvButton(onClick = { submit() }) { Text(if (create) "Guardar" else "Desbloquear") } },
        dismissButton = { TvButton(onClick = onDismiss) { Text("Cancelar") } },
    )
}

@Composable
private fun PinField(value: String, label: String, onChange: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = onChange, singleLine = true, label = { Text(label) },
        visualTransformation = PasswordVisualTransformation(),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
        modifier = Modifier.fillMaxWidth(),
        colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent),
    )
}
