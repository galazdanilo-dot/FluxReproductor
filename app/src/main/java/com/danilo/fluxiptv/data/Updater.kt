package com.danilo.fluxiptv.data

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File

/**
 * Actualizaciones sin Play Store: la última versión publicada en GitHub. Flux Familia no usa la «última», que es la
 * pública: tiene una publicación propia y fija («familia»), que se reemplaza en cada versión. Se descarga
 * desde la app, se comprueba su huella SHA-256 y se abre el instalador de Android (que siempre pide confirmar).
 * El origen es fijo: ninguna dirección guardada puede hacer que se instale otra app.
 */
object Updater {
    const val REPO = "galazdanilo-dot/FluxReproductor"
    private const val FAMILY_TAG = "familia"
    private fun latest(family: Boolean) = "https://api.github.com/repos/$REPO/releases/" + if (family) "tags/$FAMILY_TAG" else "latest"
    private fun apk(family: Boolean) = if (family) "Flux-Familia.apk" else "Flux-Reproductor.apk"
    /** Cada cuánto se pregunta a GitHub */
    private const val EVERY = 6 * 3_600_000L
    private const val SNOOZE = 24 * 3_600_000L

    data class Info(val versionName: String, val apkUrl: String, val notes: String, val sha256: String)

    fun currentVersionName(ctx: Context): String =
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"

    /** Respuesta de GitHub; null si no trae el APK de esta app o no se puede comprobar */
    fun parse(json: String, family: Boolean = com.danilo.fluxiptv.AppIdentity.FAMILY): Info? {
        val o = JSONObject(json)
        if ((o.getString("tag_name") == FAMILY_TAG) != family) return null
        val assets = o.optJSONArray("assets") ?: return null
        val a = (0 until assets.length()).map { assets.getJSONObject(it) }.firstOrNull { it.optString("name") == apk(family) } ?: return null
        val url = a.optString("browser_download_url")
        val hash = a.optString("digest").removePrefix("sha256:")
        if (!url.startsWith("https://github.com/$REPO/releases/download/") || hash.length != 64) return null
        // la familiar lleva la versión en el título: «Flux Familia 0.32»
        return Info(if (family) o.optString("name").substringAfterLast(' ') else o.getString("tag_name").removePrefix("v"), url, o.optString("body").trim(), hash)
    }

    /** "0.27" es más nueva que "0.26" y "0.100" más que "0.99" */
    fun isNewer(published: String, installed: String): Boolean {
        fun parts(v: String): List<Int>? { return v.split('.').map { it.toIntOrNull() ?: return null } }
        val p = parts(published) ?: return false
        val i = parts(installed) ?: return false
        for (n in 0 until maxOf(p.size, i.size)) {
            val d = (p.getOrNull(n) ?: 0) - (i.getOrNull(n) ?: 0)
            if (d != 0) return d > 0
        }
        return false
    }

    /** «Más tarde» espera un día, salvo que salga otra versión */
    fun shouldAsk(version: String, snoozed: String?, at: Long, now: Long): Boolean = version != snoozed || now - at >= SNOOZE

    private fun sp(ctx: Context) = ctx.getSharedPreferences("ghupdate", Context.MODE_PRIVATE)

    fun snooze(ctx: Context, info: Info) =
        sp(ctx).edit().putString("snoozed", info.versionName).putLong("snoozedAt", System.currentTimeMillis()).apply()

    /** La versión nueva que hay que ofrecer, o null. [manual]: pregunta ahora y no toma en cuenta «Más tarde» */
    suspend fun check(ctx: Context, manual: Boolean): Info? = withContext(Dispatchers.IO) {
        val sp = sp(ctx)
        val now = System.currentTimeMillis()
        val saved = sp.getString("json", null)
        val json = if (!manual && saved != null && now - sp.getLong("at", 0) in 0 until EVERY) saved
        else Net.api.newCall(Request.Builder().url(latest(com.danilo.fluxiptv.AppIdentity.FAMILY)).header("Accept", "application/vnd.github+json").build()).execute().use { r ->
            if (!r.isSuccessful) throw java.io.IOException("GitHub respondió ${r.code}")
            r.body!!.string()
        }.also { sp.edit().putString("json", it).putLong("at", now).apply() }
        parse(json)?.takeIf { isNewer(it.versionName, currentVersionName(ctx)) }
            ?.takeIf { manual || shouldAsk(it.versionName, sp.getString("snoozed", null), sp.getLong("snoozedAt", 0), now) }
    }

    /** Descarga el APK informando el progreso (0..1) y comprueba que llegó completo y es el publicado */
    suspend fun download(ctx: Context, info: Info, onProgress: (Float) -> Unit): File = withContext(Dispatchers.IO) {
        val dir = File(ctx.cacheDir, "updates").apply { mkdirs(); listFiles()?.forEach { it.delete() } }
        val file = File(dir, "flux-${info.versionName}.apk")
        val md = java.security.MessageDigest.getInstance("SHA-256")
        Net.api.newCall(Request.Builder().url(info.apkUrl).build()).execute().use { r ->
            if (!r.isSuccessful) throw IllegalStateException("Error al descargar (${r.code})")
            val body = r.body!!
            val total = body.contentLength()
            body.byteStream().use { input ->
                file.outputStream().use { out ->
                    val buf = ByteArray(64 * 1024)
                    var done = 0L
                    while (true) {
                        ensureActive()
                        val n = input.read(buf)
                        if (n < 0) break
                        out.write(buf, 0, n); md.update(buf, 0, n)
                        done += n
                        if (total > 0) onProgress(done.toFloat() / total)
                    }
                }
            }
        }
        if (!md.digest().joinToString("") { "%02x".format(it) }.equals(info.sha256, ignoreCase = true)) {
            file.delete()
            throw IllegalStateException("La descarga llegó dañada. Prueba de nuevo.")
        }
        file
    }

    /** ¿Android permite que esta app instale APKs? (Android 8+ lo pide una vez) */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    /** Abre el permiso «instalar apps desconocidas» de Flux; false si el equipo no tiene esa pantalla */
    fun openInstallPermission(ctx: Context): Boolean {
        val own = Uri.parse("package:${ctx.packageName}")
        for (i in listOf(Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES, own), Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES),
            Intent(Settings.ACTION_SECURITY_SETTINGS))) {
            try { ctx.startActivity(i.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)); return true } catch (_: Exception) {}
        }
        return false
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
