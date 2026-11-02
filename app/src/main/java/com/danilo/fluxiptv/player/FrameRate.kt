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
class FrameRateMatcher(private val activity: Activity, private val onChange: (String) -> Unit) : VideoFrameMetadataListener {
    private val main = Handler(Looper.getMainLooper())
    private val times = LongArray(48)
    private var count = 0
    @Volatile private var decided = false

    /** Llamar al cambiar de canal o película. */
    fun reset() { count = 0; decided = false }

    override fun onVideoFrameAboutToBeRendered(
        presentationTimeUs: Long, releaseTimeNs: Long, format: Format, mediaFormat: MediaFormat?,
    ) {
        if (decided) return
        if (format.frameRate > 1f) { decide(format.frameRate); return }
        // sin dato en el stream: se mide con las marcas de tiempo de los cuadros
        if (count < times.size) { times[count++] = presentationTimeUs; return }
        val sorted = times.sortedArray()
        val diffs = (1 until sorted.size).map { sorted[it] - sorted[it - 1] }.filter { it in 5_000..60_000 }.sorted()
        if (diffs.size < 10) { count = 0; return }
        val median = diffs[diffs.size / 2]
        decide(1_000_000f / median)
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
        val wanted: List<Float> = when {
            fps in 23.0f..24.5f -> listOf(fps, 24f, 48f)          // películas
            fps in 24.5f..25.5f -> listOf(50f, 25f)
            fps in 28.0f..30.5f -> listOf(fps * 2, 60f, 30f)
            fps in 47.0f..51.0f -> listOf(50f)
            fps in 55.0f..61.0f -> listOf(fps, 60f)
            else -> emptyList()
        }
        val target = wanted.firstNotNullOfOrNull { w -> sameRes.minByOrNull { abs(it.refreshRate - w) }?.takeIf { abs(it.refreshRate - w) < 0.6f } }
            ?: return
        val label = "AFR: ${fps.let { (it * 100).roundToInt() / 100f }} fps → ${target.refreshRate.roundToInt()} Hz"
        if (target.modeId == cur.modeId) { onChange(label); return }
        val lp = activity.window.attributes
        lp.preferredDisplayModeId = target.modeId
        activity.window.attributes = lp
        onChange(label)
    }
}
