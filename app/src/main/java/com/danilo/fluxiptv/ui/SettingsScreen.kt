package com.danilo.fluxiptv.ui

import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.ui.draw.drawBehind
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
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.danilo.fluxiptv.data.BufferProfile
import com.danilo.fluxiptv.data.LiveDelay
import com.danilo.fluxiptv.data.LiveFormat
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.masterMembers
import com.danilo.fluxiptv.data.Settings
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    vm: MainViewModel, onAdd: () -> Unit, onEdit: (Playlist) -> Unit, onOrganize: () -> Unit, onReceive: () -> Unit,
    onDiagnose: () -> Unit,
) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    val playlists by vm.playlists.collectAsState()
    val active by vm.active.collectAsState()
    val s by vm.settings.collectAsState()
    var confirmDelete by remember { mutableStateOf<Playlist?>(null) }
    var pluginsOpen by remember { mutableStateOf(false) }
    var listsOpen by remember { mutableStateOf(false) }
    var favOrgOpen by remember { mutableStateOf(false) }
    var failedOpen by remember { mutableStateOf(false) }
    var hiddenOpen by remember { mutableStateOf(false) }
    var ua by remember(s.userAgent) { mutableStateOf(s.userAgent) }

    val profTick by vm.store.changes.collectAsState()
    if (remember(profTick) { vm.store.isKids() && vm.store.hasPin() && !vm.store.unlocked }) {
        // perfil infantil: Ajustes protegidos con PIN
        Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
            Text("🔒 Ajustes protegidos", color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(10.dp))
            TvButton(onClick = { vm.requirePin {} }) { Text("Ingresar PIN") }
        }
        return
    }
    val wideSettings = isWide()
    var secId by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf("listas") }
    val sections: List<SettingsSec> = listOf(
        SettingsSec("listas", "Listas") {
            val list = playlists.orEmpty()
            val cur = active
            if (cur == null) {
                Label("Todavía no hay una lista en uso.")
            } else {
                Column(Modifier.fillMaxWidth().glass(RoundedCornerShape(18.dp)).padding(16.dp)) {
                    Text(cur.name, color = Color.White, fontSize = 17.sp, fontWeight = FontWeight.SemiBold)
                    Text(
                        typeLabel(cur.type) + " · actualizada: " + fmtDate(cur.lastUpdated) +
                            " · guía: " + fmtDate(cur.lastEpgUpdated),
                        color = FluxColors.TextDim, fontSize = 12.sp,
                    )
                    Spacer(Modifier.height(10.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("Actualizar ahora", false) { vm.repo.refreshIfNeeded(cur.id, force = true) }
                        Chip("Actualizar guía", false) { vm.repo.refreshEpgNow(cur.id) }
                        Chip("Organizar categorías", false, onOrganize)
                        if (cur.type != PlaylistType.MASTER) Chip("Editar", false) { onEdit(cur) }
                        Chip("Borrar recientes", false) { vm.store.clearRecents(cur.id) }
                    }
                    Spacer(Modifier.height(8.dp))
                    val chTick by vm.store.changes.collectAsState()
                    val nFail = remember(chTick, cur.id) { vm.store.failures(cur.id).size }
                    val nHid = remember(chTick, cur.id) { vm.store.hiddenChannels(cur.id).size }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Chip("★ Ordenar favoritos", false) { favOrgOpen = true }
                        Chip("⚠ Canales que fallan ($nFail)", false) { failedOpen = true }
                        Chip("🚫 Canales ocultos ($nHid)", false) { hiddenOpen = true }
                    }
                    if (favOrgOpen) FavOrganizerDialog(vm, cur.id) { favOrgOpen = false }
                    if (failedOpen) ChannelSetDialog(vm, cur.id, failed = true) { failedOpen = false }
                    if (hiddenOpen) ChannelSetDialog(vm, cur.id, failed = false) { hiddenOpen = false }
                    Spacer(Modifier.height(12.dp))
                    if (cur.type == PlaylistType.MASTER) Label("Lista maestra: la hora de la guía se corrige en cada lista por separado (úsala un momento y vuelve).")
                    else {
                    val epgTick by vm.store.changes.collectAsState()
                    val shift = remember(epgTick, cur.id) { vm.store.epgShiftMin(cur.id) }
                    Text("Corregir hora de la guía" + if (shift != 0) " (ahora ${if (shift > 0) "+" else ""}${shift / 60} h)" else "",
                        color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Label("Si los programas aparecen adelantados o atrasados, mueve la guía de esta lista. Se vuelve a descargar sola.")
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        (-4..4).forEach { h ->
                            Chip(if (h == 0) "Sin cambio" else (if (h > 0) "+$h h" else "$h h"), shift == h * 60) {
                                vm.store.setEpgShift(cur.id, h * 60)
                                vm.repo.refreshEpgNow(cur.id)
                            }
                        }
                    }
                    }
                    // hora escrita en el nombre del canal ("19:00 - MLS - New England vs. Miami")
                    Spacer(Modifier.height(14.dp))
                    val tzTick by vm.store.changes.collectAsState()
                    val nameTz = remember(tzTick, cur.id) { vm.store.nameTz(cur.id) }
                    Text("Hora escrita en los nombres de canales", color = Color.White, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                    Label("Algunos proveedores ponen la hora del partido o evento en el nombre del canal (ej. \"19:00 - MLS - New England vs. Miami\"). " +
                        "Elige en qué hora la escriben y la app la muestra en tu hora, incluyendo los cambios de horario de verano.")
                    Spacer(Modifier.height(6.dp))
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        com.danilo.fluxiptv.data.ChannelTime.zones.forEach { (id, label) ->
                            Chip(label, nameTz == id) { vm.store.setNameTz(cur.id, id) }
                        }
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
            AddPlaylistCard(list.count { it.type != PlaylistType.MASTER }, onAdd)
            Spacer(Modifier.height(10.dp))
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("📂 Mis listas (${list.size})", false) { listsOpen = true }
                Chip("🧩 Plugins y canales gratis", false) { pluginsOpen = true }
            }
            if (listsOpen) ListsDialog(
                vm = vm, playlists = list, activeId = cur?.id,
                onAdd = { listsOpen = false; onAdd() },
                onEdit = { listsOpen = false; onEdit(it) },
                onReceive = { listsOpen = false; onReceive() },
                onPlugins = { listsOpen = false; pluginsOpen = true },
                onDelete = { confirmDelete = it },
                onClose = { listsOpen = false },
            )
            if (pluginsOpen) PluginsDialog(vm) { pluginsOpen = false }
            SubTitle("Actualización automática")
            Label("Actualizar canales y películas cada")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(6, 12, 24, 48).forEach { h ->
                    Chip("$h h", s.refreshHours == h) { vm.prefs.update { it.copy(refreshHours = h) } }
                }
            }
            Label("Actualizar guía (EPG) cada")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(6, 12, 24).forEach { h ->
                    Chip("$h h", s.epgRefreshHours == h) { vm.prefs.update { it.copy(epgRefreshHours = h) } }
                }
            }
        },
        SettingsSec("reproduccion", "Reproducción") {
            Chip("📶 Diagnóstico de conexión", false, onDiagnose)
            Label("Formato de canales en vivo (Xtream)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("MPEG-TS (recomendado)", s.liveFormat == LiveFormat.TS) { vm.prefs.update { it.copy(liveFormat = LiveFormat.TS) } }
                Chip("HLS (m3u8)", s.liveFormat == LiveFormat.HLS) { vm.prefs.update { it.copy(liveFormat = LiveFormat.HLS) } }
            }
            Label("Respaldo automático: si un canal se corta mucho, pasar solo a otra calidad del mismo canal (4K → FHD → HD)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Sí", s.autoBackup) { vm.prefs.update { it.copy(autoBackup = true) } }
                Chip("No", !s.autoBackup) { vm.prefs.update { it.copy(autoBackup = false) } }
            }
            Label("DNS alternativo (Cloudflare): úsalo si los canales no cargan o tardan en partir con tu internet. Se aplica al reiniciar la app.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Normal", !s.secureDns) { vm.prefs.update { it.copy(secureDns = false) } }
                Chip("Cloudflare", s.secureDns) { vm.prefs.update { it.copy(secureDns = true) } }
            }
            Label("Pausar TV en vivo: al pausar, la app guarda el canal en la memoria del equipo y sigues donde quedaste. " +
                "\"Siempre\" permite además retroceder lo que ya pasó (usa más espacio).")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Al pausar", s.timeshift == "pause") { vm.prefs.update { it.copy(timeshift = "pause") } }
                Chip("Siempre", s.timeshift == "always") { vm.prefs.update { it.copy(timeshift = "always") } }
                Chip("Desactivado", s.timeshift == "off") { vm.prefs.update { it.copy(timeshift = "off") } }
            }
            Label("Ajuste automático de cuadros (AFR): cambia la TV a 50 o 60 Hz según el canal. Quita los tirones en " +
                "fútbol y paneos. Al cambiar de canal la pantalla puede quedar negra 1-2 s.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Activado", s.afr) { vm.prefs.update { it.copy(afr = true) } }
                Chip("Desactivado", !s.afr) { vm.prefs.update { it.copy(afr = false) } }
            }
            Label("Cambio de canal rápido: los canales parten apenas llega la imagen, y si recorres varios canales seguidos " +
                "solo se conecta al que te detengas (evita bloqueos del servidor).")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Sí", s.fastZap) { vm.prefs.update { it.copy(fastZap = true) } }
                Chip("No", !s.fastZap) { vm.prefs.update { it.copy(fastZap = false) } }
            }
            Label("Volumen parejo entre canales (sube los que suenan bajo y frena los muy fuertes)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Sí", s.leveler) { vm.prefs.update { it.copy(leveler = true) } }
                Chip("No", !s.leveler) { vm.prefs.update { it.copy(leveler = false) } }
            }
            Label("Vista previa del canal al recorrer la lista (TV)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Sí", s.preview) { vm.prefs.update { it.copy(preview = true) } }
                Chip("No", !s.preview) { vm.prefs.update { it.copy(preview = false) } }
            }
            Label("Si un canal se corta, cambiar de formato automáticamente")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Sí", s.autoFallbackFormat) { vm.prefs.update { it.copy(autoFallbackFormat = true) } }
                Chip("No", !s.autoFallbackFormat) { vm.prefs.update { it.copy(autoFallbackFormat = false) } }
            }
            Label("Retraso del vivo (más retraso = más colchón contra cortes)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    LiveDelay.MIN to "Mínimo (casi como la TV)",
                    LiveDelay.NORMAL to "Normal",
                    LiveDelay.SAFE to "Seguro (menos cortes)",
                ).forEach { (k, label) ->
                    Chip(label, s.liveDelay == k) { vm.prefs.update { it.copy(liveDelay = k) } }
                }
            }
            Label("Volver al vivo automáticamente si me quedo atrasado")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Sí", s.autoLive) { vm.prefs.update { it.copy(autoLive = true) } }
                Chip("No", !s.autoLive) { vm.prefs.update { it.copy(autoLive = false) } }
            }
            Label("Buffer (más alto = menos cortes, cambio de canal un poco más lento)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    BufferProfile.LOW to "Bajo (zapping rápido)",
                    BufferProfile.NORMAL to "Normal",
                    BufferProfile.HIGH to "Alto",
                    BufferProfile.MAX to "Máximo (internet inestable)",
                ).forEach { (k, label) ->
                    Chip(label, s.bufferProfile == k) { vm.prefs.update { it.copy(bufferProfile = k) } }
                }
            }
            Label("User-Agent (algunos proveedores solo aceptan ciertos reproductores)")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf(
                    "VLC" to Settings.DEFAULT_UA,
                    "TiviMate" to "TiviMate/5.1.6 (Android 11)",
                    "IPTV Smarters" to "IPTVSmartersPlayer",
                    "Navegador" to "Mozilla/5.0 (Linux; Android 11) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Mobile Safari/537.36",
                ).forEach { (label, value) ->
                    Chip(label, s.userAgent == value) { vm.prefs.update { it.copy(userAgent = value) } }
                }
            }
            OutlinedTextField(
                value = ua, onValueChange = { ua = it }, singleLine = true, label = { Text("User-Agent personalizado") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent),
            )
            if (ua != s.userAgent) Chip("Guardar User-Agent", false) { vm.prefs.update { it.copy(userAgent = ua) } }
        },
        SettingsSec("perfiles", "Perfiles") {
            Label("Cada perfil tiene sus propios favoritos, recientes y \"continuar viendo\". Toca uno para usarlo o editarlo.")
            ProfilesSettings(vm)
        },
        SettingsSec("inicio", "Inicio") {
            Label("Elige qué filas salen en Inicio y en qué orden.")
            com.danilo.fluxiptv.ui.moderna.HomeRowsSettings(vm)
        },
        SettingsSec("equipo", "Mi equipo") {
            var teamsTxt by remember(s.myTeams) { mutableStateOf(s.myTeams) }
            val askNotif = rememberNotificationPermission()
            Label("Escribe tu equipo (o varios separados por coma, ej: Colo-Colo, Chile). Sus partidos de los próximos 7 días " +
                "salen en el Inicio y destacados en la Agenda, y la app te avisa 10 minutos antes y al empezar. " +
                "Reconoce nombres alternativos: \"La U\" = \"U. de Chile\", \"UC\" = \"Católica\".")
            OutlinedTextField(
                value = teamsTxt, onValueChange = { teamsTxt = it }, singleLine = true, label = { Text("Equipos favoritos") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent),
            )
            if (teamsTxt.trim() != s.myTeams) Chip("Guardar equipos", false) { askNotif(); vm.prefs.update { it.copy(myTeams = teamsTxt.trim()) } }
        },
        SettingsSec("apariencia", "Apariencia") {
            SubTitle("Tema de color")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(10.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Themes.all.forEach { t ->
                    val sel = s.theme == t.id
                    FocusBox(
                        onClick = { Themes.apply(t.id); vm.prefs.update { it.copy(theme = t.id) } },
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.glass(RoundedCornerShape(16.dp)),
                    ) { _ ->
                        Column(Modifier.padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                            androidx.compose.foundation.layout.Box(
                                Modifier.size(width = 64.dp, height = 28.dp)
                                    .background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(t.a, t.b)), RoundedCornerShape(14.dp))
                                    .then(if (sel) Modifier.border(2.dp, Color.White, RoundedCornerShape(14.dp)) else Modifier)
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(t.name + if (sel) " ✓" else "", color = Color.White, fontSize = 12.sp)
                        }
                    }
                }
            }
            SubTitle("Rendimiento")
            Label("Liviano quita brillos y transparencias para que la app vaya fluida en TV box modestas (Mi Box 3, etc.).")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("auto" to "Automático" + if (s.performance == "auto") (if (Perf.lite) " (liviano)" else " (completo)") else "",
                    "lite" to "Liviano", "full" to "Completo").forEach { (k, label) ->
                    Chip(label, s.performance == k) {
                        vm.prefs.update { it.copy(performance = k) }
                        Perf.apply(ctx, k)
                    }
                }
            }
        },
        SettingsSec("general", "General") {
            SubTitle("Al abrir la app")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Mostrar el inicio", !s.startLast) { vm.prefs.update { it.copy(startLast = false) } }
                Chip("📺 Ir directo al último canal", s.startLast) { vm.prefs.update { it.copy(startLast = true) } }
            }
            SubTitle("Hora")
            Label("La guía, la agenda, el reloj, los recordatorios y las repeticiones usan esta hora. " +
                "\"Chile\" funciona aunque la TV box tenga mal configurada la zona horaria (incluye horario de verano).")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("🇨🇱 Hora de Chile", s.timeZone == "chile") { vm.prefs.update { it.copy(timeZone = "chile") } }
                Chip("La del equipo", s.timeZone == "device") { vm.prefs.update { it.copy(timeZone = "device") } }
            }
            Label("Hora actual en la app: " + remember(s.timeZone) { java.text.SimpleDateFormat("EEEE dd/MM HH:mm", java.util.Locale("es")).format(java.util.Date()) })
        },
        SettingsSec("parental", "Control parental") {
            val tick by vm.store.changes.collectAsState()
            val hasPin = remember(tick) { vm.store.hasPin() }
            Label(
                if (!hasPin) "Crea un PIN y luego bloquea categorías en \"Organizar categorías\" (🔒) o activa \"Ocultar contenido de adultos\"."
                else if (vm.store.unlocked) "PIN activo · desbloqueado en esta sesión: lo bloqueado se ve con 🔓 hasta que cierres la app o toques \"Bloquear ahora\""
                else "PIN activo · las categorías bloqueadas y sus canales están ocultos en toda la app"
            )
            val adultOn = remember(tick) { vm.store.adultFilter() }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!hasPin) Chip("Crear PIN", false) { vm.pinPrompt.value = PinPrompt(PinMode.CREATE) {} }
                else {
                    Chip("Cambiar PIN", false) { vm.requirePin { vm.pinPrompt.value = PinPrompt(PinMode.CREATE) {} } }
                    Chip("Quitar PIN", false) { vm.requirePin { vm.store.setPin(null) } }
                    if (vm.store.unlocked) Chip("🔒 Bloquear ahora", false) { vm.lockNow() }
                    else Chip("🔓 Mostrar lo bloqueado", false) { vm.requirePin {} }
                }
                // también esconde canales y películas con nombre de adultos dentro de otras categorías,
                // y bloquea solas las categorías de adultos que agregue el proveedor después
                Chip(if (adultOn) "🔞 Ocultar contenido de adultos: Sí" else "🔞 Ocultar contenido de adultos: No", adultOn) {
                    vm.requirePin {
                        if (adultOn) { vm.store.setAdultFilter(false); return@requirePin }
                        val p = active ?: return@requirePin
                        scope.launch {
                            var n = 0
                            listOf(com.danilo.fluxiptv.data.Kind.LIVE, com.danilo.fluxiptv.data.Kind.MOVIE, com.danilo.fluxiptv.data.Kind.SERIES).forEach { k ->
                                n += vm.store.lockAdult(p.id, k, vm.repo.library.categoriesOf(p.id, k))
                            }
                            vm.store.setAdultFilter(true)
                            vm.lockNow()
                            android.widget.Toast.makeText(ctx, "Contenido de adultos oculto ($n categorías bloqueadas)", android.widget.Toast.LENGTH_SHORT).show()
                        }
                    }
                }
            }
        },
        SettingsSec("fichas", "Fichas y subtítulos") {
            SubTitle("Fichas de películas y series (TMDB)")
            var tmdb by remember(s.tmdbKey) { mutableStateOf(s.tmdbKey) }
            Label("Gratis: crea una cuenta en themoviedb.org → Ajustes → API → solicita una clave (uso personal) y pégala aquí. " +
                "Así verás sinopsis en español, pósters en alta calidad, reparto y tráileres.")
            OutlinedTextField(
                value = tmdb, onValueChange = { tmdb = it }, singleLine = true, label = { Text("Clave API de TMDB") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent),
            )
            Chip("📱 Escribirla desde el celular (QR)", false, onReceive)
            if (s.tmdbKey.isNotBlank()) Text("✓ Clave configurada", color = FluxColors.Good, fontSize = 13.sp)
            if (tmdb.trim() != s.tmdbKey) Chip("Probar y guardar clave", false) {
                scope.launch {
                    val err = com.danilo.fluxiptv.data.Tmdb.test(tmdb.trim())
                    if (err == null) vm.prefs.update { it.copy(tmdbKey = tmdb.trim()) }
                    android.widget.Toast.makeText(ctx, err ?: "Clave guardada ✓", android.widget.Toast.LENGTH_SHORT).show()
                }
            }

            Spacer(Modifier.height(6.dp))
            Text("Subtítulos en español", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            Label("Automáticos: con audio en inglés se ponen solos. Películas y series: en español (los que trae el video; " +
                "si no trae, se bajan de OpenSubtitles con tu clave). Canales en vivo: los que traiga la señal. " +
                "Con audio en español quedan apagados. " +
                "En una película también se apagan con OK → Audio y subt. → Desactivados.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Automáticos", s.autoSubs) { vm.prefs.update { it.copy(autoSubs = true) } }
                Chip("Desactivados", !s.autoSubs) { vm.prefs.update { it.copy(autoSubs = false) } }
            }
            if (s.autoSubs && s.subsKey.isBlank()) Text("Sin clave de OpenSubtitles solo se usan los subtítulos que trae el video.",
                color = FluxColors.TextDim, fontSize = 12.sp)
            Spacer(Modifier.height(6.dp))
            Text("Subtítulos descargables (OpenSubtitles)", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            var osKey by remember(s.subsKey) { mutableStateOf(s.subsKey) }
            Label("Gratis: crea una cuenta en opensubtitles.com → tu perfil → \"API consumers\" → crea una clave y pégala aquí. " +
                "Luego, en una película: OK → Audio y subt. → Buscar subtítulos en español.")
            OutlinedTextField(
                value = osKey, onValueChange = { osKey = it }, singleLine = true, label = { Text("Clave API de OpenSubtitles") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent),
            )
            Chip("📱 Escribirla desde el celular (QR)", false, onReceive)
            if (s.subsKey.isNotBlank()) Text("✓ Clave guardada", color = FluxColors.Good, fontSize = 13.sp)
            if (osKey.trim() != s.subsKey) Chip("Probar y guardar clave", false) {
                scope.launch {
                    val err = com.danilo.fluxiptv.data.Subtitles.test(osKey.trim())
                    if (err == null) vm.prefs.update { it.copy(subsKey = osKey.trim()) }
                    android.widget.Toast.makeText(ctx, err ?: "Clave guardada ✓", android.widget.Toast.LENGTH_SHORT).show()
                }
            }
        },
        SettingsSec("celular", "Celular y otros equipos") {
            SubTitle("Control remoto desde el celular")
            RemoteSettings()
            SubTitle("Pasar a otro equipo")
            Label("En la TV box usa \"Recibir desde el celular\"; en el celular usa \"Copiar configuración\" y pégala en la página que se abre al escanear.")
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("📱 Recibir desde el celular (QR)", false, onReceive)
                Chip("Copiar configuración", false) {
                    scope.launch {
                        val code = com.danilo.fluxiptv.data.ConfigTransfer.export(ctx.applicationContext as com.danilo.fluxiptv.FluxApp)
                        val cm = ctx.getSystemService(android.content.ClipboardManager::class.java)
                        cm.setPrimaryClip(android.content.ClipData.newPlainText("Flux IPTV", code))
                        android.widget.Toast.makeText(ctx, "Configuración copiada. Pégala en la página de la TV.", android.widget.Toast.LENGTH_LONG).show()
                    }
                }
                Chip("Compartir configuración", false) {
                    scope.launch {
                        val code = com.danilo.fluxiptv.data.ConfigTransfer.export(ctx.applicationContext as com.danilo.fluxiptv.FluxApp)
                        val send = android.content.Intent(android.content.Intent.ACTION_SEND).setType("text/plain")
                            .putExtra(android.content.Intent.EXTRA_TEXT, code)
                        ctx.startActivity(android.content.Intent.createChooser(send, "Enviar configuración"))
                    }
                }
            }
        },
        SettingsSec("sistema", "Actualizaciones e informes") {
            SubTitle("Actualizaciones")
            if (!com.danilo.fluxiptv.data.Updater.ENABLED) {
                Label("Versión instalada: ${com.danilo.fluxiptv.data.Updater.currentVersionName(ctx)}. Flux 2 es una versión de prueba: no busca actualizaciones.")
            } else {
            var updUrl by remember(s.updateUrl) { mutableStateOf(s.updateUrl) }
            Label("Versión instalada: ${com.danilo.fluxiptv.data.Updater.currentVersionName(ctx)}. " +
                "La app busca versiones nuevas en GitHub y avisa sola. Solo escribe una URL si publicas las versiones en otro lado.")
            OutlinedTextField(
                value = updUrl, onValueChange = { updUrl = it }, singleLine = true, label = { Text("URL de version.json (vacío = GitHub)") },
                modifier = Modifier.fillMaxWidth(),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (updUrl.trim() != s.updateUrl) Chip("Guardar URL", false) { vm.prefs.update { it.copy(updateUrl = updUrl.trim()) } }
                Chip("Buscar actualización", false) { vm.checkUpdates(manual = true) }
            }
            }
            SubTitle("Grabaciones e informes")
            var crashOpen by remember { mutableStateOf(false) }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("⏺ Ver grabaciones", false) { vm.recordingsOpen.value = true }
                Chip("🩺 Informe de errores", false) { crashOpen = true }
            }
            if (crashOpen) CrashDialog { crashOpen = false }
        },
        SettingsSec("ayuda", "Botones del control") {
            Text(
                "Arriba/Abajo: cambiar canal · OK: menú rápido con todas las opciones · Atrás o Izquierda: lista de canales · Derecha: info del canal · " +
                    "Números: ir al canal · Menú: audio/subtítulos · Botón rojo: formato de imagen · " +
                    "Botón verde o ⏩: volver al vivo · Derecha dos veces: canal anterior · OK largo: pausar/retroceder el vivo",
                color = FluxColors.TextDim, fontSize = 13.sp,
            )
        },
    )
    if (!wideSettings) {
        // celular: todo en una columna, como antes
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(20.dp).widthIn(max = 900.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            sections.forEach { sec ->
                SectionTitle(sec.title)
                sec.content(this)
                Spacer(Modifier.height(10.dp))
            }
            Spacer(Modifier.height(navInset()))
        }
    } else Row(Modifier.fillMaxSize()) {
        // TV: secciones a la izquierda; al recorrerlas se muestra su contenido a la derecha
        SettingsMenu(sections, secId) { secId = it }
        val curSec = sections.firstOrNull { it.id == secId } ?: sections.first()
        androidx.compose.runtime.key(curSec.id) {
            Column(
                Modifier.weight(1f).fillMaxHeight().verticalScroll(rememberScrollState())
                    .padding(start = 36.dp, end = 32.dp, top = 18.dp).widthIn(max = 900.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                SectionTitle(curSec.title)
                curSec.content(this)
                Spacer(Modifier.height(navInset()))
            }
        }
    }

    confirmDelete?.let { p ->
        AlertDialog(
            onDismissRequest = { confirmDelete = null },
            title = { Text("Eliminar lista") },
            text = { Text("¿Eliminar \"${p.name}\" con sus favoritos y guía guardada?") },
            confirmButton = { TvButton(onClick = { vm.deletePlaylist(p.id); confirmDelete = null }) { Text("Eliminar") } },
            dismissButton = { TvButton(onClick = { confirmDelete = null }) { Text("Cancelar") } },
            containerColor = FluxColors.Surface,
        )
    }
}

