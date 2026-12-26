package com.danilo.fluxiptv.player

import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.VolumeUp
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.danilo.fluxiptv.FluxApp
import com.danilo.fluxiptv.data.BufferProfile
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.ui.FluxColors
import com.danilo.fluxiptv.ui.TvButton
import com.danilo.fluxiptv.ui.TvIconButton
import com.danilo.fluxiptv.ui.FluxTheme
import com.danilo.fluxiptv.ui.FocusBox
import com.danilo.fluxiptv.ui.Logo
import com.danilo.fluxiptv.ui.glass
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** Hasta 4 canales a la vez. Solo suena el cuadro seleccionado. */
@OptIn(UnstableApi::class)
class MultiViewActivity : ComponentActivity() {
    companion object {
        const val EXTRA_STREAM_IDS = "streamIds"
    }

    private val app get() = application as FluxApp
    private var playlist: Playlist? = null
    private val players = arrayOfNulls<ExoPlayer>(4)
    private val sources = arrayOfNulls<PlayerSource>(4)

    internal val slots = mutableStateListOf<Stream?>(null, null, null, null)
    internal var layoutCount by mutableIntStateOf(2)
    internal var audioSlot by mutableIntStateOf(0)
    internal var picking by mutableIntStateOf(-1)
    internal var allChannels by mutableStateOf<List<Stream>>(emptyList())

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
        setContent { FluxTheme { MultiViewScreen(this) } }

