package com.danilo.fluxiptv.ui

import androidx.annotation.OptIn
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.danilo.fluxiptv.data.BufferProfile
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.player.PlayerFactory
import com.danilo.fluxiptv.player.StreamHint
import kotlinx.coroutines.delay

/**
 * Ventanita que reproduce el canal enfocado mientras se recorre la lista (como TiviMate Premium).
 * Espera a que el usuario se detenga ~1 s en un canal para no cargar cada canal que pasa.
 */
@OptIn(UnstableApi::class)
@Composable
fun PreviewPlayer(vm: MainViewModel, channel: Stream?, modifier: Modifier = Modifier) {
    val ctx = LocalContext.current
    val active by vm.active.collectAsState()
    val player = remember {
        PlayerFactory.build(ctx, BufferProfile.LOW, vm.prefs.current.userAgent).first.apply { volume = 0.7f }
    }
    var showing by remember { mutableStateOf(false) }
    var resumeTick by remember { mutableStateOf(0) }
    // liberar el decodificador al salir (la Mi Box 3 tiene pocos)
    DisposableEffect(Unit) { onDispose { player.release() } }
    val owner = LocalLifecycleOwner.current
    DisposableEffect(owner) {
        val obs = LifecycleEventObserver { _, e ->
            // ON_PAUSE (no ON_STOP): al abrir un canal se suelta la conexión ANTES de que parta el reproductor
            // grande; con servidores de 1 conexión, si no, el canal nuevo queda pegado
            if (e == Lifecycle.Event.ON_PAUSE) { player.stop(); showing = false }
            if (e == Lifecycle.Event.ON_RESUME) resumeTick++
        }
        owner.lifecycle.addObserver(obs)
        onDispose { owner.lifecycle.removeObserver(obs) }
    }
    DisposableEffect(player) {
        val l = object : Player.Listener {
            override fun onRenderedFirstFrame() { showing = true }
        }
        player.addListener(l)
        onDispose { player.removeListener(l) }
    }
    LaunchedEffect(channel?.streamId, active?.id, resumeTick) {
        player.stop(); showing = false
        val s = channel ?: return@LaunchedEffect
        val p = active ?: return@LaunchedEffect
        delay(if (com.danilo.fluxiptv.ui.Perf.lite) 1400 else 1000)
        // Si en ese segundo se abrió el canal en pantalla completa, NO arrancar la vista previa:
        // quedaba conectada detrás del reproductor y, en servidores de 1 conexión, le robaba el stream.
        if (!owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) return@LaunchedEffect
        player.setMediaItem(PlayerFactory.mediaItem(vm.repo.playUrl(p, s), StreamHint.AUTO, s.name))
        player.prepare()
        player.playWhenReady = true
    }
    Box(modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(14.dp)).background(Color.Black)) {
        AndroidView(
            factory = { c ->
                PlayerView(c).apply {
                    useController = false
                    resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                    setShutterBackgroundColor(android.graphics.Color.TRANSPARENT)
                    this.player = player
                }
            },
            modifier = Modifier.fillMaxSize(),
        )
        // el logo mientras carga (encima: el video tapa lo que haya debajo aunque todavía no tenga imagen)
        if (channel != null && !showing) Logo(channel.logo, Modifier.align(Alignment.Center).fillMaxSize(0.4f), fallback = channel.name)
        if (showing) LiveBadge(Modifier.align(Alignment.TopStart).padding(8.dp))
    }
}