@Composable
private fun Label(t: String) = Text(t, color = FluxColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))

internal fun fmtDate(t: Long): String =
    if (t <= 0) "nunca" else SimpleDateFormat("dd/MM HH:mm", Locale.getDefault()).format(Date(t))

/** QR para usar el celular como control remoto de esta TV box */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun RemoteSettings() {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val app = ctx.applicationContext as com.danilo.fluxiptv.FluxApp
    var on by remember { mutableStateOf(app.remoteEnabled()) }
    val url = remember(on) { if (on) com.danilo.fluxiptv.data.RemoteServer.url(ctx) else null }
    val qr = remember(url) { url?.let { qrBitmap(it, 400) } }
    Label("Escanea el código con la cámara del celular (misma red Wi-Fi) y tendrás flechas, OK, canales, volumen, teclado y tus favoritos.")
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Chip("Activado", on) { on = true; app.setRemoteEnabled(true) }
        Chip("Desactivado", !on) { on = false; app.setRemoteEnabled(false) }
    }
    if (on) {
        if (qr != null) Row(verticalAlignment = Alignment.CenterVertically) {
            androidx.compose.foundation.layout.Box(Modifier.background(Color.White, RoundedCornerShape(14.dp)).padding(10.dp)) {
                androidx.compose.foundation.Image(qr.asImageBitmap(), "QR control remoto", Modifier.size(150.dp))
            }
            Spacer(Modifier.width(14.dp))
            Column {
                Text(url ?: "", color = FluxColors.Accent, fontSize = 14.sp, fontWeight = FontWeight.Bold)
                Text("Código: ${com.danilo.fluxiptv.data.RemoteServer.code(ctx)}", color = FluxColors.TextDim, fontSize = 13.sp)
                Text("Tip: en el navegador del celular usa \"Agregar a pantalla de inicio\" para tenerlo como app.",
                    color = FluxColors.TextDim, fontSize = 12.sp)
            }
        } else Text("Conecta este equipo a Wi-Fi o cable para usar el control remoto.", color = FluxColors.Live, fontSize = 13.sp)
    }
}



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


