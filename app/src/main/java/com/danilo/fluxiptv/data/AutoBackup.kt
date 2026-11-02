package com.danilo.fluxiptv.data

import android.app.backup.BackupManager
import com.danilo.fluxiptv.FluxApp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Copia de seguridad automática con la cuenta Google del equipo (Android Backup):
 * se guarda un archivo pequeño con listas, ajustes, favoritos y categorías. Si se reinstala la app
 * (o se instala en otro equipo con la misma cuenta), se restaura sola al abrirla.
 */
object AutoBackup {
    private fun file(app: FluxApp) = File(app.filesDir, "flux_backup.txt")

    suspend fun save(app: FluxApp) = withContext(Dispatchers.IO) {
        try {
            if (app.db.playlists().all().isEmpty()) return@withContext
            val code = ConfigTransfer.export(app)
            val f = file(app)
            if (f.exists() && f.readText() == code) return@withContext
            f.writeText(code)
            BackupManager(app).dataChanged()   // avisa a Android que hay datos nuevos para respaldar
        } catch (_: Exception) {}
    }

    /** Si no hay listas pero existe un respaldo, lo restaura. Devuelve true si restauró algo. */
    suspend fun restoreIfEmpty(app: FluxApp): Boolean = withContext(Dispatchers.IO) {
        try {
            if (app.db.playlists().all().isNotEmpty()) return@withContext false
            val f = file(app)
            if (!f.exists()) return@withContext false
            ConfigTransfer.import(app, f.readText()) > 0
        } catch (_: Exception) { false }
    }
}