        val pid = intent.getLongExtra(PlayerActivity.EXTRA_PLAYLIST, -1)
        val first = intent.getStringExtra(PlayerActivity.EXTRA_STREAM_ID)
        lifecycleScope.launch {
            val p = app.db.playlists().get(pid) ?: run { finish(); return@launch }
            playlist = p
            val hidden = app.userStore.hidden(pid, Kind.LIVE) + app.userStore.blocked(pid, Kind.LIVE)
            allChannels = app.userStore.decorate(pid, app.repo.library.listAllOfKind(pid, Kind.LIVE).filter { it.categoryId !in hidden })
            // mosaico deportivo: varios canales elegidos desde la agenda
            val many = intent.getStringArrayListExtra(EXTRA_STREAM_IDS).orEmpty()
            if (many.isNotEmpty()) {
                layoutCount = if (many.size <= 2) 2 else 4
                many.take(4).forEachIndexed { i, id -> allChannels.firstOrNull { it.streamId == id }?.let { setSlot(i, it) } }
            } else allChannels.firstOrNull { it.streamId == first }?.let { setSlot(0, it) }
        }
    }

    private fun playerFor(i: Int): ExoPlayer {
        players[i]?.let { return it }
        val ua = playlist?.let { app.repo.userAgentFor(it, slots[i]) } ?: ""
        val (p, ds) = PlayerFactory.build(this, BufferProfile.NORMAL, ua, handleAudioFocus = false)
        sources[i] = ds
        p.addListener(object : Player.Listener {
            override fun onPlayerError(error: PlaybackException) {
                // reconexión simple por cuadro
                lifecycleScope.launch { delay(2000); if (visible()) { p.prepare(); p.playWhenReady = true } }
            }
            override fun onPlaybackStateChanged(state: Int) {
                if (state == Player.STATE_ENDED) lifecycleScope.launch { delay(1000); if (visible()) { p.prepare(); p.playWhenReady = true } }
            }
        })
        players[i] = p
        return p
    }

    internal fun player(i: Int): ExoPlayer? = players[i]

    internal fun setSlot(i: Int, s: Stream) {
        val pl = playlist ?: return
        slots[i] = s
        val p = playerFor(i)
        val mi = PlayerFactory.mediaItem(app.repo.playUrl(pl, s), StreamHint.AUTO, s.name)
        // canal TS: cada cuadro reconecta por debajo sin vaciar su buffer (igual que el reproductor normal)
        val mime = mi.localConfiguration?.mimeType
        sources[i]?.liveTsUrl = mi.localConfiguration?.uri?.toString()
            ?.takeIf { mime != androidx.media3.common.MimeTypes.APPLICATION_M3U8 && mime != androidx.media3.common.MimeTypes.APPLICATION_MPD }
        p.setMediaItem(mi)
        p.prepare()
        p.playWhenReady = true
        applyVolumes()
    }

    internal fun clearSlot(i: Int) {
        slots[i] = null
        players[i]?.release()
        players[i] = null
        sources[i] = null
        if (audioSlot == i) audioSlot = slots.indexOfFirst { it != null }.coerceAtLeast(0)
        applyVolumes()
    }

    internal fun selectAudio(i: Int) { audioSlot = i; applyVolumes() }

    private var centerDown = false
    private var swallowCenter = false

    /** Abre el selector; si fue con OK mantenido, ignora ese OK hasta soltarlo (si no, elige el 1er canal solo) */
    internal fun openPicker(i: Int) {
        picking = i
        if (centerDown) swallowCenter = true
    }

    override fun dispatchKeyEvent(event: android.view.KeyEvent): Boolean {
        val c = event.keyCode
        val center = c == android.view.KeyEvent.KEYCODE_DPAD_CENTER || c == android.view.KeyEvent.KEYCODE_ENTER ||
            c == android.view.KeyEvent.KEYCODE_NUMPAD_ENTER
        if (center) {
            if (event.action == android.view.KeyEvent.ACTION_DOWN) centerDown = true
            else if (event.action == android.view.KeyEvent.ACTION_UP) centerDown = false
            if (swallowCenter) {
                if (event.action == android.view.KeyEvent.ACTION_UP) swallowCenter = false
                return true
            }
        }
        return super.dispatchKeyEvent(event)
    }

    private fun applyVolumes() {
        players.forEachIndexed { i, p -> p?.volume = if (i == audioSlot) 1f else 0f }
    }

    internal fun setLayout(n: Int) {
        layoutCount = n
        if (n == 2) { clearSlot(2); clearSlot(3) }
        if (audioSlot >= n) selectAudio(0)
    }

    /** ¿La multi-vista está en pantalla? (los reintentos no deben arrancar con la app de fondo) */
    private fun visible() = lifecycle.currentState.isAtLeast(androidx.lifecycle.Lifecycle.State.STARTED)

    override fun onStart() {
        super.onStart()
        players.forEach { p -> p?.let { if (it.playbackState == Player.STATE_IDLE) it.prepare(); it.playWhenReady = true } }
    }

    override fun onStop() {
        super.onStop()
        players.forEach { it?.stop() }
    }

    override fun onDestroy() {
        super.onDestroy()
        players.forEachIndexed { i, p -> p?.release(); players[i] = null; sources[i] = null }
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun MultiViewScreen(a: MultiViewActivity) {
    BackHandler { if (a.picking >= 0) a.picking = -1 else a.finish() }
    val tileFocus = remember { List(4) { FocusRequester() } }
    // al entrar, el foco va al primer cuadro vacío ("Agregar canal") para poder sumar otro canal de inmediato
    LaunchedEffect(a.layoutCount) {
        delay(300)
        val target = (0 until a.layoutCount).firstOrNull { a.slots[it] == null } ?: 0
        runCatching { tileFocus[target].requestFocus() }
    }
    // la barra va ARRIBA y separada de los cuadros: así el control puede bajar a ellos
    Box(Modifier.fillMaxSize()) {
    Column(Modifier.fillMaxSize().background(Color.Black)) {
        Row(
            Modifier.fillMaxWidth().background(Color(0xFF0E1119)).padding(horizontal = 10.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TvButton(onClick = { a.setLayout(2) }) { Text((if (a.layoutCount == 2) "✓ " else "") + "2 canales", fontSize = 13.sp) }
            TvButton(onClick = { a.setLayout(4) }) { Text((if (a.layoutCount == 4) "✓ " else "") + "4 canales", fontSize = 13.sp) }
            Spacer(Modifier.width(10.dp))
            Text(
                "OK: escuchar ese cuadro · OK otra vez: cambiar canal",
                color = FluxColors.TextDim, fontSize = 12.sp, maxLines = 1, overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f),
            )
            TvIconButton(onClick = { a.finish() }) { Icon(Icons.Default.Close, "Salir", tint = Color.White) }
        }
        if (a.layoutCount == 2) {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Tile(a, 0, Modifier.weight(1f).fillMaxHeight(), tileFocus[0])
                Tile(a, 1, Modifier.weight(1f).fillMaxHeight(), tileFocus[1])
            }
        } else {
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Tile(a, 0, Modifier.weight(1f).fillMaxHeight(), tileFocus[0])
                Tile(a, 1, Modifier.weight(1f).fillMaxHeight(), tileFocus[1])
            }
            Row(Modifier.weight(1f).fillMaxWidth()) {
                Tile(a, 2, Modifier.weight(1f).fillMaxHeight(), tileFocus[2])
                Tile(a, 3, Modifier.weight(1f).fillMaxHeight(), tileFocus[3])
            }
        }
    }
    if (a.picking >= 0) ChannelPicker(a)
    }
}

