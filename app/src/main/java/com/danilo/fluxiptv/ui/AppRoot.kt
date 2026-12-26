package com.danilo.fluxiptv.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.danilo.fluxiptv.data.Playlist

private fun Section.icon(): ImageVector = when (this) {
    Section.HOME -> Icons.Default.Home
    Section.AGENDA -> Icons.Default.SportsSoccer
    Section.LEAGUES -> Icons.Default.EmojiEvents
    Section.SPORT_NBA, Section.SPORT_F1, Section.SPORT_UFC, Section.SPORT_TENNIS, Section.SPORT_NFL -> Icons.Default.EmojiEvents
    Section.LIVE -> Icons.Default.LiveTv
    Section.GUIDE -> Icons.Default.DateRange
    Section.MOVIES -> Icons.Default.Movie
    Section.SERIES -> Icons.Default.VideoLibrary
    Section.FAVORITES -> Icons.Default.Star
    Section.SEARCH -> Icons.Default.Search
    Section.SETTINGS -> Icons.Default.Settings
}

@Composable
fun AppRoot(vm: MainViewModel = viewModel()) {
    val playlists by vm.playlists.collectAsState()
    val active by vm.active.collectAsState()
    val section by vm.section.collectAsState()
    val seriesOpen by vm.seriesOpen.collectAsState()
    val movieOpen by vm.movieOpen.collectAsState()
    val recordingsOpen by vm.recordingsOpen.collectAsState()
    var editing by remember { mutableStateOf<Playlist?>(null) }
    var adding by remember { mutableStateOf(false) }
    val addReq by vm.addPlaylistRequest.collectAsState()
    androidx.compose.runtime.LaunchedEffect(addReq) { if (addReq) { adding = true; vm.addPlaylistRequest.value = false } }
    var organizing by remember { mutableStateOf(false) }
    var receiving by remember { mutableStateOf(false) }
    var diagnosing by remember { mutableStateOf(false) }
    // "¿Quién está viendo?" una vez por sesión si hay varios perfiles
    var profilePicked by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    // equipo sin listas: primero se ofrece entrar a la cuenta. Se queda hasta que llegó todo (las listas aparecen antes que los perfiles)
    val cloud by com.danilo.fluxiptv.data.cloud.CloudShare.status.collectAsState()
    var welcome by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    var skipped by androidx.compose.runtime.saveable.rememberSaveable { mutableStateOf(false) }
    val noLists = playlists?.isEmpty() == true
    androidx.compose.runtime.LaunchedEffect(noLists, cloud.busy, cloud.on, cloud.error, playlists == null) {
        if (playlists == null || cloud.busy) return@LaunchedEffect
        if (com.danilo.fluxiptv.AppIdentity.FAMILY && !cloud.on) welcome = true     // Flux Familia: siempre con cuenta
        else if (noLists && !cloud.on && !skipped) welcome = com.danilo.fluxiptv.data.cloud.CloudShare.available
        else if (welcome && (!noLists || (cloud.on && cloud.error == null))) welcome = false
    }
    val hasManyProfiles = remember(welcome) { vm.store.profiles().size > 1 }

    val pin by vm.pinPrompt.collectAsState()
    pin?.let { p -> PinDialog(vm.store, p) { vm.pinPrompt.value = null } }
    // texto escrito desde el control remoto del celular -> búsqueda
    androidx.compose.runtime.DisposableEffect(Unit) {
        com.danilo.fluxiptv.data.RemoteServer.onText = { t -> vm.section.value = Section.SEARCH; vm.query.value = t }
        onDispose { com.danilo.fluxiptv.data.RemoteServer.onText = null }
    }
    // la app se cerró sola la última vez: ofrecer ver el informe
    val crashCtx = androidx.compose.ui.platform.LocalContext.current
    var showCrash by remember { mutableStateOf(com.danilo.fluxiptv.data.CrashLog.pending(crashCtx)) }
    if (showCrash) CrashDialog { showCrash = false; com.danilo.fluxiptv.data.CrashLog.markSeen(crashCtx) }
    // actualizaciones: al abrir y cada hora con la app a la vista (a GitHub se le pregunta cada 6 h como máximo)
    val updOwner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    androidx.compose.runtime.LaunchedEffect(updOwner) {
        updOwner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            while (true) { vm.checkUpdates(manual = false); kotlinx.coroutines.delay(3_600_000L) }
        }
    }
    val upd by vm.update.collectAsState()
    upd?.let { UpdateDialog(it, onLater = { vm.snoozeUpdate() }) }
    val newVer by vm.newVersion.collectAsState()
    if (newVer) NewVersionDialog(onLater = { vm.snoozeNewVersion() })
    // aviso de partido con la app abierta (en la TV la notificación no siempre se ve)
    val owner = androidx.compose.ui.platform.LocalLifecycleOwner.current
    var kickoff by remember { mutableStateOf<com.danilo.fluxiptv.data.Reminder?>(null) }
    androidx.compose.runtime.LaunchedEffect(owner) {
        owner.repeatOnLifecycle(androidx.lifecycle.Lifecycle.State.STARTED) {
            com.danilo.fluxiptv.data.Reminders.fired.collect { kickoff = it }
        }
    }
    kickoff?.let { r ->
        androidx.compose.runtime.LaunchedEffect(r) { kotlinx.coroutines.delay(45_000); if (kickoff === r) kickoff = null }
        androidx.compose.material3.AlertDialog(
            onDismissRequest = { kickoff = null },
            title = { Text(if (r.lead > 0) "⚽ Empieza en ${r.lead} min" else "⚽ ¡Empieza ahora!") },
            text = { Text("${r.title}\n${r.channel}") },
            confirmButton = {
                androidx.compose.material3.TextButton(onClick = {
                    kickoff = null
                    crashCtx.startActivity(com.danilo.fluxiptv.player.PlayerActivity.intentFor(crashCtx, r.pid, com.danilo.fluxiptv.data.Kind.LIVE, r.categoryId, r.streamId))
                }) { Text("▶ Ver ahora") }
            },
            dismissButton = { androidx.compose.material3.TextButton(onClick = { kickoff = null }) { Text("Cerrar") } },
        )
    }
    // "¿Dónde verla?" (tendencias y búsqueda en todas las listas): encima de cualquier pantalla
    // el estado del Inicio (posición de la lista y de cada fila) se guarda mientras se ve una película o
    // serie: al volver, la pantalla queda donde estaba y no arriba
    val mainState = androidx.compose.runtime.saveable.rememberSaveableStateHolder()
    val picker by vm.picker.collectAsState()
    picker?.let { g -> SourcePicker(vm, g) { vm.picker.value = null } }
    val updMsg by vm.updateMsg.collectAsState()
    val appCtx = androidx.compose.ui.platform.LocalContext.current
    androidx.compose.runtime.LaunchedEffect(updMsg) {
        updMsg?.let { android.widget.Toast.makeText(appCtx, it, android.widget.Toast.LENGTH_LONG).show(); vm.updateMsg.value = null }
    }
    com.danilo.fluxiptv.ui.moderna.ModernBackground(
        if (isWide()) com.danilo.fluxiptv.ui.moderna.Backdrop.BLUE else com.danilo.fluxiptv.ui.moderna.Backdrop.BLACK,
    ) {
        when {
            playlists == null -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = FluxColors.Accent)
            }
            welcome -> com.danilo.fluxiptv.ui.moderna.WelcomeScreen { skipped = true; welcome = false }
            !profilePicked && hasManyProfiles && !playlists.isNullOrEmpty() -> {
                ProfilePickerScreen(vm) { profilePicked = true }
            }
            diagnosing -> {
                BackHandler { diagnosing = false }
                DiagnosticsScreen(vm) { diagnosing = false }
            }
            receiving -> {
                BackHandler { receiving = false }
                ReceiveScreen { receiving = false; adding = false }
            }
            playlists!!.isEmpty() || adding || editing != null -> {
                // sin listas, Atrás vuelve a la pantalla de entrada
                BackHandler(enabled = playlists!!.isNotEmpty() || (skipped && !cloud.on)) {
                    adding = false; editing = null
                    if (playlists!!.isEmpty()) { skipped = false; welcome = true }
                }
                AddPlaylistScreen(
                    vm = vm,
                    editing = editing,
                    canCancel = playlists!!.isNotEmpty(),
                    onReceive = { receiving = true },
                    onDone = { adding = false; editing = null; vm.section.value = Section.LIVE },
                )
            }
            organizing -> {
                BackHandler { organizing = false }
                CategoryEditorScreen(vm) { organizing = false }
            }
            recordingsOpen -> {
                BackHandler { vm.recordingsOpen.value = false }
                RecordingsScreen(vm) { vm.recordingsOpen.value = false }
            }
            movieOpen != null -> {
                BackHandler { vm.closeMovie() }
                androidx.compose.runtime.key(vm.detailTick.collectAsState().value) { com.danilo.fluxiptv.ui.moderna.ModernDetailScreen(vm, movieOpen!!) }
            }
            seriesOpen != null -> {
                BackHandler { vm.closeSeries() }
                androidx.compose.runtime.key(vm.detailTick.collectAsState().value) { com.danilo.fluxiptv.ui.moderna.ModernDetailScreen(vm, seriesOpen!!) }
            }
            else -> {
                // en Inicio, Atrás pide confirmar (otra vez antes de 2,5 s) para no salir de la app sin querer
                // (p. ej. al cerrar un canal que aún cargaba, el segundo Atrás sacaba a la pantalla de la TV)
                var exitArmed by remember { mutableStateOf(false) }
                val ctx = androidx.compose.ui.platform.LocalContext.current
                if (exitArmed) androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(2_500); exitArmed = false }
                // en la TV, Atrás desde el contenido (abajo o a mitad de una lista) sube primero a la pestaña
                // en la que estás; recién desde la barra va a Inicio (o pide confirmar para salir)
                val wide = isWide()
                val inBar = com.danilo.fluxiptv.ui.moderna.RailFocus.inBar
                val action = MainBack.decide(onHome = section == Section.HOME, inBar = inBar, exitArmed = exitArmed, wide = wide)
                BackHandler(enabled = action != MainBack.Action.EXIT) {
                    when (MainBack.decide(section == Section.HOME, com.danilo.fluxiptv.ui.moderna.RailFocus.inBar, exitArmed, wide)) {
                        MainBack.Action.FOCUS_BAR -> if (!com.danilo.fluxiptv.ui.moderna.RailFocus.focusSelected()) {
                            if (section != Section.HOME) vm.section.value = Section.HOME
                        }
                        MainBack.Action.GO_HOME -> vm.section.value = Section.HOME
                        MainBack.Action.ARM_EXIT -> {
                            exitArmed = true
                            android.widget.Toast.makeText(ctx, "Atrás otra vez para salir", android.widget.Toast.LENGTH_SHORT).show()
                        }
                        MainBack.Action.EXIT -> {}
                    }
                }
                mainState.SaveableStateProvider("main") { com.danilo.fluxiptv.ui.moderna.ModernScaffold(vm, section) { s ->
                    when (s) {
                        Section.HOME -> HomeScreen(vm)
                        Section.AGENDA -> com.danilo.fluxiptv.ui.moderna.SportsScreen(vm, com.danilo.fluxiptv.data.SportKind.FUTBOL)
                        Section.SPORT_NBA -> com.danilo.fluxiptv.ui.moderna.SportsScreen(vm, com.danilo.fluxiptv.data.SportKind.NBA)
                        Section.SPORT_F1 -> com.danilo.fluxiptv.ui.moderna.SportsScreen(vm, com.danilo.fluxiptv.data.SportKind.F1)
                        Section.SPORT_UFC -> com.danilo.fluxiptv.ui.moderna.SportsScreen(vm, com.danilo.fluxiptv.data.SportKind.UFC)
                        Section.SPORT_TENNIS -> com.danilo.fluxiptv.ui.moderna.SportsScreen(vm, com.danilo.fluxiptv.data.SportKind.TENIS)
                        Section.SPORT_NFL -> com.danilo.fluxiptv.ui.moderna.SportsScreen(vm, com.danilo.fluxiptv.data.SportKind.NFL)
                        Section.LEAGUES -> com.danilo.fluxiptv.ui.moderna.ManageSportsScreen(vm)
                        Section.LIVE -> com.danilo.fluxiptv.ui.moderna.LiveTvScreen(vm, guide = false)
                        Section.GUIDE -> com.danilo.fluxiptv.ui.moderna.LiveTvScreen(vm, guide = true)
                        Section.MOVIES -> VodScreen(vm, vm.movies, isSeries = false)
                        Section.SERIES -> VodScreen(vm, vm.series, isSeries = true)
                        Section.FAVORITES -> FavoritesScreen(vm)
                        Section.SEARCH -> com.danilo.fluxiptv.ui.moderna.ModernSearchScreen(vm)
                        Section.SETTINGS -> com.danilo.fluxiptv.ui.moderna.ModernSettingsScreen(
                            vm, com.danilo.fluxiptv.ui.moderna.SettingsActions(
                                onAdd = { adding = true }, onEdit = { editing = it },
                                onOrganize = { organizing = true }, onReceive = { receiving = true },
                                onDiagnose = { diagnosing = true },
                            ),
                        )
                    }
                } }
            }
        }
    }
}

