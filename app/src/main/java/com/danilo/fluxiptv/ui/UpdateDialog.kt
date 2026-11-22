package com.danilo.fluxiptv.ui

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Repository
import com.danilo.fluxiptv.data.Updater
import kotlinx.coroutines.launch

@Composable
fun UpdateDialog(info: Updater.Info, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var needsPermission by remember { mutableStateOf(false) }

    fun start() {
        if (!Updater.canInstall(ctx)) { needsPermission = true; Updater.openInstallPermission(ctx); return }
        progress = 0f; error = null
        scope.launch {
            try {
                val apk = Updater.download(ctx, info) { progress = it }
                Updater.install(ctx, apk)
                onDismiss()
            } catch (e: Exception) {
                error = Repository.friendly(e); progress = null
            }
        }
    }

    AlertDialog(
        onDismissRequest = { if (progress == null) onDismiss() },
        containerColor = FluxColors.Surface,
        title = { Text("Nueva versión ${info.versionName}", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Tienes la ${Updater.currentVersionName(ctx)}.", color = FluxColors.TextDim, fontSize = 13.sp)
                if (info.notes.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(info.notes, color = FluxColors.Text, fontSize = 14.sp) }
                progress?.let {
                    Spacer(Modifier.height(12.dp))
                    Text("Descargando… ${(it * 100).toInt()}%", color = FluxColors.Accent, fontSize = 13.sp)
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = FluxColors.Accent)
                }
                if (needsPermission) {
                    Spacer(Modifier.height(8.dp))
                    Text("Activa \"Permitir de esta fuente\" para Flux Reproductor, vuelve y toca Actualizar otra vez.",
                        color = FluxColors.Good, fontSize = 13.sp)
                }
                error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = FluxColors.Live, fontSize = 13.sp) }
            }
        },
        confirmButton = { if (progress == null) TvButton(onClick = { start() }) { Text("Actualizar") } },
        dismissButton = { if (progress == null) TvButton(onClick = onDismiss) { Text("Más tarde") } },
    )
}
