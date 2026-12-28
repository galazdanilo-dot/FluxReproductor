package com.danilo.fluxiptv.ui.moderna

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusDirection
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.imageLoader
import com.danilo.fluxiptv.data.BufferProfile
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.LiveDelay
import com.danilo.fluxiptv.data.LiveFormat
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.Settings
import com.danilo.fluxiptv.ui.ChannelSetDialog
import com.danilo.fluxiptv.ui.CrashDialog
import com.danilo.fluxiptv.ui.FavOrganizerDialog
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.ListsDialog
import com.danilo.fluxiptv.ui.MainViewModel
import com.danilo.fluxiptv.ui.Perf
import com.danilo.fluxiptv.ui.PinMode
import com.danilo.fluxiptv.ui.PinPrompt
import com.danilo.fluxiptv.ui.PluginsDialog
import com.danilo.fluxiptv.ui.ProfilesSettings
import com.danilo.fluxiptv.ui.Section
import com.danilo.fluxiptv.ui.TvButton
import com.danilo.fluxiptv.ui.categoryEnter
import com.danilo.fluxiptv.ui.fmtDate
import com.danilo.fluxiptv.ui.isWide
import com.danilo.fluxiptv.ui.navInset
import com.danilo.fluxiptv.ui.qrBitmap
import com.danilo.fluxiptv.ui.typeLabel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** Lo que Ajustes necesita abrir fuera de la pantalla (agregar o editar lista, etc.) */
class SettingsActions(
    val onAdd: () -> Unit, val onEdit: (Playlist) -> Unit, val onOrganize: () -> Unit,
    val onReceive: () -> Unit, val onDiagnose: () -> Unit,
)

/**
 * Ajustes al estilo Flux 2. TV: panel de secciones a la izquierda y grupos de filas a la derecha.
 * Celular: lista de secciones; al tocar una se abre a pantalla completa con «‹ Ajustes».
 */
@Composable
fun ModernSettingsScreen(vm: MainViewModel, actions: SettingsActions) {
    val profTick by vm.store.changes.collectAsState()
    if (remember(profTick) { vm.store.isKids() && vm.store.hasPin() && !vm.store.unlocked }) {
        // perfil infantil: Ajustes protegidos con PIN
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🔒 Ajustes protegidos", color = Color.White, fontFamily = ModernFonts.Inter, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            TvButton(onClick = { vm.requirePin {} }) { Text("Ingresar PIN") }
        }
        return
    }
    if (isWide()) {
        var secId by rememberSaveable { mutableStateOf("listas") }
        Row(Modifier.fillMaxSize().padding(start = 16.dp, end = 12.dp, bottom = 10.dp)) {
            SectionPanel(secId) { secId = it }
            key(secId) {
                Column(
                    Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                        .padding(start = 28.dp, end = 24.dp, top = 6.dp).widthIn(max = 860.dp),
                ) {
                    SectionContent(secId, vm, actions)
                    Spacer(Modifier.height(navInset()))
                }
            }
        }
    } else {
        var secId by rememberSaveable { mutableStateOf<String?>(null) }
        BackHandler(enabled = secId != null) { secId = null }
        val cur = secId
        Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp)) {
            if (cur == null) {
                Text("Ajustes", color = Color.White, fontFamily = ModernFonts.Inter, fontWeight = FontWeight.Bold, fontSize = 30.sp,
                    modifier = Modifier.padding(start = 4.dp, top = 8.dp, bottom = 14.dp))
                SGroup {
                    SettingsModel.sections.forEach { (id, title) -> SRow(title, chevron = true) { secId = id } }
                }
            } else {
                Text("‹ Ajustes", color = ModernColors.Accent, fontFamily = ModernFonts.Inter, fontSize = 17.sp,
                    modifier = Modifier.padding(top = 6.dp).clip(RoundedCornerShape(8.dp))
                        .clickable { secId = null }.padding(horizontal = 4.dp, vertical = 6.dp))
                Text(SettingsModel.sections.first { it.first == cur }.second, color = Color.White, fontFamily = ModernFonts.Inter,
                    fontWeight = FontWeight.Bold, fontSize = 28.sp, modifier = Modifier.padding(start = 4.dp, top = 4.dp, bottom = 14.dp))
                key(cur) { SectionContent(cur, vm, actions) }
            }
            Spacer(Modifier.height(navInset()))
        }
    }
}

