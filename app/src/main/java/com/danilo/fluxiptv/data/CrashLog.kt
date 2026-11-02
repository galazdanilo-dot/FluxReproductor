package com.danilo.fluxiptv.data

import android.content.Context
import android.os.Build
import android.util.Log
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Guarda qué pasó cuando la app se cierra sola, para poder corregirlo */
object CrashLog {
    /**
     * Para tareas en segundo plano: si fallan por algo inesperado (base de datos ocupada, red
     * cortada a mitad de una lectura…), el error se anota en el registro del sistema y la app
     * sigue funcionando, en vez de cerrarse entera.
     */
    val background = kotlinx.coroutines.CoroutineExceptionHandler { _, e ->
        android.util.Log.w("Flux", "Tarea en segundo plano falló (ignorada)", e)
    }

    private fun file(ctx: Context) = File(ctx.filesDir, "crash_log.txt")

    fun install(ctx: Context) {
        val app = ctx.applicationContext
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            try { save(app, e) } catch (_: Exception) {}
            prev?.uncaughtException(t, e)
        }
    }

    private fun save(ctx: Context, e: Throwable) {
        val ver = try { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName } catch (_: Exception) { "?" }
        val entry = buildString {
            append("=== ").append(SimpleDateFormat("dd/MM/yyyy HH:mm:ss", Locale.US).format(Date())).append(" ===\n")
            append("Flux ").append(ver).append(" · ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            append(" · Android ").append(Build.VERSION.RELEASE).append('\n')
            append(Log.getStackTraceString(e).lines().take(40).joinToString("\n")).append("\n\n")
        }
        val f = file(ctx)
        val old = if (f.exists()) f.readText() else ""
        f.writeText((entry + old).take(30_000))
        ctx.getSharedPreferences("flux", Context.MODE_PRIVATE).edit().putBoolean("crashPending", true).commit()
    }

    fun read(ctx: Context): String = file(ctx).takeIf { it.exists() }?.readText().orEmpty()

    /** ¿Hubo un cierre desde la última vez que se miró? */
    fun pending(ctx: Context) = ctx.getSharedPreferences("flux", Context.MODE_PRIVATE).getBoolean("crashPending", false)

    fun markSeen(ctx: Context) = ctx.getSharedPreferences("flux", Context.MODE_PRIVATE).edit().putBoolean("crashPending", false).apply()

    fun clear(ctx: Context) { file(ctx).delete(); markSeen(ctx) }
}
