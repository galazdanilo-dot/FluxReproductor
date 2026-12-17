package com.danilo.fluxiptv.player

import android.app.PictureInPictureParams
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.ConnectivityManager
import android.net.Network
import android.os.Build
import android.os.Bundle
import android.util.Rational
import android.view.KeyEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.FrameLayout
import androidx.activity.ComponentActivity
import androidx.activity.OnBackPressedCallback
import androidx.annotation.OptIn
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.ComposeView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.lifecycle.lifecycleScope
import androidx.media3.common.C
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.danilo.fluxiptv.FluxApp
import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.LiveDelay
import com.danilo.fluxiptv.data.LiveFormat
import com.danilo.fluxiptv.data.Playlist
import com.danilo.fluxiptv.data.PlaylistType
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.VirtualCat
import com.danilo.fluxiptv.data.WatchProgress
import com.danilo.fluxiptv.ui.FluxTheme
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/* Enviar a la TV (DLNA) y código de Flux en Android TV. Separado de PlayerActivity.kt. */

// ------------------------------------------------------------------ enviar a la TV (DLNA)

internal fun PlayerActivity.openCast() {
    if (topBarActive) { topBarActive = false; playerView.controllerShowTimeoutMs = 4000 }
    playerView.hideController()
    castOpen = true
    setOverlayFocusable(true)
    scanCast()
}

internal fun PlayerActivity.closeCast() {
    castOpen = false
    setOverlayFocusable(false)
    playerView.requestFocus()
}

internal fun PlayerActivity.scanCast() {
    if (castScanning) return
    castScanning = true
    lifecycleScope.launch {
        castDevices = try { DlnaCaster.discover(this@scanCast) } catch (_: Exception) { emptyList() }
        castScanning = false
    }
}

internal fun PlayerActivity.castTo(d: DlnaDevice) {
    val item = current ?: return
    val toFlux = FluxLink.isFlux(d)
    // a Flux en la TV se le manda la URL normal + datos para encontrar el canal en su propia lista
    val url = if (toFlux) urlFor(item) else castUrl(item)
    val extra = HashMap<String, String>()
    if (toFlux) {
        // en la lista maestra se manda la lista y el canal originales
        val (srcP, srcS) = item.stream?.let { app.repo.resolve(playlist, it) } ?: (playlist to null)
        extra["srv"] = srcP.url
        extra["user"] = srcP.username
        extra["live"] = if (item.isLive) "1" else "0"
        srcS?.let { st -> extra["sid"] = st.streamId; extra["kind"] = st.kind; extra["cat"] = st.categoryId }
        if (!item.isLive) player?.currentPosition?.takeIf { it > 5_000 }?.let { extra["pos"] = it.toString() }
    }
    stopTimeshift()
    if (castOpen) closeCast()
    castPaused = false
    status = "Enviando a ${d.name}…"
    // se detiene el celular de inmediato (y castTarget bloquea toda reconexión automática)
    saveProgress()
    castTarget = d
    player?.stop()
    lifecycleScope.launch {
        // a otra TV (no Flux) se le manda el enlace real; un canal de portal se pide ahora
        // canal de portal: siempre el enlace real (otra TV no tiene este portal con el mismo número)
        val url = if (toFlux && com.danilo.fluxiptv.data.StalkerApi.parseLinkUrl(url) == null) url else try {
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.repo.realUrl(url) }
        } catch (e: java.io.IOException) {
            castTarget = null; reload(); status = "La TV no pudo: ${e.message}"; return@launch
        }
        val res = DlnaCaster.play(
            this@castTo, d, url, item.title, DlnaCaster.mimeFor(url),
            app.repo.userAgentFor(playlist, item.stream), { step -> runOnUiThread { status = step } }, extra,
        )
        val err = res.error
        if (err == FluxLink.NEED_CODE) {
            castTarget = null
            reload()
            status = null
            askCodeFor = d
            setOverlayFocusable(true)
            return@launch
        }
        if (err == null) {
            status = if (res.viaPhone) "Reproduciendo en ${d.name} (a través del celular: deja la app abierta)"
            else "Reproduciendo en ${d.name}"
        } else {
            // la TV no aceptó: se vuelve a reproducir en el celular
            castTarget = null
            reload()
            status = "La TV no pudo: $err"
        }
        delay(3500)
        if (status?.startsWith("Reproduciendo en") == true || status?.startsWith("La TV no pudo") == true) status = null
    }
}

// ---- código de la TV (Flux en Android TV)

internal fun PlayerActivity.submitCode(code: String) {
    val d = askCodeFor ?: return
    askCodeFor = null
    setOverlayFocusable(false)
    if (code.isBlank()) return
    FluxLink.saveCode(this, d, code)
    castTo(d)
}

internal fun PlayerActivity.toggleCastPause() {
    val d = castTarget ?: return
    castPaused = !castPaused
    lifecycleScope.launch { if (castPaused) DlnaCaster.pause(d) else DlnaCaster.resume(d) }
}

internal fun PlayerActivity.castVolumeStep(delta: Int) {
    val d = castTarget ?: return
    lifecycleScope.launch {
        val cur = DlnaCaster.getVolume(d) ?: castVolume
        val v = (cur + delta).coerceIn(0, 100)
        if (DlnaCaster.setVolume(d, v)) {
            castVolume = v
            status = if (FluxLink.isFlux(d)) "Volumen de la TV " + (if (delta > 0) "▲" else "▼") else "Volumen de la TV: $v"
        } else {
            status = "Esta TV no permite cambiar el volumen desde la app"
        }
        delay(1500)
        if (status?.startsWith("Volumen de la TV") == true || status?.startsWith("Esta TV no permite") == true) status = null
    }
}

internal fun PlayerActivity.stopCast() {
    castPaused = false
    val d = castTarget ?: return
    castTarget = null
    lifecycleScope.launch { DlnaCaster.stop(d) }
    reload()
}

/** A la TV se le manda TS directo en canales Xtream: es lo que mejor reproducen las LG/Samsung. */
internal fun PlayerActivity.castUrl(item: PlayItem): String {
    val s = item.stream
    return if (item.isLive && s != null && s.url == null && srcPlaylist(item).type == PlaylistType.XTREAM)
        app.repo.playUrl(playlist, s, LiveFormat.TS)
    else urlFor(item)
}
