package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest

/**
 * Aviso de versión nueva: el APK se publica a mano en MediaFire (GitHub está suspendido) y al
 * reemplazarlo el enlace y el código de Downloader no cambian. MediaFire dice la huella SHA-256 del
 * archivo publicado; si no es la de esta app, hay otra versión. MediaFire no da un enlace de descarga
 * directo sin su página (lo arma con JavaScript), así que solo se avisa: se instala con Downloader.
 */
object MediaFireUpdate {
    const val DOWNLOADER_CODE = "7921370"
    private const val INFO = "https://www.mediafire.com/api/1.5/file/get_info.php?quick_key=4gxagujd6n0cnph&response_format=json"

    /**
     * ¿Avisar? y la huella publicada que queda como referencia de esta instalación.
     * [baseline] = lo publicado la primera vez que se miró con esta instalación (null = no se ha mirado):
     * así una versión instalada a mano que nunca se publicó (pruebas) no avisa por la que ya estaba arriba;
     * solo avisa cuando se publica otra después.
     */
    fun decide(own: String, published: String, baseline: String?): Pair<Boolean, String> = when {
        published.equals(own, ignoreCase = true) -> false to published
        baseline == null -> false to published
        published.equals(baseline, ignoreCase = true) -> false to baseline
        else -> true to baseline
    }

    fun publishedHash(json: String): String? =
        JSONObject(json).optJSONObject("response")?.optJSONObject("file_info")?.optString("hash")?.takeIf { it.length == 64 }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { i -> val b = ByteArray(64 * 1024); while (true) { val n = i.read(b); if (n < 0) break; md.update(b, 0, n) } }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** true si hay una versión publicada distinta de la instalada (máx. una consulta cada 6 h) */
    suspend fun check(ctx: Context, force: Boolean = false): Boolean = withContext(Dispatchers.IO) {
        val sp = ctx.getSharedPreferences("mfupdate", Context.MODE_PRIVATE)
        val pi = ctx.packageManager.getPackageInfo(ctx.packageName, 0)
        val installed = pi.lastUpdateTime
        // otra instalación: se olvida la referencia y la huella guardadas
        if (sp.getLong("installed", 0) != installed) sp.edit().clear().putLong("installed", installed).apply()
        if (!force && System.currentTimeMillis() - sp.getLong("at", 0) < 6 * 3_600_000L) return@withContext sp.getBoolean("newer", false)
        val own = sp.getString("own", null) ?: sha256(File(ctx.applicationInfo.sourceDir)).also { sp.edit().putString("own", it).apply() }
        val json = Net.api.newCall(Request.Builder().url(INFO).header("Cache-Control", "no-cache").build()).execute()
            .use { r -> if (r.isSuccessful) r.body?.string() else null } ?: return@withContext false
        val pub = publishedHash(json) ?: return@withContext false
        val (newer, base) = decide(own, pub, sp.getString("baseline", null))
        sp.edit().putString("baseline", base).putLong("at", System.currentTimeMillis()).putBoolean("newer", newer).apply()
        newer
    }
}
