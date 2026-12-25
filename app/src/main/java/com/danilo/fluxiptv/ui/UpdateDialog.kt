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
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Repository
import com.danilo.fluxiptv.data.Updater
import kotlinx.coroutines.launch

@Composable
fun UpdateDialog(info: Updater.Info, onLater: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var progress by remember { mutableStateOf<Float?>(null) }
    var error by remember { mutableStateOf<String?>(null) }
    var needsPermission by remember { mutableStateOf(false) }

    fun start() {
        if (progress != null) return
        if (!Updater.canInstall(ctx)) {
            needsPermission = true
            if (!Updater.openInstallPermission(ctx)) error = "Este equipo no deja abrir el permiso desde aquí. Actívalo en Ajustes de Android → Aplicaciones."
            return
        }
        needsPermission = false
        progress = 0f; error = null
        scope.launch {
            try {
                val apk = Updater.download(ctx, info) { progress = it }
                Updater.install(ctx, apk)
                // si se cancela en el instalador, el aviso sigue aquí para intentarlo otra vez
                progress = null
            } catch (e: kotlinx.coroutines.CancellationException) { throw e
            } catch (e: Exception) {
                error = Repository.friendly(e); progress = null
            }
        }
    }

    // al volver de dar el permiso sigue sola
    var resumed by remember { mutableStateOf(0) }
    androidx.lifecycle.compose.LifecycleResumeEffect(Unit) {
        resumed++
        if (needsPermission && Updater.canInstall(ctx)) start()
        onPauseOrDispose { }
    }
    val first = remember { androidx.compose.ui.focus.FocusRequester() }
    // los botones se quitan durante la descarga: al volver del instalador o tras un error hay que marcar uno otra vez
    androidx.compose.runtime.LaunchedEffect(progress == null, resumed) {
        if (progress == null) { kotlinx.coroutines.delay(150); runCatching { first.requestFocus() } }
    }

    AlertDialog(
        onDismissRequest = { if (progress == null) onLater() },
        containerColor = FluxColors.Surface,
        title = { Text("Nueva versión ${info.versionName}", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Tienes la ${Updater.currentVersionName(ctx)}.", color = FluxColors.TextDim, fontSize = 13.sp)
                if (info.notes.isNotBlank()) { Spacer(Modifier.height(8.dp)); Text(info.notes, color = FluxColors.Text, fontSize = 14.sp,
                    maxLines = 8, overflow = androidx.compose.ui.text.style.TextOverflow.Ellipsis) }
                progress?.let {
                    Spacer(Modifier.height(12.dp))
                    Text("Descargando… ${(it * 100).toInt()}%", color = FluxColors.Accent, fontSize = 13.sp)
                    LinearProgressIndicator(progress = { it }, modifier = Modifier.fillMaxWidth(), color = FluxColors.Accent)
                }
                if (needsPermission) {
                    Spacer(Modifier.height(8.dp))
                    Text("Solo la primera vez: activa el permiso para ${com.danilo.fluxiptv.AppIdentity.NAME} y vuelve con Atrás. La descarga empieza sola.",
                        color = FluxColors.Good, fontSize = 13.sp)
                }
                error?.let { Spacer(Modifier.height(8.dp)); Text(it, color = FluxColors.Live, fontSize = 13.sp) }
            }
        },
        confirmButton = { if (progress == null) TvButton(onClick = { start() }, modifier = Modifier.focusRequester(first)) { Text("Actualizar") } },
        dismissButton = { if (progress == null) TvButton(onClick = onLater) { Text("Más tarde") } },
    )
}

/** Versión nueva en MediaFire: se instala con Downloader (MediaFire no deja bajarla desde la app) */
@Composable
fun NewVersionDialog(onLater: () -> Unit) {
    val ctx = LocalContext.current
    val downloader = remember { ctx.packageManager.getLaunchIntentForPackage("com.esaba.downloader") }
    AlertDialog(
        onDismissRequest = onLater,
        containerColor = FluxColors.Surface,
        title = { Text("Hay una versión nueva de Flux Reproductor", fontWeight = FontWeight.Bold) },
        text = {
            Column {
                Text("Tienes la ${Updater.currentVersionName(ctx)}.", color = FluxColors.TextDim, fontSize = 13.sp)
                Spacer(Modifier.height(8.dp))
                Text("Para instalarla abre Downloader y escribe el código", color = FluxColors.Text, fontSize = 14.sp)
                Text(com.danilo.fluxiptv.data.MediaFireUpdate.DOWNLOADER_CODE, color = FluxColors.Accent, fontSize = 28.sp, fontWeight = FontWeight.Bold)
                Text("Tus listas y ajustes se mantienen.", color = FluxColors.TextDim, fontSize = 13.sp)
            }
        },
        confirmButton = {
            if (downloader != null) TvButton(onClick = {
                try { ctx.startActivity(downloader.addFlags(android.content.Intent.FLAG_ACTIVITY_NEW_TASK)) } catch (_: Exception) {}
                onLater()
            }) { Text("Abrir Downloader") }
        },
        dismissButton = { TvButton(onClick = onLater) { Text(if (downloader != null) "Más tarde" else "Entendido") } },
    )
}
