package com.danilo.fluxiptv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.heightIn
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Box
import androidx.compose.ui.focus.focusRequester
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
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.masterMembers
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
private fun Label(t: String) = Text(t, color = FluxColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))

internal fun fmtDate(t: Long): String =
    if (t <= 0) "nunca" else SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(t))

/** Menú "Mis listas": todas las listas, cambiar la que se usa, agregar, plugins, etc. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ListsDialog(
    vm: MainViewModel, playlists: List<Playlist>, activeId: Long?,
    onAdd: () -> Unit, onEdit: (Playlist) -> Unit, onReceive: () -> Unit, onPlugins: () -> Unit,
    onDelete: (Playlist) -> Unit, onClose: () -> Unit,
) {
    val focus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(100); runCatching { focus.requestFocus() } }
    androidx.compose.ui.window.Dialog(
        onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false),
    ) {
        Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth(0.94f).padding(vertical = 16.dp)
                    .background(FluxColors.Surface, RoundedCornerShape(20.dp))
                    .verticalScroll(rememberScrollState())
                    .padding(20.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Text("📂 Mis listas", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.focusRequester(focus)) { Chip("+ Agregar lista", false, onAdd) }
                    Chip("🧩 Plugins y canales gratis", false, onPlugins)
                    Chip("📱 Recibir desde el celular (QR)", false, onReceive)
                }
                if (playlists.isEmpty()) Label("Aún no tienes listas.")
                val scope = androidx.compose.runtime.rememberCoroutineScope()
                val normal = playlists.filter { it.type != PlaylistType.MASTER }
                if (normal.size >= 2 && playlists.none { it.type == PlaylistType.MASTER }) {
                    Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(14.dp)) {
                        Text("⭐ Lista maestra", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Label("Junta todas tus listas y plugins en una sola: categorías de todas, una sola guía, favoritos y zapping entre todos los canales.")
                        Spacer(Modifier.height(8.dp))
                        Chip("Crear lista maestra", false) {
                            scope.launch { vm.repo.saveMaster(normal.map { it.id }); onClose() }
                        }
                    }
                }
                playlists.forEach { p ->
                    val inUse = p.id == activeId
                    Column(
                        Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp))
                            .then(if (inUse) Modifier.border(2.dp, FluxColors.Accent, RoundedCornerShape(16.dp)) else Modifier)
                            .padding(14.dp),
                    ) {
                        Text(p.name + if (inUse) "  · en uso" else "", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.SemiBold)
                        Text(
                            typeLabel(p.type) + " · actualizada: " + fmtDate(p.lastUpdated),
                            color = FluxColors.TextDim, fontSize = 12.sp,
                        )
                        if (p.type == PlaylistType.MASTER) {
                            val members = p.masterMembers()
                            Spacer(Modifier.height(6.dp))
                            Text("Listas incluidas (toca para quitar o agregar):", color = FluxColors.TextDim, fontSize = 12.sp)
                            Spacer(Modifier.height(6.dp))
                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                normal.forEach { m ->
                                    val inside = m.id in members
                                    Chip((if (inside) "✓ " else "+ ") + m.name, inside) {
                                        val next = if (inside) members - m.id else members + m.id
                                        scope.launch {
                                            vm.repo.saveMaster(next, p)
                                            if (inInUse(activeId, p)) vm.repo.refreshIfNeeded(p.id, force = true)
                                        }
                                    }
                                }
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            if (!inUse) Chip("▶ Usar esta", false) { vm.setActive(p.id); onClose() }
                            Chip("Actualizar", false) { vm.repo.refreshIfNeeded(p.id, force = true) }
                            if (p.type != PlaylistType.MASTER) Chip("Editar", false) { onEdit(p) }
                            Chip("Eliminar", false) { onDelete(p) }
                        }
                    }
                }
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    TvButton(onClick = onClose) { Text("Cerrar") }
                }
            }
        }
    }
}

internal fun typeLabel(t: String) = when (t) {
    PlaylistType.XTREAM -> "Xtream"
    PlaylistType.MASTER -> "Lista maestra"
    PlaylistType.STALKER -> "Portal (MAC)"
    else -> "M3U"
}

private fun inInUse(activeId: Long?, p: Playlist) = activeId == p.id

/** Ordenar favoritos (▲ ▼) y ponerles nombre, número y logo propios */
@Composable
internal fun FavOrganizerDialog(vm: MainViewModel, pid: Long, onClose: () -> Unit) {
    val favs by vm.live.favorites.collectAsState()
    var editing by remember { mutableStateOf<com.danilo.fluxiptv.data.Stream?>(null) }
    fun move(i: Int, d: Int) {
        val ids = favs.map { it.streamId }.toMutableList()
        val j = i + d
        if (j !in ids.indices) return
        val t = ids[i]; ids[i] = ids[j]; ids[j] = t
        vm.store.setFavOrder(pid, ids)
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 640.dp).fillMaxWidth(0.94f).padding(vertical = 16.dp)
                    .background(FluxColors.Surface, RoundedCornerShape(20.dp)).padding(20.dp),
            ) {
                Text("★ Ordenar favoritos", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Label("▲ ▼ para mover. ✏️ para cambiar nombre, número o logo. El orden se usa en Inicio, Favoritos y el cambio de canal.")
                Spacer(Modifier.height(10.dp))
                val ed = editing
                if (ed != null) {
                    val cur = remember(ed.streamId) { vm.store.edits(pid)[ed.streamId] }
                    var name by remember(ed.streamId) { mutableStateOf(cur?.name ?: "") }
                    var num by remember(ed.streamId) { mutableStateOf(vm.store.favNumbers(pid)[ed.streamId]?.toString() ?: "") }
                    var logo by remember(ed.streamId) { mutableStateOf(cur?.logo ?: "") }
                    val colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent)
                    Text("Editando: ${ed.name}", color = FluxColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    OutlinedTextField(name, { name = it }, singleLine = true, label = { Text("Nombre (vacío = original)") },
                        modifier = Modifier.fillMaxWidth(), colors = colors)
                    OutlinedTextField(num, { num = it.filter(Char::isDigit).take(4) }, singleLine = true, label = { Text("Número") },
                        modifier = Modifier.fillMaxWidth(), colors = colors)
                    OutlinedTextField(logo, { logo = it }, singleLine = true, label = { Text("URL del logo (vacío = original)") },
                        modifier = Modifier.fillMaxWidth(), colors = colors)
                    Spacer(Modifier.height(8.dp))
                    Row {
                        TvButton(onClick = {
                            vm.store.setEdit(pid, ed.streamId, name, logo)
                            vm.store.setFavNumber(pid, ed.streamId, num.toIntOrNull())
                            editing = null
                        }) { Text("Guardar", fontWeight = FontWeight.Bold) }
                        TvButton(onClick = { editing = null }) { Text("Cancelar") }
                    }
                } else {
                    if (favs.isEmpty()) Label("Aún no tienes canales favoritos. Mantén OK sobre un canal para agregarlo.")
                    androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 460.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        items(favs.size, key = { favs[it].streamId }) { i ->
                            val f = favs[i]
                            Row(
                                Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(if (f.num > 0) f.num.toString() else "–", color = FluxColors.Accent, fontSize = 13.sp,
                                    fontWeight = FontWeight.Bold, modifier = Modifier.width(44.dp))
                                Logo(f.logo, Modifier.size(width = 52.dp, height = 32.dp), fallback = f.name)
                                Spacer(Modifier.width(10.dp))
                                Text(f.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.weight(1f))
                                TvIconButton(onClick = { move(i, -1) }) { Text("▲", color = Color.White) }
                                TvIconButton(onClick = { move(i, +1) }) { Text("▼", color = Color.White) }
                                TvIconButton(onClick = { editing = f }) { Text("✏️") }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TvButton(onClick = onClose) { Text("Listo") } }
            }
        }
    }
}

