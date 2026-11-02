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

/* Pausar y retroceder la TV en vivo (timeshift). Separado de PlayerActivity.kt. */

// ------------------------------------------------------------------ pausar TV en vivo (timeshift)

/**
 * Empieza a guardar el canal en la memoria del equipo y reproduce desde ahí.
 * Devuelve false si el canal no sirve (HLS/m3u8) o no hay reproductor.
 */
internal fun PlayerActivity.startTimeshift(pauseNow: Boolean): Boolean {
    val item = current ?: return false
    if (!item.isLive || castTarget != null) return false
    val p = player ?: return false
    val url = castUrl(item)   // en Xtream siempre la versión TS
    val l = url.lowercase().substringBefore('?')
    if (l.endsWith(".m3u8") || l.endsWith(".m3u") || l.endsWith(".mpd")) return false
    tsStarting = true
    stopTimeshift()
    p.stop()   // se corta la conexión directa: muchos servidores permiten una sola
    val dir = java.io.File(cacheDir, "timeshift/${System.currentTimeMillis()}")
    val free = cacheDir.usableSpace
    val max = minOf(1_500_000_000L, (free * 0.4).toLong()).coerceAtLeast(64L * 1024 * 1024)
    ts = Timeshift(dir, url, app.repo.userAgentFor(playlist, item.stream), max)
    tsActive = true
    tsPaused = pauseNow
    playFromTs(0, playWhenReady = !pauseNow)
    tsStarting = false
    return true
}

internal fun PlayerActivity.playFromTs(offset: Long, playWhenReady: Boolean = true) {
    val t = ts ?: return
    val p = player ?: return
    tsBase = offset
    wasReady = false
    afr?.reset()
    p.setMediaSource(PlayerFactory.timeshiftSource(t, offset, current?.title ?: ""))
    p.prepare()
    p.playWhenReady = playWhenReady
    tsPaused = !playWhenReady
}

internal fun PlayerActivity.stopTimeshift() {
    ts?.stop()
    ts = null
    tsActive = false
    tsPaused = false
    tsInfo = ""
}

/** Momento de llegada (reloj del equipo) de lo que se está viendo ahora. */
internal fun PlayerActivity.tsPlayTime(): Long {
    val t = ts ?: return android.os.SystemClock.elapsedRealtime()
    val pos = player?.currentPosition ?: 0L
    return t.timeAt(tsBase) + pos
}

/** Avanza o retrocede dentro de lo guardado (ms negativos = atrás). */
internal fun PlayerActivity.tsSeek(deltaMs: Long) {
    val t = ts
    if (t == null) {
        status = if (app.prefs.current.timeshift == "always") "Este canal no permite retroceder"
        else "Para retroceder lo que ya pasó, elige \"Siempre\" en Ajustes → Pausar TV en vivo"
        lifecycleScope.launch { delay(3500); if (status?.contains("retroceder") == true) status = null }
        return
    }
    val now = android.os.SystemClock.elapsedRealtime()
    val target = tsPlayTime() + deltaMs
    if (target > now - 4_000) { tsGoLive(); return }
    val oldest = t.timeAt(t.firstAvail)
    if (target < oldest) {
        status = "Inicio de lo guardado"
        lifecycleScope.launch { delay(1500); if (status == "Inicio de lo guardado") status = null }
    }
    playFromTs(t.offsetAt(maxOf(target, oldest)), playWhenReady = true)
}

internal fun PlayerActivity.tsGoLive() {
    val t = ts ?: return
    if (app.prefs.current.timeshift == "always") {
        playFromTs(t.offsetAt(android.os.SystemClock.elapsedRealtime() - 2_500), playWhenReady = true)
    } else {
        stopTimeshift()
        reload()
    }
    liveLagSec = 0
    status = "En vivo"
    lifecycleScope.launch { delay(1500); if (status == "En vivo") status = null }
}

internal fun PlayerActivity.tsTogglePause() {
    val p = player ?: return
    userPause = p.playWhenReady   // si estaba reproduciendo, ahora es una pausa a propósito
    if (ts != null) { p.playWhenReady = !p.playWhenReady; tsPaused = !p.playWhenReady; return }
    if (p.playWhenReady) {
        if (app.prefs.current.timeshift == "off" || !startTimeshift(pauseNow = true)) {
            p.pause()   // HLS o desactivado: pausa normal del reproductor
            status = "En pausa (este canal puede reconectar al seguir)"
            lifecycleScope.launch { delay(2500); if (status?.startsWith("En pausa") == true) status = null }
        }
    } else {
        if (p.playbackState == Player.STATE_IDLE) reload() else p.play()
    }
}

internal fun PlayerActivity.openTsBar(togglePause: Boolean = false) {
    if (togglePause) tsTogglePause()
    if (topBarActive) { topBarActive = false; playerView.controllerShowTimeoutMs = 4000 }
    playerView.hideController()
    ts?.let { updateTsInfo(it) }
    tsBarOpen = true
    setOverlayFocusable(true)
}

internal fun PlayerActivity.closeTsBar() {
    tsBarOpen = false
    setOverlayFocusable(false)
    playerView.requestFocus()
}

internal val PlayerActivity.isPausedNow: Boolean get() = player?.playWhenReady == false

internal fun PlayerActivity.updateTsInfo(t: Timeshift) {
    val lag = liveLagSec
    val back = t.availableSeconds()
    tsInfo = buildString {
        append(if (tsPaused) "⏸ En pausa" else if (lag >= 5) "▶ En diferido" else "● En vivo")
        if (lag >= 5) append(" · −${PlayerActivity.fmt(lag * 1000L)}")
        append(" · guardado: ${back / 60} min")
    }
}