@Composable
internal fun SyncBar(vm: MainViewModel) {
    val s by vm.sync.collectAsState()
    val text = s.error ?: s.message.takeIf { s.running } ?: if (s.epgRunning) "Actualizando guía de programación…" else null
    if (text != null) {
        Row(
            Modifier.fillMaxWidth()
                .background(if (s.error != null) Color(0xFF5A1A20) else FluxColors.SurfaceHi)
                .padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (s.running || (s.epgRunning && s.error == null)) {
                CircularProgressIndicator(Modifier.size(14.dp), color = FluxColors.Accent, strokeWidth = 2.dp)
                Spacer(Modifier.width(10.dp))
            }
            Text(text, color = Color.White, fontSize = 13.sp, modifier = Modifier.weight(1f), maxLines = 2)
            if (s.error != null) TvIconButton(onClick = { vm.repo.clearMessage() }, modifier = Modifier.size(28.dp)) {
                Icon(Icons.Default.Close, "Cerrar", tint = Color.White)
            }
        }
    } else Spacer(Modifier.height(0.dp))
}

/** Qué hace Atrás en las pantallas principales (Inicio, Películas, Series, En vivo, Deportes…) */
internal object MainBack {
    enum class Action { FOCUS_BAR, GO_HOME, ARM_EXIT, EXIT }
    fun decide(onHome: Boolean, inBar: Boolean, exitArmed: Boolean, wide: Boolean): Action = when {
        wide && !inBar -> Action.FOCUS_BAR
        !onHome -> Action.GO_HOME
        exitArmed -> Action.EXIT
        else -> Action.ARM_EXIT
    }
}
