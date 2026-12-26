package com.danilo.fluxiptv.data

import android.content.Context
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Formato de los canales en vivo de Xtream */
object LiveFormat {
    const val TS = "ts"
    const val HLS = "m3u8"
}

/** Cuánto atrás del vivo se reproduce (más atrás = más colchón contra cortes) */
object LiveDelay {
    const val MIN = "minimo"
    const val NORMAL = "normal"
    const val SAFE = "seguro"

    /** distancia objetivo al borde del vivo en HLS (ms) */
    fun targetOffsetMs(d: String) = when (d) { MIN -> 6_000L; SAFE -> 20_000L; else -> 12_000L }

    /** atraso EXTRA tolerado antes de saltar solo al vivo (ms) */
    fun autoJumpMs(d: String) = when (d) { MIN -> 15_000L; SAFE -> 45_000L; else -> 30_000L }
}

/** Perfiles de buffer del reproductor */
object BufferProfile {
    const val LOW = "bajo"       // cambio de canal más rápido
    const val NORMAL = "normal"
    const val HIGH = "alto"      // conexiones inestables
    const val MAX = "maximo"     // conexiones muy malas
}

data class Settings(
    val activePlaylistId: Long = -1,
    val liveFormat: String = LiveFormat.TS,
    val bufferProfile: String = BufferProfile.NORMAL,
    val userAgent: String = DEFAULT_UA,
    val refreshHours: Int = 12,
    val epgRefreshHours: Int = 12,
    /** completar con la guía pública de internet los canales que las listas traen sin guía */
    val webGuide: Boolean = true,
    val autoFallbackFormat: Boolean = true,
    val liveDelay: String = LiveDelay.NORMAL,
    val autoLive: Boolean = true,
    val updateUrl: String = "",
    val theme: String = "neon",
    /** "auto" (liviano en equipos de 2 GB o menos), "lite" o "full" */
    val performance: String = "auto",
    val tmdbKey: String = "",
    /** reproducir en miniatura el canal enfocado (TV) */
    val preview: Boolean = false,
    /** volumen parejo entre canales (compresor) */
    val leveler: Boolean = true,
    /** si un canal se corta mucho, pasar solo a otra calidad del mismo canal */
    val autoBackup: Boolean = true,
    /** DNS de Cloudflare (por si el proveedor de internet bloquea o resuelve lento) */
    val secureDns: Boolean = false,
    /** Pausar TV en vivo: "pause" (al pausar), "always" (siempre, permite retroceder), "off" */
    val timeshift: String = "pause",
    /** Ajuste automático de cuadros (cambia la TV a 50/60 Hz según el canal) */
    val afr: Boolean = false,
    /** Arranque rápido al cambiar de canal */
    val fastZap: Boolean = true,
    /** Hora de la app: "chile" (America/Santiago, siempre) o "device" (la del equipo) */
    val timeZone: String = "chile",
    /** Al abrir la app, ir directo al último canal visto */
    val startLast: Boolean = false,
    /** clave API de OpenSubtitles.com (subtítulos descargables) */
    val subsKey: String = "",
    /** películas y series: subtítulos en español solos (los del video o, si no trae, de OpenSubtitles) */
    val autoSubs: Boolean = false,
    /** equipos favoritos, separados por coma ("Colo-Colo, Chile") */
    val myTeams: String = "",
    /** filas de Inicio en orden ("team,-rec,cont": "-" = oculta); vacío = el orden por defecto */
    val homeRows: String = "",
) {
    companion object {
        /** Muchos proveedores bloquean el agente de ExoPlayer; este funciona con casi todos. */
        const val DEFAULT_UA = "VLC/3.0.20 LibVLC/3.0.20"
    }
}

