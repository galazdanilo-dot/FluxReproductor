package com.danilo.fluxiptv.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.draw.clip
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.EmojiEvents
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.SportsSoccer
import androidx.compose.material.icons.filled.LiveTv
import androidx.compose.material.icons.filled.Movie
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.NavigationBarItemDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.lifecycle.repeatOnLifecycle
import androidx.compose.runtime.setValue
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.foundation.focusGroup
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.viewmodel.compose.viewModel
import com.danilo.fluxiptv.data.Playlist

private fun Section.icon(): ImageVector = when (this) {
    Section.HOME -> Icons.Default.Home
    Section.AGENDA -> Icons.Default.SportsSoccer
    Section.LEAGUES -> Icons.Default.EmojiEvents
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
    val hasManyProfiles = remember { vm.store.profiles().size > 1 }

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
    // actualizaciones: revisa al abrir (máx. cada 12 h)
    androidx.compose.runtime.LaunchedEffect(Unit) { vm.checkUpdates(manual = false) }
    val upd by vm.update.collectAsState()
    upd?.let { UpdateDialog(it) { vm.update.value = null } }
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
                BackHandler(enabled = playlists!!.isNotEmpty()) { adding = false; editing = null }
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
                com.danilo.fluxiptv.ui.moderna.ModernDetailScreen(vm, movieOpen!!)
            }
            seriesOpen != null -> {
                BackHandler { vm.closeSeries() }
                com.danilo.fluxiptv.ui.moderna.ModernDetailScreen(vm, seriesOpen!!)
            }
            else -> {
                // en Inicio, Atrás pide confirmar (otra vez antes de 2,5 s) para no salir de la app sin querer
                // (p. ej. al cerrar un canal que aún cargaba, el segundo Atrás sacaba a la pantalla de la TV)
                var exitArmed by remember { mutableStateOf(false) }
                val ctx = androidx.compose.ui.platform.LocalContext.current
                if (exitArmed) androidx.compose.runtime.LaunchedEffect(Unit) { kotlinx.coroutines.delay(2_500); exitArmed = false }
                BackHandler(enabled = section != Section.HOME || !exitArmed) {
                    if (section != Section.HOME) vm.section.value = Section.HOME
                    else {
                        exitArmed = true
                        android.widget.Toast.makeText(ctx, "Atrás otra vez para salir", android.widget.Toast.LENGTH_SHORT).show()
                    }
                }
                mainState.SaveableStateProvider("main") { com.danilo.fluxiptv.ui.moderna.ModernScaffold(vm, section) { s ->
                    when (s) {
                        Section.HOME -> HomeScreen(vm)
                        Section.AGENDA -> com.danilo.fluxiptv.ui.moderna.SportsScreen(vm)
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
private fun MainScaffold(
    vm: MainViewModel,
    section: Section,
    active: Playlist?,
    content: @Composable (Section) -> Unit,
) {
    val wide = isWide()
    if (wide) {
        // TV / pantalla ancha: pestañas arriba (más ancho para el contenido que el menú lateral)
        Column(Modifier.fillMaxSize()) {
            TopNavBar(vm, section, active) { vm.section.value = it }
            SyncBar(vm)
            // transición suave entre secciones: la nueva aparece con un fundido corto y un leve desplazamiento
            Box(Modifier.weight(1f).padding(top = 6.dp)) {
                androidx.compose.animation.AnimatedContent(
                    targetState = section,
                    transitionSpec = {
                        if (Perf.lite) androidx.compose.animation.EnterTransition.None togetherWith androidx.compose.animation.ExitTransition.None
                        else (androidx.compose.animation.fadeIn(androidx.compose.animation.core.tween(220, delayMillis = 60)) +
                            androidx.compose.animation.slideInVertically(androidx.compose.animation.core.tween(260)) { it / 40 }) togetherWith
                            androidx.compose.animation.fadeOut(androidx.compose.animation.core.tween(90))
                    },
                    label = "section",
                ) { s -> content(s) }
            }
        }
    } else {
        Box(Modifier.fillMaxSize()) {
            Column(Modifier.fillMaxSize().statusBarsPadding()) {
                MobileHeader(vm, section, active)
                SyncBar(vm)
                // el contenido pasa por debajo de la barra flotante
                Box(Modifier.weight(1f)) { content(section) }
            }
            FloatingNav(
                section,
                onSelect = { vm.section.value = it },
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            )
        }
    }
}

/** Encabezado del celular: logo con degradado, lista activa y buscar */
@Composable
private fun MobileHeader(vm: MainViewModel, section: Section, active: Playlist?) {
    Row(
        Modifier.fillMaxWidth().padding(start = 18.dp, end = 8.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f)) {
            BrandLogo(22)
            Text(
                (if (section == Section.SEARCH) "Buscar" else section.label) + (active?.let { " · ${it.name}" } ?: ""),
                color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
            )
        }
        TvIconButton(
            onClick = { vm.section.value = Section.SEARCH },
            modifier = Modifier.size(42.dp).glass(RoundedCornerShape(14.dp)),
        ) { Icon(Icons.Default.Search, "Buscar", tint = Color.White) }
    }
}

/** Barra de navegación flotante de vidrio; la sección activa se expande con su nombre */
@Composable
private fun FloatingNav(section: Section, onSelect: (Section) -> Unit, modifier: Modifier = Modifier) {
    // en el celular Favoritos está dentro de Inicio, para que la barra no quede apretada
    val items = listOf(Section.HOME, Section.LIVE, Section.GUIDE, Section.MOVIES, Section.SERIES, Section.SETTINGS)
    Row(
        modifier.fillMaxWidth()
            .clip(RoundedCornerShape(26.dp))
            .background(Color(0xE60E1119))
            .border(1.dp, FluxColors.GlassBorder, RoundedCornerShape(26.dp))
            .padding(6.dp),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
    ) {
        items.forEach { s ->
            val sel = s == section
            Row(
                Modifier
                    .clip(RoundedCornerShape(20.dp))
                    .then(if (sel) Modifier.background(FluxBrush.accentH) else Modifier)
                    .clickable { onSelect(s) }
                    .animateContentSize()
                    .padding(horizontal = if (sel) 12.dp else 9.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(s.icon(), s.label, tint = if (sel) Color.Black else FluxColors.TextDim, modifier = Modifier.size(22.dp))
                if (sel) {
                    Spacer(Modifier.width(6.dp))
                    Text(s.short, color = Color.Black, fontSize = 13.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                }
            }
        }
    }
}

/** Pestañas superiores en TV: logo, secciones, buscar, perfil, hora y ajustes */
@OptIn(androidx.compose.ui.ExperimentalComposeUiApi::class)
@Composable
private fun TopNavBar(vm: MainViewModel, section: Section, active: Playlist?, onSelect: (Section) -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var focusJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    val startFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { startFocus.requestFocus() } }
    val tick by vm.store.changes.collectAsState()
    val profile = remember(tick) { runCatching { vm.store.currentProfile().name }.getOrNull() }
    val many = remember(tick) { vm.store.profiles().size > 1 }
    val clock by androidx.compose.runtime.produceState(hhmm(System.currentTimeMillis())) {
        while (true) {
            value = hhmm(System.currentTimeMillis())
            kotlinx.coroutines.delay(60_000 - System.currentTimeMillis() % 60_000)
        }
    }
    val tabs = listOf(Section.HOME, Section.LIVE, Section.GUIDE, Section.MOVIES, Section.SERIES, Section.AGENDA, Section.LEAGUES, Section.FAVORITES)
    val tabFocus = remember { tabs.associateWith { androidx.compose.ui.focus.FocusRequester() } }
    // si la sección cambia desde la pantalla (p. ej. "Guía" en Inicio) el botón con foco desaparece y la TV
    // le daba el foco a la primera pestaña, que a los 0,45 s volvía a abrir Inicio: el foco va a la pestaña nueva
    androidx.compose.runtime.LaunchedEffect(section) {
        val r = tabFocus[section] ?: return@LaunchedEffect
        runCatching { r.requestFocus() }
    }
    Row(
        Modifier.fillMaxWidth()
            .background(FluxColors.Bg)
            // al subir desde la pantalla (↑ desde la primera fila) el foco va a la pestaña activa, no a la
            // que quede justo encima: esa cambiaba de sección (estando en Series se pasaba a Películas)
            .focusProperties {
                enter = { dir ->
                    if (dir == androidx.compose.ui.focus.FocusDirection.Up && section in tabs) startFocus
                    else androidx.compose.ui.focus.FocusRequester.Default
                }
            }
            .focusGroup()
            .padding(start = 28.dp, end = 24.dp, top = 6.dp, bottom = 0.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier.size(28.dp).background(FluxColors.Accent, RoundedCornerShape(7.dp)),
            contentAlignment = Alignment.Center,
        ) { Text("F", color = FluxColors.Bg, fontSize = 19.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Bold) }
        // en TV 1080p (960 dp) el texto FLUX no cabe junto a la lista en uso
        if (androidx.compose.ui.platform.LocalConfiguration.current.screenWidthDp >= 1100) {
            Spacer(Modifier.width(8.dp))
            Text("Flux", color = Color.White, fontSize = 22.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.width(18.dp))
        tabs.forEach { s ->
            val sel = s == section
            val shape = RoundedCornerShape(8.dp)
            FocusBox(
                onClick = { onSelect(s) },
                shape = shape,
                modifier = Modifier.padding(horizontal = 1.dp)
                    .focusRequester(tabFocus.getValue(s))
                    .then(if (sel) Modifier.focusRequester(startFocus) else Modifier),
                onFocus = {
                    focusJob?.cancel()
                    // al pasar rápido por las pestañas no se carga cada sección: solo donde te detienes
                    focusJob = scope.launch { kotlinx.coroutines.delay(450); onSelect(s) }
                },
            ) { focused ->
                // pestaña activa: texto blanco con una línea del color del tema debajo
                androidx.compose.foundation.layout.Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(
                        s.short.replace("Cine", "Películas").replace("Favs", "Favoritos"),
                        color = if (sel || focused) Color.White else FluxColors.TextDim,
                        fontSize = 19.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.SemiBold, maxLines = 1,
                        modifier = Modifier.padding(start = 10.dp, end = 10.dp, top = 10.dp, bottom = 6.dp),
                    )
                    Box(Modifier.width(28.dp).height(3.dp).background(if (sel) FluxColors.Accent else Color.Transparent, RoundedCornerShape(2.dp)))
                    Spacer(Modifier.height(4.dp))
                }
            }
        }
        Spacer(Modifier.weight(1f))
        TvIconButton(onClick = { onSelect(Section.SEARCH) }) {
            Icon(Icons.Default.Search, "Buscar", tint = if (section == Section.SEARCH) FluxColors.Accent else Color.White)
        }
        if (many && profile != null) { Spacer(Modifier.width(6.dp)); InfoPill("● $profile") }
        // lista en uso (al tocarla se va a Ajustes, donde se cambia)
        active?.let { p ->
            Spacer(Modifier.width(8.dp))
            FocusBox(onClick = { onSelect(Section.SETTINGS) }, shape = RoundedCornerShape(20.dp)) { _ ->
                Row(
                    Modifier.glass(RoundedCornerShape(20.dp)).padding(horizontal = 12.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(p.name, color = FluxColors.Text.copy(alpha = 0.9f), fontSize = 12.sp, maxLines = 1,
                        overflow = TextOverflow.Ellipsis, modifier = Modifier.widthIn(max = 110.dp))
                }
            }
            // actualizar la lista (canales, películas, series y guía) sin pasar por Ajustes
            val sync by vm.sync.collectAsState()
            val busy = sync.running || sync.epgRunning
            val ctx = androidx.compose.ui.platform.LocalContext.current
            TvIconButton(onClick = {
                if (!busy) {
                    vm.repo.refreshIfNeeded(p.id, force = true)
                    android.widget.Toast.makeText(ctx, "Actualizando \"${p.name.trim()}\"…", android.widget.Toast.LENGTH_SHORT).show()
                }
            }) {
                if (busy) CircularProgressIndicator(Modifier.size(20.dp), color = FluxColors.Accent, strokeWidth = 2.dp)
                else Icon(androidx.compose.material.icons.Icons.Default.Refresh, "Actualizar lista", tint = Color.White)
            }
        }
        Spacer(Modifier.width(12.dp))
        Text(clock, color = Color.White, fontSize = 24.sp, fontFamily = FluxFonts.Display, fontWeight = FontWeight.Medium)
        Spacer(Modifier.width(8.dp))
        TvIconButton(onClick = { onSelect(Section.SETTINGS) }) {
            Icon(Icons.Default.Settings, "Ajustes", tint = if (section == Section.SETTINGS) FluxColors.Accent else Color.White)
        }
    }
    // separador fino bajo las pestañas
    Box(Modifier.fillMaxWidth().height(1.dp).background(FluxColors.Line))
}

/** Barra superior en TV: sección · lista, perfil, estado de conexión y hora */
@Composable
private fun TopStatusBar(vm: MainViewModel, section: Section, active: Playlist?) {
    val ctx = androidx.compose.ui.platform.LocalContext.current
    val tick by vm.store.changes.collectAsState()
    val profile = remember(tick) { runCatching { vm.store.currentProfile().name }.getOrNull() }
    val many = remember(tick) { vm.store.profiles().size > 1 }
    // la hora se actualiza una vez por minuto (no redibuja nada más)
    val clock by androidx.compose.runtime.produceState(hhmm(System.currentTimeMillis())) {
        while (true) {
            value = hhmm(System.currentTimeMillis())
            kotlinx.coroutines.delay(60_000 - System.currentTimeMillis() % 60_000)
        }
    }
    val online by androidx.compose.runtime.produceState(true) {
        val cm = ctx.getSystemService(android.net.ConnectivityManager::class.java)
        while (true) {
            value = cm?.activeNetwork != null
            kotlinx.coroutines.delay(5_000)
        }
    }
    Row(
        Modifier.fillMaxWidth().padding(start = 12.dp, end = 24.dp, top = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            (section.label + (active?.let { "  ·  ${it.name}" } ?: "")).uppercase(),
            color = FluxColors.TextDim, fontSize = 13.sp, fontWeight = FontWeight.Bold, letterSpacing = 2.5.sp,
            maxLines = 1, overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
        )
        if (many && profile != null) { InfoPill("👤 $profile"); Spacer(Modifier.width(10.dp)) }
        InfoPill(if (online) "Conectado" else "Sin internet", dot = if (online) FluxColors.Good else FluxColors.Live)
        Spacer(Modifier.width(16.dp))
        Text(clock, color = Color.White, fontSize = 22.sp, fontWeight = FontWeight.Light)
    }
}

/** Menú lateral delgado: íconos con nombre chico; la sección activa lleva una línea de color */
@Composable
private fun NavRail(section: Section, active: Playlist?, onSelect: (Section) -> Unit) {
    val scope = androidx.compose.runtime.rememberCoroutineScope()
    var focusJob by remember { mutableStateOf<kotlinx.coroutines.Job?>(null) }
    // al abrir la app en TV el foco parte en el menú (si no, el primer botón del control "no hace nada")
    val startFocus = remember { androidx.compose.ui.focus.FocusRequester() }
    androidx.compose.runtime.LaunchedEffect(Unit) { runCatching { startFocus.requestFocus() } }
    Column(
        Modifier.fillMaxHeight().width(76.dp)
            .then(
                if (Perf.lite) Modifier.background(Color(0xFF080A12))
                else Modifier.background(androidx.compose.ui.graphics.Brush.horizontalGradient(listOf(Color(0xF2080A12), Color(0x99080A12))))
            )
            // con scroll: con todas las secciones el menú no cabe en una TV 1080p; al bajar con ↓ se desplaza solo
            .verticalScroll(androidx.compose.foundation.rememberScrollState())
            .padding(vertical = 14.dp, horizontal = 8.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Box(
            Modifier.size(36.dp).background(FluxBrush.accent, RoundedCornerShape(11.dp)),
            contentAlignment = Alignment.Center,
        ) { Text("F", color = Color.Black, fontSize = 18.sp, fontWeight = FontWeight.Black) }
        Spacer(Modifier.height(12.dp))
        Section.entries.forEach { s ->
            val sel = s == section
            val shape = RoundedCornerShape(14.dp)
            FocusBox(
                onClick = { onSelect(s) },
                shape = shape,
                modifier = Modifier.fillMaxWidth()
                    .then(if (sel) Modifier.focusRequester(startFocus) else Modifier),
                onFocus = if (s != Section.SETTINGS && s != Section.SEARCH) ({
                    focusJob?.cancel()
                    focusJob = scope.launch { kotlinx.coroutines.delay(350); onSelect(s) }
                }) else null,
            ) { focused ->
                val on = sel || focused
                Box(Modifier.fillMaxWidth()) {
                    if (sel && !focused) {
                        // marca de la sección activa: fondo suave + línea de color a la izquierda
                        Box(Modifier.matchParentSize().background(FluxColors.Accent.copy(alpha = 0.12f), shape))
                        Box(Modifier.align(Alignment.CenterStart).width(3.dp).height(26.dp).background(FluxColors.Accent, RoundedCornerShape(2.dp)))
                    }
                    Column(Modifier.fillMaxWidth().padding(vertical = 7.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(s.icon(), null, tint = if (on) Color.White else FluxColors.TextDim, modifier = Modifier.size(22.dp))
                        Spacer(Modifier.height(3.dp))
                        Text(s.short, color = if (on) Color.White else FluxColors.TextDim, fontSize = 10.sp, maxLines = 1,
                            fontWeight = if (sel) FontWeight.Bold else FontWeight.Normal)
                    }
                }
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
