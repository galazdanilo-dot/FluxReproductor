package com.danilo.fluxiptv

/** Lo que distingue a Flux Reproductor (antes Flux 2) de Flux (antes Flux IPTV) para que ambas convivan en el mismo equipo. */
object AppIdentity {
    const val DEEP_LINK_SCHEME = "flux2"
    const val NSD_TYPE = "_flux2tv._tcp."
    const val NSD_NAME_PREFIX = "Flux Reproductor · "
}
