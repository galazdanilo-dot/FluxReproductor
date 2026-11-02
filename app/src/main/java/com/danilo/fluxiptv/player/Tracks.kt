package com.danilo.fluxiptv.player

import android.content.Context
import androidx.media3.common.C
import androidx.media3.common.Player
import androidx.media3.common.TrackSelectionOverride
import androidx.media3.common.Tracks
import java.util.Locale

/** Una pista elegible (audio o subtítulo) para el panel de la TV. */
data class TrackOpt(
    val label: String,
    val language: String?,
    val selected: Boolean,
    val group: Tracks.Group?,   // null = "Desactivados" (solo subtítulos)
    val index: Int,
)

/**
 * Pistas de audio y subtítulos manejables con el control remoto.
 * Recuerda el idioma elegido (ej.: español) y lo aplica solo en los próximos canales y películas.
 */
object TrackPrefs {
    private fun sp(ctx: Context) = ctx.getSharedPreferences("tracks", Context.MODE_PRIVATE)

    fun audioLang(ctx: Context): String? = sp(ctx).getString("audio", null)
    fun subLang(ctx: Context): String? = sp(ctx).getString("sub", null)
    fun subsOn(ctx: Context): Boolean = sp(ctx).getBoolean("subsOn", false)
    /** 0 = normal, 1 = grande, 2 = muy grande */
    fun subSize(ctx: Context): Int = sp(ctx).getInt("subSize", 0)

    fun setAudio(ctx: Context, lang: String?) = sp(ctx).edit().putString("audio", lang).apply()
    fun setSub(ctx: Context, lang: String?, on: Boolean) = sp(ctx).edit().putString("sub", lang).putBoolean("subsOn", on).apply()
    fun setSubSize(ctx: Context, size: Int) = sp(ctx).edit().putInt("subSize", size).apply()

    /** Aplica las preferencias guardadas al reproductor (al crearlo). */
    fun apply(ctx: Context, p: Player) {
        val b = p.trackSelectionParameters.buildUpon()
        audioLang(ctx)?.let { b.setPreferredAudioLanguage(it) }
        if (subsOn(ctx)) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, false)
            subLang(ctx)?.let { b.setPreferredTextLanguage(it) }
        } else {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
        }
        p.trackSelectionParameters = b.build()
    }

    fun list(p: Player?, type: Int): List<TrackOpt> {
        p ?: return emptyList()
        val out = ArrayList<TrackOpt>()
        val textDisabled = p.trackSelectionParameters.disabledTrackTypes.contains(C.TRACK_TYPE_TEXT)
        var anySelected = false
        p.currentTracks.groups.filter { it.type == type }.forEach { g ->
            for (i in 0 until g.length) {
                if (!g.isTrackSupported(i)) continue
                val f = g.getTrackFormat(i)
                val sel = g.isTrackSelected(i) && !(type == C.TRACK_TYPE_TEXT && textDisabled)
                if (sel) anySelected = true
                out += TrackOpt(label(f, out.size + 1, type), f.language, sel, g, i)
            }
        }
        if (type == C.TRACK_TYPE_TEXT && out.isNotEmpty())
            out.add(0, TrackOpt("Desactivados", null, !anySelected, null, -1))
        return out
    }

    fun select(ctx: Context, p: Player?, opt: TrackOpt, type: Int) {
        p ?: return
        val b = p.trackSelectionParameters.buildUpon()
        if (opt.group == null) {
            b.setTrackTypeDisabled(C.TRACK_TYPE_TEXT, true)
            setSub(ctx, subLang(ctx), false)
        } else {
            b.setTrackTypeDisabled(type, false)
            b.setOverrideForType(TrackSelectionOverride(opt.group.mediaTrackGroup, opt.index))
            if (type == C.TRACK_TYPE_AUDIO) {
                setAudio(ctx, opt.language)
                opt.language?.let { b.setPreferredAudioLanguage(it) }
            } else {
                setSub(ctx, opt.language, true)
                opt.language?.let { b.setPreferredTextLanguage(it) }
            }
        }
        p.trackSelectionParameters = b.build()
    }

    private fun label(f: androidx.media3.common.Format, n: Int, type: Int): String {
        val lang = f.language?.takeIf { it.isNotBlank() && it != "und" }?.let {
            Locale.forLanguageTag(it).getDisplayLanguage(Locale("es")).replaceFirstChar { c -> c.uppercase() }
                .ifBlank { it }
        }
        val parts = ArrayList<String>()
        parts += f.label?.takeIf { it.isNotBlank() } ?: lang ?: (if (type == C.TRACK_TYPE_AUDIO) "Audio $n" else "Subtítulo $n")
        if (f.label != null && lang != null && !f.label!!.contains(lang, ignoreCase = true)) parts += lang
        if (type == C.TRACK_TYPE_AUDIO) {
            when {
                f.channelCount >= 6 -> parts += "5.1"
                f.channelCount == 2 -> parts += "Estéreo"
            }
            f.sampleMimeType?.substringAfter('/')?.uppercase()?.let { m ->
                parts += when {
                    m.contains("MP4A") -> "AAC"
                    m.contains("AC3") && m.startsWith("E") -> "Dolby Digital+"
                    m.contains("AC3") -> "Dolby Digital"
                    else -> m
                }
            }
        }
        if ((f.selectionFlags and C.SELECTION_FLAG_FORCED) != 0) parts += "forzados"
        return parts.distinct().joinToString(" · ")
    }
}