@Composable
private fun SectionPanel(selected: String, onSelect: (String) -> Unit) {
    val state = rememberLazyListState()
    val focusManager = LocalFocusManager.current
    val selReq = remember { FocusRequester() }
    val panel = RoundedCornerShape(18.dp)
    Box(Modifier.width(270.dp).fillMaxHeight().clip(panel).background(if (Perf.lite) Color(0xFF161C26) else ModernColors.Surface)) {
        // al volver con ← desde el contenido, el foco entra en la sección abierta
        LazyColumn(Modifier.categoryEnter(state, "s", selected, selReq).fillMaxSize(), state = state,
            contentPadding = androidx.compose.foundation.layout.PaddingValues(8.dp)) {
            itemsIndexed(SettingsModel.sections, key = { _, s -> "s" + s.first }) { _, (id, title) ->
                val sel = id == selected
                val shape = RoundedCornerShape(12.dp)
                FocusBox(
                    onClick = { onSelect(id); focusManager.moveFocus(FocusDirection.Right) },
                    onFocus = { onSelect(id) }, shape = shape,
                    modifier = Modifier.fillMaxWidth().then(if (sel) Modifier.focusRequester(selReq) else Modifier),
                ) { f ->
                    Text(
                        title, color = if (f) ModernColors.OnFocused else if (sel) Color.White else ModernColors.TextDim,
                        fontFamily = ModernFonts.Inter, fontSize = 16.sp, fontWeight = if (sel || f) FontWeight.SemiBold else FontWeight.Medium,
                        maxLines = 2, lineHeight = 19.sp,
                        modifier = Modifier.fillMaxWidth().clip(shape)
                            .background(if (f) ModernColors.SurfaceFocused else if (sel) Color(0x1FFFFFFF) else Color.Transparent)
                            .padding(horizontal = 14.dp, vertical = 11.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun SectionContent(id: String, vm: MainViewModel, a: SettingsActions) {
    when (id) {
        "perfiles" -> ProfilesSection(vm)
        "listas" -> ListsSection(vm, a)
        "guia" -> GuideSection(vm)
        "inicio" -> HomeSection(vm)
        "vivo" -> LiveSection(vm)
        "deportes" -> SportsSection(vm)
        "reproductor" -> PlayerSection(vm, a)
        "grabaciones" -> SGroup(note = "Las grabaciones se programan desde la guía (OK en un programa → Grabar).") {
            SRow("Ver grabaciones", chevron = true) { vm.recordingsOpen.value = true }
        }
        "rendimiento" -> PerformanceSection(vm)
        "info" -> InfoSection(vm, a)
    }
}

@Composable
private fun ProfilesSection(vm: MainViewModel) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val active by vm.active.collectAsState()
    SGroup("Perfiles", note = "Cada perfil tiene sus propios favoritos, recientes y «continuar viendo».") {
        Box(Modifier.padding(8.dp)) { ProfilesSettings(vm) }
    }
    ShareProfiles()
    val tick by vm.store.changes.collectAsState()
    val hasPin = remember(tick) { vm.store.hasPin() }
    val adultOn = remember(tick) { vm.store.adultFilter() }
    SGroup(
        "Control parental",
        note = if (!hasPin && adultOn) "El contenido de adultos está oculto. Para verlo, crea una clave con «Mostrar lo bloqueado»."
        else if (!hasPin) "Crea un PIN y luego bloquea categorías en Listas → Organizar categorías (🔒)."
        else if (vm.store.unlocked) "Desbloqueado en esta sesión: lo bloqueado se ve con 🔓 hasta que cierres la app o toques «Bloquear ahora»."
        else "Las categorías bloqueadas y sus canales están ocultos en toda la app.",
    ) {
        if (!hasPin) {
            // crear la clave desbloquea lo oculto en esta sesión
            if (adultOn) SRow("Mostrar lo bloqueado", chevron = true) { vm.requirePin {} }
            SRow("Crear PIN", chevron = true) { vm.pinPrompt.value = PinPrompt(PinMode.CREATE) {} }
        }
        else {
            SRow("Cambiar PIN", chevron = true) { vm.requirePin { vm.pinPrompt.value = PinPrompt(PinMode.CREATE) {} } }
            if (vm.store.unlocked) SRow("Bloquear ahora") { vm.lockNow() } else SRow("Mostrar lo bloqueado") { vm.requirePin {} }
            SRow("Quitar PIN", danger = true) { vm.requirePin { vm.store.setPin(null) } }
        }
        SToggle("Ocultar contenido de adultos", adultOn, sub = "También bloquea las categorías de adultos que agregue el proveedor") { on ->
            vm.requirePin {
                if (!on) { vm.store.setAdultFilter(false); return@requirePin }
                val p = active ?: return@requirePin
                scope.launch {
                    var n = 0
                    listOf(Kind.LIVE, Kind.MOVIE, Kind.SERIES).forEach { k -> n += vm.store.lockAdult(p.id, k, vm.repo.library.categoriesOf(p.id, k)) }
                    vm.store.setAdultFilter(true)
                    vm.lockNow()
                    android.widget.Toast.makeText(ctx, "Contenido de adultos oculto ($n categorías bloqueadas)", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        }
    }
}

@Composable
private fun ListsSection(vm: MainViewModel, a: SettingsActions) {
    val playlists by vm.playlists.collectAsState()
    val active by vm.active.collectAsState()
    val s by vm.settings.collectAsState()
    val ctx = LocalContext.current
    var listsOpen by remember { mutableStateOf(false) }
    var pluginsOpen by remember { mutableStateOf(false) }
    var healthOpen by remember { mutableStateOf(false) }
    var favOrg by remember { mutableStateOf(false) }
    var failed by remember { mutableStateOf(false) }
    var hidden by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf<Playlist?>(null) }
    var toXtream by remember { mutableStateOf<Playlist?>(null) }
    val convScope = androidx.compose.runtime.rememberCoroutineScope()
    val list = playlists.orEmpty()
    val cur = active
    if (cur == null) SGroup("Lista en uso") { SNote("Todavía no hay una lista en uso.") }
    else {
        val tick by vm.store.changes.collectAsState()
        val nFail = remember(tick, cur.id) { vm.store.failures(cur.id).size }
        val nHid = remember(tick, cur.id) { vm.store.hiddenChannels(cur.id).size }
        SGroup("Lista en uso") {
            SRow(cur.name, sub = typeLabel(cur.type) + " · actualizada: " + fmtDate(cur.lastUpdated), check = true) { listsOpen = true }
            if (cur.type == PlaylistType.XTREAM) {
                // se pregunta al servidor al entrar y cada 30 s, para ver si la cuenta está usando todas sus conexiones
                val acc by androidx.compose.runtime.produceState<com.danilo.fluxiptv.data.XtreamApi.AuthInfo?>(null, cur.id) {
                    while (true) {
                        value = vm.repo.accountInfo(cur) ?: value
                        kotlinx.coroutines.delay(30_000)
                    }
                }
                val info = acc
                val conText = info?.let { com.danilo.fluxiptv.data.XtreamApi.connectionsText(it.activeConnections, it.maxConnections) }
                SRow("Conexiones", value = conText ?: if (info == null) "consultando…" else "no informa") {}
                if (info != null) SRow("Vence", value = com.danilo.fluxiptv.data.XtreamApi.expiryText(info.expires)) {}
            }
            if (cur.type == PlaylistType.STALKER) {
                val acc by androidx.compose.runtime.produceState<com.danilo.fluxiptv.data.XtreamApi.AuthInfo?>(null, cur.id) {
                    value = vm.repo.accountInfo(cur)
                }
                SRow("Vence", value = acc?.let { com.danilo.fluxiptv.data.XtreamApi.expiryText(it.expires) } ?: "consultando…") {}
            }
            SRow("Actualizar ahora") {
                vm.repo.refreshIfNeeded(cur.id, force = true)
                android.widget.Toast.makeText(ctx, "Actualizando la lista…", android.widget.Toast.LENGTH_SHORT).show()
            }
            SRow("Organizar categorías", sub = "Ordenar, ocultar o bloquear con PIN", chevron = true, onClick = a.onOrganize)
            if (cur.type != PlaylistType.MASTER) SRow("Editar lista", chevron = true) { a.onEdit(cur) }
            // M3U que es una cuenta Xtream (get.php): se puede pasar a Xtream
            if (com.danilo.fluxiptv.data.XtreamApi.asXtream(cur) != null)
                SRow("Pasar a Xtream", sub = "Carga más rápido y trae portadas, guía y repeticiones") { toXtream = cur }
        }
        SGroup("Canales") {
            SRow("Ordenar favoritos", chevron = true) { favOrg = true }
            SRow("Canales que fallan", value = "$nFail", chevron = true) { failed = true }
            SRow("Canales ocultos", value = "$nHid", chevron = true) { hidden = true }
            SRow("Borrar vistos recientemente") {
                vm.store.clearRecents(cur.id)
                android.widget.Toast.makeText(ctx, "Recientes borrados", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
        if (favOrg) FavOrganizerDialog(vm, cur.id) { favOrg = false }
        if (failed) ChannelSetDialog(vm, cur.id, failed = true) { failed = false }
        if (hidden) ChannelSetDialog(vm, cur.id, failed = false) { hidden = false }
    }
    SGroup("Tus listas") {
        SRow("Mis listas", value = "${list.size}", chevron = true) { listsOpen = true }
        if (list.any { it.type != PlaylistType.MASTER }) SRow("Salud de tus listas", sub = "Cuáles responden, cuáles fallan y cuándo vencen", chevron = true) { healthOpen = true }
        SRow("Agregar lista", sub = "Xtream, M3U o desde el celular con QR", chevron = true, onClick = a.onAdd)
        SRow("Plugins y canales gratis", chevron = true) { pluginsOpen = true }
    }
    SGroup("Actualización automática") {
        SChoice("Canales y películas", listOf(6, 12, 24, 48).map { it to "Cada $it h" }, s.refreshHours) { h ->
            vm.prefs.update { it.copy(refreshHours = h) }
        }
    }
    if (listsOpen) ListsDialog(
        vm = vm, playlists = list, activeId = cur?.id,
        onAdd = { listsOpen = false; a.onAdd() }, onEdit = { listsOpen = false; a.onEdit(it) },
        onReceive = { listsOpen = false; a.onReceive() }, onPlugins = { listsOpen = false; pluginsOpen = true },
        onDelete = { confirmDelete = it }, onClose = { listsOpen = false },
    )
    if (pluginsOpen) PluginsDialog(vm) { pluginsOpen = false }
    if (healthOpen) ListHealthScreen(vm) { healthOpen = false }
    toXtream?.let { p ->
        AlertDialog(
            onDismissRequest = { toXtream = null },
            title = { Text("Pasar a Xtream") },
            text = { Text("«${p.name.trim()}» es una cuenta Xtream. Como Xtream carga más rápido y trae portadas, guía y repeticiones. " +
                "La lista se vuelve a descargar, y puede que se pierdan sus favoritos, recientes y «Continuar viendo».") },
            confirmButton = { TvButton(onClick = {
                toXtream = null
                convScope.launch {
                    val err = vm.repo.convertToXtream(p)
                    android.widget.Toast.makeText(ctx, err?.let { "No se pudo pasar a Xtream: $it" } ?: "Lista pasada a Xtream. Actualizando…",
                        android.widget.Toast.LENGTH_LONG).show()
                }
            }) { Text("Pasar a Xtream") } },
            dismissButton = { TvButton(onClick = { toXtream = null }) { Text("Cancelar") } },
            containerColor = Color(0xFF1C2230),
        )
    }
    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Eliminar lista") },
            text = { Text("¿Eliminar «${p.name}» con sus favoritos y guía guardada?") },
            confirmButton = { TvButton(onClick = { vm.deletePlaylist(p.id); confirmDelete = null }) { Text("Eliminar") } },
            dismissButton = { TvButton(onClick = { confirmDelete = null }) { Text("Cancelar") } },
            containerColor = Color(0xFF1C2230),
        )
    }
}

@Composable
private fun GuideSection(vm: MainViewModel) {
    val active by vm.active.collectAsState()
    val s by vm.settings.collectAsState()
    val ctx = LocalContext.current
    val tick by vm.store.changes.collectAsState()
    val cur = active
    if (cur != null) {
        SGroup("Guía de «${cur.name}»", note = "Si los programas aparecen adelantados o atrasados, corrige la hora. La guía se vuelve a descargar sola.") {
            SRow("Actualizar guía ahora", value = "Última: " + fmtDate(cur.lastEpgUpdated)) {
                vm.repo.refreshEpgNow(cur.id)
                android.widget.Toast.makeText(ctx, "Descargando la guía…", android.widget.Toast.LENGTH_SHORT).show()
            }
            if (cur.type != PlaylistType.MASTER) {
                val shift = remember(tick, cur.id) { vm.store.epgShiftMin(cur.id) / 60 }
                val auto = remember(tick, cur.id) { vm.store.epgShiftAuto(cur.id) }
                SChoice("Corregir hora de la guía", (-6..6).map { it to SettingsModel.shift(it) }, shift,
                    sub = if (auto) "La app la corrigió sola comparando con la hora real de los partidos" else null) { h ->
                    vm.store.setEpgShift(cur.id, h * 60); vm.repo.refreshEpgNow(cur.id)
                }
            } else SNote("Lista maestra: la hora de la guía se corrige en cada lista por separado.")
            val nameTz = remember(tick, cur.id) { vm.store.nameTz(cur.id) }
            SChoice("Hora escrita en los nombres", com.danilo.fluxiptv.data.ChannelTime.zones, nameTz,
                sub = "Para canales como «19:00 - MLS - New England vs. Miami»") { vm.store.setNameTz(cur.id, it) }
        }
    }
    SGroup("Actualización automática") {
        SChoice("Guía", listOf(6, 12, 24).map { it to "Cada $it h" }, s.epgRefreshHours) { h -> vm.prefs.update { it.copy(epgRefreshHours = h) } }
        SToggle("Completar con guía de internet", s.webGuide, sub = "Para los canales que tus listas traen sin guía, si la hay en su país") { v -> vm.prefs.update { it.copy(webGuide = v) } }
    }
    SGroup(
        "Hora",
        note = "La guía, la agenda, el reloj, los recordatorios y las repeticiones usan esta hora. «Chile» funciona aunque el equipo tenga mal la zona horaria.",
    ) {
        SChoice("Hora de la app", listOf("chile" to "Chile", "device" to "La del equipo"), s.timeZone,
            sub = "Ahora: " + remember(s.timeZone) { java.text.SimpleDateFormat("EEEE dd/MM HH:mm", java.util.Locale("es")).format(java.util.Date()) },
        ) { z -> vm.prefs.update { it.copy(timeZone = z) } }
    }
}

@Composable
private fun HomeSection(vm: MainViewModel) {
    val s by vm.settings.collectAsState()
    SGroup("Filas de Inicio", note = "OK muestra u oculta una fila; mantén OK para moverla.") {
        Box(Modifier.padding(6.dp)) { HomeRowsSettings(vm) }
    }
    SGroup("Al abrir la app") {
        SChoice("Mostrar", listOf(false to "El inicio", true to "El último canal"), s.startLast) { v -> vm.prefs.update { it.copy(startLast = v) } }
    }
}

@Composable
private fun LiveSection(vm: MainViewModel) {
    val s by vm.settings.collectAsState()
    SGroup("Pantalla", note = "La vista previa usa una segunda conexión: apágala si tu proveedor permite una sola o el equipo es modesto.") {
        SToggle("Vista previa del canal", s.preview) { v -> vm.prefs.update { it.copy(preview = v) } }
    }
    SGroup("Señal") {
        SChoice("Formato (Xtream)", listOf(LiveFormat.TS to "MPEG-TS (recomendado)", LiveFormat.HLS to "HLS (m3u8)"), s.liveFormat) { f ->
            vm.prefs.update { it.copy(liveFormat = f) }
        }
        SToggle("Cambio de canal rápido", s.fastZap, sub = "Solo se conecta al canal en que te detienes") { v -> vm.prefs.update { it.copy(fastZap = v) } }
        SToggle("Respaldo automático", s.autoBackup, sub = "Si un canal se corta, pasa a otra calidad. Si una película o episodio no carga, sigue en otra lista") { v ->
            vm.prefs.update { it.copy(autoBackup = v) }
        }
        SToggle("Cambiar de formato si se corta", s.autoFallbackFormat) { v -> vm.prefs.update { it.copy(autoFallbackFormat = v) } }
    }
    SGroup("Retraso y pausa", note = "«Siempre» permite retroceder lo que ya pasó, pero usa más espacio.") {
        SChoice("Retraso del vivo", listOf(LiveDelay.MIN to "Mínimo", LiveDelay.NORMAL to "Normal", LiveDelay.SAFE to "Seguro (menos cortes)"), s.liveDelay) { d ->
            vm.prefs.update { it.copy(liveDelay = d) }
        }
        SToggle("Volver al vivo si me atraso", s.autoLive) { v -> vm.prefs.update { it.copy(autoLive = v) } }
        SChoice("Pausar TV en vivo", listOf("pause" to "Al pausar", "always" to "Siempre", "off" to "Desactivado"), s.timeshift) { t ->
            vm.prefs.update { it.copy(timeshift = t) }
        }
    }
}

@Composable
private fun SportsSection(vm: MainViewModel) {
    val s by vm.settings.collectAsState()
    SGroup(
        "Deportes",
        note = "Los partidos de tus equipos salen en Inicio y destacados en Deportes; la app avisa 10 minutos antes y al empezar.",
    ) {
        SRow("Mis equipos y ligas", value = s.myTeams.ifBlank { "Ninguno" }, chevron = true) {
            vm.section.value = Section.LEAGUES
        }
    }
}

private val uaOptions = listOf(
    Settings.DEFAULT_UA to "VLC",
    "TiviMate/5.1.6 (Android 11)" to "TiviMate",
    "IPTVSmartersPlayer" to "IPTV Smarters",
    "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36" to "Navegador",
)

@Composable
private fun PlayerSection(vm: MainViewModel, a: SettingsActions) {
    val s by vm.settings.collectAsState()
    SGroup("Imagen y sonido") {
        SChoice(
            "Buffer",
            listOf(BufferProfile.LOW to "Bajo (zapping rápido)", BufferProfile.NORMAL to "Normal", BufferProfile.HIGH to "Alto",
                BufferProfile.MAX to "Máximo (internet inestable)"),
            s.bufferProfile, sub = "Más alto = menos cortes, cambio de canal un poco más lento",
        ) { b -> vm.prefs.update { it.copy(bufferProfile = b) } }
        SToggle("Ajuste de cuadros (AFR)", s.afr, sub = "Cambia la TV a 24 Hz en películas y a 50 o 60 Hz en vivo, según lo que se ve") { v -> vm.prefs.update { it.copy(afr = v) } }
        SToggle("Volumen parejo entre canales", s.leveler) { v -> vm.prefs.update { it.copy(leveler = v) } }
    }
    SGroup("Subtítulos", note = "Automáticos: con audio en inglés se ponen solos en español. Sin clave de OpenSubtitles solo se usan los que trae el video.") {
        SChoice("Subtítulos en español", listOf(true to "Automáticos", false to "Desactivados"), s.autoSubs) { v ->
            vm.prefs.update { it.copy(autoSubs = v) }
        }
        SText("Clave de OpenSubtitles", s.subsKey, if (s.subsKey.isBlank()) "Sin clave" else "Configurada",
            note = "Gratis: opensubtitles.com → tu perfil → «API consumers» → crea una clave.") { k ->
            val err = if (k.isBlank()) null else com.danilo.fluxiptv.data.Subtitles.test(k)
            if (err == null) vm.prefs.update { it.copy(subsKey = k) }
            err
        }
    }
    SGroup("Fichas de películas y series", note = "Con la clave de TMDB verás sinopsis en español, pósters en alta calidad, reparto y tráileres.") {
        SText("Clave de TMDB", s.tmdbKey, if (s.tmdbKey.isBlank()) "Sin clave" else "Configurada",
            note = "Gratis: themoviedb.org → Ajustes → API → solicita una clave (uso personal).") { k ->
            val err = if (k.isBlank()) null else com.danilo.fluxiptv.data.Tmdb.test(k)
            if (err == null) vm.prefs.update { it.copy(tmdbKey = k) }
            err
        }
        SRow("Escribir las claves desde el celular (QR)", chevron = true, onClick = a.onReceive)
    }
    SGroup("Conexión", note = "El DNS de Cloudflare ayuda si los canales no cargan o tardan; se aplica al reiniciar la app.") {
        val uaShown = SettingsModel.label(uaOptions, s.userAgent).ifEmpty { "Personalizado" }
        var uaOpen by remember { mutableStateOf(false) }
        SRow("User-Agent", value = uaShown, sub = "Algunos proveedores solo aceptan ciertos reproductores", chevron = true) { uaOpen = true }
        if (uaOpen) ChoiceDialog("User-Agent", uaOptions, s.userAgent, onDismiss = { uaOpen = false }) { v ->
            vm.prefs.update { it.copy(userAgent = v) }; uaOpen = false
        }
        SText("User-Agent personalizado", s.userAgent, "Escribir", fieldLabel = "User-Agent") { v ->
            if (v.isBlank()) "Escribe un User-Agent" else { vm.prefs.update { it.copy(userAgent = v) }; null }
        }
        SChoice("DNS", listOf(false to "Normal", true to "Cloudflare"), s.secureDns) { v -> vm.prefs.update { it.copy(secureDns = v) } }
        SRow("Diagnóstico de conexión", chevron = true, onClick = a.onDiagnose)
    }
}

@Composable
private fun PerformanceSection(vm: MainViewModel) {
    val s by vm.settings.collectAsState()
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableStateOf(0) }
    val cacheBytes by androidx.compose.runtime.produceState(-1L, tick) {
        value = withContext(Dispatchers.IO) { ctx.cacheDir.resolve("img").walkTopDown().filter { it.isFile }.sumOf { it.length() } }
    }
    SGroup("Rendimiento", note = "Liviano quita brillos y transparencias para que la app vaya fluida en equipos modestos (Mi Box 3, etc.).") {
        SChoice(
            "Modo",
            listOf("auto" to "Automático" + if (s.performance == "auto") (if (Perf.lite) " (liviano)" else " (completo)") else "",
                "lite" to "Liviano", "full" to "Completo"),
            s.performance,
        ) { k -> vm.prefs.update { it.copy(performance = k) }; Perf.apply(ctx, k) }
    }
    SGroup("Almacenamiento", note = "Los logos y carátulas se guardan para no bajarlos cada vez. Si los vacías, se vuelven a descargar al verlos.") {
        SRow("Caché de imágenes", value = if (cacheBytes < 0) "Calculando…" else SettingsModel.size(cacheBytes)) {}
        SRow("Vaciar caché de imágenes", danger = true) {
            scope.launch {
                withContext(Dispatchers.IO) { ctx.imageLoader.diskCache?.clear() }
                ctx.imageLoader.memoryCache?.clear()
                tick++
                android.widget.Toast.makeText(ctx, "Caché de imágenes vaciada", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }
}

@Composable
private fun InfoSection(vm: MainViewModel, a: SettingsActions) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var crashOpen by remember { mutableStateOf(false) }
    var keysOpen by remember { mutableStateOf(false) }
    SGroup(com.danilo.fluxiptv.AppIdentity.NAME, note = "Avisa sola cuando hay una versión nueva.") {
        SRow("Versión", value = com.danilo.fluxiptv.data.Updater.currentVersionName(ctx) + " · OK para buscar otra") { vm.checkUpdates(manual = true) }
        SRow("Botones del control", chevron = true) { keysOpen = true }
        SRow("Informe de errores", chevron = true) { crashOpen = true }
    }
    RemoteGroup()
    SGroup("Pasar a otro equipo", note = "En la TV box usa «Recibir desde el celular»; en el celular, «Copiar configuración» y pégala en la página que se abre al escanear.") {
        SRow("Recibir desde el celular (QR)", chevron = true, onClick = a.onReceive)
        SRow("Copiar configuración") {
            scope.launch {
                val code = com.danilo.fluxiptv.data.ConfigTransfer.export(ctx.applicationContext as com.danilo.fluxiptv.FluxApp)
                ctx.getSystemService(android.content.ClipboardManager::class.java)
                    .setPrimaryClip(android.content.ClipData.newPlainText(com.danilo.fluxiptv.AppIdentity.NAME, code))
                android.widget.Toast.makeText(ctx, "Configuración copiada. Pégala en la página de la TV.", android.widget.Toast.LENGTH_LONG).show()
            }
        }
        SRow("Compartir configuración", chevron = true) {
            scope.launch {
                val code = com.danilo.fluxiptv.data.ConfigTransfer.export(ctx.applicationContext as com.danilo.fluxiptv.FluxApp)
                val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                    .putExtra(android.content.Intent.EXTRA_TEXT, code)
                ctx.startActivity(android.content.Intent.createChooser(send, "Enviar configuración"))
            }
        }
    }
    if (crashOpen) CrashDialog { crashOpen = false }
    if (keysOpen) SDialog("Botones del control", onDismiss = { keysOpen = false }) {
        listOf(
            "Arriba / Abajo" to "Cambiar canal", "OK" to "Menú rápido", "Atrás o Izquierda" to "Lista de canales",
            "Derecha" to "Info del canal", "Derecha dos veces" to "Canal anterior", "Números" to "Ir al canal",
            "Menú" to "Audio y subtítulos", "Botón rojo" to "Formato de imagen", "Botón verde o ⏩" to "Volver al vivo",
            "OK largo" to "Pausar o retroceder el vivo",
        ).forEach { (k, v) -> SRow(k, value = v) {} }
        SRow("Cerrar") { keysOpen = false }
    }
}

/** Control remoto desde el celular: interruptor y, si está activado, el QR */
@Composable
private fun RemoteGroup() {
    val ctx = LocalContext.current
    val app = ctx.applicationContext as com.danilo.fluxiptv.FluxApp
    var on by remember { mutableStateOf(app.remoteEnabled()) }
    val url = remember(on) { if (on) com.danilo.fluxiptv.data.RemoteServer.url(ctx) else null }
    val qr = remember(url) { url?.let { qrBitmap(it, 400) } }
    SGroup("Control remoto desde el celular", note = "Escanea el código con la cámara del celular (misma red Wi-Fi): flechas, OK, canales, volumen, teclado y tus favoritos.") {
        SToggle("Control remoto", on) { v -> on = v; app.setRemoteEnabled(v) }
        if (on) {
            if (qr != null) Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.background(Color.White, RoundedCornerShape(12.dp)).padding(8.dp)) {
                    androidx.compose.foundation.Image(qr.asImageBitmap(), "QR control remoto", Modifier.size(130.dp))
                }
                Spacer(Modifier.width(14.dp))
                Column {
                    Text(url ?: "", color = ModernColors.Accent, fontFamily = ModernFonts.Inter, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                    Text("Código: ${com.danilo.fluxiptv.data.RemoteServer.code(ctx)}", color = ModernColors.TextDim,
                        fontFamily = ModernFonts.Inter, fontSize = 13.sp)
                }
            } else SNote("Conecta este equipo a Wi-Fi o cable para usar el control remoto.")
        }
    }
}
