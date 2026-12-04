package com.danilo.fluxiptv.data

import android.content.Context
import android.net.Uri
import android.os.Build
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.toBitmap
import androidx.tvprovider.media.tv.PreviewChannel
import androidx.tvprovider.media.tv.PreviewChannelHelper
import androidx.tvprovider.media.tv.PreviewProgram
import androidx.tvprovider.media.tv.TvContractCompat
import androidx.tvprovider.media.tv.WatchNextProgram
import com.danilo.fluxiptv.R
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Fila "Flux · Favoritos" en la pantalla de inicio de Android TV (Android 8+).
 * Cada favorito en vivo aparece como tarjeta; al elegirla se abre el canal directo.
 */
object TvHome {
    /** Enlace del encabezado de la fila en el inicio de Android TV (abre esta app, no Flux). */
    const val HOME_LINK = "${com.danilo.fluxiptv.AppIdentity.DEEP_LINK_SCHEME}://home"

    private const val PREFS = "tvhome"

    fun supported(ctx: Context): Boolean =
        Build.VERSION.SDK_INT >= 26 && ctx.packageManager.hasSystemFeature("android.software.leanback")

    /** Enlace que abre un canal: flux://play?pid=1&cat=xx&sid=yy */
    fun deepLink(pid: Long, categoryId: String, streamId: String): Uri =
        Uri.Builder().scheme(com.danilo.fluxiptv.AppIdentity.DEEP_LINK_SCHEME).authority("play")
            .appendQueryParameter("pid", pid.toString())
            .appendQueryParameter("cat", categoryId)
            .appendQueryParameter("sid", streamId)
            .build()

    suspend fun sync(ctx: Context, pid: Long, favorites: List<Stream>) = withContext(Dispatchers.IO) {
        if (!supported(ctx)) return@withContext
        try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val helper = PreviewChannelHelper(ctx)
            var channelId = sp.getLong("channel", -1L)
            if (channelId != -1L && helper.getPreviewChannel(channelId) == null) channelId = -1L
            if (channelId == -1L) {
                val logo = ContextCompat.getDrawable(ctx, R.drawable.ic_launcher)!!.toBitmap(256, 256)
                val channel = PreviewChannel.Builder()
                    .setDisplayName("Flux · Favoritos")
                    .setAppLinkIntentUri(Uri.parse(HOME_LINK))
                    .setLogo(logo)
                    .build()
                channelId = helper.publishChannel(channel)
                sp.edit().putLong("channel", channelId).apply()
                // el primer canal de la app se puede mostrar sin preguntar al usuario
                TvContractCompat.requestChannelBrowsable(ctx, channelId)
            }
            // reemplazar los programas por los favoritos actuales
            sp.getStringSet("programs", emptySet()).orEmpty().forEach { id ->
                try { helper.deletePreviewProgram(id.toLong()) } catch (_: Exception) {}
            }
            val ids = HashSet<String>()
            favorites.take(30).forEachIndexed { i, s ->
                val b = PreviewProgram.Builder()
                    .setChannelId(channelId)
                    .setType(TvContractCompat.PreviewPrograms.TYPE_CHANNEL)
                    .setTitle(s.name)
                    .setDescription("Canal ${s.num}")
                    .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_16_9)
                    .setIntentUri(deepLink(pid, s.categoryId, s.streamId))
                    .setInternalProviderId(s.streamId)
                    .setWeight(1000 - i)
                s.logo?.let { b.setPosterArtUri(Uri.parse(it)) }
                ids += helper.publishPreviewProgram(b.build()).toString()
            }
            sp.edit().putStringSet("programs", ids).apply()
        } catch (_: Exception) {
            // algunos launchers (o sin soporte de canales) fallan: no es crítico
        }
    }

    /** Lo que reanuda una película o episodio: flux2://resume?pid=1&key=movie:123 */
    fun resumeLink(pid: Long, key: String): Uri =
        Uri.Builder().scheme(com.danilo.fluxiptv.AppIdentity.DEEP_LINK_SCHEME).authority("resume")
            .appendQueryParameter("pid", pid.toString())
            .appendQueryParameter("key", key)
            .build()

    /** Una película o episodio a medias para «Continuar viendo» de Google TV */
    data class Resume(val key: String, val title: String, val poster: String?, val positionMs: Long, val durationMs: Long, val updatedAt: Long)

    /**
     * Fila «Continuar viendo» del inicio de Google TV (Watch Next): las películas y episodios a medias,
     * con su portada y avance; al elegirlos siguen donde quedaron. Google TV ya no muestra filas propias
     * de las apps (la de Favoritos solo se ve en el inicio clásico de Android TV).
     */
    suspend fun syncWatchNext(ctx: Context, pid: Long, items: List<Resume>) = withContext(Dispatchers.IO) {
        if (!supported(ctx)) return@withContext
        try {
            val sp = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            val cr = ctx.contentResolver
            sp.getStringSet("watchnext", emptySet()).orEmpty().forEach { id ->
                runCatching { cr.delete(TvContractCompat.buildWatchNextProgramUri(id.toLong()), null, null) }
            }
            val ids = HashSet<String>()
            items.take(10).forEach { r ->
                val movie = r.key.contains("movie")
                val b = WatchNextProgram.Builder()
                    .setWatchNextType(TvContractCompat.WatchNextPrograms.WATCH_NEXT_TYPE_CONTINUE)
                    .setType(if (movie) TvContractCompat.PreviewPrograms.TYPE_MOVIE else TvContractCompat.PreviewPrograms.TYPE_TV_EPISODE)
                    .setTitle(r.title)
                    .setLastEngagementTimeUtcMillis(r.updatedAt)
                    .setLastPlaybackPositionMillis(r.positionMs.toInt())
                    .setIntentUri(resumeLink(pid, r.key))
                    .setInternalProviderId(r.key)
                    .setPosterArtAspectRatio(TvContractCompat.PreviewPrograms.ASPECT_RATIO_2_3)
                if (r.durationMs > 0) b.setDurationMillis(r.durationMs.toInt())
                r.poster?.let { b.setPosterArtUri(Uri.parse(it)) }
                val uri = cr.insert(TvContractCompat.WatchNextPrograms.CONTENT_URI, b.build().toContentValues())
                uri?.let { ids += android.content.ContentUris.parseId(it).toString() }
            }
            sp.edit().putStringSet("watchnext", ids).apply()
            android.util.Log.i("FluxHome", "Continuar viendo de Google TV: ${ids.size} de ${items.size}")
        } catch (e: Exception) {
            android.util.Log.i("FluxHome", "Continuar viendo de Google TV no disponible: ${e.message}")
        }
    }
}