/** Aplica la zona horaria elegida a toda la app (guía, agenda, reloj, recordatorios, repeticiones). */
object AppTime {
    private val deviceTz: java.util.TimeZone = java.util.TimeZone.getDefault()
    fun apply(mode: String) {
        java.util.TimeZone.setDefault(if (mode == "device") deviceTz else java.util.TimeZone.getTimeZone("America/Santiago"))
    }
}

class Prefs(ctx: Context) {
    private val sp = ctx.getSharedPreferences("flux", Context.MODE_PRIVATE)
    private val _state = MutableStateFlow(read())
    val state: StateFlow<Settings> = _state.asStateFlow()
    val current: Settings get() = _state.value

    private fun read() = Settings(
        activePlaylistId = sp.getLong("active", -1),
        liveFormat = sp.getString("liveFormat", LiveFormat.TS)!!,
        bufferProfile = sp.getString("buffer", BufferProfile.NORMAL)!!,
        userAgent = sp.getString("ua", Settings.DEFAULT_UA)!!,
        refreshHours = sp.getInt("refreshH", 12),
        epgRefreshHours = sp.getInt("epgRefreshH", 12),
        webGuide = sp.getBoolean("webGuide", true),
        autoFallbackFormat = sp.getBoolean("fallback", true),
        liveDelay = sp.getString("liveDelay", LiveDelay.NORMAL)!!,
        autoLive = sp.getBoolean("autoLive", true),
        updateUrl = sp.getString("updateUrl", "")!!,
        theme = sp.getString("theme", "neon")!!,
        performance = sp.getString("performance", "auto")!!,
        tmdbKey = sp.getString("tmdbKey", "")!!,
        preview = sp.getBoolean("preview", false),
        leveler = sp.getBoolean("leveler", true),
        autoBackup = sp.getBoolean("autoBackup", true),
        secureDns = sp.getBoolean("secureDns", false),
        timeshift = sp.getString("timeshift", "pause")!!,
        afr = sp.getBoolean("afr", false),
        fastZap = sp.getBoolean("fastZap", true),
        timeZone = sp.getString("timeZone", "chile")!!,
        startLast = sp.getBoolean("startLast", false),
        subsKey = sp.getString("subsKey", "")!!,
        autoSubs = sp.getBoolean("autoSubs", false),
        myTeams = sp.getString("myTeams", "")!!,
        homeRows = sp.getString("homeRows", "")!!,
    )

    fun update(block: (Settings) -> Settings) {
        val s = block(_state.value)
        sp.edit()
            .putLong("active", s.activePlaylistId)
            .putString("liveFormat", s.liveFormat)
            .putString("buffer", s.bufferProfile)
            .putString("ua", s.userAgent.ifBlank { Settings.DEFAULT_UA })
            .putInt("refreshH", s.refreshHours)
            .putInt("epgRefreshH", s.epgRefreshHours)
            .putBoolean("webGuide", s.webGuide)
            .putBoolean("fallback", s.autoFallbackFormat)
            .putString("liveDelay", s.liveDelay)
            .putBoolean("autoLive", s.autoLive)
            .putString("updateUrl", s.updateUrl.trim())
            .putString("theme", s.theme)
            .putString("performance", s.performance)
            .putString("tmdbKey", s.tmdbKey.trim())
            .putBoolean("preview", s.preview)
            .putBoolean("leveler", s.leveler)
            .putBoolean("autoBackup", s.autoBackup)
            .putBoolean("secureDns", s.secureDns)
            .putString("timeshift", s.timeshift)
            .putBoolean("afr", s.afr)
            .putBoolean("fastZap", s.fastZap)
            .putString("timeZone", s.timeZone)
            .putBoolean("startLast", s.startLast)
            .putString("subsKey", s.subsKey.trim())
            .putBoolean("autoSubs", s.autoSubs)
            .putString("myTeams", s.myTeams.trim())
            .putString("homeRows", s.homeRows)
            .apply()
        if (s.timeZone != _state.value.timeZone) AppTime.apply(s.timeZone)
        _state.value = s
    }
}
