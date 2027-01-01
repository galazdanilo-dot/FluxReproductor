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
import androidx.compose.runtime.mutableLongStateOf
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
import kotlinx.coroutines.flow.first

/** Un elemento reproducible (canal, película o episodio). */
data class PlayItem(
    val title: String,
    val logo: String?,
    val epgId: String?,
    val num: Int,
    val isLive: Boolean,
    val progressKey: String?,
    val stream: Stream?,      // null para episodios
    val directUrl: String?,   // episodios / repeticiones
    val altUrl: String? = null, // URL alternativa (catch-up con otro formato)
)

@OptIn(UnstableApi::class)
private const val VLC = "org.videolan.vlc"

class PlayerActivity : ComponentActivity() {

    internal val app get() = application as FluxApp
    internal lateinit var playlist: Playlist
    internal var player: ExoPlayer? = null
    private var dataSource: PlayerSource? = null
    internal lateinit var playerView: PlayerView
    private lateinit var overlayView: ComposeView

    // ---- estado observado por la UI (Compose)
    internal var items by mutableStateOf<List<PlayItem>>(emptyList())
    internal var index by mutableIntStateOf(0)
    internal var status by mutableStateOf<String?>(null)          // "Reconectando…"
    internal var fatalError by mutableStateOf<String?>(null)
    internal var showBanner by mutableStateOf(false)
    internal var showList by mutableStateOf(false)
    internal var controllerVisible by mutableStateOf(false)
    internal var numberInput by mutableStateOf("")
    internal var nowNext by mutableStateOf<List<Program>>(emptyList())
    /** «Lista · Sección» del canal que se ve (en la lista maestra, la lista de donde viene de verdad) */
    internal var sourceLabel by mutableStateOf<String?>(null)
    internal var nowPlayingMap by mutableStateOf<Map<String, Program>>(emptyMap())
    internal var techInfo by mutableStateOf("")
    /** Etiquetas del cartel del canal: "FHD", "50 fps", "HEVC", "5.1", "Español" */
    internal var qualityTags by mutableStateOf<List<String>>(emptyList())
    internal var videoRes by mutableStateOf("")   // "1920×1080": se ve al apretar OK en películas y series
    /** Atraso normal por la reserva que se junta en vivo: el aviso "−N s, ir al vivo" sale recién pasado esto */
    internal val normalLagSec: Int
        get() = minOf(PlayerFactory.liveTargetMs(playerProfile ?: wantedProfile()).toLong(),
            LiveDelay.autoJumpMs(app.prefs.current.liveDelay) - 5_000).toInt() / 1000
    /** Estado de la señal en vivo para el cartel: 0 buena, 1 regular, 2 débil (null = sin datos aún) */
    internal var signalLevel by mutableStateOf<Int?>(null)
    internal var signalText by mutableStateOf("")
    private var lastStallAt = 0L
    // ---- enviar a la TV (DLNA)
    internal var castOpen by mutableStateOf(false)
    internal var castScanning by mutableStateOf(false)
    internal var castDevices by mutableStateOf<List<DlnaDevice>>(emptyList())
    internal var castTarget by mutableStateOf<DlnaDevice?>(null)
    private var useAlt = false
    internal var castPaused by mutableStateOf(false)
    internal var castVolume = 30

    // ---- menú de opciones y temporizador para dormir
    internal var optionsOpen by mutableStateOf(false)
    // ---- panel de audio y subtítulos
    internal var tracksOpen by mutableStateOf(false)
    internal var tracksTick by mutableIntStateOf(0)
    internal var sleepEndAt by mutableStateOf(0L)
    internal var sleepLeftMin by mutableIntStateOf(0)
    private var centerLong = false
    /** se vio el OK presionado DENTRO del reproductor (los OK "huérfanos" se ignoran) */
    private var centerArmed = false
    /** el usuario pidió pausa a propósito (barra de pausa / botón) */
    internal var userPause = false
    private var playStartedAt = 0L
    /** Tras abrir el menú con OK largo, ignorar OK hasta que se suelte (si no, "presiona" la 1ª opción) */
    private var swallowCenter = false

    // ---- barra superior con el control remoto (↑ desde los controles del reproductor)
    internal var topBarActive by mutableStateOf(false)
    internal var topBarFocusRequest by mutableIntStateOf(0)

    // ---- estadísticas en pantalla
    internal var statsOn by mutableStateOf(false)
    internal var statsText by mutableStateOf("")
    private var reconnects = 0

    // ---- anticortes avanzado
    private var bufferOverride: String? = null          // buffer de este canal (aprendido o aumentado)
    private var playerProfile: String? = null           // buffer con que se creó el reproductor actual
    private val memory by lazy { ChannelMemory(this) }  // formato/buffer que le funcionaron a cada canal
    private val stallTimes = ArrayDeque<Long>()         // cuándo se cortó el canal actual
    internal var wasReady = false
    private var allLive: List<Stream>? = null           // para buscar otras calidades del mismo canal
    private val triedVariants = HashSet<String>()
    private var variantSwitch = false
    private val leveler = AudioLeveler()
    private var watchSeconds = 0
    private var droppedFrames = 0

    // ---- pausar TV en vivo (timeshift)
    internal var ts: Timeshift? = null
    internal var tsBase = 0L                              // byte del timeshift desde el que lee el reproductor
    internal var tsActive by mutableStateOf(false)
    internal var tsBarOpen by mutableStateOf(false)
    // ---- editar canal (nombre / logo / número en favoritos) y ocultar canales caídos
    internal var editOpen by mutableStateOf(false)

    internal fun openEdit() {
        if (current?.stream == null) return
        playerView.hideController()
        editOpen = true
        setOverlayFocusable(true)
    }

    internal fun closeEdit() {
        editOpen = false
        setOverlayFocusable(false)
        playerView.requestFocus()
    }

    internal fun currentEdit(): Triple<String, String, String> {
        val s = current?.stream ?: return Triple("", "", "")
        val e = app.userStore.edits(playlist.id)[s.streamId]
        val n = app.userStore.favNumbers(playlist.id)[s.streamId]
        return Triple(e?.name ?: "", e?.logo ?: "", n?.toString() ?: "")
    }

    internal fun saveEdit(name: String, logo: String, number: String) {
        val s = current?.stream ?: return
        app.userStore.setEdit(playlist.id, s.streamId, name, logo)
        app.userStore.setFavNumber(playlist.id, s.streamId, number.trim().toIntOrNull())
        val it0 = items[index]
        items = items.toMutableList().also {
            it[index] = it0.copy(
                title = name.trim().ifBlank { s.name },
                logo = logo.trim().ifBlank { s.logo },
            )
        }
        closeEdit()
        status = "Canal actualizado"
        lifecycleScope.launch { delay(1500); if (status == "Canal actualizado") status = null }
    }

    /** Oculta el canal actual de las listas y pasa al siguiente */
    /** Revisar los canales caídos de la categoría que se está viendo (sin dejar de verla) */
    internal fun scanCategory() {
        val list = items.mapNotNull { it.stream }
        val err = com.danilo.fluxiptv.data.ChannelScanner.start(app, playlist, playingCat, list)
        val msg = err ?: if (com.danilo.fluxiptv.data.ChannelScanner.waitsWhilePlaying(app, playlist.id))
            "Revisión lista: los ${list.size} canales se revisan al salir del video (revisar mientras ves corta el canal)"
        else "Revisando ${list.size} canales: el avance se ve en la lista (←)"
        status = msg
        lifecycleScope.launch { delay(4000); if (status == msg) status = null }
    }

    internal fun hideDeadChannels() {
        val n = com.danilo.fluxiptv.data.ChannelScanner.hideDead(app)
        val msg = "$n canales caídos ocultos (se recuperan en Ajustes)"
        status = msg
        // la categoría actual se arma de nuevo sin los ocultos
        val cur = current?.stream?.streamId
        lifecycleScope.launch {
            val fresh = streamsFor(playlist.id, playingKind, playingCat)
            if (fresh.isNotEmpty()) {
                items = fresh.map { toItem(it) }
                index = items.indexOfFirst { it.stream?.streamId == cur }.coerceAtLeast(0)
            }
            delay(3000); if (status == msg) status = null
        }
    }

    internal fun hideCurrentChannel() {
        val s = current?.stream ?: return
        app.userStore.setChannelHidden(playlist.id, s.streamId, true)
        app.userStore.clearFailure(playlist.id, s.streamId)
        status = "Canal oculto (se vuelve a mostrar en Ajustes)"
        fatalError = null
        zap(+1)
        lifecycleScope.launch { delay(2500); if (status?.startsWith("Canal oculto") == true) status = null }
    }

    /** Ir a los Ajustes de la app (se cierra el canal; al volver se abre de nuevo desde la lista) */
    /** ¿Está VLC instalado? (para ofrecer abrir el canal ahí y comparar) */
    internal val hasVlc by lazy { runCatching { packageManager.getPackageInfo(VLC, 0); true }.getOrDefault(false) }

