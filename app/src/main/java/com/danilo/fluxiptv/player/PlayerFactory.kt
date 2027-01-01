package com.danilo.fluxiptv.player

import android.content.Context
import androidx.annotation.OptIn
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.MediaMetadata
import androidx.media3.common.MimeTypes
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.HttpDataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.DefaultMediaSourceFactory
import androidx.media3.exoplayer.upstream.DefaultLoadErrorHandlingPolicy
import androidx.media3.exoplayer.upstream.LoadErrorHandlingPolicy
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import com.danilo.fluxiptv.data.BufferProfile
import com.danilo.fluxiptv.data.Net

/** Tipo de contenedor que se le fuerza al reproductor (para el fallback automático). */
enum class StreamHint { AUTO, HLS, PROGRESSIVE }

@OptIn(UnstableApi::class)
object PlayerFactory {
    /** Memoria del buffer del último reproductor creado (el registro de diagnóstico lee cuánto usa) */
    @Volatile var lastAllocator: androidx.media3.exoplayer.upstream.DefaultAllocator? = null

    fun build(
        ctx: Context, profile: String, userAgent: String, handleAudioFocus: Boolean = true, fastStart: Boolean = false,
    ): Pair<ExoPlayer, PlayerSource> {
        // internet vía OkHttp; en canales TS en vivo reconecta sin vaciar el buffer (ver PlayerSource)
        val dataSource = PlayerSource().apply { setUserAgent(userAgent) }

        val extractors = iptvExtractors()

        // DefaultDataSource: internet + archivos locales (grabaciones)
        val direct = androidx.media3.datasource.DefaultDataSource.Factory(ctx, dataSource.factory)
        // canales de portal (stalker://): el enlace se pide al portal al abrir, en el hilo de carga
        val anySource = androidx.media3.datasource.ResolvingDataSource.Factory(direct) { spec ->
            if (spec.uri.scheme != com.danilo.fluxiptv.data.StalkerApi.SCHEME) spec
            else {
                val orig = spec.uri.toString()
                val real = com.danilo.fluxiptv.data.StalkerLinks.resolve(orig)
                dataSource.aliases[real] = orig
                spec.withUri(android.net.Uri.parse(real))
            }
        }
        val mediaSourceFactory = DefaultMediaSourceFactory(anySource, extractors)
            .setLoadErrorHandlingPolicy(RetryPolicy())

        // EXTENSION_RENDERER_MODE_ON: usa los decodificadores del equipo y, si no puede con un
        // formato de audio (AC3/E-AC3/DTS típicos de IPTV), usa FFmpeg.
        val renderers = DefaultRenderersFactory(ctx)
            .setEnableDecoderFallback(true)
            .setExtensionRendererMode(DefaultRenderersFactory.EXTENSION_RENDERER_MODE_ON)

        val player = ExoPlayer.Builder(ctx, renderers)
            .setMediaSourceFactory(mediaSourceFactory)
            .setLoadControl(loadControl(profile, fastStart))
            .setAudioAttributes(
                AudioAttributes.Builder().setUsage(C.USAGE_MEDIA).setContentType(C.AUDIO_CONTENT_TYPE_MOVIE).build(),
                handleAudioFocus, // en multi-vista va en false: si no, cada cuadro pausaría al otro
            )
            .setHandleAudioBecomingNoisy(true)
            .setWakeMode(C.WAKE_MODE_NETWORK)
            .setSeekBackIncrementMs(10_000)
            .setSeekForwardIncrementMs(10_000)
            .build()
        return player to dataSource
    }

