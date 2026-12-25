package com.danilo.fluxiptv

import com.danilo.fluxiptv.data.RemoteServer
import com.danilo.fluxiptv.data.TvHome
import com.danilo.fluxiptv.player.FluxLink
import org.junit.Assert.assertEquals
import org.junit.Test

/** Flux Familia no choca con Flux Reproductor en la misma TV */
class AppIdentityTest {
    @Test fun hasItsOwnName() { assertEquals("com.danilo.fluxfamilia", BuildConfig.APPLICATION_ID); assertEquals("Flux Familia", AppIdentity.NAME) }
    @Test fun usesOtherPorts() { assertEquals(8796, RemoteServer.PORT) }   // Reproductor usa 8794 y 8795
    @Test fun homeRowOpensThisApp() = assertEquals("fluxfamilia://home", TvHome.HOME_LINK)
    @Test fun findsItsOwnTvsOnly() {
        assertEquals(true, FluxLink.isOwnService("._fluxfamtv._tcp"))
        assertEquals(false, FluxLink.isOwnService("._flux2tv._tcp"))
    }
}
