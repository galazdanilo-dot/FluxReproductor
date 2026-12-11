package com.danilo.fluxiptv.player

import android.app.Activity
import android.media.MediaFormat
import android.os.Handler
import android.os.Looper
import android.view.Display
import androidx.media3.common.Format
import androidx.media3.common.util.UnstableApi
import androidx.media3.exoplayer.video.VideoFrameMetadataListener
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Ajuste automático de cuadros (AFR): mide los cuadros por segundo del canal y cambia la
 * frecuencia de la TV (50 Hz para canales europeos/latinos a 25/50 fps, 60 Hz para 30/60 fps,
 * 24 Hz para películas) manteniendo la resolución. Elimina los tirones en paneos y fútbol.
 */
@UnstableApi
class FrameRateMatcher(
    private val activity: Activity,
    /** si lo que se ve es TV en vivo (ahí no hay películas a 24 cuadros: solo 25/50 o 30/60) */
    private val isLive: () -> Boolean = { false },
    /** frecuencia elegida (Hz), para que el reproductor también la pida sobre la superficie del video */
    private val onRate: (Float) -> Unit = {},
    /** la TV va a cambiar de frecuencia (Hz): la pantalla puede quedar en negro unos segundos */
    private val onSwitch: (Int) -> Unit = {},
    private val onChange: (String) -> Unit,
) : VideoFrameMetadataListener {
    private val main = Handler(Looper.getMainLooper())
    private val times = LongArray(48)
    private var count = 0
    @Volatile private var decided = false
    /** la cifra viene de medir los cuadros (no del dato del canal, que en vivo suele venir mal) */
    @Volatile private var measured = false

    /** Llamar al cambiar de canal o película. */
    fun reset() { count = 0; decided = false }

    override fun onVideoFrameAboutToBeRendered(
        presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: MediaFormat?,
    ) {
        if (decided) return
        // películas y series: el dato del archivo es confiable. En vivo NO: muchos canales IPTV lo traen mal
        // (ESPN CL decía ~24 y en verdad eran ~30): la TV TCL quedaba a 48 Hz, el partido se veía a tirones,
        // "en cámara lenta" y con el audio desfasado, y los cuadros botados hacían cambiar de canal solo
        if (!isLive() && format.frameRate > 1f) { measured = false; decide(format.frameRate); return }
        // se mide con las marcas de tiempo de los cuadros
        if (count < times.size) { times[count++] = presentationTimeUs; return }
        val sorted = times.sortedArray()
        val diffs = (1 until sorted.size).map { sorted[it] - sorted[it - 1] }.filter { it in 5_000..60_000 }.sorted()
        if (diffs.size < 10) { count = 0; return }
        // promedio de todo el tramo (cuadros / tiempo): la mediana fallaba con canales entrelazados,
        // que alternan pasos de 1 y 2 campos
        val span = sorted.last() - sorted.first()
        val avg = if (span > 0) (sorted.size - 1) * 1_000_000f / span else 0f
        val median = 1_000_000f / diffs[diffs.size / 2]
        android.util.Log.i("FluxAfr", "dato %.2f · medido %.2f (mediana %.2f) · vivo %b".format(format.frameRate, avg, median, isLive()))
        measured = true
        decide(avg)
    }

    private fun decide(fps: Float) {
        decided = true
        main.post { apply(fps) }
    }

    @Suppress("DEPRECATION")
    private fun apply(fps: Float) {
        if (activity.isFinishing) return
        val display: Display = (if (android.os.Build.VERSION.SDK_INT >= 30) activity.display else null)
            ?: activity.windowManager.defaultDisplay
        val cur = display.mode
        val sameRes = display.supportedModes.filter {
            it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight
        }
        // frecuencias deseadas, en orden de preferencia
        val live = isLive()
        val wanted: List<Float> = when {
            // películas. En vivo solo si se MIDIÓ (el dato del canal mentía: ESPN CL decía 24 y eran ~30). Canales
            // de películas 24/7 a 23,98 cuadros en una TV a 60 Hz: 50 ms / 33 ms alternados = microcortes (TCL, 14/11)
            fps in 23.0f..24.5f -> if (live && !measured) emptyList() else listOf(fps, 24f, 48f)
            fps in 24.5f..25.5f -> listOf(50f, 25f)
            fps in 28.0f..30.5f -> listOf(fps * 2, 60f, 30f)
            fps in 47.0f..51.0f -> listOf(50f)
            fps in 55.0f..61.0f -> listOf(fps, 60f)
            else -> emptyList()
        }
        val best = wanted.firstNotNullOfOrNull { w -> sameRes.minByOrNull { abs(it.refreshRate - w) }?.takeIf { abs(it.refreshRate - w) < 0.6f } }
        // 59,94 y 60 (o 23,976 y 24) en la práctica son lo mismo: cambiar renegocia el HDMI y la pantalla
        // queda negra unos segundos (Mi Box, 10/12: se apretaba Atrás y se cerraba el partido)
        val target = if (best != null && Recovery.sameRate(best.refreshRate, cur.refreshRate)) cur else best
        android.util.Log.i("FluxAfr", "%.2f fps → %s".format(fps, target?.refreshRate?.let { "${it.roundToInt()} Hz" } ?: "modo normal"))
        if (target == null) {
            // sin una frecuencia segura: la TV vuelve a su modo normal (si no, quedaba en la del canal anterior)
            preferNormalRate(activity)
            onRate(60f)
            onChange("AFR: ${(fps * 100).roundToInt() / 100f} fps → sin cambio")
            return
        }
        onRate(target.refreshRate)
        val label = "AFR: ${fps.let { (it * 100).roundToInt() / 100f }} fps → ${target.refreshRate.roundToInt()} Hz"
        if (target.modeId == cur.modeId) { onChange(label); return }
        onSwitch(target.refreshRate.roundToInt())
        val lp = activity.window.attributes
        lp.preferredDisplayModeId = target.modeId
        activity.window.attributes = lp
        onChange(label)
    }
}