    /**
     * Buffer. Clave contra los cortes en vivo: después de un corte, NO volver a reproducir
     * hasta juntar un colchón decente (bufferForPlaybackAfterRebuffer alto). Así un microcorte
     * del servidor no se convierte en "cargando… reproduce 1 s… cargando…".
     */
    private fun loadControl(profile: String, fastStart: Boolean): DefaultLoadControl {
        // min, max, para arrancar, para volver tras un corte (ms)
        // En vivo los datos llegan a velocidad real: el colchón con que se retoma tras un corte es el
        // margen que queda contra el siguiente tirón del servidor. Con poco colchón (5 s) la imagen
        // se pegaba "cada rato". El vigilante ya no corta mientras se recupera, así que es seguro.
        // canales inestables: tras un corte no se espera todo el colchón objetivo (12-15 s congelado era lo peor
        // que se veía en ESPN AR, que llega justo a velocidad real); el resto se junta andando más lento
        val rebuffer = when (profile) {
            BufferProfile.HIGH -> 8_000
            BufferProfile.MAX -> 10_000
            else -> liveCushionMs(profile)
        }
        val (min, max, play) = when (profile) {
            BufferProfile.LOW -> listOf(15_000, 40_000, 1_500)
            // canales inestables: se parte con más reserva (como TiviMate). Sin reproducir más lento para
            // juntarla (en la TV TCL se veía en cámara lenta), la reserva con que parte es la que hay: con 7 s
            // un silencio de 5 s del servidor (ESPN CL) la dejaba en 2 s, se reconectaba y quedaba un hueco
            // (corte de ~10 s y audio desfasado). Al conectar el servidor manda una ráfaga (~15 Mbps): son
            // pocos segundos más de espera. «Alto» también 12 s: con 9 s la Mi Box quedaba con 5-6 s.
            BufferProfile.HIGH -> listOf(40_000, 120_000, 12_000)
            BufferProfile.MAX -> listOf(50_000, 150_000, 12_000)
            else -> listOf(25_000, 70_000, 2_500)
        }
        // arranque rápido: el canal parte apenas hay 1 s de imagen (tras un corte se sigue exigiendo el colchón).
        // No en canales ya marcados como inestables (buffer alto/máximo): con 1 s se cortaban al toque y
        // quedaban pegados juntando los 12 s que se exigen tras un corte (medido en ESPN AR).
        val unstable = profile == BufferProfile.HIGH || profile == BufferProfile.MAX
        val start = if (fastStart && !unstable) minOf(play, 1_000) else play
        val allocator = androidx.media3.exoplayer.upstream.DefaultAllocator(true, androidx.media3.common.C.DEFAULT_BUFFER_SEGMENT_SIZE)
        lastAllocator = allocator
        return DefaultLoadControl.Builder()
            .setAllocator(allocator)
            .setBufferDurationsMs(min, max, start, rebuffer)
            // tope de memoria: sin esto, en películas HD el buffer podía llegar a cientos de MB y la
            // Mi Box S (2 GB de RAM) se ponía lenta / se congelaba por falta de memoria
            .setTargetBufferBytes(64 * 1024 * 1024)
            .setPrioritizeTimeOverSizeThresholds(false)
            .setBackBuffer(10_000, true)
            .build()
    }

    /**
     * Lector de streams TS ajustado a IPTV (lo mismo que hacen TiviMate/VLC):
     * - ALLOW_NON_IDR_KEYFRAMES: muchos canales no marcan bien sus cuadros clave; sin esto el
     *   reproductor espera uno "perfecto" y el canal tarda en partir o queda en negro/congelado.
     * - DETECT_ACCESS_UNITS: separa bien los cuadros aunque el servidor no los delimite.
     */
    private fun iptvExtractors(): DefaultExtractorsFactory = DefaultExtractorsFactory()
        .setConstantBitrateSeekingEnabled(true)
        .setTsExtractorFlags(
            DefaultTsPayloadReaderFactory.FLAG_ALLOW_NON_IDR_KEYFRAMES or
                DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS
        )

    /**
     * Colchón que se busca mantener en canales en vivo (ms): se exige tras un corte y, si el canal
     * partió con menos (cambio rápido), se junta de a poco reproduciendo un 4 % más lento.
     */
    fun liveCushionMs(profile: String): Int = when (profile) {
        BufferProfile.LOW -> 4_000
        BufferProfile.HIGH -> 12_000
        BufferProfile.MAX -> 15_000
        else -> 8_000
    }

    /**
     * Reserva que se va juntando en vivo reproduciendo un 4 % más lento, ya andando (más que la que se
     * exige tras un corte: esa se espera con la imagen detenida). Medido en la TV: los servidores mandan
     * a velocidad real, así que la reserva se quedaba clavada en la meta de 8 s, y un silencio de 5 s del
     * servidor (ESPN AR) bastaba para cortar. Con 18 s aguanta eso sin acercarse al salto al vivo (30 s).
     */
    fun liveTargetMs(profile: String): Int = when (profile) {
        BufferProfile.LOW -> 8_000
        BufferProfile.HIGH -> 25_000
        BufferProfile.MAX -> 30_000
        else -> 18_000
    }

