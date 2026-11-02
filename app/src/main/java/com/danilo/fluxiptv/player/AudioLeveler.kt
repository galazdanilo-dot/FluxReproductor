package com.danilo.fluxiptv.player

import android.media.audiofx.DynamicsProcessing
import android.os.Build

/**
 * "Volumen parejo entre canales": compresor + limitador sobre el audio del reproductor.
 * Sube lo que suena bajo y frena lo que suena fuerte, así no hay que tocar el volumen en cada canal.
 * Usa DynamicsProcessing (Android 9+). En equipos más antiguos simplemente no hace nada.
 */
class AudioLeveler {
    private var dp: DynamicsProcessing? = null
    private var session = 0

    fun attach(audioSessionId: Int) {
        if (Build.VERSION.SDK_INT < 28 || audioSessionId == 0 || audioSessionId == session) return
        release()
        session = audioSessionId
        try {
            val cfg = DynamicsProcessing.Config.Builder(
                DynamicsProcessing.VARIANT_FAVOR_FREQUENCY_RESOLUTION,
                2,      // canales
                false, 0, // ecualizador previo
                true, 1,  // compresor (1 banda, todo el espectro)
                false, 0, // ecualizador posterior
                true,     // limitador
            ).build()
            val band = DynamicsProcessing.MbcBand(
                true, 20_000f,   // activo, hasta 20 kHz
                15f, 400f,       // ataque / liberación (ms)
                3.5f, -30f, 8f,  // relación, umbral (dB), rodilla
                -90f, 1f,        // compuerta de ruido apagada
                0f, 9f,          // ganancia previa / ganancia de compensación (dB)
            )
            val mbc = DynamicsProcessing.Mbc(true, true, 1).apply { setBand(0, band) }
            val limiter = DynamicsProcessing.Limiter(true, true, 0, 1f, 80f, 10f, -3f, 0f)
            cfg.setMbcAllChannelsTo(mbc)
            cfg.setLimiterAllChannelsTo(limiter)
            dp = DynamicsProcessing(0, audioSessionId, cfg).apply { enabled = true }
        } catch (_: Exception) {
            dp = null   // algunos equipos no permiten efectos de audio: se sigue sin nivelar
        }
    }

    fun release() {
        try { dp?.release() } catch (_: Exception) {}
        dp = null
        session = 0
    }
}