/**
 * Pide a la TV su frecuencia normal (60 Hz) con la misma resolución. Hay TVs (TCL con Android 12) que,
 * si ninguna app pide nada, quedan a 48 Hz todo el día: el fútbol (25/50 o 30/60 cuadros) se veía a
 * tirones, "en cámara lenta" y con el audio atrasado. El ajuste automático de cuadros (AFR) puede
 * pedir 50 Hz después para los canales que lo necesitan.
 */
@Suppress("DEPRECATION")
fun preferNormalRate(activity: Activity) {
    val display: Display = (if (android.os.Build.VERSION.SDK_INT >= 30) activity.display else null)
        ?: activity.windowManager.defaultDisplay
    val cur = display.mode
    val lp = activity.window.attributes
    // ya está a ~60 Hz (59,94 o 60): no se toca. Pasar de 59,94 a 60,00 hace que la TV renegocie
    // la señal HDMI y la pantalla parpadea al abrir la app y al entrar a cada canal (Mi Box)
    if (abs(cur.refreshRate - 60f) <= 1f) return
    // venía de un canal a 50 Hz pedido por el AFR: se suelta el pedido y la TV vuelve a su modo de siempre
    if (lp.preferredDisplayModeId != 0) { lp.preferredDisplayModeId = 0; activity.window.attributes = lp; return }
    // la TV quedó sola a otra frecuencia (TCL a 48 Hz): se pide la de ~60 Hz, primero la que la TV usa por defecto
    val modes = display.supportedModes
        .filter { it.physicalWidth == cur.physicalWidth && it.physicalHeight == cur.physicalHeight && abs(it.refreshRate - 60f) <= 1f }
    val m = modes.firstOrNull { abs(it.refreshRate - 59.94f) < 0.05f } ?: modes.firstOrNull() ?: return
    if (lp.preferredDisplayModeId != m.modeId) { lp.preferredDisplayModeId = m.modeId; activity.window.attributes = lp }
}
