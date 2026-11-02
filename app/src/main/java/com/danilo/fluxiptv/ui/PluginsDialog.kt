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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.danilo.fluxiptv.data.Plugins
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Catálogo de fuentes gratis + instalar plugins desde una URL. */
@Composable
fun PluginsDialog(vm: MainViewModel, onClose: () -> Unit) {
    val scope = rememberCoroutineScope()
    val playlists by vm.playlists.collectAsState()
    val installed = remember(playlists) { playlists.orEmpty().map { it.url.trim() }.toHashSet() }
    var busy by remember { mutableStateOf<String?>(null) }
    var msg by remember { mutableStateOf<String?>(null) }
    var pluginUrl by remember { mutableStateOf("") }
    var plugin by remember { mutableStateOf<Plugins.Plugin?>(null) }
    val focus = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(100); runCatching { focus.requestFocus() } }

    fun add(s: Plugins.Source) {
        if (busy != null) return
        busy = s.url; msg = null
        scope.launch {
            val p = Plugins.toPlaylist(s)
            val err = vm.repo.test(p)
            if (err != null) msg = "❌ ${s.name}: $err"
            else {
                vm.repo.addPlaylist(p)   // queda como lista activa y se carga sola
                msg = "✓ ${s.name} agregada. Se está cargando…"
            }
            busy = null
        }
    }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 620.dp).fillMaxWidth(0.94f).padding(vertical = 16.dp)
                    .background(FluxColors.Surface, RoundedCornerShape(20.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text("🧩 Plugins y fuentes gratis", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Text(
                    "Canales legales y gratuitos. Cada fuente se agrega como una lista más: cambia entre tus listas en Ajustes → Listas.",
                    color = FluxColors.TextDim, fontSize = 13.sp,
                )
                msg?.let { Text(it, color = if (it.startsWith("✓")) FluxColors.Good else FluxColors.Live, fontSize = 13.sp) }

                Plugins.catalog.forEachIndexed { i, s ->
                    SourceRow(s, installed.contains(s.url), busy == s.url, if (i == 0) Modifier.focusRequester(focus) else Modifier) { add(s) }
                }

                Spacer(Modifier.height(8.dp))
                SectionTitle("Instalar plugin desde URL")
                Text(
                    "Pega la dirección de un plugin (.json) o de una lista M3U. Instala solo plugins de fuentes en las que confíes.",
                    color = FluxColors.TextDim, fontSize = 13.sp,
                )
                OutlinedTextField(
                    value = pluginUrl, onValueChange = { pluginUrl = it }, singleLine = true,
                    label = { Text("URL del plugin") }, modifier = Modifier.fillMaxWidth(),
                    colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    TvButton(enabled = pluginUrl.startsWith("http") && busy == null, onClick = {
                        busy = "plugin"; msg = null; plugin = null
                        scope.launch {
                            try { plugin = Plugins.fetch(pluginUrl) } catch (e: Exception) {
                                msg = "❌ " + (e.message ?: "No se pudo leer el plugin")
                            }
                            busy = null
                        }
                    }) { Text(if (busy == "plugin") "Leyendo…" else "Ver plugin") }
                    TvButton(onClick = onClose) { Text("Cerrar") }
                }
                plugin?.let { pl ->
                    Text(pl.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    if (pl.description.isNotBlank()) Text(pl.description, color = FluxColors.TextDim, fontSize = 13.sp)
                    pl.sources.forEach { s -> SourceRow(s, installed.contains(s.url), busy == s.url, Modifier) { add(s) } }
                }
            }
        }
    }
}

@Composable
private fun SourceRow(s: Plugins.Source, added: Boolean, loading: Boolean, modifier: Modifier, onAdd: () -> Unit) {
    FocusBox(onClick = { if (!added) onAdd() }, modifier = modifier.fillMaxWidth(), shape = RoundedCornerShape(14.dp)) { focused ->
        Row(
            Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp)).padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(s.icon, fontSize = 24.sp)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(s.name, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                if (s.description.isNotBlank()) Text(s.description, color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 2)
                if (s.epg.isNotBlank()) Text("Incluye guía de programación", color = FluxColors.Accent, fontSize = 11.sp)
            }
            Spacer(Modifier.width(8.dp))
            Text(
                when { added -> "✓ Agregada"; loading -> "Probando…"; else -> "＋ Agregar" },
                color = if (added) FluxColors.Good else if (focused) Color.White else FluxColors.Accent,
                fontSize = 13.sp, fontWeight = FontWeight.Bold,
            )
        }
    }
}
