package com.danilo.fluxiptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material.icons.outlined.FiberManualRecord
import androidx.compose.material.icons.outlined.StopCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Recorder
import com.danilo.fluxiptv.player.PlayerActivity
import java.io.File

/** Programas grabados, grabaciones programadas y la que está en curso */
@Composable
fun RecordingsScreen(vm: MainViewModel, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val tick by Recorder.changes.collectAsState()
    val activeRec by Recorder.active.collectAsState()
    val active by vm.active.collectAsState()
    val files = remember(tick) { Recorder.recordings(ctx) }
    val jobs = remember(tick) { Recorder.scheduled(ctx) }
    var deleting by remember { mutableStateOf<File?>(null) }
    var refresh by remember { mutableStateOf(0) }
    val shownFiles = remember(files, refresh) { files.filter { it.exists() } }

    Column(Modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 14.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(vertical = 8.dp)) {
            TvIconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = Color.White) }
            Column(Modifier.weight(1f)) {
                Text("Grabaciones", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text("Se guardan en: " + (if (runCatching { android.os.Environment.isExternalStorageRemovable(Recorder.folder(ctx)) }.getOrDefault(false))
                    "pendrive / tarjeta" else "memoria interna") + " · " +
                    "libre %.1f GB".format(Recorder.freeSpaceGb(ctx)), color = FluxColors.TextDim, fontSize = 12.sp)
            }
        }
        LazyColumn(contentPadding = PaddingValues(bottom = navInset()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            activeRec?.let { r ->
                item(key = "now") {
                    Row(
                        Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(14.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("● GRABANDO AHORA", color = FluxColors.Live, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Text(r.title, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                            Text("${r.channel} · hasta ${hhmm(r.end)}", color = FluxColors.TextDim, fontSize = 12.sp)
                        }
                        TvButton(onClick = { Recorder.cancel(ctx, r) }) { Text("Detener") }
                    }
                }
            }
            val pending = jobs.filter { it.id != activeRec?.id }
            if (pending.isNotEmpty()) {
                item(key = "jt") { Text("Programadas", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
                items(pending, key = { "j" + it.id }) { j ->
                    Row(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(j.title, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${dayLabel(j.start)} ${hhmm(j.start)} - ${hhmm(j.end)} · ${j.channel}", color = FluxColors.TextDim, fontSize = 12.sp)
                        }
                        TvButton(onClick = { Recorder.cancel(ctx, j) }) { Text("Cancelar") }
                    }
                }
            }
            item(key = "ft") { Text("Grabadas", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 6.dp)) }
            if (shownFiles.isEmpty()) item(key = "none") {
                Text("Todavía no hay grabaciones. En la Guía o en Buscar → En la guía, elige un programa y toca Grabar.",
                    color = FluxColors.TextDim, fontSize = 13.sp)
            }
            items(shownFiles, key = { "f" + it.absolutePath }) { f ->
                val shape = RoundedCornerShape(16.dp)
                FocusBox(
                    onClick = {
                        val pid = active?.id ?: return@FocusBox
                        PlayerActivity.startQueue(ctx, pid, listOf(f.nameWithoutExtension), listOf(android.net.Uri.fromFile(f).toString()),
                            listOf("rec:${f.name}"), 0, null)
                    },
                    onLongClick = { deleting = f },
                    shape = shape, modifier = Modifier.fillMaxWidth().glass(shape),
                ) { _ ->
                    Column(Modifier.padding(12.dp)) {
                        Text(f.nameWithoutExtension.drop(17), color = Color.White, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                        Text(f.nameWithoutExtension.take(16).replace('-', ':').replaceFirst(':', '-').replaceFirst(':', '-') +
                            " · %.0f MB · mantén presionado para borrar".format(f.length() / 1_048_576.0),
                            color = FluxColors.TextDim, fontSize = 12.sp)
                    }
                }
            }
        }
    }

    deleting?.let { f ->
        AlertDialog(
            onDismissRequest = { deleting = null },
            containerColor = FluxColors.Surface,
            title = { Text("Borrar grabación") },
            text = { Text(f.nameWithoutExtension) },
            confirmButton = { TvButton(onClick = { f.delete(); deleting = null; refresh++; Recorder.bump() }) { Text("Borrar") } },
            dismissButton = { TvButton(onClick = { deleting = null }) { Text("Cancelar") } },
        )
    }
}

/** Botón "Grabar" para los diálogos de programa (Guía y Buscar) */
@Composable
fun RecordButton(pid: Long, streamId: String, categoryChannel: String, title: String, start: Long, stop: Long) {
    val ctx = LocalContext.current
    val tick by Recorder.changes.collectAsState()
    val askNotif = rememberNotificationPermission()
    val now = System.currentTimeMillis()
    if (stop <= now) return
    val already = remember(tick) { Recorder.isScheduled(ctx, pid, streamId, start) }
    TvButton(onClick = {
        if (already) Recorder.scheduled(ctx).firstOrNull { it.pid == pid && it.streamId == streamId && it.start == start }?.let { Recorder.cancel(ctx, it) }
        else {
            askNotif()
            Recorder.schedule(
                ctx,
                com.danilo.fluxiptv.data.RecJob(
                    id = (System.currentTimeMillis() % Int.MAX_VALUE), pid = pid, streamId = streamId, channel = categoryChannel,
                    title = title, start = maxOf(start, now), end = stop + 2 * 60_000L,
                ),
            )
            android.widget.Toast.makeText(
                ctx, if (start <= now) "Grabando hasta las ${hhmm(stop)}" else "Se grabará ${dayLabel(start)} a las ${hhmm(start)}",
                android.widget.Toast.LENGTH_SHORT,
            ).show()
        }
    }) { com.danilo.fluxiptv.ui.moderna.IconText(if (already) Icons.Outlined.StopCircle else Icons.Outlined.FiberManualRecord, if (already) "No grabar" else "Grabar") }
}

/** Muestra el informe de errores (para fotografiarlo o compartirlo) */
@Composable
fun CrashDialog(onClose: () -> Unit) {
    val ctx = LocalContext.current
    val text = remember { com.danilo.fluxiptv.data.CrashLog.read(ctx) }
    AlertDialog(
        onDismissRequest = onClose,
        containerColor = FluxColors.Surface,
        title = { Text(if (text.isBlank()) "Sin errores registrados ✓" else "🩺 La app se cerró inesperadamente") },
        text = {
            Column(Modifier.height(if (text.isBlank()) 40.dp else 360.dp).verticalScroll(androidx.compose.foundation.rememberScrollState())) {
                Text(
                    if (text.isBlank()) "No hay cierres inesperados guardados." else "Sácale una foto o compártelo para corregir el problema:\n\n$text",
                    color = FluxColors.Text, fontSize = 11.sp, lineHeight = 14.sp,
                )
            }
        },
        confirmButton = {
            Row {
                if (text.isNotBlank()) TvButton(onClick = {
                    val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                        .putExtra(android.content.Intent.EXTRA_TEXT, text)
                    try { ctx.startActivity(android.content.Intent.createChooser(send, "Compartir informe")) } catch (_: Exception) {}
                }) { Text("Compartir") }
                if (text.isNotBlank()) TvButton(onClick = { com.danilo.fluxiptv.data.CrashLog.clear(ctx); onClose() }) { Text("Borrar") }
                TvButton(onClick = onClose) { Text("Cerrar") }
            }
        },
    )
}
