package com.danilo.fluxiptv.ui.moderna

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.danilo.fluxiptv.data.VodSource
import com.danilo.fluxiptv.ui.MainViewModel

/** Elegir de qué lista salen las películas o series mientras la lista en uso no trae */
@Composable
internal fun VodSourceDialog(vm: MainViewModel, b: MainViewModel.Browse, isSeries: Boolean, onClose: () -> Unit) {
    val ctx = LocalContext.current
    val what = if (isSeries) "series" else "películas"
    val chosen by VodSource.chosen.collectAsState()
    val now by b.source.collectAsState()
    val options by produceState<List<Pair<com.danilo.fluxiptv.data.Playlist, Int>>>(emptyList()) { value = b.sources() }
    val pick = chosen[b.kind]?.takeIf { id -> options.any { it.first.id == id } } ?: 0L
    fun choose(id: Long) { VodSource.choose(ctx, b.kind, id); onClose() }
    Dialog(onDismissRequest = onClose) {
        Column(Modifier.widthIn(max = 480.dp).heightIn(max = 460.dp).background(Color(0xFF10151F), RoundedCornerShape(20.dp))
            .verticalScroll(rememberScrollState()).padding(18.dp)) {
            SGroup("Ver $what de", note = "Se usa mientras tienes puesto un portal o una lista que no trae $what.") {
                SRow("Automático", sub = if (pick == 0L) now?.let { "Ahora: ${it.name.trim()}" } else "La que tienes puesta o, si no trae, la que mejor anda", check = pick == 0L) { choose(0L) }
                options.forEach { (p, n) ->
                    SRow(p.name.trim(), sub = "%,d ".format(java.util.Locale("es", "CL"), n) + what, check = pick == p.id) { choose(p.id) }
                }
            }
        }
    }
}
