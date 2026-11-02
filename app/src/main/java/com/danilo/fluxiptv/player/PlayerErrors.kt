package com.danilo.fluxiptv.player

import androidx.media3.common.PlaybackException

/* Textos de error del reproductor. Separado de PlayerActivity.kt. */

internal fun is4xx(e: PlaybackException) = httpCode(e) in 400..499
internal fun httpCode(e: PlaybackException): Int =
    (e.cause as? androidx.media3.datasource.HttpDataSource.InvalidResponseCodeException)?.responseCode ?: 0

internal fun describe(e: PlaybackException): String = when (e.errorCode) {
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_FAILED -> "sin conexión"
    PlaybackException.ERROR_CODE_IO_NETWORK_CONNECTION_TIMEOUT -> "el servidor no responde"
    PlaybackException.ERROR_CODE_IO_BAD_HTTP_STATUS -> "error HTTP ${httpCode(e)}"
    PlaybackException.ERROR_CODE_DECODER_INIT_FAILED,
    PlaybackException.ERROR_CODE_DECODING_FAILED -> "problema de decodificación"
    else -> e.errorCodeName.removePrefix("ERROR_CODE_").lowercase().replace('_', ' ')
}
