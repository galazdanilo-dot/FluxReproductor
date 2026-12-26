package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.danilo.fluxiptv.data.Agenda
import com.danilo.fluxiptv.data.Category
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.ui.FluxColors
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.TvButton

/**
 * Elegir a mano el canal de un partido (10/12/2026): a la izquierda las categorías de la lista en uso
 * (las de deportes primero), a la derecha sus canales. OK en un canal lo elige.
 */
@Composable
fun ChannelPicker(vm: MainViewModel, title: String, onPick: (Long, Stream) -> Unit, onClose: () -> Unit) {
    val pid = vm.active.value?.id
    val cats by produceState<List<Category>>(emptyList(), pid) {
        if (pid == null) return@produceState
        val off = vm.store.blocked(pid, Kind.LIVE) + vm.store.hidden(pid, Kind.LIVE)
        value = vm.store.arrange(pid, Kind.LIVE, vm.repo.library.categoriesOf(pid, Kind.LIVE))
            .filter { it.categoryId !in off }
            .sortedByDescending { Agenda.isSportsChannel(it.name) }
    }
    var cat by remember { mutableStateOf<Category?>(null) }
    val streams by produceState<List<Stream>>(emptyList(), cat?.categoryId) {
        val c = cat ?: return@produceState
        value = vm.repo.library.listByCategory(pid ?: return@produceState, Kind.LIVE, c.categoryId)
    }
    val first = remember { FocusRequester() }
    LaunchedEffect(cats.isNotEmpty()) { if (cats.isNotEmpty()) runCatching { first.requestFocus() } }

    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Column(Modifier.fillMaxSize().background(FluxColors.Bg).padding(horizontal = 48.dp, vertical = 24.dp)) {
            Text("Elegir canal", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("$title · Flux lo recordará para este partido y para los que la página anuncie por el mismo canal",
                color = FluxColors.TextDim, fontSize = 13.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
            Spacer(Modifier.height(14.dp))
            Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(20.dp)) {
                LazyColumn(Modifier.width(300.dp).fillMaxHeight(), contentPadding = PaddingValues(bottom = 24.dp)) {
                    items(cats, key = { it.categoryId }) { c ->
                        val mod = if (c == cats.first()) Modifier.focusRequester(first) else Modifier
                        TvButton(onClick = { cat = c }, modifier = mod.fillMaxWidth()) {
                            Text((if (c == cat) "▸ " else "") + c.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
                Box(Modifier.fillMaxSize()) {
                    if (cat == null) Text("Elige una categoría", color = FluxColors.TextDim, fontSize = 14.sp, modifier = Modifier.padding(12.dp))
                    else LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(bottom = 24.dp)) {
                        items(streams, key = { it.streamId }) { s ->
                            TvButton(onClick = { onPick(pid ?: return@TvButton, s); onClose() }, modifier = Modifier.fillMaxWidth()) {
                                Text(if (s.kind == com.danilo.fluxiptv.data.Kind.LIVE) com.danilo.fluxiptv.ui.channelLabel(s.name) else s.name, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }
        }
    }
}