    /** Reproduce desde el timeshift (archivo local), empezando en el byte [offset]. */
    fun timeshiftSource(ts: Timeshift, offset: Long, title: String): androidx.media3.exoplayer.source.MediaSource {
        val item = MediaItem.Builder().setUri("timeshift://live?off=$offset")
            .setMimeType(MimeTypes.VIDEO_MP2T)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
            .build()
        return androidx.media3.exoplayer.source.ProgressiveMediaSource.Factory(Timeshift.Source.Factory(ts), iptvExtractors())
            .createMediaSource(item)
    }

    fun mediaItem(url: String, hint: StreamHint, title: String, liveOffsetMs: Long = 12_000): MediaItem {
        val b = MediaItem.Builder().setUri(url)
            .setMediaMetadata(MediaMetadata.Builder().setTitle(title).build())
        val lower = url.lowercase().substringBefore('?')
        when {
            hint == StreamHint.HLS -> b.setMimeType(MimeTypes.APPLICATION_M3U8)
            hint == StreamHint.PROGRESSIVE -> b.setMimeType(MimeTypes.VIDEO_MP2T)
            lower.endsWith(".m3u8") || lower.endsWith(".m3u") -> b.setMimeType(MimeTypes.APPLICATION_M3U8)
            lower.endsWith(".mpd") -> b.setMimeType(MimeTypes.APPLICATION_MPD)
            // canal de portal: el enlace es TS y se conoce recién al abrir
            // (películas y episodios: el tipo de archivo se reconoce al abrir)
            lower.startsWith("${com.danilo.fluxiptv.data.StalkerApi.SCHEME}://") && "fluxvod" !in lower -> b.setMimeType(MimeTypes.VIDEO_MP2T)
        }
        // HLS en vivo: distancia al borde según el ajuste "Retraso del vivo",
        // sin acelerar la reproducción (eso vaciaba el buffer).
        b.setLiveConfiguration(
            MediaItem.LiveConfiguration.Builder()
                .setTargetOffsetMs(liveOffsetMs)
                .setMinPlaybackSpeed(1f)
                .setMaxPlaybackSpeed(1f)
                .build()
        )
        return b.build()
    }

    /**
     * Reintenta segmentos/conexiones antes de que sea un error visible. En vivo, un 404 de
     * un segmento es normal (aún no se publica), así que solo se rinde ante 401/403.
     */
    private class RetryPolicy : DefaultLoadErrorHandlingPolicy(8) {
        override fun getRetryDelayMsFor(info: LoadErrorHandlingPolicy.LoadErrorInfo): Long {
            val e = info.exception
            if (e is HttpDataSource.InvalidResponseCodeException && e.responseCode in listOf(401, 403)) {
                return C.TIME_UNSET
            }
            // película/episodio que ya no existe en el servidor: reintentar no sirve (y el vigilante de
            // "sin datos" lo reiniciaba antes de rendirse: quedaba reconectando para siempre)
            if (e is HttpDataSource.InvalidResponseCodeException && MovedVod.gone(e.responseCode) &&
                MovedVod.isVodUrl(info.loadEventInfo.uri.path.orEmpty())) return C.TIME_UNSET
            if (e is androidx.media3.common.ParserException) return C.TIME_UNSET
            // 407: la cuenta no deja otra conexión. Que lo decida el reproductor (volver a la versión que
            // andaba); reintentar aquí, sin que nadie se entere, tenía el canal 16 s en negro (Canal 13, 27/11)
            if (Patience4k.connectionBusy(e)) return C.TIME_UNSET
            // canal en vivo que el servidor dice que no existe: un reintento y luego el reproductor decide
            // (otro formato u otra versión, ver LiveGone); antes eran 8 reintentos y el vigilante encima
            if (e is HttpDataSource.InvalidResponseCodeException && MovedVod.gone(e.responseCode) &&
                !LiveGone.retryLive404(info.errorCount)) return C.TIME_UNSET
            return minOf(info.errorCount * 500L, 3_000L)
        }
    }
}