/** Una sección de Ajustes: id, título del menú y su contenido */
class SettingsSec(val id: String, val title: String, val content: @Composable androidx.compose.foundation.layout.ColumnScope.() -> Unit)

/** Subtítulo dentro de una sección que junta varios temas */
@Composable
private fun SubTitle(t: String) {
    Text(t.removePrefix("⚽ "), color = Color.White, fontSize = 19.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.SemiBold,
        modifier = Modifier.padding(top = 10.dp))
}

/** Menú lateral de Ajustes: al recorrerlo cambia la sección; OK o derecha entra a ella */
@Composable
private fun SettingsMenu(sections: List<SettingsSec>, selected: String, onSelect: (String) -> Unit) {
    val state = androidx.compose.foundation.lazy.rememberLazyListState()
    val wrap = rememberWrapNav(state)
    val focusManager = androidx.compose.ui.platform.LocalFocusManager.current
    // al volver con ← desde el contenido, el foco entra en la sección abierta (no en la de al lado,
    // que además la cambiaba al recibir el foco)
    val selReq = androidx.compose.runtime.remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.foundation.lazy.LazyColumn(
        Modifier.categoryEnter(state, "c", selected, selReq).width(270.dp).fillMaxHeight().drawBehind {
            drawRect(FluxColors.Line, topLeft = androidx.compose.ui.geometry.Offset(size.width - 1.dp.toPx(), 0f),
                size = androidx.compose.ui.geometry.Size(1.dp.toPx(), size.height))
        },
        state = state, contentPadding = androidx.compose.foundation.layout.PaddingValues(vertical = 14.dp),
    ) {
        items(sections.size, key = { sections[it].id }) { i ->
            val sec = sections[i]
            FocusBox(
                onClick = { onSelect(sec.id); focusManager.moveFocus(androidx.compose.ui.focus.FocusDirection.Right) },
                onFocus = { onSelect(sec.id) },
                selected = sec.id == selected,
                bar = true,
                shape = androidx.compose.ui.graphics.RectangleShape,
                modifier = Modifier.wrapNav(wrap, i, sections.size)
                    .then(if (sec.id == selected) Modifier.focusRequester(selReq) else Modifier)
                    .fillMaxWidth().padding(end = 1.dp),
            ) { f ->
                Text(
                    sec.title, color = if (f || sec.id == selected) Color.White else FluxColors.TextSoft,
                    fontSize = 19.sp, fontFamily = FluxFonts.Display,
                    fontWeight = if (sec.id == selected) FontWeight.SemiBold else FontWeight.Medium,
                    maxLines = 1, modifier = Modifier.padding(start = 26.dp, end = 14.dp, top = 12.dp, bottom = 12.dp),
                )
            }
        }
    }
}