/** Canales que fallan (ofrece ocultarlos) o canales ocultos (para volver a mostrarlos) */
@Composable
internal fun ChannelSetDialog(vm: MainViewModel, pid: Long, failed: Boolean, onClose: () -> Unit) {
    val tick by vm.store.changes.collectAsState()
    val ids = remember(tick) { if (failed) vm.store.failures(pid).entries.sortedByDescending { it.value }.map { it.key } else vm.store.hiddenChannels(pid).toList() }
    val counts = remember(tick) { vm.store.failures(pid) }
    val streams by androidx.compose.runtime.produceState<List<com.danilo.fluxiptv.data.Stream>>(emptyList(), ids) {
        value = if (ids.isEmpty()) emptyList()
        else vm.repo.library.listByIds(pid, com.danilo.fluxiptv.data.Kind.LIVE, ids).let { l -> val m = l.associateBy { it.streamId }; ids.mapNotNull { m[it] } }
    }
    androidx.compose.ui.window.Dialog(onDismissRequest = onClose,
        properties = androidx.compose.ui.window.DialogProperties(usePlatformDefaultWidth = false)) {
        Box(Modifier.fillMaxSize().background(Color(0xCC000000)), contentAlignment = Alignment.Center) {
            Column(
                Modifier.widthIn(max = 600.dp).fillMaxWidth(0.94f).padding(vertical = 16.dp)
                    .background(FluxColors.Surface, RoundedCornerShape(20.dp)).padding(20.dp),
            ) {
                Text(if (failed) "⚠ Canales que fallan" else "🚫 Canales ocultos", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                Label(
                    if (failed) "Canales que no se pudieron ver. Ocúltalos para no pasar por ellos al cambiar de canal; si un canal vuelve a funcionar, sale solo de esta lista."
                    else "Canales que ocultaste. No aparecen en las listas ni al cambiar de canal."
                )
                Spacer(Modifier.height(10.dp))
                if (streams.isEmpty()) Label(if (failed) "Ningún canal ha fallado. 👍" else "No hay canales ocultos.")
                if (failed && streams.size > 1) Row {
                    TvButton(onClick = { streams.forEach { vm.store.setChannelHidden(pid, it.streamId, true); vm.store.clearFailure(pid, it.streamId) } }) {
                        Text("Ocultar todos")
                    }
                }
                androidx.compose.foundation.lazy.LazyColumn(Modifier.heightIn(max = 440.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(streams.size, key = { streams[it].streamId }) { i ->
                        val st = streams[i]
                        Row(
                            Modifier.fillMaxWidth().glass(RoundedCornerShape(14.dp)).padding(horizontal = 10.dp, vertical = 6.dp),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            Logo(st.logo, Modifier.size(width = 52.dp, height = 32.dp), fallback = st.name)
                            Spacer(Modifier.width(10.dp))
                            Column(Modifier.weight(1f)) {
                                Text(st.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                if (failed) Text("Falló ${counts[st.streamId] ?: 1} ${if ((counts[st.streamId] ?: 1) == 1) "vez" else "veces"}",
                                    color = FluxColors.TextDim, fontSize = 11.sp)
                            }
                            if (failed) {
                                TvButton(onClick = { vm.store.setChannelHidden(pid, st.streamId, true); vm.store.clearFailure(pid, st.streamId) }) { Text("Ocultar") }
                                TvButton(onClick = { vm.store.clearFailure(pid, st.streamId) }) { Text("Mantener") }
                            } else {
                                TvButton(onClick = { vm.store.setChannelHidden(pid, st.streamId, false) }) { Text("Mostrar") }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) { TvButton(onClick = onClose) { Text("Listo") } }
            }
        }
    }
}

