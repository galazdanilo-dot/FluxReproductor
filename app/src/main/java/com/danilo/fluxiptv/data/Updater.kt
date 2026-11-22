package com.danilo.fluxiptv.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Actualizaciones sin Play Store: la app lee un pequeño archivo JSON publicado en internet
 *   { "versionCode": 2, "versionName": "1.1", "apk": "https://…/flux.apk", "notes": "Novedades…" }
 * Si hay una versión mayor, descarga el APK y abre el instalador de Android.
 */
object Updater {
    /** Archivo de versión publicado en GitHub; se usa si en Ajustes no se escribió otra URL */
    /** Flux 2 no busca ni instala versiones: cualquier URL (p. ej. la de Flux) instalaría la otra app. */
    const val ENABLED = false
    const val DEFAULT_URL = ""  // Flux 2: sin actualizaciones automáticas (antes apuntaba al repo de Flux)

    data class Info(val versionCode: Long, val versionName: String, val apkUrl: String, val notes: String)

    fun currentVersionCode(ctx: Context): Long {
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        return if (Build.VERSION.SDK_INT >= 28) pi.longVersionCode else @Suppress("DEPRECATION") pi.versionCode.toLong()
    }

    fun currentVersionName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    /** Devuelve la info si hay una versión más nueva, o null si ya está al día */
    suspend fun check(ctx: Context, url: String): Info? = withContext(Dispatchers.IO) {
        val json = Net.api.newCall(Request.Builder().url(url).header("Cache-Control", "no-cache").build()).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("No se pudo leer el archivo de versión (${r.code})")
            r.body!!.string()
        }
        val o = JSONObject(json)
        val info = Info(
            versionCode = o.getLong("versionCode"),
            versionName = o.optString("versionName", o.getLong("versionCode").toString()),
            apkUrl = o.getString("apk"),
            notes = o.optString("notes"),
        )
        if (info.versionCode > currentVersionCode(ctx)) info else null
    }

    /** Descarga el APK informando el progreso (0..1) */
    suspend fun download(ctx: Context, info: Info, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, "flux-${info.versionName}.apk")
        Net.api.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("Error al descargar (${r.code})")
            val body = r.body!!
            val total = body.contentLength()
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        }
        file
    }

    /** ¿Android permite que esta app instale APKs? (Android 8+ lo pide una vez) */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun openInstallPermission(ctx: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            ctx.startActivity(
                Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, Uri.parse("package:${ctx.packageName}"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
            )
        }
    }

    fun install(ctx: Context, apk: File) {
        // nunca instalar el APK de otra app (por ejemplo Flux IPTV encima de Flux 2)
        val pkg = ctx.packageManager.getPackageArchiveInfo(apk.path, 0)?.packageName
        if (pkg != ctx.packageName) throw IllegalStateException("El archivo descargado es de otra app ($pkg)")
        val uri = FileProvider.getUriForFile(ctx, "${ctx.packageName}.files", apk)
        ctx.startActivity(
            Intent(Intent.ACTION_VIEW)
                .setDataAndType(uri, "application/vnd.android.package-archive")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        )
    }
}
