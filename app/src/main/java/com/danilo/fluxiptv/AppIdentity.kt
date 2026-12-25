package com.danilo.fluxiptv

/** Lo que distingue a esta edición (Flux Reproductor o Flux Familia) para que convivan en el mismo equipo. Se define en build.gradle.kts */
object AppIdentity {
    const val FAMILY = BuildConfig.FAMILY
    val NAME = if (FAMILY) "Flux Familia" else "Flux Reproductor"
    const val DEEP_LINK_SCHEME = BuildConfig.SCHEME
    const val NSD_TYPE = BuildConfig.SERVICE
    val NSD_NAME_PREFIX = "$NAME · "
}