@OptIn(UnstableApi::class)
@Composable
private fun Tile(a: MultiViewActivity, i: Int, modifier: Modifier, focus: FocusRequester) {
    val s = a.slots[i]
    val selected = i == a.audioSlot && s != null
    Box(
        modifier.padding(2.dp)
            .border(2.dp, if (selected) FluxColors.Accent else Color(0xFF1A1E28), RoundedCornerShape(8.dp))
            .padding(2.dp),
    ) {
        if (s == null) {
            FocusBox(onClick = { a.openPicker(i) }, modifier = Modifier.fillMaxSize().focusRequester(focus)) { _ ->
                Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Add, null, tint = FluxColors.Accent, modifier = Modifier.size(36.dp))
                    Text("Agregar canal", color = Color.White, fontSize = 13.sp)
                }
            }
        } else {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
                        setKeepContentOnPlayerReset(true)
                    }
                },
                update = { v -> a.slots[i]; v.player = a.player(i) },  // leer slots fuerza la actualización al cambiar canal
                modifier = Modifier.fillMaxSize(),
            )
            // capa táctil / control remoto: tocar = escuchar este cuadro, mantener = cambiar canal
            FocusBox(
                // 1er OK: escuchar este cuadro; si ya suena, OK = cambiar canal
                onClick = { if (a.audioSlot == i) a.openPicker(i) else a.selectAudio(i) },
                onLongClick = { a.openPicker(i) },
                modifier = Modifier.fillMaxSize().focusRequester(focus),
            ) { _ ->
                Row(
                    Modifier.align(Alignment.BottomStart).padding(6.dp)
                        .background(Color(0xAA000000), RoundedCornerShape(6.dp)).padding(horizontal = 8.dp, vertical = 3.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (selected) {
                        Icon(Icons.AutoMirrored.Filled.VolumeUp, null, tint = FluxColors.Accent, modifier = Modifier.size(14.dp))
                        Spacer(Modifier.width(4.dp))
                    }
                    Text(if (s.kind == com.danilo.fluxiptv.data.Kind.LIVE) com.danilo.fluxiptv.ui.channelLabel(s.name) else s.name, color = Color.White, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }
    }
}

@Composable
private fun ChannelPicker(a: MultiViewActivity) {
    var q by remember { mutableStateOf("") }
    val slot = a.picking
    val list = remember(q, a.allChannels) {
        val t = q.trim()
        (if (t.isEmpty()) a.allChannels else a.allChannels.filter { it.name.contains(t, ignoreCase = true) }).take(400)
    }
    val firstItem = remember { FocusRequester() }
    LaunchedEffect(Unit) { delay(150); runCatching { firstItem.requestFocus() } }
    Box(
        Modifier.fillMaxSize().background(Color(0xCC000000)).clickable { a.picking = -1 },
        contentAlignment = Alignment.Center,
    ) {
        Column(
            Modifier.widthIn(max = 520.dp).fillMaxWidth(0.92f).fillMaxHeight(0.9f)
                .background(FluxColors.Surface, RoundedCornerShape(20.dp))
                .clickable(interactionSource = remember { MutableInteractionSource() }, indication = null) {}
                .padding(16.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Canal para el cuadro ${slot + 1}", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f))
                if (a.slots.getOrNull(slot) != null) TvButton(onClick = { a.clearSlot(slot); a.picking = -1 }) { Text("Quitar") }
            }
            OutlinedTextField(
                value = q, onValueChange = { q = it }, singleLine = true,
                placeholder = { Text("Buscar canal") },
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp),
                shape = RoundedCornerShape(14.dp),
                colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = FluxColors.Accent, cursorColor = FluxColors.Accent),
            )
            LazyColumn(contentPadding = PaddingValues(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                itemsIndexed(list, key = { _, it -> it.streamId }) { idx, s ->
                    val shape = RoundedCornerShape(12.dp)
                    FocusBox(
                        onClick = { a.setSlot(slot, s); a.picking = -1 },
                        shape = shape,
                        modifier = Modifier.fillMaxWidth().glass(shape).then(if (idx == 0) Modifier.focusRequester(firstItem) else Modifier),
                    ) { _ ->
                        Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                            Logo(s.logo, Modifier.size(width = 52.dp, height = 34.dp), fallback = s.name)
                            Spacer(Modifier.width(10.dp))
                            Text(s.num.toString(), color = FluxColors.TextDim, fontSize = 11.sp, modifier = Modifier.width(40.dp))
                            Text(if (s.kind == com.danilo.fluxiptv.data.Kind.LIVE) com.danilo.fluxiptv.ui.channelLabel(s.name) else s.name, color = Color.White, fontSize = 14.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
        }
    }
}
