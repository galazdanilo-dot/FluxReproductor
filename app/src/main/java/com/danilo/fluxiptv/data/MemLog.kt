package com.danilo.fluxiptv.data

import android.content.Context
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Registro de memoria para cazar los cierres por falta de memoria (TCL, 2 GB: el 14/11 el sistema
 * cerró Flux 3 veces seguidas con ~1 GB ocupado, sin poder ver qué lo causó).
 *
 * Cada 5 s mide la memoria del proceso (barato: /proc/self/statm y los contadores del heap) y la
 * anota cada 30 s, o en cada medición si pasa de 350 MB o creció más de 60 MB. También anota los
 * avisos de memoria baja del sistema. Va a logcat (FluxMem) y a un archivo que se lee por ADB:
 *   adb shell cat /sdcard/Android/data/com.danilo.fluxiptv/files/memlog.txt
 * No guarda direcciones, cuentas ni nombres de listas.
 */
object MemLog {
    private const val MAX_BYTES = 400 * 1024
    private var file: File? = null
    private var lastRss = 0L
    private var lastWrite = 0L
    @Volatile var screen: String = "-"

    /** Qué está haciendo la app (lo pone quien sabe: actualización de lista, guía…) */
    @Volatile var task: () -> String = { "" }

    fun start(ctx: Context) {
        file = ctx.getExternalFilesDir(null)?.let { File(it, "memlog.txt") }
        write("inicio de la app (versión ${runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull()})")
        Thread({
            while (true) {
                // con la memoria nativa alta se mide cada 1 s (los cierres llegan en ~10 s)
                val wait = if (android.os.Debug.getNativeHeapAllocatedSize() > 200L * 1024 * 1024) 1_000L else 5_000L
                try { Thread.sleep(wait); sample() } catch (_: InterruptedException) { return@Thread } catch (_: Throwable) {}
            }
        }, "FluxMem").apply { isDaemon = true; priority = Thread.MIN_PRIORITY }.start()
    }

    private fun sample() {
        val rss = rssMb()
        val now = System.currentTimeMillis()
        val big = rss >= 350 || rss - lastRss >= 60
        if (big || now - lastWrite >= 30_000) write(line(rss))
        lastRss = rss
        val native = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
        if (native >= 250 && now - lastStacks >= 3_000 && stacksLeft > 0) { lastStacks = now; stacksLeft--; stacks() }
    }

    private var lastStacks = 0L
    private var stacksLeft = 6                 // por arranque: suficiente para ver qué corre sin llenar el archivo

    /** Qué código está corriendo cuando la memoria nativa se dispara (solo hilos ocupados) */
    private fun stacks() {
        val sb = StringBuilder("hilos ocupados:")
        for ((t, st) in Thread.getAllStackTraces()) {
            if (t.state != Thread.State.RUNNABLE || st.isEmpty() || t === Thread.currentThread()) continue
            val top = st[0].toString()
            if (top.contains("nativePollOnce") || top.contains("socketRead") || top.contains("epoll")) continue
            sb.append("\n  [").append(t.name).append("]")
            st.take(18).forEach { sb.append("\n    ").append(it) }
        }
        write(sb.toString())
    }

    fun trim(level: Int) = write("aviso del sistema: memoria baja (nivel $level) · ${line(rssMb())}")

    private fun line(rss: Long): String {
        val rt = Runtime.getRuntime()
        val java = (rt.totalMemory() - rt.freeMemory()) / (1024 * 1024)
        val native = android.os.Debug.getNativeHeapAllocatedSize() / (1024 * 1024)
        val t = runCatching { task() }.getOrDefault("")
        return "rss $rss MB · java $java MB · nativa $native MB · pantalla $screen" + if (t.isNotEmpty()) " · $t" else ""
    }

    private fun rssMb(): Long = try {
        val pages = File("/proc/self/statm").readText().trim().split(' ')[1].toLong()
        pages * 4096 / (1024 * 1024)
    } catch (_: Exception) { 0 }

    @Synchronized
    private fun write(msg: String) {
        lastWrite = System.currentTimeMillis()
        android.util.Log.i("FluxMem", msg)
        val f = file ?: return
        try {
            if (f.length() > MAX_BYTES) {
                // se queda con la segunda mitad (lo más reciente)
                val keep = f.readText().let { it.substring(it.length / 2) }
                f.writeText(keep.substringAfter('\n'))
            }
            val ts = SimpleDateFormat("dd/MM HH:mm:ss", Locale.US).format(Date())
            f.appendText("$ts $msg\n")
        } catch (_: Exception) {}
    }
}
