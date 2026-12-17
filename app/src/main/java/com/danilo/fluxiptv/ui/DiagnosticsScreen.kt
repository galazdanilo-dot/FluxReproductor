package com.danilo.fluxiptv.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.Diagnostics
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.LiveFormat
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.Repository
import com.danilo.fluxiptv.data.XtreamApi
import kotlinx.coroutines.launch

/** Prueba de conexión: internet de la casa vs. servidor del proveedor vs. un canal real */
@Composable
fun DiagnosticsScreen(vm: MainViewModel, onClose: () -> Unit) {
    val active by vm.active.collectAsState()
    val scope = rememberCoroutineScope()
    var running by remember { mutableStateOf(false) }
    var step by remember { mutableStateOf("") }
    var internet by remember { mutableStateOf<Double?>(null) }
    var serverMs by remember { mutableStateOf<Long?>(null) }
    var channel by remember { mutableStateOf<Diagnostics.Speed?>(null) }
    var channelName by remember { mutableStateOf("") }
    var errors by remember { mutableStateOf(listOf<String>()) }
    var live by remember { mutableStateOf<Double?>(null) }

    fun run() {
        val p = active ?: return
        running = true; internet = null; serverMs = null; channel = null; errors = emptyList()
        scope.launch {
            val ua = vm.repo.userAgentFor(p, null)
            val errs = ArrayList<String>()
            // 1. internet de la casa
            step = "Midiendo tu internet…"
            try {
                internet = Diagnostics.measure(Diagnostics.INTERNET_TEST_URL, ua, 8) { live = it }.mbps
            } catch (e: Exception) { errs += "Internet: ${Repository.friendly(e)}" }
            // 2. respuesta del servidor
            step = "Probando el servidor del proveedor…"
            try {
                val url = if (p.type == PlaylistType.XTREAM) XtreamApi.authUrl(p) else p.url
                serverMs = Diagnostics.ping(url, ua)
            } catch (e: Exception) { errs += "Servidor: ${Repository.friendly(e)}" }
            // 3. un canal real (el primero de favoritos o recientes, si no el primero de la lista)
            step = "Descargando un canal de prueba…"
            try {
                val lib = vm.repo.library
                val ch = lib.listFavorites(p.id, Kind.LIVE, vm.store.activeProfile).firstOrNull()
                    ?: vm.store.recents(p.id).firstOrNull()?.let { lib.listByIds(p.id, Kind.LIVE, listOf(it)).firstOrNull() }
                    ?: lib.listAllOfKind(p.id, Kind.LIVE).firstOrNull()
                if (ch != null) {
                    channelName = ch.name
                    channel = Diagnostics.measure(kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { vm.repo.realUrl(vm.repo.playUrl(p, ch, LiveFormat.TS)) }, vm.repo.userAgentFor(p, ch), 10) { live = it }
                }
            } catch (e: Exception) { errs += "Canal: ${Repository.friendly(e)}" }
            errors = errs
            step = ""
            live = null
            running = false
        }
    }

    Column(
        Modifier.fillMaxSize().statusBarsPadding().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 8.dp)
            .widthIn(max = 720.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            TvIconButton(onClick = onClose) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Volver", tint = Color.White) }
            Text("Diagnóstico de conexión", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        }
        Text(
            "Mide tu internet, la respuesta del servidor del proveedor y la velocidad real de un canal. Tarda unos 25 segundos.",
            color = FluxColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 12.dp),
        )
        Chip(if (running) "Probando…" else if (internet == null && channel == null) "Iniciar prueba" else "Repetir prueba", !running) {
            if (!running) run()
        }
        if (running) {
            Spacer(Modifier.height(12.dp))
            Text(step, color = FluxColors.Accent, fontSize = 14.sp)
            live?.let { Text("%.1f Mbps".format(it), color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold) }
        }
        Spacer(Modifier.height(14.dp))
        ResultCard("🏠 Tu internet", internet?.let { "%.1f Mbps".format(it) },
            internet?.let { if (it >= 15) "Muy bien para FHD" else if (it >= 8) "Suficiente para HD/FHD" else "Lento: pueden haber cortes en HD" })
        ResultCard("🛰 Servidor del proveedor", serverMs?.let { "$it ms" },
            serverMs?.let { if (it < 800) "Responde rápido" else if (it < 2500) "Algo lento" else "Muy lento o saturado" })
        ResultCard("📺 Canal de prueba" + if (channelName.isNotEmpty()) " ($channelName)" else "",
            channel?.let { "%.1f Mbps · arranque %d ms".format(it.mbps, it.firstByteMs) },
            channel?.let { if (it.mbps >= 6) "El canal llega con holgura" else if (it.mbps >= 3) "Llega justo" else "Llega lento" })

        // veredicto
        val i = internet; val c = channel; val s = serverMs
        if (!running && (i != null || c != null)) {
            Spacer(Modifier.height(12.dp))
            val verdict = when {
                i != null && i < 6 -> "👉 El problema probablemente es tu internet o el Wi-Fi. Prueba acercarte al router o usar cable en la TV box."
                c != null && c.mbps < 3 && (i == null || i >= 10) -> "👉 Tu internet está bien, pero el proveedor entrega el canal lento. Los cortes son del servidor: prueba otro formato (HLS/TS) o reclama al proveedor."
                s != null && s > 2500 -> "👉 El servidor del proveedor está saturado en este momento."
                c != null && c.firstByteMs > 4000 -> "👉 Los canales tardan en partir por el servidor. Usa buffer \"Alto\"."
                else -> "✅ Todo se ve bien. Si un canal específico se corta, probablemente es ese canal en el servidor."
            }
            Text(verdict, color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                modifier = Modifier.fillMaxWidth().glass(RoundedCornerShape(16.dp)).padding(14.dp))
        }
        errors.forEach { Text("⚠ $it", color = FluxColors.Live, fontSize = 13.sp, modifier = Modifier.padding(top = 6.dp)) }
        Spacer(Modifier.height(navInset()))
    }
}

@Composable
private fun ResultCard(title: String, value: String?, note: String?) {
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).glass(RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        Text(title, color = FluxColors.TextDim, fontSize = 13.sp)
        Text(value ?: "—", color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Bold)
        note?.let { Text(it, color = FluxColors.Accent, fontSize = 12.sp) }
    }
}
