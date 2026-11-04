package com.danilo.fluxiptv.data

import android.content.Context
import android.graphics.Bitmap
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File

/**
 * Fotos del último cuadro visto de cada canal (800×450, JPEG ~50 KB). Le dan imagen al Inicio sin
 * gastar conexiones: se toman del video que ya se está viendo.
 */
object Thumbs {
    private const val MAX_FILES = 80
    private const val MAX_AGE_MS = 24 * 3_600_000L

    private val _changes = MutableStateFlow(0L)
    val changes: StateFlow<Long> = _changes

    private fun dir(ctx: Context) = File(ctx.filesDir, "thumbs")

    private fun file(ctx: Context, pid: Long, sid: String) =
        File(dir(ctx), "${pid}_${sid.replace(Regex("[^A-Za-z0-9_.-]"), "_")}.jpg")

    /** La foto del canal si es de las últimas 24 h */
    fun fresh(ctx: Context, pid: Long, sid: String): File? =
        file(ctx, pid, sid).takeIf { it.exists() && System.currentTimeMillis() - it.lastModified() < MAX_AGE_MS }

    /** Guarda la foto (en un hilo de fondo); descarta cuadros negros (canal cargando o sin señal) */
    fun save(ctx: Context, pid: Long, sid: String, bmp: Bitmap) {
        try {
            if (isBlank(bmp)) return
            val d = dir(ctx).apply { mkdirs() }
            val tmp = File(d, "tmp_${System.nanoTime()}.jpg")
            tmp.outputStream().use { bmp.compress(Bitmap.CompressFormat.JPEG, 78, it) }
            tmp.renameTo(file(ctx, pid, sid))
            prune(d)
            _changes.value = System.currentTimeMillis()
        } catch (_: Exception) {
        } finally { bmp.recycle() }
    }

    private fun isBlank(bmp: Bitmap): Boolean {
        val small = Bitmap.createScaledBitmap(bmp, 16, 9, true)
        var lum = 0.0; var min = 1.0; var max = 0.0
        for (y in 0 until 9) for (x in 0 until 16) {
            val c = small.getPixel(x, y)
            val l = (0.299 * ((c shr 16) and 0xFF) + 0.587 * ((c shr 8) and 0xFF) + 0.114 * (c and 0xFF)) / 255.0
            lum += l; if (l < min) min = l; if (l > max) max = l
        }
        if (small !== bmp) small.recycle()
        // casi todo negro, o un solo color plano (pantalla de "sin señal")
        return lum / 144 < 0.05 || max - min < 0.04
    }

    private fun prune(d: File) {
        val all = d.listFiles { f -> f.name.endsWith(".jpg") }?.sortedByDescending { it.lastModified() } ?: return
        all.drop(MAX_FILES).forEach { it.delete() }
        all.filter { it.name.startsWith("tmp_") }.forEach { it.delete() }
    }
}