    /**
     * Abre lo que se está viendo en VLC, para comparar motores con un canal que se corta.
     * @param format en vivo de Xtream: [LiveFormat.TS] o [LiveFormat.HLS]; null = como se ve ahora
     */
    internal fun openInVlc(format: String? = null) {
        val item = current ?: return
        val s = item.stream
        val url = if (format != null && item.isLive && s != null && item.directUrl == null)
            app.repo.playUrl(srcPlaylist(item), s, format) else urlFor(item)
        // muchas cuentas IPTV aceptan una sola conexión: se corta la de Flux y se espera un poco
        stopTimeshift()
        player?.stop()
        dataSource?.disconnect()
        status = "Abriendo en VLC…"
        lifecycleScope.launch {
            delay(1_500)
            status = null
            // canal de portal: el enlace se pide recién ahora
            val real = runCatching { kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { app.repo.realUrl(url) } }.getOrElse {
                status = "No se pudo abrir: ${it.message}"; return@launch
            }
            val i = Intent(Intent.ACTION_VIEW).setDataAndType(android.net.Uri.parse(real), "video/*")
                .setPackage(VLC).putExtra("title", item.title)
                // en su propia tarea: si no, al cerrarse la pantalla de inicio de VLC volvía Flux al frente,
                // VLC cortaba su conexión y se cerraba al segundo (Mi Box, 22/11)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            runCatching { startActivity(i) }.onFailure {
                android.widget.Toast.makeText(this@PlayerActivity, "No se pudo abrir VLC", android.widget.Toast.LENGTH_SHORT).show()
            }
        }
    }

    internal fun openAppSettings() {
        saveProgress()
        mutedByOverlay = false
        player?.stop()   // que no siga sonando mientras se abre Ajustes
        startActivity(Intent(this, com.danilo.fluxiptv.MainActivity::class.java).apply {
            putExtra(com.danilo.fluxiptv.MainActivity.EXTRA_SECTION, "settings")
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        })
        finish()
    }

    // ---- menú rápido (OK corto)
    internal var quickOpen by mutableStateOf(false)

    internal fun openQuick() {
        if (topBarActive) { topBarActive = false; playerView.controllerShowTimeoutMs = 4000 }
        playerView.hideController()
        refreshFav()
        current?.let { if (it.isLive) loadNowNext(it); loadSource(it) }
        quickOpen = true
        setOverlayFocusable(true)
    }

    internal fun closeQuick() {
        quickOpen = false
        setOverlayFocusable(false)
        playerView.requestFocus()
    }

    /** Ejecuta una acción del menú rápido (lo cierra antes porque la acción abre otro panel) */
    internal fun quick(action: () -> Unit) { closeQuick(); action() }

    internal fun seekBy(ms: Long) { player?.let { it.seekTo((it.currentPosition + ms).coerceAtLeast(0)) } }

    // ---- barra para ir a cualquier punto de la película/episodio (← → sin los controles a la vista)
    /** Adónde se va a saltar (-1 = barra cerrada). El video sigue mientras se elige; salta al soltar */
    internal var seekTarget by mutableLongStateOf(-1L)
    private var seekPresses = 0
    private var lastSeekKeyAt = 0L
    private var seekCommitJob: Job? = null

    internal val vodDuration: Long get() = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: 0L

    /**
     * Un paso de la barra: el salto crece al mantener la flecha o al apretarla seguido
     * (10 s → 30 s → 1 min → 2 min → 5 min), así se cruza la película entera en pocos segundos.
     */
    internal fun vodSeekStep(dir: Int, repeat: Int) {
        val p = player ?: return
        val dur = vodDuration
        val t = android.os.SystemClock.elapsedRealtime()
        seekPresses = if (repeat > 0 || t - lastSeekKeyAt < 700) seekPresses + 1 else 0
        lastSeekKeyAt = t
        val step = when {
            seekPresses < 3 -> 10_000L
            seekPresses < 8 -> 30_000L
            seekPresses < 16 -> 60_000L
            seekPresses < 28 -> 120_000L
            else -> 300_000L
        }
        vodSeekTo((if (seekTarget >= 0) seekTarget else p.currentPosition) + dir * step, dur)
    }

    /** Mueve el punto elegido (sin saltar todavía) */
    internal fun vodSeekTo(ms: Long, dur: Long = vodDuration) {
        val p = player ?: return
        seekTarget = ms.coerceIn(0L, if (dur > 0) dur - 1_000L else Long.MAX_VALUE)
        seekCommitJob?.cancel()
        // se salta 1,2 s después de la última tecla (o al apretar OK)
        seekCommitJob = lifecycleScope.launch { delay(1_200); commitVodSeek() }
    }

    internal fun commitVodSeek() {
        seekCommitJob?.cancel(); seekCommitJob = null
        val to = seekTarget
        seekTarget = -1L; seekPresses = 0
        if (to >= 0) player?.seekTo(to)
    }

    internal fun cancelVodSeek() { seekCommitJob?.cancel(); seekCommitJob = null; seekTarget = -1L; seekPresses = 0 }

    /** Teclas con la barra abierta: ← → mover · ↑ ↓ 10 min · 0-9 ir al 0 %…90 % · OK saltar · Atrás cancelar */
    private fun handleSeekKey(event: KeyEvent): Boolean {
        val down = event.action == KeyEvent.ACTION_DOWN
        val code = event.keyCode
        when (code) {
            KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_MEDIA_REWIND -> if (down) vodSeekStep(-1, event.repeatCount)
            KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (down) vodSeekStep(+1, event.repeatCount)
            KeyEvent.KEYCODE_DPAD_UP -> if (down) vodSeekTo(seekTarget + 600_000L)
            KeyEvent.KEYCODE_DPAD_DOWN -> if (down) vodSeekTo(seekTarget - 600_000L)
            KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER ->
                if (!down) commitVodSeek()
            KeyEvent.KEYCODE_BACK -> if (!down) cancelVodSeek()
            in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> if (down && vodDuration > 0) vodSeekTo(vodDuration * (code - KeyEvent.KEYCODE_0) / 10)
            else -> return false
        }
        return true
    }

    internal fun togglePlayVod() { player?.let { if (it.playWhenReady) it.pause() else it.play() } }

    /** "12:30 / 1:45:00" para películas y episodios */
    internal val vodProgress: String get() {
        val p = player ?: return ""
        val d = p.duration
        return fmt(p.currentPosition) + if (d != C.TIME_UNSET && d > 0) " / " + fmt(d) else ""
    }
    internal var tsPaused by mutableStateOf(false)
    internal var tsInfo by mutableStateOf("")
    internal var tsStarting = false

    // ---- ajuste automático de cuadros
    internal var afr: FrameRateMatcher? = null
    /** frecuencia que Flux le pide a la TV en vivo (0 = no pide nada) y cuándo la pidió */
    private var liveRateHz = 0f
    private var liveRateVotedAt = 0L

    /** Pide [liveRateHz] a la TV sobre la superficie del video (se repite cada 5 s: ExoPlayer puede borrarla) */
    private fun voteLiveRate() {
        if (android.os.Build.VERSION.SDK_INT < 30) return
        val surface = (playerView.videoSurfaceView as? android.view.SurfaceView)?.holder?.surface ?: return
        if (!surface.isValid) return
        runCatching { surface.setFrameRate(liveRateHz, android.view.Surface.FRAME_RATE_COMPATIBILITY_FIXED_SOURCE) }
        liveRateVotedAt = android.os.SystemClock.elapsedRealtime()
    }

    /** Frecuencia actual de la pantalla, para la info del canal */
    @Suppress("DEPRECATION")
    private fun screenHz(): Float =
        ((if (android.os.Build.VERSION.SDK_INT >= 30) display else null) ?: windowManager.defaultDisplay).refreshRate
    private var afrLabel = ""

    // ---- series: siguiente episodio y saltar intro
    internal var nextEpSec by mutableIntStateOf(-1)      // segundos para el siguiente episodio (-1 = oculto)
    internal var introVisible by mutableStateOf(false)
    private var nextEpCancelled = false
    /** ya se saltó la intro de este episodio: el botón no vuelve (tras el salto se seguía dentro del tramo) */
    private var introSkipped = false
    /** lo aprendido de la intro de esta serie, y los saltos de este episodio (ver [IntroLearn]) */
    private var introKnown: List<IntroLearn.Obs> = emptyList()
    private val introWatch = IntroLearn.Watch()
    /** cuándo saltó Flux solo (a donde ibas): ese salto no enseña nada */
    private var autoSeekAt = -60_000L

    // ---- aviso de partido (Mi equipo / recordatorios): sobre el video, porque la notificación no se ve
    internal var kickoff by mutableStateOf<com.danilo.fluxiptv.data.Reminder?>(null)
    private var kickoffJob: Job? = null
    private var firedJob: Job? = null

    private fun showKickoff(r: com.danilo.fluxiptv.data.Reminder) {
        if (r.pid == playlist.id && r.streamId == current?.stream?.streamId) return // ya lo está viendo
        kickoff = r
        kickoffJob?.cancel()
        kickoffJob = lifecycleScope.launch { delay(45_000); if (kickoff === r) kickoff = null }
    }

    internal fun dismissKickoff() { kickoffJob?.cancel(); kickoff = null }

    /** Título del aviso cuando es un gol ("⚽ ¡Gol de Colo Colo!"); null = aviso de inicio de partido */
    internal var kickoffHeader by mutableStateOf<String?>(null)
    private var goalJob: Job? = null
    /** último marcador visto de cada partido (id de ESPN) */
    private val goalScores = HashMap<String, Pair<Int, Int>>()

    /**
     * Goles de tus equipos y de los partidos con aviso, mientras ves otro canal o una película. Solo
     * consulta ESPN (fútbol, ~90 KB) si hay uno de esos partidos en juego: cada 1 min; si no, nada.
     */
    private fun startGoalWatch() {
        goalJob?.cancel()
        goalJob = lifecycleScope.launch {
            while (isActive) {
                val wait = try { checkGoals() } catch (_: Exception) { 120_000L }
                delay(wait)
            }
        }
    }

    private suspend fun checkGoals(): Long {
        val now = System.currentTimeMillis()
        val rems = com.danilo.fluxiptv.data.Reminders.recent(this, 150 * 60_000L).filter { it.start <= now + 5 * 60_000L }
        val teams = com.danilo.fluxiptv.data.MyTeam.parse(app.prefs.current.myTeams)
        if (rems.isEmpty() && teams.isEmpty()) return 120_000L
        // sin aviso pendiente: basta revisar cada 5 min si empezó un partido de tu equipo
        com.danilo.fluxiptv.data.LiveScores.refresh(if (rems.isEmpty()) 290_000L else 55_000L, com.danilo.fluxiptv.data.Sport.FUTBOL)
        val games = com.danilo.fluxiptv.data.LiveScores.cached().filter { it.sport == com.danilo.fluxiptv.data.Sport.FUTBOL && it.live }
        var anyLive = false
        for (g in games) {
            val t = g.a.joinToString(" ") + " vs " + g.b.joinToString(" ")
            val r = rems.firstOrNull { kotlin.math.abs(g.start - it.start) <= 90 * 60_000L && com.danilo.fluxiptv.data.Agenda.sameTeams(t, it.title) }
            val mine = teams.isNotEmpty() && com.danilo.fluxiptv.data.MyTeam.matches("${g.a.first()} vs ${g.b.first()}", teams)
            if (r == null && !mine) continue
            anyLive = true
            val sa = g.scoreA?.toIntOrNull() ?: continue
            val sb = g.scoreB?.toIntOrNull() ?: continue
            val prev = goalScores.put(g.id, sa to sb) ?: continue   // la primera vez solo se anota
            if (sa + sb <= prev.first + prev.second) continue          // gol anulado o sin cambios
            val scorer = if (sa > prev.first) g.a.first() else g.b.first()
            val line = "${g.a.first()} $sa-$sb ${g.b.first()}" + (g.detail.takeIf { it.isNotBlank() }?.let { " · $it" } ?: "")
            // sin aviso no se sabe en qué canal va: el cartel solo informa
            val target = r ?: com.danilo.fluxiptv.data.Reminder(playlist.id, "", "", g.start, line, "", 0)
            if (target.streamId.isNotEmpty() && target.pid == playlist.id && target.streamId == current?.stream?.streamId) continue // ya lo está viendo
            // ya lo está viendo en otro canal del partido (otra lista u otra versión del mismo canal)
            val matchChannels = listOfNotNull(r?.channel?.takeIf { it.isNotBlank() }) +
                com.danilo.fluxiptv.data.WebAgenda.forChannels(this).filter { m ->
                    kotlin.math.abs(m.start - g.start) <= 90 * 60_000L && com.danilo.fluxiptv.data.Agenda.sameTeams("${m.home} vs ${m.away}", t)
                }.flatMap { m -> m.channels + m.abroad.values.flatten() }
            if (com.danilo.fluxiptv.data.WebChannel.isAnyOf(current?.stream?.name, matchChannels)) continue
            kickoffHeader = "⚽ ¡Gol de $scorer!"
            showKickoff(target.copy(title = line))
        }
        return if (anyLive) 60_000L else if (rems.isEmpty()) 300_000L else 120_000L
    }

    internal fun watchKickoff() {
        val r = kickoff ?: return
        dismissKickoff()
        if (r.streamId.isEmpty()) return   // aviso de gol sin canal conocido
        goToChannel(r.pid, r.streamId, r.categoryId)
    }

    // ---- imagen congelada (el audio sigue pero el video no avanza)
    @Volatile private var lastFrameAt = 0L
    private var lastFreezeFix = 0L

    // ---- imagen a saltos: llegan cuadros, pero muy pocos (ej. 1 cada 1-1,5 s en un 4K HEVC del
    // proveedor). El detector de arriba no lo ve porque nunca pasan 5 s sin un cuadro.
    private val framesDrawn = java.util.concurrent.atomic.AtomicInteger()
    private val fpsWindow = ArrayDeque<Int>()            // cuadros dibujados en cada uno de los últimos 10 s
    private var lastJerkyFix = 0L

    // ---- cambio de canal rápido
    internal var zapPreview by mutableIntStateOf(-1)     // canal que se muestra en el banner mientras se recorre
    private var zapJob: Job? = null
    private var lastZapAt = 0L

    /** segundos de atraso respecto al vivo (0 = en vivo) */
    internal var liveLagSec by mutableIntStateOf(0)

    // ---- reconexión
    private var hint = StreamHint.AUTO
    private var liveFormat = LiveFormat.TS
    private var attempts = 0
    private var reconnectJob: Job? = null
    /** ya se revisó si el servidor manda una página en vez del video (una vez por título) */
    private var notVideoChecked = false
    private var movedChecked = false
    /** 404/410 seguidos del canal en vivo actual (ver LiveGone) */
    private var liveGone = 0
    /** 403 seguidos en este canal: el servidor rechaza la conexión */
    private var refused403 = 0
    /** abierto como respaldo de un canal de otra lista que se cayó: (lista, canal) de antes, y para qué canal vale */
    private data class BackupOf(val playlistId: Long, val streamId: String, val forStream: String)
    private var backupOf: BackupOf? = null
    private var probeAt = 0L
    private var probing = false
    private var maxConnCache: Int? = null

    // ---- película o episodio que no carga: el mismo en otra lista (ver VodBackup)
    private val vodTried = HashSet<Long>()       // listas que ya fallaron con lo que se ve
    private var vodTriedFor: String? = null
    private var vodLooked: PlayItem? = null      // ya se buscó para este: no se repite en cada intento
    private var vodJob: Job? = null
    private var vodFail: String? = null          // error por mostrar si no aparece otra
    private var vodSwitching = false
    private var healthNoted: PlayItem? = null

    /** Para «Salud de tus listas»: una nota por cada cosa que se abre */
    private fun noteHealth(ok: Boolean) {
        val item = current ?: return
        if (healthNoted === item || item.directUrl?.startsWith("file:") == true) return
        // sin red no es culpa de la lista
        if (!ok && (getSystemService(CONNECTIVITY_SERVICE) as? android.net.ConnectivityManager)?.activeNetwork == null) return
        val src = srcPlaylist(item).takeIf { it.type != PlaylistType.MASTER } ?: return
        healthNoted = item
        com.danilo.fluxiptv.data.ListHealth.note(this, src.id, ok)
    }

    private fun vodCanMove(item: PlayItem): Boolean = !item.isLive && app.prefs.current.autoBackup && castTarget == null &&
        item.directUrl?.startsWith("file:") != true && item.altUrl == null &&
        item.progressKey?.let { app.userStore.unscoped(it) }?.let { it.startsWith("movie:") || it.startsWith("ep:") } == true

    /** Busca lo mismo en otra lista mientras aquí se sigue reintentando; [thenFail]: el error si no aparece. false = no hay nada que buscar */
    private fun lookInOtherLists(thenFail: String? = null): Boolean {
        val item = current ?: return false
        if (!vodCanMove(item)) return false
        if (vodJob?.isActive == true && vodLooked === item) { if (thenFail != null) vodFail = thenFail; return true }
        if (vodLooked === item) return false
        vodLooked = item; vodFail = thenFail
        noteHealth(false)
        saveProgress()
        val key = PlayerLook.episodeOf(item.title)?.let { (_, s, n) -> "$s:$n" } ?: "movie"
        if (vodTriedFor != key) { vodTried.clear(); vodTriedFor = key }
        vodTried += playlist.id
        val url = runCatching { urlFor(item) }.getOrNull()
        val from = playlist
        val dur = vodDuration
        vodJob?.cancel()
        vodJob = lifecycleScope.launch {
            val f = try { VodBackup.find(app, from, item.title, dur, url, vodTried.toSet()) }
                catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { null }
            if (current !== item) return@launch
            // se recuperó solo mientras se buscaba: se queda aquí
            if (!inErrorState) { vodLooked = null; return@launch }
            if (!inForeground || castTarget != null) return@launch
            if (f == null) { vodFail?.let { vodFail = null; failNow(it) }; return@launch }
            reconnectJob?.cancel()
            val to = f.playlist.name.trim()
            android.util.Log.i("FluxBuf", "${item.title.take(40)}: no carga en ${from.name.trim()}, se abre en $to")
            android.widget.Toast.makeText(this@PlayerActivity, "No carga en ${from.name.trim()}: seguimos en $to" + (f.lang?.let { " ($it)" } ?: ""), android.widget.Toast.LENGTH_LONG).show()
            val next = if (f.episodes.isEmpty()) intentFor(this@PlayerActivity, f.playlist.id, Kind.MOVIE, f.stream.categoryId, f.stream.streamId)
                else {
                    val src = app.repo.resolvePlaylist(f.playlist, f.stream.streamId)
                    queueIntent(this@PlayerActivity, f.playlist.id,
                        f.episodes.map { "${f.stream.name} · T${it.season}E${it.number} ${it.title}".trim() },
                        f.episodes.map { com.danilo.fluxiptv.data.XtreamApi.episodeUrl(src, it.id, it.ext) },
                        f.episodes.map { "ep:${it.id}" }, f.at, f.stream.logo ?: item.logo)
                }
            vodSwitching = true
            try { loadItems(next) } finally { vodSwitching = false }
        }
        return true
    }

    /** Busca en la lista actual la película con el mismo nombre y número nuevo; si no está, lo dice */
    private fun openMoved(item: PlayItem, old: Stream) {
        status = "Buscando la película en la lista actualizada…"
        lifecycleScope.launch {
            val found = runCatching {
                val cands = app.repo.library.search(playlist.id, old.name.trim().take(40)).filter { it.kind == old.kind }
                MovedVod.pick(old.name, old.streamId, cands.map { it.streamId to it.name })?.let { id -> cands.first { it.streamId == id } }
            }.getOrNull()
            if (current !== item) return@launch
            if (found == null) {
                status = null
                fail("Esta película ya no está en la lista (el servidor dice que no existe). Búscala de nuevo en Películas.")
                return@launch
            }
            // se lleva dónde ibas al número nuevo
            item.progressKey?.let { k ->
                runCatching {
                    app.repo.progress.get(playlist.id, k)?.let { wp -> app.repo.progress.save(wp.copy(key = MovedVod.newKey(k, found.streamId))) }
                }
            }
            android.util.Log.i("FluxBuf", "película con número nuevo: ${old.streamId} -> ${found.streamId}")
            status = null
            loadItems(intentFor(this@PlayerActivity, found.playlistId, found.kind, found.categoryId, found.streamId))
        }
    }
    private var bannerJob: Job? = null
    private var numberJob: Job? = null
    private var stallSeconds = 0
    /** La pantalla del reproductor está visible (entre onStart y onStop). */
    private var inForeground = false
    private var noDataSeconds = 0          // segundos cargando sin que llegue ni un byte nuevo
    private var lastBuffered = -1L
    /** canal anterior, de cualquier categoría (flecha derecha dos veces / "Anterior") */
    internal var prevStream by mutableStateOf<Stream?>(null)
    private var prevPid = -1L
    private var inErrorState = false
    private var connectedAt = 0L          // momento en que se pidió el stream (para medir atraso en TS)
    private var lastAutoJump = 0L
    private val aheadHistory = ArrayDeque<Long>()   // colchón (ms) de cada uno de los últimos segundos
    private var lastKick = 0L                       // última reconexión preventiva

    internal val current get() = items.getOrNull(index)
    /** canales con fallas anotadas (para no escribir en disco cada vez que uno anda bien) */
    private val failedIds: MutableSet<String> by lazy { app.userStore.failures(playlist.id).keys.toMutableSet() }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // un solo reproductor vivo: si quedó otro abajo en la pila (se abrió la app de nuevo desde el
        // inicio de la TV, una tarjeta, el celular…), se cierra y suelta su conexión y su memoria
        liveInstance?.get()?.takeIf { it !== this && !it.isFinishing }?.finish()
        liveInstance = java.lang.ref.WeakReference(this)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        preferNormalRate(this)   // TVs que quedan a 48 Hz (TCL): el AFR puede cambiarla después
        hideSystemUi()

        playerView = PlayerView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setShowBuffering(PlayerView.SHOW_BUFFERING_WHEN_PLAYING)
            setKeepContentOnPlayerReset(true)   // no deja la pantalla negra al reconectar
            controllerShowTimeoutMs = 4000
            // no mostrar los controles solos al partir: si no, el OK con que se abrió el canal
            // "presiona" el botón de pausa y el canal queda detenido
            controllerAutoShow = false
            setShowSubtitleButton(true)
            post { applySubtitleStyle() }
            isFocusable = true
            isFocusableInTouchMode = true
            setControllerVisibilityListener(PlayerView.ControllerVisibilityListener { v ->
                controllerVisible = v == View.VISIBLE
                if (controllerVisible && current?.isLive == true) showBannerFor(4000)
            })
        }
        overlayView = ComposeView(this).apply {
            layoutParams = FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT)
            setContent { FluxTheme { PlayerOverlay(this@PlayerActivity) } }
        }
        setOverlayFocusable(false)
        setContentView(FrameLayout(this).apply {
            setBackgroundColor(android.graphics.Color.BLACK)
            addView(playerView); addView(overlayView)
        })

        onBackPressedDispatcher.addCallback(this, object : OnBackPressedCallback(true) {
            override fun handleOnBackPressed() {
                when {
                    topBarActive -> exitTopBar()
                    askCodeFor != null -> submitCode("")
                    tracksOpen -> closeTracks()
                    tsBarOpen -> closeTsBar()
                    quickOpen -> closeQuick()
                    scoresOpen -> closeScores()
                    editOpen -> closeEdit()
                    optionsOpen -> closeOptions()
                    castOpen -> closeCast()
                    showList -> { closeList(); armExit() }
                    numberInput.isNotEmpty() -> numberInput = ""
                    controllerVisible -> playerView.hideController()
                    else -> backFromPlayer()
                }
            }
        })

        liveFormat = app.prefs.current.liveFormat
        lifecycleScope.launch { loadItems(intent); initPrev() }
        registerNetworkCallback()
        startWatchdog()
        // restos de una pausa anterior (si la app se cerró de golpe)
        val createdAt = System.currentTimeMillis() - 60_000
        Thread {
            java.io.File(cacheDir, "timeshift").listFiles()?.forEach { d ->
                if ((d.name.toLongOrNull() ?: 0L) < createdAt) d.deleteRecursively()
            }
        }.start()
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        lifecycleScope.launch { loadItems(intent) }
    }

    private suspend fun loadItems(intent: Intent) {
        // lo que se estaba viendo se guarda ahora: más abajo la lista ya es otra y su avance quedaría en el título equivocado
        if (current?.isLive == false) { saveProgress(); items = emptyList() }
        if (!vodSwitching) { vodTried.clear(); vodTriedFor = null }
        vodLooked = null; vodFail = null
        val pid = intent.getLongExtra(EXTRA_PLAYLIST, -1)
        playlist = app.db.playlists().get(pid) ?: run { finish(); return }
        val lib = app.repo.library
        val list: List<PlayItem>
        var start = 0
        if (intent.getStringExtra(EXTRA_MODE) == MODE_QUEUE) {
            val titles = intent.getStringArrayListExtra(EXTRA_TITLES).orEmpty()
            val urls = intent.getStringArrayListExtra(EXTRA_URLS).orEmpty()
            val keys = intent.getStringArrayListExtra(EXTRA_KEYS).orEmpty()
            val alts = intent.getStringArrayListExtra(EXTRA_ALT_URLS).orEmpty()
            val logo = intent.getStringExtra(EXTRA_LOGO)
            list = titles.indices.map { i ->
                PlayItem(titles[i], logo, null, i + 1, intent.getBooleanExtra(EXTRA_QUEUE_LIVE, false), keys.getOrNull(i)?.let { app.userStore.scoped(it) }, null, urls[i], alts.getOrNull(i))
            }
            start = intent.getIntExtra(EXTRA_INDEX, 0)
        } else {
            val kind = intent.getStringExtra(EXTRA_KIND) ?: Kind.LIVE
            val cat = intent.getStringExtra(EXTRA_CATEGORY) ?: VirtualCat.ALL
            val sid = intent.getStringExtra(EXTRA_STREAM_ID)
            playingKind = kind
            playingCat = cat
            list = streamsFor(pid, kind, cat).map { toItem(it) }
            start = list.indexOfFirst { it.stream?.streamId == sid }.coerceAtLeast(0)
            val bpl = intent.getLongExtra(EXTRA_BACKUP_PLAYLIST, -1L)
            val bsid = intent.getStringExtra(EXTRA_BACKUP_STREAM)
            backupOf = if (bpl > 0 && bsid != null && sid != null) BackupOf(bpl, bsid, sid) else null
            if (kind == Kind.LIVE) loadListCategories(pid, kind)
        }
        if (list.isEmpty()) { finish(); return }
        items = list
        refreshNowPlaying()
        play(start)
        // enviado desde el celular: seguir en el mismo minuto
        val seek = intent.getLongExtra(EXTRA_SEEK, 0L)
        if (seek > 0) lifecycleScope.launch { delay(600); player?.seekTo(seek) }
    }

    // ------------------------------------------------------------------ lista lateral con categorías

    /** Categorías que muestra la lista lateral (con Todos / Favoritos / Recientes) */
    internal var listCats by mutableStateOf<List<com.danilo.fluxiptv.data.Category>>(emptyList())
    /** Categoría que se está mirando en la lista lateral (puede ser distinta a la que se reproduce) */
    internal var listCat by mutableStateOf(VirtualCat.ALL)
    internal var listStreams by mutableStateOf<List<Stream>>(emptyList())
    private var playingCat = VirtualCat.ALL
    private var playingKind = Kind.LIVE
    private var listJob: Job? = null

    private fun toItem(s: Stream) = PlayItem(
        s.name, s.logo, s.epgId, s.num, s.kind == Kind.LIVE,
        if (s.kind == Kind.LIVE) null else app.userStore.scoped("${s.kind}:${s.streamId}"), s, null,
    )

    private suspend fun streamsFor(pid: Long, kind: String, cat: String): List<Stream> {
        val lib = app.repo.library
        val store = app.userStore
        return when (cat) {
            VirtualCat.ALL -> {
                val hidden = store.hidden(pid, kind) + store.blocked(pid, kind)
                store.decorate(pid, lib.listAllOfKind(pid, kind).let { l -> if (hidden.isEmpty()) l else l.filter { it.categoryId !in hidden } })
            }
            VirtualCat.FAV -> return store.arrangeFavorites(pid, lib.listFavorites(pid, kind, store.activeProfile))
            VirtualCat.RECENT -> {
                val ids = store.recents(pid)
                val m = if (ids.isEmpty()) emptyMap() else lib.listByIds(pid, kind, ids).associateBy { it.streamId }
                store.decorate(pid, ids.mapNotNull { m[it] })
            }
            else -> store.decorate(pid, lib.listByCategory(pid, kind, cat))
        }
    }

    private suspend fun loadListCategories(pid: Long, kind: String) {
        val store = app.userStore
        val blocked = store.blocked(pid, kind)
        val cats = store.arrange(pid, kind, app.repo.library.categoriesOf(pid, kind)).filter { it.categoryId !in blocked }
        listCats = listOf(
            com.danilo.fluxiptv.data.Category(pid, kind, VirtualCat.ALL, "Todos", -3, 0),
            com.danilo.fluxiptv.data.Category(pid, kind, VirtualCat.FAV, "★ Favoritos", -2, 0),
            com.danilo.fluxiptv.data.Category(pid, kind, VirtualCat.RECENT, "🕘 Recientes", -1, 0),
        ) + cats
    }

    /** Muestra en la lista lateral los canales de otra categoría (al recorrerlas con el control) */
    internal fun browseListCategory(cat: String, immediate: Boolean = false) {
        if (cat == listCat && listStreams.isNotEmpty()) return
        listJob?.cancel()
        listJob = lifecycleScope.launch {
            if (!immediate) delay(250)
            listCat = cat
            listStreams = if (cat == playingCat) items.mapNotNull { it.stream } else streamsFor(playlist.id, playingKind, cat)
        }
    }

    /** Elegir un canal de la lista lateral: si es de otra categoría, esa pasa a ser la del cambio de canal */
    internal fun playFromList(s: Stream) {
        closeList()
        if (listCat == playingCat) {
            val i = items.indexOfFirst { it.stream?.streamId == s.streamId }
            if (i >= 0) { play(i); return }
        }
        val newItems = listStreams.map { toItem(it) }
        val i = newItems.indexOfFirst { it.stream?.streamId == s.streamId }.coerceAtLeast(0)
        playingCat = listCat
        items = newItems
        play(i)
    }

    // ------------------------------------------------------------------ reproducción

    private fun wantedProfile() = bufferOverride ?: app.prefs.current.bufferProfile

    /** El buffer se fija al crear el reproductor: para cambiarlo hay que recrearlo. */
    private fun recreatePlayer(ua: String) {
        leveler.release()
        player?.release()
        player = null
        ensurePlayer(ua)
    }

    private fun ensurePlayer(ua: String): ExoPlayer {
        player?.let { return it }
        val profile = wantedProfile()
        playerProfile = profile
        val (p, ds) = PlayerFactory.build(
            this, profile, ua, fastStart = app.prefs.current.fastZap,
        )
        dataSource = ds
        p.addListener(listener)
        // volumen parejo: se engancha a la sesión de audio del reproductor
        if (app.prefs.current.leveler) {
            p.addListener(object : Player.Listener {
                override fun onAudioSessionIdChanged(audioSessionId: Int) { leveler.attach(audioSessionId) }
            })
            leveler.attach(p.audioSessionId)
        }
        p.addAnalyticsListener(object : androidx.media3.exoplayer.analytics.AnalyticsListener {
            override fun onDroppedVideoFrames(
                eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, droppedFrames: Int, elapsedMs: Long,
            ) { this@PlayerActivity.droppedFrames += droppedFrames }
            // salto de más de 200 ms en los tiempos del audio: Media3 reajusta su reloj solo (DefaultAudioSink)
            override fun onAudioSinkError(eventTime: androidx.media3.exoplayer.analytics.AnalyticsListener.EventTime, audioSinkError: Exception) {
                val d = audioSinkError as? androidx.media3.exoplayer.audio.AudioSink.UnexpectedDiscontinuityException ?: return
                android.util.Log.i("FluxBuf", "Media3 corrigió un salto de audio de ${(d.actualPresentationTimeUs - d.expectedPresentationTimeUs) / 1000} ms")
            }
        })
        // cada cuadro que se dibuja: detector de imagen congelada + ajuste automático de cuadros (50/60 Hz)
        if (app.prefs.current.afr && afr == null) afr = FrameRateMatcher(this, isLive = { current?.isLive == true },
            onRate = { hz -> if (current?.isLive == true) { liveRateHz = hz; voteLiveRate() } },
            onSwitch = { hz ->
                status = "Ajustando la TV a $hz Hz: la pantalla puede quedar en negro unos segundos"
                lifecycleScope.launch { delay(7000); if (status?.startsWith("Ajustando la TV") == true) status = null }
            }) { label -> afrLabel = label }
        p.setVideoFrameMetadataListener { pts, rel, fmt, mf ->
            lastFrameAt = android.os.SystemClock.elapsedRealtime()
            framesDrawn.incrementAndGet()
            afr?.onVideoFrameAboutToBeRendered(pts, rel, fmt, mf)
        }
        // pausa hecha con el botón del reproductor (celular): en vivo se pasa a timeshift
        p.addListener(object : Player.Listener {
            override fun onPlayWhenReadyChanged(playWhenReady: Boolean, reason: Int) {
                // canal en vivo que quedó en pausa sin querer (justo al abrirlo, o por otra app que tomó el audio)
                if (!playWhenReady && current?.isLive == true && !userPause && ts == null && castTarget == null &&
                    (android.os.SystemClock.elapsedRealtime() - playStartedAt < 2_500 ||
                        reason == Player.PLAY_WHEN_READY_CHANGE_REASON_AUDIO_FOCUS_LOSS)
                ) { lifecycleScope.launch { delay(150); player?.play() }; return }
                if (!playWhenReady && reason == Player.PLAY_WHEN_READY_CHANGE_REASON_USER_REQUEST &&
                    current?.isLive == true && ts == null && !tsStarting && app.prefs.current.timeshift != "off"
                ) lifecycleScope.launch { if (ts == null && player?.playWhenReady == false) startTimeshift(pauseNow = true) }
                tsPaused = !playWhenReady
            }
        })
        // idioma de audio / subtítulos recordado
        TrackPrefs.apply(this, p)
        p.addListener(object : Player.Listener {
            override fun onTracksChanged(tracks: androidx.media3.common.Tracks) { tracksTick++; updateTechInfo(); maybeAutoSubs(tracks) }
        })
        playerView.player = p
        player = p
        if (mutedByOverlay) p.volume = 0f
        return p
    }

    internal fun play(newIndex: Int, resetFallback: Boolean = true) {
        val item = items.getOrNull(newIndex) ?: return
        damagedFixAt = 0L
        notVideoChecked = false
        liveGone = 0
        refused403 = 0
        probeAt = 0L
        // películas y series usan solo el menú de Flux (OK, ↑, ↓): los controles del reproductor salían
        // con ↑ y quedaban dos menús distintos (Mi Box, 11/12). En vivo siguen (barra superior)
        playerView.useController = item.isLive && !isInPictureInPictureMode
        if (!item.isLive) playerView.hideController()
        current?.let { old ->
            val os = old.stream
            if (!variantSwitch && old.isLive && os != null && os.streamId != item.stream?.streamId) { prevStream = os; prevPid = playlist.id }
        }
        saveProgress()
        index = newIndex
        stallTimes.clear(); wasReady = false; aheadHistory.clear(); lastKick = 0L; ahead30.clear()
        if (!variantSwitch) lightAt = 0L
        qualityTags = emptyList(); videoRes = ""; cancelVodSeek(); signalLevel = null; lastStallAt = 0L   // que el cartel no muestre los datos del canal anterior
        if (!variantSwitch) { triedVariants.clear(); item.stream?.let { triedVariants += it.streamId }; variantFrom = null }
        dismissAsk4k(); if (!variantSwitch) ask4kSnoozeUntil = 0L
        resetReserveWatch()
        if (resetFallback) {
            useAlt = false
            hint = StreamHint.AUTO
            // lo que este canal ya mostró que necesita (formato y buffer); si no hay nada, lo de Ajustes
            val learned = item.stream?.takeIf { item.isLive }?.let { memory.get(playlist.id, it.streamId) }
            liveFormat = learned?.format ?: app.prefs.current.liveFormat
            bufferOverride = learned?.buffer
            attempts = 0
            playedOk = false; formatByGlitch = false
        }
        reconnectJob?.cancel()
        zapJob?.cancel(); zapPreview = -1
        nextEpCancelled = false; nextEpSec = -1; introVisible = false; introSkipped = false
        introWatch.reset()
        introKnown = if (item.isLive || item.stream != null) emptyList()
            else PlayerLook.episodeOf(item.title)?.let { (show, s, _) -> IntroLearn.load(this, com.danilo.fluxiptv.ui.matchKey(show), s) }.orEmpty()
        externalSub = null; subsResults = null; subsMsg = null
        // subtítulos automáticos en español (películas y series): si ya se bajaron antes, se usan de una
        autoAudio = null; autoDownloaded = false
        if (!item.isLive && app.prefs.current.autoSubs)
            autoSubFile(item).takeIf { it.length() > 0 }?.let { externalSub = it; autoDownloaded = true }
        if (!item.isLive && item.stream == null) clearNextIfStarted(item)
        if (item.isLive && speed != 1f) { speed = 1f; player?.setPlaybackSpeed(1f) }
        stopTimeshift()
        afr?.reset()
        // en vivo ExoPlayer no le "vota" a la TV una frecuencia con el dato del canal: suele venir mal (ESPN CL
        // decía 24 cuadros y la TCL quedaba a 48 Hz: tirones, "cámara lenta" y audio atrasado). En vivo vota
        // Flux: 60 Hz, o 50 Hz si el AFR mide un canal a 25/50 cuadros. Películas y series: lo de siempre.
        player?.setVideoChangeFrameRateStrategy(
            if (item.isLive) androidx.media3.common.C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_OFF
            else androidx.media3.common.C.VIDEO_CHANGE_FRAME_RATE_STRATEGY_ONLY_IF_SEAMLESS,
        )
        // con el AFR desactivado Flux no le pide nada a la TV: pedir 60 Hz la pasaba de 59,94 a 60 y parpadeaba
        liveRateHz = if (item.isLive && app.prefs.current.afr) 60f else 0f
        liveRateVotedAt = 0L
        voteLiveRate()
        status = null; fatalError = null; inErrorState = false; stallSeconds = 0; noDataSeconds = 0; lastBuffered = -1

        // enviando a la TV: el cambio de canal va solo a la TV, el celular no reproduce
        castTarget?.let { d ->
            player?.stop()
            if (item.isLive) {
                showBannerFor(4500); loadNowNext(item); loadSource(item)
                item.stream?.let { app.userStore.addRecent(playlist.id, it.streamId) }
            }
            castTo(d)
            return
        }

        val ua = app.repo.userAgentFor(playlist, item.stream)
        // este canal necesita otro buffer que el del reproductor actual: se recrea ahora, que igual
        // se está conectando un canal nuevo (no se corta nada que estuviera andando)
        if (player != null && playerProfile != wantedProfile()) recreatePlayer(ua)
        val p = ensurePlayer(ua)
        applySubsFor(p, item)
        dataSource?.setUserAgent(ua) // listas M3U pueden traer un User-Agent distinto por canal
        liveLagSec = 0
        lastFrameAt = android.os.SystemClock.elapsedRealtime() + 6_000   // margen mientras arranca
        playStartedAt = android.os.SystemClock.elapsedRealtime(); userPause = false
        // Cambio de canal SIN p.stop(): stop() apagaba el decodificador de video y volvía a crearlo
        // en cada canal (en la Mi Box eso suma varios cientos de ms). setMediaItem() igual suelta
        // la conexión del canal anterior antes de abrir la nueva (servidores de 1 conexión) y deja
        // el decodificador listo para reutilizarse (el timeshift ya se cerró arriba con stopTimeshift()).
        val viaTimeshift = item.isLive && app.prefs.current.timeshift == "always"
        // el timeshift abre su PROPIA conexión: ahí sí hay que cortar antes el canal anterior
        if (viaTimeshift) p.stop()
        if (viaTimeshift && startTimeshift(pauseNow = false)) {
            // en vivo a través del timeshift (permite retroceder)
        } else {
            p.setMediaItem(buildItem(item))
            connectedAt = android.os.SystemClock.elapsedRealtime()
            p.prepare()
            p.playWhenReady = true
        }
        if (!item.isLive) { maybeResume(item); showBannerFor(8000); loadSource(item) }
        if (item.isLive) {
            showBannerFor(4500); loadNowNext(item); loadSource(item)
            item.stream?.let { app.userStore.addRecent(playlist.id, it.streamId) }
        }
        playerView.requestFocus()
    }

    private fun buildItem(item: PlayItem): androidx.media3.common.MediaItem {
        val mi = PlayerFactory.mediaItem(urlFor(item), hint, item.title, LiveDelay.targetOffsetMs(app.prefs.current.liveDelay))
        // canal TS en vivo: la fuente reconecta sola sin vaciar el buffer (HLS y DASH se manejan solos)
        val mime = mi.localConfiguration?.mimeType
        dataSource?.liveTsUrl = mi.localConfiguration?.uri?.toString()
            ?.takeIf { item.isLive && mime != androidx.media3.common.MimeTypes.APPLICATION_M3U8 && mime != androidx.media3.common.MimeTypes.APPLICATION_MPD }
        // películas y episodios (archivo entero, no HLS/DASH): por varias conexiones a la vez
        dataSource?.vodUrl = mi.localConfiguration?.uri?.toString()
            ?.takeIf { !item.isLive && mime != androidx.media3.common.MimeTypes.APPLICATION_M3U8 && mime != androidx.media3.common.MimeTypes.APPLICATION_MPD }
        val sub = externalSub ?: return mi
        if (item.isLive) return mi
        // subtítulo descargado de OpenSubtitles
        return mi.buildUpon().setSubtitleConfigurations(listOf(
            androidx.media3.common.MediaItem.SubtitleConfiguration.Builder(android.net.Uri.fromFile(sub))
                .setMimeType(androidx.media3.common.MimeTypes.APPLICATION_SUBRIP)
                .setLanguage("es").setLabel("Español (descargado)")
                .setSelectionFlags(C.SELECTION_FLAG_DEFAULT)
                .build()
        )).build()
    }

    // ---- subtítulos descargables (OpenSubtitles)
    private var externalSub: java.io.File? = null
    internal var subsResults by mutableStateOf<List<com.danilo.fluxiptv.data.Subtitles.Result>?>(null)
    internal var subsMsg by mutableStateOf<String?>(null)
    internal val hasSubsKey: Boolean get() = app.prefs.current.subsKey.isNotBlank()

    // ---- subtítulos automáticos en español
    /** idioma del audio ya evaluado en esta película o episodio (null = todavía no) */
    private var autoAudio: String? = null
    /** ya se bajó (o se intentó bajar) el subtítulo de esta película o episodio */
    private var autoDownloaded = false

    /** Subtítulo bajado antes para esta película o episodio (no se gasta otra descarga de OpenSubtitles) */
    private fun autoSubFile(item: PlayItem): java.io.File {
        // el título completo (con temporada y episodio): cada episodio tiene su propio subtítulo
        val key = item.title.lowercase().hashCode().toUInt().toString(16)
        return java.io.File(java.io.File(cacheDir, "subs").apply { mkdirs() }, "auto_$key.srt")
    }

    /**
     * Automáticos: los subtítulos se encienden SOLO si el audio que suena está en inglés (o el título dice
     * que es subtitulada: SUB, VOSE…). Con audio en español o de idioma desconocido quedan apagados.
     * Películas y series: español del video o de OpenSubtitles. En vivo: los que traiga la señal (español
     * primero; si no, los para sordos en inglés).
     */
    private fun applySubsFor(p: ExoPlayer, item: PlayItem) {
        if (!app.prefs.current.autoSubs) { TrackPrefs.apply(this, p); return }
        // apagados hasta saber el idioma del audio (maybeAutoSubs)
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            .setPreferredTextLanguage("es")
            .clearOverridesOfType(C.TRACK_TYPE_TEXT)
            .build()
    }

    /** Interruptor del menú del reproductor: guarda el ajuste y lo aplica a lo que se está viendo */
    internal fun setAutoSubs(on: Boolean) {
        app.prefs.update { it.copy(autoSubs = on) }
        val item = current ?: return
        val p = player ?: return
        if (on) { applySubsFor(p, item); autoAudio = null; maybeAutoSubs(p.currentTracks) }
        else p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
        tracksTick++
    }

    internal val autoSubsOn: Boolean get() = app.prefs.current.autoSubs

    private fun isSpanish(lang: String?) = lang != null && (lang.startsWith("es", true) || lang.startsWith("spa", true))
    private fun isEnglish(lang: String?) = lang != null && (lang.equals("en", true) || lang.startsWith("en-", true) || lang.startsWith("eng", true))
    private val subbedTitleRx = Regex("(?i)\\b(SUB|SUBT|SUBTITULAD[AO]|VOSE|VOS|ENG|ENGLISH)\\b")

    /**
     * Cada vez que cambian las pistas (al empezar o si se cambia el audio): con audio en inglés se encienden
     * los subtítulos en español (los del video o, si no trae, de OpenSubtitles); con otro audio se apagan.
     */
    private fun maybeAutoSubs(tracks: androidx.media3.common.Tracks) {
        val item = current ?: return
        if (!app.prefs.current.autoSubs || tracks.groups.isEmpty()) return
        val audioGroups = tracks.groups.filter { it.type == C.TRACK_TYPE_AUDIO }
        if (audioGroups.isEmpty()) return
        val lang = audioGroups.firstNotNullOfOrNull { g -> (0 until g.length).firstOrNull { g.isTrackSelected(it) }?.let { g.getTrackFormat(it).language } }
            ?.takeIf { it.isNotBlank() && it != "und" }
        val key = lang ?: "?"
        if (key == autoAudio) return
        autoAudio = key
        val english = isEnglish(lang) || (lang == null && subbedTitleRx.containsMatchIn(item.title))
        val p = player ?: return
        if (!english) {
            // en vivo vuelve a lo que eligió el usuario; en películas y series quedan apagados
            if (item.isLive) TrackPrefs.apply(this, p)
            else p.trackSelectionParameters = p.trackSelectionParameters.buildUpon().setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true).build()
            return
        }
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguage("es").build()
        val hasEs = tracks.groups.any { g -> g.type == C.TRACK_TYPE_TEXT && (0 until g.length).any { isSpanish(g.getTrackFormat(it).language) } }
        if (hasEs || externalSub != null) { showSubsNote(); return }   // el video (o lo bajado antes) ya trae español
        if (item.isLive) {
            // en vivo no hay OpenSubtitles: los que traiga la señal (para sordos, en inglés) si no hay en español
            val g = tracks.groups.firstOrNull { gr -> gr.type == C.TRACK_TYPE_TEXT && (0 until gr.length).any { gr.isTrackSupported(it) } }
                ?: return
            val i = (0 until g.length).first { g.isTrackSupported(it) }
            p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
                .setOverrideForType(androidx.media3.common.TrackSelectionOverride(g.mediaTrackGroup, i)).build()
            showSubsNote(spanish = false)
            return
        }
        val apiKey = app.prefs.current.subsKey
        if (apiKey.isBlank() || autoDownloaded) return
        autoDownloaded = true
        lifecycleScope.launch {
            try {
                val best = com.danilo.fluxiptv.data.Subtitles.search(apiKey, item.title).firstOrNull() ?: return@launch
                val f = com.danilo.fluxiptv.data.Subtitles.download(this@PlayerActivity, apiKey, best)
                if (current !== item) return@launch
                val cached = autoSubFile(item)
                runCatching { f.copyTo(cached, overwrite = true) }
                externalSub = if (cached.length() > 0) cached else f
                player?.let { pl ->
                    val pos = pl.currentPosition
                    pl.setMediaItem(buildItem(item), pos)
                    pl.trackSelectionParameters = pl.trackSelectionParameters.buildUpon()
                        .setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false).setPreferredTextLanguage("es").build()
                    pl.prepare(); pl.playWhenReady = true
                }
                showSubsNote()
            } catch (_: Exception) { /* sin resultados, sin cupo o sin conexión: se sigue sin subtítulos */ }
        }
    }

    private fun showSubsNote(spanish: Boolean = true) {
        val msg = if (spanish) "Audio en inglés: subtítulos en español" else "Audio en inglés: subtítulos del canal"
        lifecycleScope.launch {
            status = msg
            delay(2500); if (status == msg) status = null
        }
    }

    internal fun searchSubs() {
        val item = current ?: return
        val key = app.prefs.current.subsKey
        if (key.isBlank()) { subsMsg = "Primero agrega tu clave de OpenSubtitles en Ajustes"; return }
        subsMsg = "Buscando…"; subsResults = null
        lifecycleScope.launch {
            try {
                val r = com.danilo.fluxiptv.data.Subtitles.search(key, item.title)
                subsResults = r
                subsMsg = if (r.isEmpty()) "No encontré subtítulos en español para \"${com.danilo.fluxiptv.data.Subtitles.cleanTitle(item.title)}\"" else null
            } catch (e: Exception) { subsMsg = e.message ?: "No se pudo buscar" }
        }
    }

    internal fun useSub(r: com.danilo.fluxiptv.data.Subtitles.Result) {
        val key = app.prefs.current.subsKey
        subsMsg = "Descargando…"
        lifecycleScope.launch {
            try {
                externalSub = com.danilo.fluxiptv.data.Subtitles.download(this@PlayerActivity, key, r)
                TrackPrefs.setSub(this@PlayerActivity, "es", true)
                player?.let { p ->
                    val pos = p.currentPosition
                    current?.let { p.setMediaItem(buildItem(it), pos) }
                    TrackPrefs.apply(this@PlayerActivity, p)
                    p.prepare(); p.playWhenReady = true
                }
                subsMsg = null; subsResults = null
                closeTracks()
                status = "Subtítulos en español activados"
                delay(2000); if (status == "Subtítulos en español activados") status = null
            } catch (e: Exception) { subsMsg = e.message ?: "No se pudo descargar" }
        }
    }

    internal fun urlFor(item: PlayItem): String =
        (if (useAlt) item.altUrl else null) ?: item.directUrl ?: app.repo.playUrl(playlist, item.stream!!, liveFormat)

    /**
     * Cambio de canal. El primero es inmediato; si se aprieta varias veces seguidas solo se muestra
     * el banner y se conecta al canal donde te detengas (no satura al servidor con conexiones).
     */
    internal fun zap(delta: Int) {
        if (items.isEmpty()) return
        val from = if (zapPreview >= 0) zapPreview else index
        val n = (from + delta + items.size) % items.size
        val now = android.os.SystemClock.elapsedRealtime()
        val rapid = now - lastZapAt < 1_200
        lastZapAt = now
        if (!app.prefs.current.fastZap || !rapid || castTarget != null) { play(n); return }
        zapPreview = n
        items.getOrNull(n)?.let { loadNowNext(it); loadSource(it) }
        showBannerFor(4500)
        zapJob?.cancel()
        zapJob = lifecycleScope.launch { delay(550); play(n) }
    }

    /** Abre la multi-vista con el canal actual en el primer cuadro */
    internal fun openMultiView() {
        val s = current?.stream ?: return
        startActivity(Intent(this, MultiViewActivity::class.java).apply {
            putExtra(EXTRA_PLAYLIST, playlist.id)
            putExtra(EXTRA_STREAM_ID, s.streamId)
        })
        finish()
    }

    /** Lista real del canal (en la lista maestra, la lista de donde viene). */
    /** Formato del canal en vivo actual ("MPEG-TS"/"HLS"); null si no se puede elegir (M3U, VOD) */
    internal val channelFormat: String?
        get() {
            val item = current ?: return null
            if (!item.isLive || item.stream?.url != null || srcPlaylist(item).type != PlaylistType.XTREAM) return null
            return formatName(liveFormat)
        }

    private fun formatName(f: String) = if (f == LiveFormat.TS) "MPEG-TS" else "HLS"

    /** Opciones: cambia TS/HLS solo para este canal. Queda en la memoria del canal, sin tocar Ajustes. */
    internal fun toggleChannelFormat(remember: Boolean = true) {
        val s = current?.stream ?: return
        liveFormat = if (liveFormat == LiveFormat.TS) LiveFormat.HLS else LiveFormat.TS
        if (remember) memory.rememberFormat(playlist.id, s.streamId, liveFormat, app.prefs.current.liveFormat)
        hint = StreamHint.AUTO
        attempts = 0
        reload()
        status = "Este canal ahora usa ${formatName(liveFormat)}"
        lifecycleScope.launch { delay(2500); if (status?.startsWith("Este canal ahora usa") == true) status = null }
    }

    internal fun srcPlaylist(item: PlayItem): Playlist =
        item.stream?.let { app.repo.resolvePlaylist(playlist, it.streamId) } ?: playlist

    /**
     * Vuelve al canal anterior aunque sea de otra categoría (o el que se abrió desde la Agenda): si no
     * está en la lista actual, se carga su categoría y se sigue cambiando de canal dentro de ella.
     */
    internal fun lastChannel() {
        val s = prevStream?.takeIf { it.streamId != current?.stream?.streamId }
        if (s == null) {
            status = "Aún no hay canal anterior"
            lifecycleScope.launch { delay(1500); if (status == "Aún no hay canal anterior") status = null }
            return
        }
        if (prevPid > 0 && prevPid != playlist.id) {
            startActivity(intentFor(this, prevPid, Kind.LIVE, s.categoryId, s.streamId)); return
        }
        val i = items.indexOfFirst { it.stream?.streamId == s.streamId }
        if (i >= 0) { play(i); showBannerFor(4500); return }
        lifecycleScope.launch {
            val list = try { streamsFor(playlist.id, Kind.LIVE, s.categoryId) } catch (_: Exception) { emptyList() }
            val newItems = list.map { toItem(it) }
            val j = newItems.indexOfFirst { it.stream?.streamId == s.streamId }
            playingCat = s.categoryId
            if (j >= 0) { items = newItems; play(j) } else { items = newItems + toItem(s); play(newItems.size) }
            showBannerFor(4500)
        }
    }

    /** Al abrir el reproductor: el canal anterior es el último visto antes de este (de "Recientes") */
    private suspend fun initPrev() {
        if (prevStream != null || current?.isLive != true) return
        val cur = current?.stream?.streamId ?: return
        val pid = playlist.id
        val sid = app.userStore.recents(pid).firstOrNull { it != cur } ?: return
        val st = try { app.repo.library.listByIds(pid, Kind.LIVE, listOf(sid)).firstOrNull() } catch (_: Exception) { null } ?: return
        if (prevStream == null) { prevStream = st; prevPid = pid }
    }

    /** Nombre del canal anterior (para el banner y el menú). */
    internal val lastChannelName: String? get() = prevStream?.takeIf { it.streamId != current?.stream?.streamId }?.name

    /** el canal ya se vio bien una vez (desde que se abrió) */
    private var playedOk = false
    /** el formato (TS/HLS) se cambió solo por cortes después de haberse visto bien: no se recuerda */
    private var formatByGlitch = false

    /** hubo una pausa por carga en vivo: al volver a reproducir se renueva el audio */
    private var resyncAudio = false
    private var lastAudioResync = 0L

    /**
     * Renueva la salida de audio sin tocar el video: una sesión de audio nueva obliga a ExoPlayer a crear
     * otro AudioTrack (como al cambiar de canal) y el audio vuelve a calzar con la imagen. Se oye un corte
     * mínimo de sonido. Medido en la TCL (Amlogic, 1.21), el audio quedaba corrido hasta cambiar de canal:
     * - tras una pausa por carga: al reanudar la TV entrega mal el reloj del audio ("retrograde timestamp",
     *   ~110 ms) y el audio quedaba ADELANTADO;
     * (El desfase tras una reconexión silenciosa se arregla en el empalme mismo: ver TsSplice.)
     */
    private fun resyncAudioAt(delayMs: Long, why: String) {
        val item = current
        lifecycleScope.launch {
            delay(delayMs.coerceIn(300, 30_000))
            val p = player ?: return@launch
            val now = android.os.SystemClock.elapsedRealtime()
            if (current !== item || item?.isLive != true || castTarget != null) return@launch
            if (p.playbackState != Player.STATE_READY || !p.playWhenReady) return@launch
            if (now - lastAudioResync < 5_000) return@launch
            lastAudioResync = now
            val am = getSystemService(android.content.Context.AUDIO_SERVICE) as android.media.AudioManager
            runCatching { p.setAudioSessionId(am.generateAudioSessionId()) }
            android.util.Log.i("FluxBuf", "audio renovado ($why)")
        }
    }

    private fun resyncAudioSoon() = resyncAudioAt(600, "tras la pausa por carga")

    private var seenAudioJumps = 0

    /**
     * Reconexión silenciosa en que el servidor no repitió el trozo de audio que faltaba (saltó hacia
     * adelante): queda un hueco de audio que ExoPlayer no corrige si es chico, y el audio se corría
     * respecto de la imagen hasta cambiar de canal (TCL, Dep. Santa Cruz 15/11). Se renueva el audio.
     */
    private var seenBigJumps = 0

    private fun checkSpliceAudio() {
        val big = dataSource?.bigJumps ?: return
        if (big != seenBigJumps) {
            val jumped = big > seenBigJumps
            seenBigJumps = big
            if (jumped) {
                // el servidor se saltó varios segundos: recargar limpio ahora, con lo que haya llegado
                reconnects++
                status = "El canal se saltó un tramo: reconectando…"
                reload()
                lifecycleScope.launch { delay(3000); if (status == "El canal se saltó un tramo: reconectando…") status = null }
                return
            }
        }
        val n = dataSource?.audioJumps ?: return
        if (n == seenAudioJumps) return
        val jumped = n > seenAudioJumps          // menor: se recreó el reproductor (contador nuevo)
        seenAudioJumps = n
        if (jumped) resyncAudioAt(1_500, "empalme con salto")
    }

    private val listener = object : Player.Listener {
        override fun onPositionDiscontinuity(old: Player.PositionInfo, new: Player.PositionInfo, reason: Int) {
            if (reason != Player.DISCONTINUITY_REASON_SEEK || current?.isLive != false || current?.stream != null) return
            val t = android.os.SystemClock.elapsedRealtime()
            if (t - autoSeekAt > 1_000 && old.mediaItemIndex == new.mediaItemIndex) introWatch.seek(old.positionMs, new.positionMs, t)
        }
        override fun onPlaybackStateChanged(state: Int) {
            when (state) {
                Player.STATE_BUFFERING -> {
                    // se cortó después de estar reproduciendo: contarlo
                    // la renovación del audio misma deja al reproductor "cargando" un instante: eso no es un
                    // corte. Antes se contaba como tal y volvía a renovar el audio, en bucle cada ~7 s, y el
                    // canal se pegaba con 9 s de reserva (TCL, Dep. Santa Cruz 15/11 18:27)
                    val selfInflicted = android.os.SystemClock.elapsedRealtime() - lastAudioResync < 4_000
                    if (wasReady && current?.isLive == true && castTarget == null && !selfInflicted) { wasReady = false; resyncAudio = true; onRebuffer() }
                }
                Player.STATE_READY -> {
                    wasReady = true
                    if (!playedOk) noteHealth(true)
                    playedOk = true
                    // mientras cargaba no se dibujan cuadros: sin esto, al volver a reproducir el detector de
                    // imagen congelada veía "6 s sin cuadros" y recargaba el canal justo cuando ya se había
                    // recuperado (TCL 14/11 09:27:58: reserva 10,3 s y un corte de 4 s innecesario)
                    lastFrameAt = android.os.SystemClock.elapsedRealtime()
                    if (resyncAudio) { resyncAudio = false; resyncAudioSoon() }
                    stallSeconds = 0
                    status = null
                    inErrorState = false
                    // la conexión se recuperó: reinicia el contador después de un rato estable
                    lifecycleScope.launch {
                        delay(15_000)
                        if (player?.playbackState == Player.STATE_READY) {
                            attempts = 0
                            // anduvo estable: recordar el formato que funcionó para este canal
                            // solo si el canal no partía con el formato de Ajustes. Si ya se había visto bien y el
                            // cambio vino de un tropiezo pasajero (un salto del servidor), no: Dep. Santa Cruz quedó
                            // guardado en HLS, que en ese servidor se corta mucho más que TS (TCL 15/11)
                            if (!formatByGlitch) current?.takeIf { it.isLive && it.stream?.url == null }?.stream?.let { s ->
                                memory.rememberFormat(playlist.id, s.streamId, liveFormat, app.prefs.current.liveFormat)
                            }
                            // funcionó bien: ya no cuenta como canal caído
                            current?.stream?.let { s -> if (s.streamId in failedIds) { failedIds -= s.streamId; app.userStore.clearFailure(playlist.id, s.streamId) } }
                        }
                    }
                    updateTechInfo()
                }
                Player.STATE_ENDED -> {
                    val item = current ?: return
                    if (item.isLive) scheduleReconnect("La transmisión se cortó")
                    else {
                        rememberNextEpisode()
                        // terminado: queda guardado como visto (marca "Visto" en la lista de episodios)
                        item.progressKey?.let { k ->
                            val d = player?.duration?.takeIf { it != C.TIME_UNSET && it > 0 } ?: 1L
                            lifecycleScope.launch { app.repo.progress.save(WatchProgress(playlist.id, k, item.title, d, d, System.currentTimeMillis())) }
                        }
                        if (index < items.size - 1 && item.stream == null && !nextEpCancelled) play(index + 1) // siguiente episodio
                        // película o último episodio terminado: vuelve a su ficha
                        else if (PlayerLook.reachedEnd(player?.currentPosition ?: 0L, player?.duration?.takeIf { it != C.TIME_UNSET } ?: -1L)) finish()
                    }
                }
                else -> Unit
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            val item = current ?: return
            // repetición: si el primer formato de URL falla, probar el otro
            if (item.altUrl != null && !useAlt) {
                useAlt = true
                scheduleReconnect("probando otro formato de repetición", fast = true)
                return
            }
            when {
                // Nos quedamos atrás de la ventana en vivo: volver al borde sin recrear nada
                error.errorCode == PlaybackException.ERROR_CODE_BEHIND_LIVE_WINDOW -> {
                    player?.seekToDefaultPosition(); player?.prepare()
                }
                // Contenedor no reconocido: probar como HLS y luego como TS
                error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_UNSUPPORTED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_CONTAINER_MALFORMED ||
                    error.errorCode == PlaybackException.ERROR_CODE_PARSING_MANIFEST_MALFORMED -> {
                    // película/episodio: si el servidor manda una página web en vez del video, el proveedor
                    // no lo tiene; se avisa al tiro en vez de quedar ~1 min "Probando otro formato…"
                    if (!item.isLive && !notVideoChecked) {
                        notVideoChecked = true
                        val url = urlFor(item)
                        val ua = app.repo.userAgentFor(playlist, item.stream)
                        lifecycleScope.launch {
                            if (com.danilo.fluxiptv.data.VideoProbe.isNotVideo(url, ua) && current === item) {
                                fail("Este video no está disponible en el proveedor (su servidor responde una página en vez del video). Prueba otro episodio o más tarde.")
                            } else onPlayerError(error)
                        }
                        return
                    }
                    hint = when (hint) {
                        StreamHint.AUTO -> StreamHint.HLS
                        StreamHint.HLS -> StreamHint.PROGRESSIVE
                        StreamHint.PROGRESSIVE -> StreamHint.AUTO
                    }
                    scheduleReconnect("Probando otro formato…", fast = true)
                }
                // la película cambió de número en el servidor (lista actualizada): abrir la misma por nombre
                error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && MovedVod.gone(httpCode(error)) &&
                    !item.isLive && item.stream != null && !movedChecked -> {
                    movedChecked = true
                    openMoved(item, item.stream)
                }
                // en vivo: el servidor dice que el canal no existe -> otro formato una vez, luego otra versión
                error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && MovedVod.gone(httpCode(error)) && item.isLive -> {
                    liveGone++
                    val xtream = item.stream?.url == null && srcPlaylist(item).type == PlaylistType.XTREAM && app.prefs.current.autoFallbackFormat
                    android.util.Log.i("FluxBuf", "el servidor dice que el canal no existe (${httpCode(error)}), vez $liveGone")
                    lifecycleScope.launch {
                        val hasOther = nextVariant() != null || otherListTarget() != null
                        when (LiveGone.next(liveGone, xtream, hasOther)) {
                            LiveGone.Action.OTHER_FORMAT -> {
                                liveFormat = if (liveFormat == LiveFormat.TS) LiveFormat.HLS else LiveFormat.TS
                                hint = StreamHint.AUTO
                                scheduleReconnect("el servidor no tiene el canal, probando otro formato", fast = true)
                            }
                            LiveGone.Action.OTHER_VERSION -> if (!switchVariant("el servidor no tiene este canal") &&
                                !switchOtherList("el servidor no tiene este canal")) scheduleReconnect("el servidor no tiene este canal")
                            LiveGone.Action.RETRY -> scheduleReconnect("el servidor no tiene este canal")
                        }
                    }
                }
                // recién se cambió de versión y el servidor no deja otra conexión: volver a la que andaba
                item.isLive && Patience4k.connectionBusy(error) && variantFrom != null -> {
                    val back = variantFrom?.name
                    android.util.Log.i("FluxBuf", "el servidor no deja otra conexión (407): vuelvo a $back")
                    lightAt = 0L
                    ask4kSnoozeUntil = android.os.SystemClock.elapsedRealtime() + Patience4k.SNOOZE_MS
                    backToOriginal()
                    status = "Tu cuenta permite una conexión a la vez: seguí en $back"
                    lifecycleScope.launch { delay(5000); if (status?.startsWith("Tu cuenta permite") == true) status = null }
                }
                // en vivo: el servidor rechaza la conexión (403). Antes se esperaba al 3er intento (~25 s en
                // negro) para cambiar; ahora se cambia al tiro a otra versión (suele ir por otro servidor)
                item.isLive && error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && httpCode(error) == 403 -> {
                    refused403++
                    android.util.Log.i("FluxBuf", "el servidor rechaza la conexión (403, ${com.danilo.fluxiptv.data.Net.refusedHost()}), vez $refused403")
                    lifecycleScope.launch {
                        val why = "el servidor rechaza la conexión"
                        if ((refused403 == 1 || refused403 % 5 == 0) && (switchVariant(why) || switchOtherList(why))) return@launch
                        scheduleReconnect("$why (403)")
                    }
                }
                error.errorCode == PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS && is4xx(error) && !item.isLive -> {
                    fail(if (MovedVod.gone(httpCode(error))) "Esta película ya no está en la lista (el servidor dice que no existe). Búscala de nuevo en Películas."
                        else "El servidor rechazó el contenido (${httpCode(error)}).")
                }
                else -> scheduleReconnect(describe(error))
            }
        }
    }

    /**
     * Reconexión con espera creciente (0.5s, 1s, 2s, 4s… máx 8s). En canales Xtream alterna
     * TS <-> HLS cada 3 intentos fallidos, que es lo que más arregla cortes por servidor.
     */
    /**
     * Colchón que crece solo en canales TS en vivo: el video llega a velocidad real, así que el
     * margen con que partió el canal nunca aumenta. Mientras haya menos que el colchón buscado se
     * reproduce un 4 % más lento (no se nota; el tono de voz se mantiene) y luego vuelve a 1x.
     * Los canales HLS no lo necesitan: ya mantienen su propia distancia al vivo.
     */
    /**
     * Canal en vivo HLS (o DASH), no TS. Antes se reconocía por el atraso que informa el reproductor,
     * pero muchas listas IPTV no traen la hora (EXT-X-PROGRAM-DATE-TIME) y ahí el atraso no se
     * conoce: el canal HLS se trataba como TS (velocidad 0.96 que subía y bajaba cada pocos
     * segundos, reiniciando el audio, y "volver al vivo" reconectando en vez de saltar).
     */
    private fun isLiveHls(p: ExoPlayer) =
        ts == null && p.isCurrentMediaItemLive && p.isCurrentMediaItemDynamic && dataSource?.liveTsUrl == null

    private fun keepLiveCushion(p: ExoPlayer) {
        // en vivo siempre a velocidad normal. Antes se iba al 0,96/0,98 para juntar reserva, pero con
        // servidores que mandan a ráfagas la reserva no crecía (se pierde en cada silencio) y quedaba lento
        // todo el rato: en la TV TCL se veía en cámara lenta y el audio se atrasaba. Los silencios los
        // cubre la reconexión preventiva (guardLiveTs).
        if (p.playbackParameters.speed != 1f && current?.isLive == true) p.setPlaybackSpeed(1f)
    }

    /**
     * Reconexión preventiva en canales TS en vivo, ANTES de que se acabe el colchón:
     * - el servidor dejó de mandar datos hace 3 s y queda poco colchón (la conexión sola espera 8 s, y el
     *   vigilante de abajo recién recarga todo, botando el buffer, a los 8 s de "cargando");
     * - llegan datos, pero más lento que el video: el colchón cae 3 s en 8 s (se vaciaría igual).
     * Solo se corta la conexión y se reabre por debajo; lo ya cargado se sigue viendo.
     * Espera entre intentos: si reconectar no sirve, no se insiste (ahí actúan buffer/calidad).
     */
    private fun guardLiveTs(p: ExoPlayer) {
        val ds = dataSource
        if (ds == null || ts != null || !p.playWhenReady || !ds.liveConnected) { aheadHistory.clear(); return }
        val now = android.os.SystemClock.elapsedRealtime()
        val ahead = p.totalBufferedDuration
        aheadHistory.addLast(ahead)
        while (aheadHistory.size > 8) aheadHistory.removeFirst()
        val cushion = PlayerFactory.liveCushionMs(playerProfile ?: wantedProfile())
        // muchos servidores mandan el TS a ráfagas (un trozo de varios segundos y luego silencio):
        // con colchón de sobra eso es normal, y reconectar ahí solo provocaba saltos. Si el silencio
        // se alarga igual, se reconecta según LiveWait.
        // con poca reserva se reconecta antes: ESPN AR calla 4-5 s al rato de abrir, con 3 s guardados se
        // cortaba antes de los 3 s de silencio; y al reconectar el servidor manda una ráfaga (medido: 7-11 Mbps)
        // Medido en la Mi Box y la TCL (ESPN CL, 1.18): el servidor calla ~5 s y después manda una ráfaga con lo
        // atrasado. Reconectar antes perdía eso (empalme "0 KB repetidos": la conexión nueva parte en el vivo) y
        // cada vez la reserva bajaba lo que duró el silencio: 8 reconexiones la llevaron de 9 s a 1 s y el canal
        // se cortó ~10 s. Sin reconectar, la ráfaga la rellena (TCL: 4 min sin cortes, ~13 s). Por eso solo se
        // reconecta si el silencio se alarga con poca reserva (LiveWait) o si llegan datos pero más lento
        // que el video (no durante un silencio).
        val silence = now - ds.lastDataAt
        // 22/11 (ESPN 7 CL): callaba 6-10 s y aun así sobraba reserva; esperar como VLC (ver LiveWait)
        val mute = p.isLoading && LiveWait.reconnect(silence, ahead)
        val draining = p.isPlaying && silence < 1_500 && aheadHistory.size == 8 && aheadHistory.first() - ahead >= 3_000 && ahead < cushion
        val wait = if (mute) 10_000L else 45_000L
        if ((mute || draining) && now - lastKick > wait && ds.kick()) {
            lastKick = now
            aheadHistory.clear()
            reserveIncident(now)
        }
    }

    // ---- reserva que aprende (LearnReserve)
    private val incidents = ArrayDeque<Long>()
    private var lastIncidentAt = 0L
    private var watchingSince = 0L
    private var inSilence = false
    private var inLow = false
    private var seenSilentReconnects = -1             // reconexiones propias de la conexión (LiveSource) ya contadas
    private var reserveDecided = false                // ya se anotó (o se olvidó) algo en esta vista del canal
    /** Reserva ampliada guardada para el canal que se ve (para la fila de Opciones) */
    internal var reserveLearned by mutableStateOf(false)
        private set

    private fun resetReserveWatch() {
        incidents.clear(); lastIncidentAt = 0L; inSilence = false; inLow = false; reserveDecided = false; seenSilentReconnects = -1
        watchingSince = android.os.SystemClock.elapsedRealtime()
        reserveLearned = current?.stream?.takeIf { current?.isLive == true }?.let { memory.get(playlist.id, it.streamId)?.buffer } != null
    }

    /** Silencio largo del servidor o reserva baja: avisos de que el canal va justo */
    private fun watchReserve(p: ExoPlayer) {
        if (ts != null || castTarget != null || !p.playWhenReady) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - playStartedAt < STARTUP_GRACE_MS) return
        val ds = dataSource
        val silent = ds != null && ds.liveConnected && LearnReserve.isSilence(now - ds.lastDataAt)
        if (silent && !inSilence) reserveIncident(now)
        inSilence = silent
        // la conexión se reabrió sola por debajo (el servidor la cortó o calló): también es un aviso
        val sr = ds?.silentReconnects ?: 0
        if (seenSilentReconnects in 0 until sr) reserveIncident(now)
        seenSilentReconnects = sr
        val ahead = p.totalBufferedDuration
        val low = p.isPlaying && LearnReserve.isLow(ahead)
        if (low && !inLow) reserveIncident(now)
        if (low) inLow = true else if (ahead >= 2 * LearnReserve.LOW_AHEAD_MS) inLow = false
        // anduvo bien 30 min seguidos: la próxima vez parte con la reserva normal
        if (!reserveDecided && reserveLearned && LearnReserve.forget(lastIncidentAt, watchingSince, now)) {
            reserveDecided = true
            current?.stream?.let { memory.forgetBuffer(playlist.id, it.streamId); android.util.Log.i("FluxBuf", "reserva olvidada para ${it.name}") }
            reserveLearned = false
        }
    }

    private fun reserveIncident(now: Long) {
        val s = current?.stream ?: return
        if (current?.isLive != true || ts != null || castTarget != null) return
        if (!LearnReserve.newIncident(lastIncidentAt, now)) return
        lastIncidentAt = now
        incidents.addLast(now)
        while (incidents.size > 10) incidents.removeFirst()
        android.util.Log.i("FluxBuf", "aviso de reserva: ${incidents.count { now - it <= 10 * 60_000L }} en 10 min")
        if (reserveDecided || !LearnReserve.learn(incidents, now)) return
        reserveDecided = true
        val saved = memory.get(playlist.id, s.streamId)?.buffer
        val next = LearnReserve.next(saved ?: wantedProfile()) ?: return
        memory.rememberBuffer(playlist.id, s.streamId, next)
        android.util.Log.i("FluxBuf", "reserva aprendida para ${s.name}: $next")
        reserveLearned = true
        status = "Este canal va justo: en el próximo tirón juntará más reserva"
        lifecycleScope.launch { delay(5000); if (status?.startsWith("Este canal va justo") == true) status = null }
    }

    /** Opciones → «Volver a normal»: desde la próxima vez el canal parte con la reserva de Ajustes */
    internal fun forgetReserve() {
        current?.stream?.let { memory.forgetBuffer(playlist.id, it.streamId) }
        reserveLearned = false
        reserveDecided = true
    }

    // ---- 4K con conexión justa
    private val ahead30 = ArrayDeque<Long>()          // reserva (ms) de cada uno de los últimos 30 s
    private var lightAt = 0L                          // cuándo se bajó de 4K por falta de velocidad (0 = no)
    private val back4k = HashMap<String, Int>()       // veces que ya se volvió al 4K de cada canal

    /**
     * 4K que no alcanza: si en 30 s la reserva no para de bajar y queda poca, se pregunta si pasar a la
     * versión FHD (Patience4k). Si en FHD todo anda bien 5 min, se prueba el 4K de nuevo; si vuelve a
     * fallar, la próxima prueba espera el doble (10, 20, 40, 80 min).
     */
    private fun check4k(p: ExoPlayer) {
        val item = current ?: return
        if (ts != null || castTarget != null) { ahead30.clear(); return }
        val now = android.os.SystemClock.elapsedRealtime()
        val ahead = p.totalBufferedDuration
        ahead30.addLast(ahead)
        while (ahead30.size > 30) ahead30.removeFirst()
        val name = item.stream?.name ?: return
        if (Variants.rank(name) == 4 && Patience4k.really4k(p.videoFormat?.height ?: 0) &&
            p.isPlaying && now - playStartedAt > 25_000 && ahead30.size == 30 &&
            ahead < 5_000 && ahead30.first() - ahead >= 6_000 && ahead30.zipWithNext().count { (x, y) -> y <= x } >= 20
        ) {
            ahead30.clear()
            lifecycleScope.launch { if (!ask4kFirst("conexión lenta para 4K") && switchVariant("conexión lenta para 4K")) lightAt = now }
            return
        }
        if (ask4k != null && Patience4k.recovered(p.isPlaying, ahead)) dismissAsk4k()
        val from = variantFrom
        val returns = from?.let { back4k[it.streamId] } ?: 0
        if (lightAt > 0 && from != null && Variants.rank(from.name) == 4 &&
            Patience4k.shouldRetry(now, lightAt, lastStallAt, returns, ahead)
        ) {
            back4k[from.streamId] = returns + 1
            lightAt = 0L
            backToOriginal()
            status = "La conexión mejoró: volviendo a 4K"
            lifecycleScope.launch { delay(4000); if (status?.startsWith("La conexión mejoró") == true) status = null }
        }
    }

    private fun scheduleReconnect(reason: String, fast: Boolean = false) {
        if (castTarget != null || !inForeground) return
        val item = current ?: return
        inErrorState = true
        attempts++
        reconnects++
        if (item.isLive && attempts == 3) noteHealth(false)
        val looking = !item.isLive && VodBackup.shouldLook(attempts, playedOk, reason.startsWith("probando", ignoreCase = true)) && lookInOtherLists()
        if (attempts > MAX_ATTEMPTS) {
            if (!item.isLive) { fail("No se pudo reproducir: $reason"); return }
            // en vivo no se rinde: el servidor suele volver en un rato (Mi Box, 10/12: volvió al minuto) y
            // la pantalla negra sin aviso hacía apretar Atrás. Se sigue probando con calma y se dice qué pasa
            if (attempts == MAX_ATTEMPTS + 1) item.stream?.let { s -> failedIds += s.streamId; app.userStore.markFailure(playlist.id, s.streamId) }
            status = "El canal no responde ($reason). Sigo intentando cada ${Recovery.SLOW_RETRY_MS / 1000} s"
            reconnectJob?.cancel()
            reconnectJob = lifecycleScope.launch {
                // de vez en cuando, otra versión o la otra lista (ya puede andar)
                if (attempts % 8 == 0 && (switchVariant("no responde") || switchOtherList("no responde"))) return@launch
                delay(Recovery.SLOW_RETRY_MS); reload()
            }
            return
        }

        val isXtreamLive = item.isLive && item.stream?.url == null && srcPlaylist(item).type == PlaylistType.XTREAM
        if (isXtreamLive && app.prefs.current.autoFallbackFormat && attempts % 3 == 0) {
            liveFormat = if (liveFormat == LiveFormat.TS) LiveFormat.HLS else LiveFormat.TS
            if (playedOk) formatByGlitch = true
            hint = StreamHint.AUTO
        }
        val wait = if (fast) 200L else minOf(500L shl (attempts - 1).coerceAtMost(4), 8_000L)
        status = "Reconectando ($attempts)… $reason" + if (looking) " · buscando en otra lista" else ""
        reconnectJob?.cancel()
        reconnectJob = lifecycleScope.launch {
            // tras varios intentos (ya probados TS y HLS): pasar a otra calidad del mismo canal
            // al 3er intento (~25 s sin datos) ya se pasa a otra versión del mismo canal (OPC 1, HD…), si
            // la hay: antes era al 6º (~50 s), y un canal caído (Canal 13 OPC 2) dejaba casi 1 min en negro
            // en 4K se pregunta primero, y mientras tanto se sigue reconectando
            if (item.isLive && Patience4k.askAt(attempts) && ask4kFirst("no responde")) Unit
            else if (item.isLive && (attempts == 3 || attempts == 6) && (switchVariant("no responde") || switchOtherList("no responde"))) return@launch
            delay(wait)
            reload()
        }
    }

    /**
     * El canal se cortó estando en reproducción. 3 cortes en 4 minutos:
     * primero se agranda el buffer; si ya está al máximo, se pasa a otra calidad del canal.
     * Los cortes de los primeros 15 s no cuentan: es el servidor "arrancando" el canal (pasa con
     * cualquier buffer), y agrandarlo ahí recreaba el reproductor dejando la pantalla en negro.
     */
    private fun onRebuffer() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - playStartedAt < STARTUP_GRACE_MS) return
        lastStallAt = now
        reserveIncident(now)
        if (applyLearnedReserve()) { stallTimes.clear(); return }
        stallTimes.addLast(now)
        while (stallTimes.isNotEmpty() && stallTimes.first() < now - 4 * 60_000L) stallTimes.removeFirst()
        // en 4K, dos cortes bastan: lo que falta es velocidad, y más buffer no la da
        if (stallTimes.size >= 2 && current?.stream?.name?.let { Variants.rank(it) } == 4 &&
            Patience4k.really4k(player?.videoFormat?.height ?: 0)) {
            stallTimes.clear()
            lifecycleScope.launch {
                if (!ask4kFirst("cortes en 4K")) { if (switchVariant("cortes en 4K")) lightAt = now else escalateBuffer() }
            }
            return
        }
        if (stallTimes.size < 3) return
        stallTimes.clear()
        if (!escalateBuffer()) lifecycleScope.launch { switchVariant("cortes repetidos") }
    }

    /** Si ya se aprendió que este canal necesita más reserva, se usa en este corte (no la próxima vez) */
    private fun applyLearnedReserve(): Boolean {
        val s = current?.stream?.takeIf { current?.isLive == true } ?: return false
        if (ts != null || castTarget != null) return false
        val next = LearnReserve.applyNow(memory.get(playlist.id, s.streamId)?.buffer, playerProfile) ?: return false
        android.util.Log.i("FluxBuf", "reserva aprendida aplicada en el corte: ${playerProfile} -> $next")
        bufferOverride = next
        recreatePlayer(app.repo.userAgentFor(playlist, s))
        reload()
        status = "Este canal va justo: juntando más reserva"
        lifecycleScope.launch { delay(4000); if (status?.startsWith("Este canal va justo") == true) status = null }
        return true
    }

    private fun escalateBuffer(): Boolean {
        val cur = bufferOverride ?: app.prefs.current.bufferProfile
        val next = when (cur) {
            com.danilo.fluxiptv.data.BufferProfile.LOW -> com.danilo.fluxiptv.data.BufferProfile.NORMAL
            com.danilo.fluxiptv.data.BufferProfile.NORMAL -> com.danilo.fluxiptv.data.BufferProfile.HIGH
            com.danilo.fluxiptv.data.BufferProfile.HIGH -> com.danilo.fluxiptv.data.BufferProfile.MAX
            else -> null
        } ?: return false
        bufferOverride = next
        // se recuerda para este canal: la próxima vez parte directo con este buffer
        current?.stream?.let { memory.rememberBuffer(playlist.id, it.streamId, next) }
        // se aplica ahora, justo cuando el canal está cortado y sin colchón (se pierde casi nada)
        recreatePlayer(app.repo.userAgentFor(playlist, current?.stream))
        reload()
        status = "Muchos cortes: aumentando el buffer (${next})"
        lifecycleScope.launch { delay(3000); if (status?.startsWith("Muchos cortes") == true) status = null }
        return true
    }

    /** Cambia a otra versión (otra calidad) del mismo canal. Devuelve false si no hay. */
    /** Canal original cuando la app cambió sola a otra versión (otra calidad) por cortes. */
    internal var variantFrom by mutableStateOf<Stream?>(null)
        private set

    /** Vuelve a la versión del canal que estabas viendo antes del cambio automático. */
    internal fun backToOriginal() {
        val o = variantFrom ?: return
        // si el original ya está en la lista, se salta a su fila (reemplazar dejaba el canal repetido)
        val at = items.indexOfFirst { it.stream?.streamId == o.streamId }
        if (at >= 0) play(at)   // play() limpia variantFrom
        else {
            val newItems = items.toMutableList()
            newItems[index] = toItem(o)
            items = newItems
            play(index)
        }
        showBannerFor(4500)
    }

    /** La otra versión del canal a la que se cambiaría (null si no hay o el respaldo está apagado) */
    private suspend fun nextVariant(): Stream? {
        if (!app.prefs.current.autoBackup) return null
        val item = current ?: return null
        val s = item.stream ?: return null
        if (!item.isLive) return null
        val all = allLive ?: app.repo.library.listAllOfKind(playlist.id, Kind.LIVE).also { allLive = it }
        val base = Variants.base(s.name)
        if (base.length < 3) return null
        return all.asSequence()
            .filter { it.streamId != s.streamId && it.streamId !in triedVariants && Variants.base(it.name) == base }
            .sortedBy { Variants.preference(s.name, it.name) }
            .firstOrNull()
    }

    /** El mismo canal en otra lista (si en esta se cayó en todas sus versiones); null si no hay */
    private suspend fun otherListTarget(): Stream? {
        if (!app.prefs.current.autoBackup) return null
        val item = current ?: return null
        val s = item.stream ?: return null
        if (!item.isLive || playlist.type == PlaylistType.MASTER) return null
        // si un servidor acaba de rechazar la conexión, las listas que redirigen a él no sirven (mismo proveedor)
        val refusing = com.danilo.fluxiptv.data.Net.refusedHost()
        val redirects = com.danilo.fluxiptv.data.Net.recentRedirects()
        val lists = app.repo.playlists.first().filter { it.id != playlist.id && it.type != PlaylistType.MASTER && !CrossList.wasTried(s.name, it.id) }
            .filter { p ->
                val host = runCatching { java.net.URI(p.url.trim()).host }.getOrNull() ?: return@filter true
                val same = Recovery.sameServer(refusing, host, redirects)
                if (same) android.util.Log.i("FluxBuf", "no se cambia a ${p.name}: usa el mismo servidor que rechaza ($refusing)")
                !same
            }
        for (p in lists) {
            val all = try { app.repo.library.listAllOfKind(p.id, Kind.LIVE) } catch (_: Exception) { continue }
            CrossList.pick(s.name, all).firstOrNull()?.let { return it }
        }
        return null
    }

    /**
     * Tras un cambio automático a una versión peor (la 2MB, u otra lista): cada minuto se prueba, sin cortar
     * la imagen, si la de antes volvió; si responde con video, se vuelve a ella. Antes se quedaba en la
     * liviana hasta cambiar de canal (Mi Box, 10/12). El 4K tiene su propia lógica (Patience4k).
     */
    private fun maybeProbeBetter() {
        val item = current?.takeIf { it.isLive } ?: return
        val cur = item.stream ?: return
        if (probing || player?.isPlaying != true || castTarget != null || ts != null) return
        val now = android.os.SystemClock.elapsedRealtime()
        if (now - playStartedAt < Recovery.PROBE_EVERY_MS || now < probeAt) return
        val fromList = backupOf?.takeIf { it.forStream == cur.streamId }
        val sameList = variantFrom?.takeIf { fromList == null && Variants.rank(it.name) != 4 }
        if (fromList == null && sameList == null) return
        probeAt = now + Recovery.PROBE_EVERY_MS
        probing = true
        lifecycleScope.launch {
            try {
                val pl = if (fromList != null) app.db.playlists().get(fromList.playlistId) ?: return@launch else playlist
                val orig = sameList ?: app.repo.library.listAllOfKind(pl.id, Kind.LIVE).firstOrNull { it.streamId == fromList!!.streamId } ?: return@launch
                val sameAccount = pl.id == playlist.id
                val max = if (!sameAccount) 0 else maxConnCache ?: (runCatching { app.repo.accountInfo(pl)?.maxConnections }.getOrNull() ?: 0).also { maxConnCache = it }
                // otra lista: se vuelve aunque sea la misma calidad (es la lista que elegiste); misma lista: solo a una mejor
                val better = if (sameAccount) Recovery.shouldProbe(Variants.rank(cur.name), Variants.rank(orig.name), true, max) else true
                if (!better) return@launch
                val ok = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { runCatching { probe(app.repo.realUrl(app.repo.playUrl(pl, orig, liveFormat)), app.repo.userAgentFor(pl, orig)) }.getOrDefault(false) }
                android.util.Log.i("FluxBuf", "prueba de ${orig.name} (${pl.name.trim()}): ${if (ok) "responde, se vuelve" else "todavía no"}")
                if (!ok || current?.stream?.streamId != cur.streamId) return@launch
                status = "Volvió la señal de ${orig.name}: cambiando"
                if (sameAccount) backToOriginal()
                else { backupOf = null; startActivity(intentFor(this@PlayerActivity, pl.id, Kind.LIVE, orig.categoryId, orig.streamId)) }
                delay(4000); if (status?.startsWith("Volvió la señal") == true) status = null
            } finally { probing = false }
        }
    }

    /** Pide el canal y lee el comienzo (máx. 6 s): ¿llega video? Se cierra enseguida (no queda ocupando la conexión) */
    private fun probe(url: String, ua: String): Boolean = try {
        val req = okhttp3.Request.Builder().url(url).header("User-Agent", ua).build()
        com.danilo.fluxiptv.data.Net.live.newBuilder().callTimeout(6, java.util.concurrent.TimeUnit.SECONDS).build()
            .newCall(req).execute().use { r ->
                val body = r.body ?: return@use false
                val buf = java.io.ByteArrayOutputStream()
                val chunk = ByteArray(16 * 1024)
                val src = body.byteStream()
                if (r.code == 200 && !(r.header("Content-Type") ?: "").lowercase().startsWith("text/")) {
                    while (buf.size() < 64 * 1024) { val n = src.read(chunk); if (n < 0) break; buf.write(chunk, 0, n) }
                } else { val n = src.read(chunk); if (n > 0) buf.write(chunk, 0, n) }
                Recovery.probeOk(r.code, r.header("Content-Type"), buf.toByteArray())
            }
    } catch (_: Exception) { false }

    /** Abre el canal en otra lista (singleTop: el mismo reproductor la carga en onNewIntent) */
    private suspend fun switchOtherList(reason: String): Boolean {
        val s = current?.stream ?: return false
        val t = otherListTarget() ?: return false
        // la lista caída queda marcada: la otra no vuelve a ella por 10 min (sin ping-pong)
        CrossList.markTried(s.name, playlist.id)
        val to = app.repo.playlists.first().firstOrNull { it.id == t.playlistId }?.name?.trim() ?: "otra lista"
        android.util.Log.i("FluxBuf", "canal caído en ${playlist.name} ($reason): se abre ${t.name} de $to")
        android.widget.Toast.makeText(this, "${s.name} no responde en ${playlist.name.trim()}: abriendo ${t.name} de $to", android.widget.Toast.LENGTH_LONG).show()
        // el canal original (el de esta lista o, si ya era respaldo, el de la primera) para volver cuando ande
        val origin = backupOf?.takeIf { it.forStream == s.streamId }?.let { it.playlistId to it.streamId }
            ?: (playlist.id to (variantFrom ?: s).streamId)
        startActivity(intentFor(this, t.playlistId, Kind.LIVE, t.categoryId, t.streamId).apply {
            putExtra(EXTRA_BACKUP_PLAYLIST, origin.first); putExtra(EXTRA_BACKUP_STREAM, origin.second)
        })
        return true
    }

    // ---- paciencia con el 4K: preguntar antes de dejarlo
    data class Ask4k(val reason: String, val target: String, val left: Int)
    internal var ask4k by mutableStateOf<Ask4k?>(null)
        private set
    private var ask4kJob: Job? = null
    private var ask4kSnoozeUntil = 0L

    /**
     * En un canal 4K con otra versión: en vez de cambiar solo, muestra el aviso «El 4K no responde bien»
     * (cambia solo al terminar la cuenta atrás). Devuelve true si se encargó: está preguntando, o
     * pediste seguir esperando hace menos de 2 min. False = no es 4K o no hay otra versión.
     */
    private suspend fun ask4kFirst(reason: String): Boolean {
        val s = current?.stream ?: return false
        if (Variants.rank(s.name) != 4) return false
        if (!Patience4k.really4k(player?.videoFormat?.height ?: 0)) return false
        if (ask4k != null) return true
        if (android.os.SystemClock.elapsedRealtime() < ask4kSnoozeUntil) return true
        val next = nextVariant() ?: return false
        if (current?.stream?.streamId != s.streamId) return true   // cambió de canal mientras buscaba
        android.util.Log.i("FluxBuf", "aviso 4K: $reason")
        ask4kJob?.cancel()
        ask4kJob = lifecycleScope.launch {
            for (left in Patience4k.COUNTDOWN_S downTo 1) {
                ask4k = Ask4k(reason, Patience4k.label(next.name), left)
                delay(1000)
            }
            accept4k()
        }
        return true
    }

    /** «Cambiar a FHD» (o se acabó la cuenta atrás) */
    internal fun accept4k() {
        val a = ask4k ?: return
        android.util.Log.i("FluxBuf", "aviso 4K: cambiar (${a.left} s)")
        dismissAsk4k()
        lifecycleScope.launch { if (switchVariant(a.reason)) lightAt = android.os.SystemClock.elapsedRealtime() }
    }

    /** «Seguir esperando»: se queda en 4K y no pregunta por 2 min */
    internal fun wait4k() {
        android.util.Log.i("FluxBuf", "aviso 4K: seguir esperando")
        dismissAsk4k()
        ask4kSnoozeUntil = android.os.SystemClock.elapsedRealtime() + Patience4k.SNOOZE_MS
    }

    private fun dismissAsk4k() { ask4kJob?.cancel(); ask4kJob = null; ask4k = null }

    private suspend fun switchVariant(reason: String): Boolean {
        val s = current?.stream ?: return false
        val next = nextVariant() ?: return false
        triedVariants += next.streamId
        val original = variantFrom ?: s   // si ya venía cambiado, el original sigue siendo el primero
        // la otra versión ya está en la lista (lo normal en una categoría): se salta a su fila. Antes se
        // reemplazaba la fila actual y esa versión quedaba dos veces (ESPN 2 CL *HD repetido)
        val at = items.indexOfFirst { it.stream?.streamId == next.streamId }
        variantSwitch = true
        if (at >= 0) play(at)
        else {
            val newItems = items.toMutableList()
            newItems[index] = toItem(next)
            items = newItems
            play(index)
        }
        variantSwitch = false
        variantFrom = original
        showBannerFor(8000)
        status = "Canal con problemas ($reason): cambié a ${next.name}. Para volver: menú de opciones"
        delay(8000)
        if (status?.startsWith("Canal con problemas") == true) status = null
        return true
    }

    /** Recarga el canal actual conservando la posición en VOD. */
    internal fun reload() {
        // fuera de pantalla (Home, TV apagada): no reconectar, o el canal sonaría de fondo
        // ocupando la conexión y el decodificador; al volver, onStart() lo retoma
        if (castTarget != null || !inForeground) return
        val item = current ?: return
        val p = player ?: return
        // para el registro: por qué se recargó (el aviso en pantalla lo dice casi siempre)
        if (item.isLive) android.util.Log.i("FluxBuf", "recarga del canal · ${status ?: "sin aviso"} · estado ${p.playbackState} · reserva ${p.totalBufferedDuration} ms")
        if (item.isLive) {
            val t = ts
            if (t != null && t.running && !t.notTs) { playFromTs(t.offsetAt(tsPlayTime())); return }
            if (t != null) stopTimeshift()
            if (app.prefs.current.timeshift == "always" && startTimeshift(pauseNow = false)) return
        }
        val pos = if (!item.isLive) p.currentPosition else C.TIME_UNSET
        lastFrameAt = android.os.SystemClock.elapsedRealtime() + 6_000
        playStartedAt = android.os.SystemClock.elapsedRealtime()
        wasReady = false   // una reconexión propia no cuenta como corte
        p.setMediaItem(buildItem(item), pos)
        if (item.isLive) connectedAt = android.os.SystemClock.elapsedRealtime()
        p.prepare()
        p.playWhenReady = true
    }

    private fun fail(msg: String) {
        // película o episodio: antes de rendirse, el mismo en otra lista
        if (current?.isLive == false) {
            inErrorState = true
            if (lookInOtherLists(thenFail = msg)) { reconnectJob?.cancel(); status = "No carga aquí: buscando en tus otras listas…"; return }
        }
        failNow(msg)
    }

    private fun failNow(msg: String) {
        noteHealth(false)
        // se anota el canal que no funcionó (para ofrecer ocultarlo en Ajustes)
        current?.takeIf { it.isLive }?.stream?.let { s -> failedIds += s.streamId; app.userStore.markFailure(playlist.id, s.streamId) }
        reconnectJob?.cancel()
        status = null
        fatalError = msg
        inErrorState = true
    }

    internal fun retryNow() {
        attempts = 0; fatalError = null
        vodLooked = null; vodTried.clear()
        hint = StreamHint.AUTO
        reload()
    }

    /** Si queda pegado en "cargando" más de 15 s, recarga (pasa seguido con servidores IPTV). */
    private fun startWatchdog() {
        lifecycleScope.launch {
            while (isActive) {
                delay(1000)
                // detenido en el fondo (Home, otra pantalla encima): no vigilar ni reconectar nada
                if (!inForeground && castTarget == null) continue
                checkSleep()
                if (statsOn) updateStats()
                maybeProbeBetter()
                if (showBanner) updateSignal()
                // contar minutos vistos por canal (para "Tus más vistos")
                if (castTarget == null && current?.isLive == true && player?.isPlaying == true) {
                    watchSeconds++
                    if (watchSeconds >= 60) {
                        watchSeconds = 0
                        current?.stream?.let { app.userStore.addWatchMinute(playlist.id, it.streamId) }
                    }
                }
                val p = player ?: continue
                if (castTarget != null) continue
                ts?.let { t ->
                    if (t.notTs) {
                        stopTimeshift(); reload()
                        status = "Este canal no permite pausar (formato HLS)"
                        lifecycleScope.launch { delay(2500); if (status?.startsWith("Este canal no permite") == true) status = null }
                    } else if (t.status != null && status == null) status = t.status
                    else if (t.status == null && status?.startsWith("Reconectando la grabación") == true) status = null
                }
                if (p.playbackState == Player.STATE_BUFFERING && p.playWhenReady && fatalError == null) {
                    stallSeconds++
                    // ¿siguen llegando datos? Si el colchón crece, el canal se está recuperando solo:
                    // reconectar ahí botaba todo lo cargado y lo dejaba en un bucle de "cargando".
                    val buffered = p.bufferedPosition
                    if (lastBuffered >= 0 && buffered > lastBuffered + 150) noDataSeconds = 0 else noDataSeconds++
                    lastBuffered = buffered
                    val live = current?.isLive == true
                    val fromPortal = current?.let { com.danilo.fluxiptv.data.StalkerApi.parseLinkUrl(urlFor(it)) } != null
                    val noData = noDataSeconds >= (if (live) 8 else if (fromPortal) PORTAL_STALL_S else STALL_LIMIT_S)
                    val tooLong = stallSeconds >= (if (live) 30 else 60)   // llega algo, pero demasiado lento
                    if (noData || tooLong) {
                        stallSeconds = 0; noDataSeconds = 0; lastBuffered = -1
                        scheduleReconnect(if (noData) "Sin datos del servidor" else "El servidor envía muy lento", fast = true)
                    }
                } else { stallSeconds = 0; noDataSeconds = 0; lastBuffered = -1 }
                // imagen congelada: "reproduciendo" pero sin cuadros nuevos hace más de 5 s -> reconectar
                if (current?.isLive == true && p.playbackState == Player.STATE_READY && p.playWhenReady &&
                    p.videoFormat != null && fatalError == null && castTarget == null
                ) {
                    val nowE = android.os.SystemClock.elapsedRealtime()
                    if (nowE - lastFrameAt > 5_000 && nowE - lastFreezeFix > 10_000) {
                        lastFreezeFix = nowE
                        reconnects++
                        android.util.Log.i("FluxBuf", "imagen congelada: ${nowE - lastFrameAt} ms sin cuadros, reserva ${p.totalBufferedDuration} ms")
                        status = "Imagen congelada: reconectando…"
                        reload()
                        lifecycleScope.launch { delay(3000); if (status == "Imagen congelada: reconectando…") status = null }
                    }
                }
                checkJerky(p)
                checkDamaged(p)
                if (current?.isLive == false && p.isPlaying && System.currentTimeMillis() / 1000 % 10 == 0L) saveProgress()
                if (current?.isLive == true && liveRateHz > 0 && android.os.SystemClock.elapsedRealtime() - liveRateVotedAt > 5_000) voteLiveRate()
                if (current?.isLive == true) { checkLiveLag(p); keepLiveCushion(p); guardLiveTs(p); watchReserve(p); check4k(p); checkSpliceAudio(); logBuffer(p) } else {
                    updateEpisodeHelpers(p)
                    if (p.duration > 0) dataSource?.tuneVod(p.totalBufferedDuration, p.duration)
                }
            }
        }
    }

    /** Se llama cada segundo: si en vivo se dibujan menos de 3 cuadros/s durante 10 s, reconecta; si sigue igual, prueba otra versión del canal. */
    // ------------------------------------------------------------------ video dañado

    private var dropMark = 0
    private val dropWindow = ArrayDeque<Int>()
    private var damagedFixAt = 0L

    /**
     * Video que llega dañado: el decodificador descarta casi todos los cuadros (medido en HBO HD por
     * MPEG-TS: ~58 cuadros con error por segundo, se congelaba y reconectaba cada 15-20 s; por HLS el
     * mismo canal llegaba sano desde otra fuente). Más de 15 cuadros perdidos por segundo durante 10 s:
     * se pasa el canal a HLS (queda guardado); si ya era HLS, a otra versión del canal.
     */
    // canal pasado solo a HLS por imagen dañada: alto del video que tenía en TS (para comparar)
    private var hlsFromTsId: String? = null
    private var hlsFromTsHeight = 0
    // canales donde HLS llegó peor: no se vuelven a pasar solos a HLS (en esta sesión)
    private val hlsWorse = HashSet<String>()

    private fun checkDamaged(p: ExoPlayer) {
        val d = (droppedFrames - dropMark).coerceAtLeast(0)
        dropMark = droppedFrames
        val nowE = android.os.SystemClock.elapsedRealtime()
        // ¿el cambio automático a HLS bajó la calidad? (ESPN 2 CL *HD: TS 1280x720, HLS 640x360)
        val sid = current?.stream?.streamId
        val vf = p.videoFormat
        if (hlsFromTsId != null && (sid != hlsFromTsId || liveFormat != LiveFormat.HLS)) hlsFromTsId = null
        else if (hlsFromTsId != null && vf != null && p.isPlaying && nowE - playStartedAt > 12_000) {
            val before = hlsFromTsHeight
            hlsFromTsId = null
            if (vf.height in 1 until before * 8 / 10) {
                hlsWorse += sid!!
                toggleChannelFormat()
                val msg = "Por HLS este canal llega en ${vf.height}p (por TS, ${before}p): se queda en MPEG-TS"
                status = msg
                lifecycleScope.launch { delay(6000); if (status == msg) status = null }
                return
            }
        }
        val watching = current?.isLive == true && p.isPlaying && p.videoFormat != null && fatalError == null && castTarget == null &&
            nowE - playStartedAt > STARTUP_GRACE_MS
        if (!watching) { dropWindow.clear(); return }
        dropWindow.addLast(d)
        if (dropWindow.size > 10) dropWindow.removeFirst()
        if (dropWindow.size < 10 || dropWindow.sum() < 150 || nowE - damagedFixAt < 60_000) return
        android.util.Log.i("FluxBuf", "imagen dañada: ${dropWindow.sum()} cuadros perdidos en 10 s (${vf?.frameRate ?: 0f} cuadros/s, pantalla ${liveRateHz} Hz)")
        dropWindow.clear()
        damagedFixAt = nowE
        if (channelFormat != null && liveFormat == LiveFormat.TS && sid !in hlsWorse) {
            hlsFromTsId = sid
            hlsFromTsHeight = vf?.height ?: 0
            // se recuerda: la imagen dañada por TS es del proveedor y se repite al volver al canal (TNT Sports
            // Premium CL: por TS fallaba al principio de cada vez, por HLS anda bien; TCL 15/11)
            toggleChannelFormat()
            val msg = "Imagen dañada en MPEG-TS: este canal ahora usa HLS"
            status = msg
            lifecycleScope.launch { delay(5000); if (status == msg) status = null }
        } else lifecycleScope.launch {
            if (!switchVariant("imagen dañada")) {
                val msg = "Este canal llega con la imagen dañada desde el proveedor. Prueba otra versión"
                status = msg
                delay(6000); if (status == msg) status = null
            }
        }
    }

    private fun checkJerky(p: ExoPlayer) {
        val n = framesDrawn.getAndSet(0)
        val nowE = android.os.SystemClock.elapsedRealtime()
        val watching = current?.isLive == true && p.isPlaying && p.videoFormat != null && fatalError == null && castTarget == null &&
            nowE - playStartedAt > STARTUP_GRACE_MS && nowE - lastFrameAt < 5_000   // sin cuadros del todo: lo ve el detector de imagen congelada
        if (!watching) { fpsWindow.clear(); return }
        fpsWindow.addLast(n)
        if (fpsWindow.size > 10) fpsWindow.removeFirst()
        if (fpsWindow.size < 10 || fpsWindow.sum() >= 30 || nowE < lastJerkyFix + 20_000) return
        fpsWindow.clear()
        if (lastJerkyFix > 0 && nowE - lastJerkyFix < 180_000) {
            // reconectar no sirvió: viene así del proveedor
            lastJerkyFix = nowE + 10 * 60_000   // no insistir en los próximos minutos
            lifecycleScope.launch {
                if (!switchVariant("imagen a saltos")) {
                    status = "Este canal llega a saltos desde el proveedor. Prueba su versión FHD/HD"
                    delay(6000); if (status?.startsWith("Este canal llega a saltos") == true) status = null
                }
            }
        } else {
            lastJerkyFix = nowE
            reconnects++
            status = "Imagen a saltos: reconectando…"
            reload()
            lifecycleScope.launch { delay(3000); if (status == "Imagen a saltos: reconectando…") status = null }
        }
    }

    // envío a la TV (DLNA): ver PlayerCast.kt
    internal var askCodeFor by mutableStateOf<DlnaDevice?>(null)

    // ------------------------------------------------------------------ atraso respecto al vivo

    /**
     * Atraso EXTRA respecto al vivo (ms), sin contar el retraso elegido en ajustes.
     * HLS: lo informa el reproductor. TS: tiempo desde que conectamos menos lo reproducido
     * (cada pausa por carga suma atraso).
     */
    private fun extraLagMs(p: ExoPlayer): Long {
        val target = LiveDelay.targetOffsetMs(app.prefs.current.liveDelay)
        val offset = p.currentLiveOffset
        if (p.isCurrentMediaItemLive && offset != C.TIME_UNSET) return (offset - target).coerceAtLeast(0)
        // HLS sin hora en la lista (EXT-X-PROGRAM-DATE-TIME): el reproductor no sabe el atraso,
        // pero sí dónde parte el vivo dentro de la ventana; lo que quedemos detrás de eso es atraso
        if (isLiveHls(p)) {
            val w = p.currentTimeline.takeIf { !it.isEmpty }?.getWindow(p.currentMediaItemIndex, androidx.media3.common.Timeline.Window()) ?: return 0
            return (w.defaultPositionMs - p.currentPosition).coerceAtLeast(0)
        }
        if (connectedAt == 0L) return 0
        val elapsed = android.os.SystemClock.elapsedRealtime() - connectedAt
        // se descuenta el colchón inicial normal (lo que tarda en arrancar)
        return (elapsed - p.currentPosition - 3_000).coerceAtLeast(0)
    }

    private fun checkLiveLag(p: ExoPlayer) {
        ts?.let { t ->
            // en timeshift el atraso es a propósito: no se salta solo al vivo
            val lagMs = (android.os.SystemClock.elapsedRealtime() - tsPlayTime() - 2_500).coerceAtLeast(0)
            liveLagSec = (lagMs / 1000).toInt()
            updateTsInfo(t)
            return
        }
        if (p.playbackState != Player.STATE_READY) return
        val lag = extraLagMs(p)
        liveLagSec = (lag / 1000).toInt()
        val s = app.prefs.current
        val now = android.os.SystemClock.elapsedRealtime()
        // En TS "volver al vivo" = reconectar (se bota el colchón). Si el canal viene de cortarse,
        // eso provoca otro corte enseguida: en ese caso se espera a que el canal se estabilice.
        val isHls = isLiveHls(p)
        val recentStall = stallTimes.isNotEmpty() && now - stallTimes.last() < 90_000
        if (s.autoLive && lag > LiveDelay.autoJumpMs(s.liveDelay) && now - lastAutoJump > 60_000 && (isHls || !recentStall)) {
            lastAutoJump = now
            goLive(auto = true)
        }
    }

    /** Salta al momento actual de la transmisión. */
    internal fun goLive(auto: Boolean = false) {
        val p = player ?: return
        if (current?.isLive != true) return
        if (ts != null) { tsGoLive(); return }
        if (isLiveHls(p)) {
            p.seekToDefaultPosition()           // HLS: salto instantáneo dentro de la ventana
        } else {
            android.util.Log.i("FluxBuf", "volver al vivo (${if (auto) "automático" else "pedido"})")
            reload()                            // TS: reconectar = volver al borde del vivo
        }
        liveLagSec = 0
        status = if (auto) "Volviendo al vivo…" else "En vivo"
        lifecycleScope.launch { delay(1800); if (status == "Volviendo al vivo…" || status == "En vivo") status = null }
    }

    private fun registerNetworkCallback() {
        val cm = getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                runOnUiThread { if (inErrorState) { attempts = 0; fatalError = null; reload() } }
            }
        }
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) cm.registerDefaultNetworkCallback(cb)
            else cm.registerNetworkCallback(
                android.net.NetworkRequest.Builder()
                    .addCapability(android.net.NetworkCapabilities.NET_CAPABILITY_INTERNET).build(), cb
            )
            lifecycle.addObserver(object : androidx.lifecycle.DefaultLifecycleObserver {
                override fun onDestroy(owner: androidx.lifecycle.LifecycleOwner) {
                    try { cm.unregisterNetworkCallback(cb) } catch (_: Exception) {}
                }
            })
        } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ VOD: continuar viendo

    private fun maybeResume(item: PlayItem) {
        val key = item.progressKey ?: return
        lifecycleScope.launch {
            val wp = lastSeen(item, key) ?: return@launch
            if (current !== item) return@launch
            if (wp.positionMs > 30_000 && (wp.durationMs <= 0 || wp.positionMs < wp.durationMs * 0.95)) {
                autoSeekAt = android.os.SystemClock.elapsedRealtime()
                player?.seekTo(wp.positionMs)
                status = "Continuando desde ${fmt(wp.positionMs)}"
                delay(2500)
                if (status?.startsWith("Continuando") == true) status = null
            }
        }
    }

    /**
     * Por dónde ibas: aquí o en la versión de otra lista, lo último. Si fue en otra, antes de saltar se espera a saber
     * cuánto dura esta: con otra duración no es lo mismo (episodios juntos, otra película que se llama igual).
     */
    private suspend fun lastSeen(item: PlayItem, key: String): WatchProgress? {
        val bare = app.userStore.unscoped(key) ?: return app.repo.progress.get(playlist.id, key)
        val view = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) { com.danilo.fluxiptv.ui.SharedProgress.view(app.repo.progress.everything()) { app.userStore.unscoped(it) } }
        val id = com.danilo.fluxiptv.ui.SharedProgress.idOf(bare, item.title)
        val first = view.last(playlist.id, bare, id) ?: return null
        if (first.pid == playlist.id && first.key == bare) return first.wp
        repeat(40) {
            if (current !== item) return null
            if (vodDuration > 0) return view.last(playlist.id, bare, id, vodDuration)?.wp
            delay(250)
        }
        return first.wp
    }

    internal fun saveProgress() {
        val item = current ?: return
        val key = item.progressKey ?: return
        val p = player ?: return
        val pos = p.currentPosition
        val dur = p.duration.takeIf { it != C.TIME_UNSET } ?: 0
        if (pos < 30_000) return
        // casi terminado (créditos): el Inicio ofrece el siguiente episodio
        if (dur > 0 && pos > dur * 0.9) rememberNextEpisode()
        val wp = WatchProgress(playlist.id, key, item.title, pos, dur, System.currentTimeMillis())
        lifecycleScope.launch { app.repo.progress.save(wp) }
        // datos para retomar desde "Continuar viendo" en la pantalla de Inicio
        try {
            app.userStore.setResume(
                playlist.id, key,
                com.danilo.fluxiptv.data.UserStore.ResumeInfo(
                    item.directUrl ?: urlFor(item), item.logo ?: item.stream?.logo, item.altUrl,
                ),
            )
        } catch (_: Exception) {}
    }

    // ------------------------------------------------------------------ EPG / UI

    private fun loadSource(item: PlayItem) {
        val st = item.stream
        if (!item.isLive) {
            // películas y series: solo el nombre de la lista (una grabación no viene de ninguna)
            sourceLabel = null
            if (item.directUrl?.startsWith("file:") == true) return
            lifecycleScope.launch {
                val name = runCatching {
                    if (playlist.type != com.danilo.fluxiptv.data.PlaylistType.MASTER) playlist.name
                    else if (st != null) app.repo.resolve(playlist, st).first.name
                    else PlayerLook.sourceByUrl(item.directUrl, app.db.playlists().all().map { it.name to it.url })
                }.getOrNull()
                if (current === item) sourceLabel = name?.trim()?.ifEmpty { null }
            }
            return
        }
        if (st == null) { sourceLabel = null; return }
        lifecycleScope.launch {
            sourceLabel = runCatching {
                kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
                    val (rp, rs) = app.repo.resolve(playlist, st)
                    val cat = app.repo.library.categoriesOf(rp.id, rs.kind).firstOrNull { it.categoryId == rs.categoryId }?.name
                        ?.let { com.danilo.fluxiptv.ui.displayCategoryName(it) }
                    PlayerLook.sourceLabel(rp.name, cat)
                }
            }.getOrNull()
        }
    }

    private fun loadNowNext(item: PlayItem) {
        lifecycleScope.launch {
            val t = System.currentTimeMillis()
            val list = item.epgId?.let { app.repo.epg.upcoming(playlist.id, it, t, 2) }.orEmpty()
            nowNext = list.ifEmpty {
                // sin guía (ESPN Premium, TNT Sports): los partidos que le tocan
                val s = item.stream ?: return@ifEmpty emptyList()
                matchIndex = com.danilo.fluxiptv.data.MatchGuide.index(this@PlayerActivity)
                matchIndex.programs(s.name, categoryName(s.categoryId), t, t + 18 * 3_600_000L)
            }
        }
    }

    /** Los partidos por canal, para los que no traen guía */
    internal var matchIndex by mutableStateOf(com.danilo.fluxiptv.data.MatchGuide.EMPTY)
    private var categoryNames: Pair<Long, Map<String, String>>? = null

    private suspend fun categoryNames(): Map<String, String> = categoryNames?.takeIf { it.first == playlist.id }?.second
        ?: app.repo.library.categoriesOf(playlist.id, Kind.LIVE).associate { it.categoryId to it.name }.also { categoryNames = playlist.id to it }

    private suspend fun categoryName(id: String): String = categoryNames()[id].orEmpty()

    /** Lo que da ahora un canal de la lista lateral: su guía o el partido que le toca */
    internal fun programOf(s: Stream): Program? = s.epgId?.let { nowPlayingMap[it] }
        ?: if (s.kind == Kind.LIVE) matchIndex.now(s.name, listCats.firstOrNull { it.categoryId == s.categoryId }?.name.orEmpty(), System.currentTimeMillis()) else null

    // ---- marcadores sobre el video
    internal var scoresOpen by mutableStateOf(false)
    /** null: todavía cargando */
    internal var scores by mutableStateOf<List<com.danilo.fluxiptv.data.Leagues.Game>?>(null)
    /** el canal de cada partido: (lista, canal) */
    internal var scoreChannels by mutableStateOf<Map<String, ScoreChannel>>(emptyMap())
    private var scoresJob: Job? = null

    internal class ScoreChannel(val pid: Long, val streamId: String, val categoryId: String, val name: String)

    internal fun openScores() {
        if (topBarActive) { topBarActive = false; playerView.controllerShowTimeoutMs = 4000 }
        playerView.hideController()
        showBanner = false
        scoresOpen = true
        setOverlayFocusable(true)
        scoresJob?.cancel()
        scoresJob = lifecycleScope.launch {
            while (isActive) {
                try { loadScores() } catch (e: kotlinx.coroutines.CancellationException) { throw e } catch (_: Exception) { if (scores == null) scores = emptyList() }
                delay(60_000)
            }
        }
    }

    internal fun closeScores() {
        scoresJob?.cancel()
        scoresOpen = false
        setOverlayFocusable(false)
        playerView.requestFocus()
    }

    private suspend fun loadScores() {
        val L = com.danilo.fluxiptv.data.Leagues
        val prefs = com.danilo.fluxiptv.ui.moderna.SportsPrefs
        prefs.load(this)
        val now = System.currentTimeMillis()
        val today = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, 0); set(java.util.Calendar.MINUTE, 0); set(java.util.Calendar.SECOND, 0); set(java.util.Calendar.MILLISECOND, 0)
        }.timeInMillis
        val day = 86_400_000L
        // los mismos pedidos de Deportes: comparten lo guardado. También lo que empezó anoche y sigue en juego
        val espn = L.allGames(today, today + day) + L.allGames(today - day, today).filter { it.live }
        val games = L.addMissing(espn, L.chileGames(today, today + day))
        val teams = com.danilo.fluxiptv.data.MyTeam.parse(app.prefs.current.myTeams)
        val mine: (String) -> Boolean = { teams.isNotEmpty() && com.danilo.fluxiptv.data.MyTeam.matches(it, teams) }
        val open = games.filter { it.live || (it.start > now && it.start - now <= 3 * 3_600_000L) }
        val found = HashMap<String, ScoreChannel>()
        // lo que ya buscaron Deportes o Inicio en todas las listas (primero, la que se está viendo)
        val memo = com.danilo.fluxiptv.data.SportsBoard.channels.get()
        for (g in open) memo[g.id]?.let { l -> l.firstOrNull { it.program.playlistId == playlist.id } ?: l.firstOrNull() }
            ?.let { found[g.id] = ScoreChannel(it.program.playlistId, it.sStreamId, it.sCategoryId, it.sName) }
        // el resto, por la agenda, en esta lista
        val missing = open.filter { it.id !in found }
        if (missing.isNotEmpty()) {
            val off = app.userStore.blocked(playlist.id, Kind.LIVE) + app.userStore.hidden(playlist.id, Kind.LIVE)
            val streams = app.repo.library.listAllOfKind(playlist.id, Kind.LIVE).filter { it.categoryId !in off }
            val names = categoryNames()
            kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.Default) {
                com.danilo.fluxiptv.data.LiveStrip.channels(missing, com.danilo.fluxiptv.data.WebAgenda.forChannels(this@PlayerActivity), streams, names)
            }.forEach { (id, s) -> found[id] = ScoreChannel(playlist.id, s.streamId, s.categoryId, s.name) }
        }
        scoreChannels = found
        scores = com.danilo.fluxiptv.data.LiveStrip.pick(open, prefs.order, prefs.hidden, mine, found.keys, now)
        android.util.Log.i("FluxBuf", "marcadores: ${scores?.size} partidos, ${scores?.count { it.live }} en juego, ${found.size} con canal, ${System.currentTimeMillis() - now} ms")
    }

    /** ¿Es el canal que se está viendo? */
    internal fun isWatching(c: ScoreChannel) = c.pid == playlist.id && c.streamId == current?.stream?.streamId

    internal fun watchScore(g: com.danilo.fluxiptv.data.Leagues.Game) {
        val c = scoreChannels[g.id]
        if (c == null) { android.widget.Toast.makeText(this, "No le encontré canal en tus listas", android.widget.Toast.LENGTH_SHORT).show(); return }
        closeScores()
        if (!isWatching(c)) goToChannel(c.pid, c.streamId, c.categoryId)
    }

    private fun goToChannel(pid: Long, streamId: String, categoryId: String) {
        val i = if (pid == playlist.id) items.indexOfFirst { it.stream?.streamId == streamId } else -1
        if (i >= 0) play(i)
        else startActivity(intentFor(this, pid, Kind.LIVE, categoryId, streamId)) // singleTop: llega a onNewIntent
    }

    private fun refreshNowPlaying() {
        lifecycleScope.launch {
            matchIndex = com.danilo.fluxiptv.data.MatchGuide.index(this@PlayerActivity)
            val list = app.repo.epg.nowPlaying(playlist.id, System.currentTimeMillis())
            nowPlayingMap = list.associateBy { it.channelEpgId }
        }
    }

    internal fun showBannerFor(ms: Long) {
        showBanner = true
        bannerJob?.cancel()
        bannerJob = lifecycleScope.launch { delay(ms); showBanner = false }
    }

    // ---- Atrás en canales en vivo: abre la lista en vez de salir
    private var exitArmedUntil = 0L

    /** Atrás sin nada abierto: en vivo abre la lista de canales; si se acaba de cerrar la lista, sale. */
    private fun backFromPlayer() {
        val now = android.os.SystemClock.elapsedRealtime()
        if (current?.isLive != true || now < exitArmedUntil || items.size <= 1 && listCats.isEmpty()) { finish(); return }
        openList()
    }

    private fun armExit() {
        if (current?.isLive != true) return
        exitArmedUntil = android.os.SystemClock.elapsedRealtime() + 3_000
        status = "Atrás otra vez para salir al menú"
        lifecycleScope.launch { delay(3_000); if (status == "Atrás otra vez para salir al menú") status = null }
    }

    // ---- velocidad de reproducción (películas y series)
    internal var speed by mutableStateOf(1f)

    internal fun cycleSpeed() {
        val steps = listOf(1f, 1.25f, 1.5f, 2f, 0.75f)
        speed = steps[(steps.indexOf(speed) + 1) % steps.size]
        player?.setPlaybackSpeed(speed)
        status = "Velocidad ${fmtSpeed(speed)}"
        lifecycleScope.launch { delay(1500); if (status?.startsWith("Velocidad") == true) status = null }
    }

    internal fun fmtSpeed(v: Float) = (if (v % 1f == 0f) v.toInt().toString() else v.toString()) + "x"

    internal fun openList() {
        if (topBarActive) { topBarActive = false; playerView.controllerShowTimeoutMs = 4000 }
        listJob?.cancel()
        listCat = playingCat
        listStreams = items.mapNotNull { it.stream }
        refreshNowPlaying()
        playerView.hideController()
        showList = true
        setOverlayFocusable(true)
    }

    internal fun closeList() {
        showList = false
        setOverlayFocusable(false)
        playerView.requestFocus()
    }

    internal fun setOverlayFocusable(f: Boolean) {
        overlayView.isFocusable = f
        // En la tele se bloquea el foco del panel para que el control remoto siga en el video.
        // En el celular no: Compose ignora los toques si sus botones no pueden tomar el foco,
        // y la barra de arriba y «Opciones» del cartel no respondían en el celular.
        overlayView.descendantFocusability =
            if (f || !onTv) ViewGroup.FOCUS_AFTER_DESCENDANTS else ViewGroup.FOCUS_BLOCK_DESCENDANTS
    }

    private val onTv by lazy { packageManager.hasSystemFeature("android.software.leanback") }

    private var diagTick = 0
    private var diagBytes = 0L

    /**
     * Registro de diagnóstico del vivo, cada 5 s (adb logcat -s FluxBuf): reserva, memoria usada del
     * tope, llegada real de datos, velocidad de reproducción, cortes y reconexiones.
     */
    private var diagDropped = 0

    private fun logBuffer(p: ExoPlayer) {
        // cada 5 s; en los primeros 20 s de cada canal, cada segundo (para ver el arranque)
        val starting = android.os.SystemClock.elapsedRealtime() - playStartedAt < 20_000
        if (++diagTick % 5 != 0 && !starting) return
        val secs = if (starting) 1.0 else 5.0
        val ds = dataSource
        val bytes = ds?.liveBytes ?: 0L
        val mbps = (bytes - diagBytes).coerceAtLeast(0) * 8 / secs / 1_000_000
        diagBytes = bytes
        val mem = (PlayerFactory.lastAllocator?.totalBytesAllocated ?: 0) / (1024 * 1024)
        val v = p.videoFormat
        val lost = (droppedFrames - diagDropped).coerceAtLeast(0); diagDropped = droppedFrames
        android.util.Log.i("FluxBuf", "%s | %s | %s | reserva %.1f s | mem %d MB | llega %.1f Mbps | vel %.2f | estado %d cargando %b | cortes %d (+%d sin corte) | pierde %d cuadros | %s".format(
            current?.title?.take(30), v?.let { "${it.width}x${it.height} ${it.sampleMimeType?.substringAfter('/')} ${"%.0f".format(it.frameRate)}fps" } ?: "-",
            if (ds?.liveConnected == true) "TS" else channelFormat ?: "?",
            p.totalBufferedDuration / 1000.0, mem, mbps, p.playbackParameters.speed, p.playbackState, p.isLoading,
            reconnects, ds?.silentReconnects ?: 0, lost, playerProfile ?: wantedProfile()))
    }

    /** Señal según la reserva cargada y los cortes del último minuto (solo canales en vivo) */
    private fun updateSignal() {
        val p = player
        if (p == null || current?.isLive != true || castTarget != null) { signalLevel = null; return }
        val ahead = p.totalBufferedDuration / 1000
        val nowE = android.os.SystemClock.elapsedRealtime()
        val recentCut = lastStallAt > 0 && nowE - lastStallAt < 60_000
        val level = when {
            p.playbackState == Player.STATE_BUFFERING || ahead < 3 -> 2
            ahead < 8 || recentCut -> 1
            else -> 0
        }
        signalLevel = level
        signalText = (if (level == 0) "Señal buena" else if (level == 1) "Señal regular" else "Señal débil") +
            (if (p.playbackState == Player.STATE_BUFFERING) " · cargando…" else " · $ahead s de reserva")
    }

    private fun updateTechInfo() {
        val p = player ?: return
        qualityTags = buildList {
            p.videoFormat?.let { v ->
                val h = minOf(v.height, v.width).takeIf { it > 0 }   // el lado corto: 1080 en 1920x1080
                when {
                    h == null -> {}
                    // con la resolución real de la transmisión: "HD 720p", "FHD 1080p"
                    h >= 2000 -> add("4K ${h}p")
                    h >= 1000 -> add("FHD ${h}p")
                    h >= 700 -> add("HD ${h}p")
                    else -> add("SD ${h}p")
                }
                if (v.frameRate > 0) add("${Math.round(v.frameRate)} fps")
                when (v.sampleMimeType) {
                    androidx.media3.common.MimeTypes.VIDEO_H265 -> add("HEVC")
                    androidx.media3.common.MimeTypes.VIDEO_H264 -> add("H.264")
                    androidx.media3.common.MimeTypes.VIDEO_MPEG2 -> add("MPEG-2")
                    androidx.media3.common.MimeTypes.VIDEO_AV1 -> add("AV1")
                }
            }
            p.audioFormat?.let { au ->
                when {
                    au.channelCount >= 8 -> add("7.1")
                    au.channelCount >= 6 -> add("5.1")
                    au.channelCount == 2 -> add("Estéreo")
                    au.channelCount == 1 -> add("Mono")
                }
                au.language?.takeIf { it.isNotBlank() && it != "und" }?.let { l ->
                    java.util.Locale.forLanguageTag(l).getDisplayLanguage(java.util.Locale("es"))
                        .takeIf { it.isNotBlank() && it != l }?.let { add(it.replaceFirstChar { c -> c.uppercase() }) }
                }
            }
        }
        val f = p.videoFormat ?: return
        videoRes = if (f.width > 0 && f.height > 0) "${f.width}×${f.height}" else ""
        techInfo = buildString {
            if (f.height > 0) append("${f.height}p")
            if (f.frameRate > 0) append(" · ${f.frameRate.toInt()}fps")
            f.sampleMimeType?.let { append(" · ${it.substringAfter('/').uppercase()}") }
        }
    }

    internal fun cycleResize() {
        playerView.resizeMode = when (playerView.resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_FIT -> AspectRatioFrameLayout.RESIZE_MODE_ZOOM
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> AspectRatioFrameLayout.RESIZE_MODE_FILL
            else -> AspectRatioFrameLayout.RESIZE_MODE_FIT
        }
        status = when (playerView.resizeMode) {
            AspectRatioFrameLayout.RESIZE_MODE_ZOOM -> "Zoom"
            AspectRatioFrameLayout.RESIZE_MODE_FILL -> "Estirar"
            else -> "Ajustar"
        }
        lifecycleScope.launch { delay(1200); if (status in listOf("Zoom", "Estirar", "Ajustar")) status = null }
    }

    // ------------------------------------------------------------------ control remoto

    @android.annotation.SuppressLint("RestrictedApi")
    override fun dispatchKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        // enviando a la TV: los botones de volumen del celular controlan la TV
        if (castTarget != null && (code == KeyEvent.KEYCODE_VOLUME_UP || code == KeyEvent.KEYCODE_VOLUME_DOWN)) {
            if (down) castVolumeStep(if (code == KeyEvent.KEYCODE_VOLUME_UP) +4 else -4)
            return true
        }
        val isCenter = code == KeyEvent.KEYCODE_DPAD_CENTER || code == KeyEvent.KEYCODE_ENTER || code == KeyEvent.KEYCODE_NUMPAD_ENTER
        // OK que viene de la pantalla anterior (se soltó ya dentro del reproductor): se ignora
        if (isCenter) {
            if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0) centerArmed = true
            else if (!centerArmed) return true
        }
        if (swallowCenter && isCenter) {
            if (event.action == KeyEvent.ACTION_UP) swallowCenter = false
            return true
        }
        // dentro de la barra superior: ↓ o Atrás vuelven a los controles del reproductor
        if (topBarActive && !showList && !castOpen && !optionsOpen && !tracksOpen && !tsBarOpen && !quickOpen && !scoresOpen) {
            if (code == KeyEvent.KEYCODE_DPAD_DOWN || code == KeyEvent.KEYCODE_BACK) {
                if (down) exitTopBar()
                return true
            }
            return super.dispatchKeyEvent(event)
        }
        // ↑ desde el elemento más alto de los controles -> entrar a la barra superior
        if (controllerVisible && code == KeyEvent.KEYCODE_DPAD_UP && down && !showList && !castOpen && !optionsOpen && !tracksOpen && !tsBarOpen && !quickOpen && !scoresOpen) {
            val f = currentFocus
            val next = f?.focusSearch(android.view.View.FOCUS_UP)
            if (f == null || next == null || !isInside(playerView, next) || next === f) {
                enterTopBar()
                return true
            }
        }
        if (showList || castOpen || optionsOpen || tracksOpen || tsBarOpen || quickOpen || scoresOpen || editOpen || askCodeFor != null) return super.dispatchKeyEvent(event)
        val live = current?.isLive == true

        // películas y series: barra para ir a cualquier punto
        if (!live && castTarget == null && seekTarget >= 0 && handleSeekKey(event)) return true
        if (!live && castTarget == null && !controllerVisible && player != null && event.action == KeyEvent.ACTION_DOWN &&
            code in listOf(KeyEvent.KEYCODE_DPAD_LEFT, KeyEvent.KEYCODE_DPAD_RIGHT, KeyEvent.KEYCODE_MEDIA_REWIND, KeyEvent.KEYCODE_MEDIA_FAST_FORWARD)) {
            seekPresses = 0; lastSeekKeyAt = 0L
            vodSeekStep(if (code == KeyEvent.KEYCODE_DPAD_LEFT || code == KeyEvent.KEYCODE_MEDIA_REWIND) -1 else +1, 0)
            return true
        }
        if (!live && castTarget == null && !controllerVisible && player != null && event.action == KeyEvent.ACTION_DOWN &&
            code in KeyEvent.KEYCODE_1..KeyEvent.KEYCODE_9 && vodDuration > 0) {
            vodSeekTo(vodDuration * (code - KeyEvent.KEYCODE_0) / 10)
            return true
        }

        // aviso de partido: OK = cambiar a ese canal, Atrás = cerrar
        // (Atrás cierra el aviso aunque estén los controles a la vista: si no, salía del reproductor)
        if (kickoff != null && ((!controllerVisible && isCenter) || code == KeyEvent.KEYCODE_BACK)) {
            if (event.action == KeyEvent.ACTION_UP) { if (isCenter) watchKickoff() else dismissKickoff() }
            return true
        }

        // 4K que no responde: OK = cambiar a la otra versión, Atrás = seguir esperando
        if (ask4k != null && ((!controllerVisible && isCenter) || code == KeyEvent.KEYCODE_BACK)) {
            if (event.action == KeyEvent.ACTION_UP) { if (isCenter) accept4k() else wait4k() }
            return true
        }

        // series: OK = ver siguiente episodio / saltar intro
        if (!controllerVisible && isCenter && (nextEpSec >= 0 || introVisible)) {
            if (event.action == KeyEvent.ACTION_UP) { if (nextEpSec >= 0) playNextEpisode() else skipIntro() }
            return true
        }
        if (code == KeyEvent.KEYCODE_BACK && nextEpSec >= 0) {
            if (event.action == KeyEvent.ACTION_UP) cancelNextEpisode()
            return true
        }

        // OK: pulsación corta = acción normal, mantener = menú de opciones
        if (!controllerVisible && code in listOf(KeyEvent.KEYCODE_DPAD_CENTER, KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER)) {
            if (down) {
                if (event.repeatCount == 0) centerLong = false
                else if (!centerLong) { centerLong = true; swallowCenter = true; openOptions() }
            } else {
                if (!centerLong) centerClick(live)
                centerLong = false
            }
            return true
        }

        // Teclas numéricas: ir al canal por número
        if (live && code in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9) {
            if (down) typeDigit(code - KeyEvent.KEYCODE_0)
            return true
        }
        val intercept: (() -> Unit)? = when (code) {
            KeyEvent.KEYCODE_CHANNEL_UP -> { { zap(+1) } }
            KeyEvent.KEYCODE_CHANNEL_DOWN -> { { zap(-1) } }
            KeyEvent.KEYCODE_LAST_CHANNEL -> { { lastChannel() } }
            KeyEvent.KEYCODE_DPAD_UP -> if (live && !controllerVisible) { { zap(-1) } } else if (!live && castTarget == null) { { openQuick() } } else null
            KeyEvent.KEYCODE_DPAD_DOWN -> if (live && !controllerVisible) { { zap(+1) } } else if (!live && castTarget == null) { { openQuick() } } else null
            KeyEvent.KEYCODE_DPAD_LEFT -> if (live && !controllerVisible) { { openList() } } else null
            // → muestra el banner; → otra vez (con el banner a la vista) vuelve al canal anterior
            KeyEvent.KEYCODE_DPAD_RIGHT -> if (live && !controllerVisible) {
                { if (showBanner && lastChannelName != null) lastChannel() else showBannerFor(5000) }
            } else null
            KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE, KeyEvent.KEYCODE_MEDIA_PLAY, KeyEvent.KEYCODE_MEDIA_PAUSE ->
                if (live) { { openTsBar(togglePause = true) } } else null
            KeyEvent.KEYCODE_MEDIA_REWIND -> if (live) { { openTsBar(); tsSeek(-30_000L) } } else null
            KeyEvent.KEYCODE_MENU -> { { openOptions() } }
            KeyEvent.KEYCODE_INFO -> if (live) { { playerView.showController() } } else { { openQuick() } }
            KeyEvent.KEYCODE_PROG_RED -> { { cycleResize() } }
            KeyEvent.KEYCODE_PROG_BLUE -> if (live) { { openScores() } } else null
            KeyEvent.KEYCODE_PROG_GREEN -> if (live) { { goLive() } } else null
            KeyEvent.KEYCODE_MEDIA_FAST_FORWARD -> if (live) { { if (ts != null) tsSeek(30_000L) else goLive() } } else null
            else -> null
        }
        if (intercept != null) {
            if (down && event.repeatCount == 0) intercept()
            return true
        }
        return super.dispatchKeyEvent(event)
    }

    private fun isInside(parent: android.view.View, v: android.view.View): Boolean {
        var p: android.view.ViewParent? = v.parent
        if (v === parent) return true
        while (p != null) { if (p === parent) return true; p = p.parent }
        return false
    }

    internal fun enterTopBar() {
        topBarActive = true
        playerView.controllerShowTimeoutMs = -1   // que los controles no se escondan mientras se usa la barra
        playerView.showController()
        setOverlayFocusable(true)
        overlayView.requestFocus()
        topBarFocusRequest++
    }

    internal fun exitTopBar() {
        if (!topBarActive) return
        topBarActive = false
        playerView.controllerShowTimeoutMs = 4000
        if (!showList && !castOpen && !optionsOpen && !tracksOpen && !tsBarOpen && !quickOpen && !scoresOpen) setOverlayFocusable(false)
        playerView.requestFocus()
        playerView.showController()
    }

    private fun centerClick(live: Boolean) {
        when {
            fatalError != null -> retryNow()
            live && numberInput.isNotEmpty() -> commitNumber()
            // en vivo: OK muestra la info del canal (con el botón Opciones); OK otra vez abre el menú
            live && showBanner && zapPreview < 0 -> { showBanner = false; openOptions() }
            live -> showBannerFor(8000)
            else -> openQuick()   // películas/series: menú rápido en pantalla con todas las opciones
        }
    }

    // ------------------------------------------------------------------ series

    private fun updateEpisodeHelpers(p: ExoPlayer) {
        val item = current
        val isEp = item != null && !item.isLive && item.stream == null && castTarget == null
        if (!isEp) { nextEpSec = -1; introVisible = false; return }
        val dur = p.duration
        val pos = p.currentPosition
        val knownDur = dur != C.TIME_UNSET && dur > 0
        introVisible = !introSkipped && p.isPlaying && IntroLearn.offered(introKnown, pos) && (!knownDur || dur > 12 * 60_000)
        introWatch.settled(android.os.SystemClock.elapsedRealtime())?.let { o ->
            introKnown = IntroLearn.add(introKnown, o)
            PlayerLook.episodeOf(item!!.title)?.let { (show, s, _) -> IntroLearn.save(this, com.danilo.fluxiptv.ui.matchKey(show), s, introKnown) }
            android.util.Log.i("FluxBuf", "intro aprendida: ${o.start / 1000} s -> ${o.end / 1000} s")
        }
        nextEpSec = if (index < items.size - 1 && !nextEpCancelled && knownDur && dur - pos <= 25_000)
            ((dur - pos) / 1000).toInt().coerceAtLeast(0) else -1
    }

    internal fun playNextEpisode() { if (index < items.size - 1) play(index + 1) }

    /** Guarda los episodios que siguen para la tarjeta "Próximo episodio" del Inicio */
    private fun rememberNextEpisode() {
        val item = current ?: return
        if (item.isLive || item.stream != null) return
        val rest = items.drop(index + 1).filter { it.directUrl != null }.take(40)
        if (rest.isEmpty()) { app.userStore.setNextEp(playlist.id, null); return }
        app.userStore.setNextEp(playlist.id, com.danilo.fluxiptv.data.UserStore.NextEp(
            title = rest.first().title, logo = item.logo,
            titles = rest.map { it.title }, urls = rest.map { it.directUrl!! }, keys = rest.map { it.progressKey ?: "" },
        ))
    }

    /** Si se abre el episodio que estaba anotado como "próximo", se borra la tarjeta */
    private fun clearNextIfStarted(item: PlayItem) {
        val n = app.userStore.nextEp(playlist.id) ?: return
        if (n.urls.firstOrNull() == item.directUrl) app.userStore.setNextEp(playlist.id, null)
    }

    internal fun cancelNextEpisode() { nextEpCancelled = true; nextEpSec = -1 }

    internal fun skipIntro() {
        val p = player ?: return
        p.seekTo(IntroLearn.target(introKnown, p.currentPosition).let { t -> if (vodDuration > 0) t.coerceAtMost(vodDuration - 1_000) else t })
        introSkipped = true
        introVisible = false
        status = "Intro saltada"
        lifecycleScope.launch { delay(1200); if (status == "Intro saltada") status = null }
    }

    internal val nextEpisodeTitle: String? get() = items.getOrNull(index + 1)?.title

    // pausar TV en vivo (timeshift): ver PlayerTimeshift.kt

    // ------------------------------------------------------------------ menú de opciones / temporizador

    /** ¿El canal/película actual está en favoritos? (para el menú de opciones) */
    internal var currentIsFav by mutableStateOf(false)

    internal fun refreshFav() {
        val s = current?.stream ?: run { currentIsFav = false; return }
        lifecycleScope.launch {
            currentIsFav = app.repo.library.isFavorite(s.playlistId, s.kind, s.streamId, app.userStore.activeProfile) > 0
        }
    }

    internal fun toggleFavoriteCurrent() {
        val s = current?.stream ?: return
        lifecycleScope.launch {
            val added = app.repo.toggleFavorite(s)
            currentIsFav = added
            status = if (added) "★ Agregado a favoritos" else "Quitado de favoritos"
            delay(1800)
            if (status == "★ Agregado a favoritos" || status == "Quitado de favoritos") status = null
        }
    }

    /** Graba lo que se está emitiendo (hasta que termine el programa; 60 min si no hay guía) */
    internal fun recordCurrent() {
        val s = current?.stream ?: return
        val now = System.currentTimeMillis()
        val prog = nowNext.firstOrNull()?.takeIf { it.start <= now && it.stop > now }
        val job = com.danilo.fluxiptv.data.RecJob(
            id = now % Int.MAX_VALUE, pid = playlist.id, streamId = s.streamId, channel = s.name,
            title = prog?.title ?: s.name, start = now, end = (prog?.stop ?: (now + 60 * 60_000L)) + 2 * 60_000L,
        )
        com.danilo.fluxiptv.data.Recorder.schedule(this, job)
        status = "Grabando hasta las ${com.danilo.fluxiptv.ui.hhmm(job.end)}"
        lifecycleScope.launch { delay(2500); if (status?.startsWith("Grabando hasta") == true) status = null }
    }

    /** Panel propio de audio y subtítulos (se maneja bien con el control remoto) */
    internal fun openTracks() {
        if (topBarActive) { topBarActive = false; playerView.controllerShowTimeoutMs = 4000 }
        playerView.hideController()
        tracksTick++
        tracksOpen = true
        setOverlayFocusable(true)
    }

    internal fun closeTracks() {
        tracksOpen = false
        setOverlayFocusable(false)
        playerView.requestFocus()
    }

    internal fun trackList(type: Int): List<TrackOpt> = TrackPrefs.list(player, type)

    internal fun selectTrack(opt: TrackOpt, type: Int) {
        TrackPrefs.select(this, player, opt, type)
        tracksTick++
    }

    internal fun setSubSize(size: Int) {
        TrackPrefs.setSubSize(this, size)
        applySubtitleStyle()
        tracksTick++
    }

    /** Subtítulos legibles en TV: letra blanca con fondo oscuro y tamaño elegido */
    private fun applySubtitleStyle() {
        val sv = playerView.subtitleView ?: return
        sv.setStyle(
            androidx.media3.ui.CaptionStyleCompat(
                android.graphics.Color.WHITE, 0x99000000.toInt(), android.graphics.Color.TRANSPARENT,
                androidx.media3.ui.CaptionStyleCompat.EDGE_TYPE_OUTLINE, android.graphics.Color.BLACK, null,
            )
        )
        sv.setFractionalTextSize(
            when (TrackPrefs.subSize(this)) {
                1 -> 0.068f
                2 -> 0.085f
                else -> androidx.media3.ui.SubtitleView.DEFAULT_TEXT_SIZE_FRACTION
            }
        )
    }

    internal fun openOptions() {
        if (topBarActive) { topBarActive = false; playerView.controllerShowTimeoutMs = 4000 }
        refreshFav()
        playerView.hideController()
        optionsOpen = true
        setOverlayFocusable(true)
    }

    internal fun closeOptions() {
        optionsOpen = false
        setOverlayFocusable(false)
        playerView.requestFocus()
    }

    /** minutos = 0 desactiva */
    internal fun setSleep(minutes: Int) {
        sleepEndAt = if (minutes > 0) System.currentTimeMillis() + minutes * 60_000L else 0L
        sleepLeftMin = minutes
        status = if (minutes > 0) "Se apagará en $minutes min" else "Temporizador desactivado"
        lifecycleScope.launch { delay(2000); if (status?.startsWith("Se apagará") == true || status == "Temporizador desactivado") status = null }
    }

    private fun updateStats() {
        val p = player ?: return
        val f = p.videoFormat
        val bw = androidx.media3.exoplayer.upstream.DefaultBandwidthMeter.getSingletonInstance(this).bitrateEstimate
        val item = current
        statsText = buildString {
            if (f != null) {
                append("Video: ${f.width}x${f.height}")
                if (f.frameRate > 0) append(" · ${f.frameRate.toInt()} fps")
                f.sampleMimeType?.let { append(" · ${it.substringAfter('/').uppercase()}") }
                if (f.bitrate > 0) append(" · %.1f Mbps".format(f.bitrate / 1_000_000.0))
                append('\n')
            }
            p.audioFormat?.sampleMimeType?.let { append("Audio: ${it.substringAfter('/').uppercase()}\n") }
            append("Buffer: %.1f s".format(p.totalBufferedDuration / 1000.0))
            append(" · Velocidad estimada: %.1f Mbps\n".format(bw / 1_000_000.0))
            append("Reconexiones: $reconnects")
            dataSource?.silentReconnects?.takeIf { it > 0 }?.let { append(" (+$it sin corte)") }
            append(" · Cuadros perdidos: $droppedFrames")
            if (fpsWindow.isNotEmpty()) append(" · Cuadros/s: ${fpsWindow.last()}")
            append("\nPantalla: ${Math.round(screenHz())} Hz")
            if (afrLabel.isNotEmpty()) append(" · $afrLabel")
            ts?.let { append("\nPausa en vivo: %d min guardados (%.0f MB)".format(it.availableSeconds() / 60, (it.written - it.firstAvail) / 1e6)) }
            if (item?.isLive == true && item.stream?.url == null) append(" · Formato: ${formatName(liveFormat)}")
        }
    }

    private fun checkSleep() {
        if (sleepEndAt == 0L) return
        val left = sleepEndAt - System.currentTimeMillis()
        sleepLeftMin = ((left + 59_999) / 60_000).toInt().coerceAtLeast(0)
        if (left <= 0) {
            sleepEndAt = 0
            saveProgress()
            castTarget?.let { d -> lifecycleScope.launch { DlnaCaster.stop(d) } }
            finish()
        }
    }

    private fun typeDigit(d: Int) {
        if (numberInput.length >= 5) return
        numberInput += d.toString()
        numberJob?.cancel()
        numberJob = lifecycleScope.launch { delay(1800); commitNumber() }
    }

    private fun commitNumber() {
        numberJob?.cancel()
        val n = numberInput.toIntOrNull()
        numberInput = ""
        if (n == null) return
        val i = items.indexOfFirst { it.num == n }.takeIf { it >= 0 } ?: (n - 1).takeIf { it in items.indices }
        if (i != null) play(i) else { status = "Canal $n no existe"; lifecycleScope.launch { delay(1500); status = null } }
    }

    // ------------------------------------------------------------------ ciclo de vida

    override fun onUserLeaveHint() {
        super.onUserLeaveHint()
        // Imagen en imagen solo en celulares
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O &&
            !packageManager.hasSystemFeature("android.software.leanback") &&
            packageManager.hasSystemFeature("android.software.picture_in_picture") &&
            player?.isPlaying == true
        ) {
            try {
                enterPictureInPictureMode(PictureInPictureParams.Builder().setAspectRatio(Rational(16, 9)).build())
            } catch (_: Exception) {}
        }
    }

    override fun onPictureInPictureModeChanged(isInPip: Boolean, newConfig: Configuration) {
        super.onPictureInPictureModeChanged(isInPip, newConfig)
        playerView.useController = !isInPip && current?.isLive == true
        if (isInPip) { showList = false; showBanner = false; restoreOverlayMute() }
    }

    // ---- algo tapa el reproductor (botón de ajustes del control remoto, avisos del sistema):
    // el canal se silencia pero sigue conectado, así al cerrar el panel el sonido vuelve al instante
    private var mutedByOverlay = false

    override fun onPause() {
        super.onPause()
        val pip = Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && isInPictureInPictureMode
        if (!pip && castTarget == null && player != null) {
            mutedByOverlay = true
            player?.volume = 0f
        }
    }

    override fun onResume() {
        super.onResume()
        restoreOverlayMute()
    }

    private fun restoreOverlayMute() {
        if (mutedByOverlay) { mutedByOverlay = false; player?.volume = 1f }
    }

    override fun onStart() {
        super.onStart()
        inForeground = true
        playing = true
        firedJob = lifecycleScope.launch { com.danilo.fluxiptv.data.Reminders.fired.collect { kickoffHeader = null; showKickoff(it) } }
        startGoalWatch()
        if (castTarget == null) player?.let {
            if (it.playbackState == Player.STATE_IDLE) { if (current?.isLive == true) reload() else it.prepare() }
            it.playWhenReady = true
        }
    }

    override fun onStop() {
        super.onStop()
        inForeground = false
        playing = false
        firedJob?.cancel()
        dismissAsk4k()   // que la cuenta atrás no cambie de canal con la app en segundo plano
        goalJob?.cancel()
        // una reconexión o cambio de canal pendiente no debe dispararse con la app de fondo
        reconnectJob?.cancel()
        zapJob?.cancel()
        saveProgress()
        if (current?.isLive == true) { stopTimeshift(); player?.stop() } else player?.pause()
    }

    override fun onDestroy() {
        super.onDestroy()
        reconnectJob?.cancel()
        stopTimeshift()
        leveler.release()
        player?.release()
        player = null
    }

    private fun hideSystemUi() {
        WindowCompat.setDecorFitsSystemWindows(window, false)
        WindowInsetsControllerCompat(window, window.decorView).apply {
            hide(WindowInsetsCompat.Type.systemBars())
            systemBarsBehavior = WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
        }
    }

    companion object {
        /** El reproductor abierto (para no tener dos a la vez) */
        private var liveInstance: java.lang.ref.WeakReference<PlayerActivity>? = null

        /** Hay un canal en pantalla: la revisión de canales caídos espera (cuentas de 1 conexión) */
        @Volatile var playing = false
        private const val MAX_ATTEMPTS = 15
        private const val STALL_LIMIT_S = 15
        /** un portal puede tardar 13 s en abrir un archivo que nadie ha pedido hace rato (1/1/2027) */
        private const val PORTAL_STALL_S = 25
        private const val STARTUP_GRACE_MS = 15_000L   // cortes al abrir el canal que no suben el buffer

        const val EXTRA_PLAYLIST = "playlist"
        const val EXTRA_MODE = "mode"
        const val MODE_LIST = "list"
        const val MODE_QUEUE = "queue"
        const val EXTRA_KIND = "kind"
        const val EXTRA_CATEGORY = "category"
        const val EXTRA_STREAM_ID = "streamId"
        /** el canal de otra lista del que este es respaldo (para volver cuando se recupere) */
        const val EXTRA_BACKUP_PLAYLIST = "backupPlaylist"
        const val EXTRA_BACKUP_STREAM = "backupStream"
        const val EXTRA_TITLES = "titles"
        const val EXTRA_URLS = "urls"
        const val EXTRA_KEYS = "keys"
        const val EXTRA_INDEX = "index"
        const val EXTRA_LOGO = "logo"
        const val EXTRA_ALT_URLS = "altUrls"
        const val EXTRA_SEEK = "seek"
        const val EXTRA_QUEUE_LIVE = "queueLive"

        fun fmt(ms: Long): String {
            val s = ms / 1000
            return if (s >= 3600) "%d:%02d:%02d".format(s / 3600, s % 3600 / 60, s % 60) else "%d:%02d".format(s / 60, s % 60)
        }

        /** Abre un canal/película dentro de su categoría (para poder hacer zapping). */
        fun startStream(ctx: Context, s: Stream, categoryId: String) {
            ctx.startActivity(intentFor(ctx, s.playlistId, s.kind, categoryId, s.streamId))
        }

        fun intentFor(ctx: Context, playlistId: Long, kind: String, categoryId: String, streamId: String): Intent =
            Intent(ctx, PlayerActivity::class.java).apply {
                putExtra(EXTRA_PLAYLIST, playlistId)
                putExtra(EXTRA_MODE, MODE_LIST)
                putExtra(EXTRA_KIND, kind)
                putExtra(EXTRA_CATEGORY, categoryId)
                putExtra(EXTRA_STREAM_ID, streamId)
            }

        /** Abre una cola de episodios. */
        fun startQueue(
            ctx: Context, playlistId: Long, titles: List<String>, urls: List<String>, keys: List<String>,
            index: Int, logo: String?, altUrls: List<String>? = null,
        ) = ctx.startActivity(queueIntent(ctx, playlistId, titles, urls, keys, index, logo, altUrls))

        private fun queueIntent(
            ctx: Context, playlistId: Long, titles: List<String>, urls: List<String>, keys: List<String>,
            index: Int, logo: String?, altUrls: List<String>? = null,
        ): Intent =
            (Intent(ctx, PlayerActivity::class.java).apply {
                altUrls?.let { putStringArrayListExtra(EXTRA_ALT_URLS, ArrayList(it)) }
                putExtra(EXTRA_PLAYLIST, playlistId)
                putExtra(EXTRA_MODE, MODE_QUEUE)
                putStringArrayListExtra(EXTRA_TITLES, ArrayList(titles))
                putStringArrayListExtra(EXTRA_URLS, ArrayList(urls))
                putStringArrayListExtra(EXTRA_KEYS, ArrayList(keys))
                putExtra(EXTRA_INDEX, index)
                putExtra(EXTRA_LOGO, logo)
            })
    }
}
