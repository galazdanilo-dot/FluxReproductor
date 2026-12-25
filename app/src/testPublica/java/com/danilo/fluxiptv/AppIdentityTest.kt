package com.danilo.fluxiptv

import com.danilo.fluxiptv.data.RemoteServer
import com.danilo.fluxiptv.data.Updater
import org.junit.Assert.assertEquals
import org.junit.Test

class AppIdentityTest {
    @Test fun remoteServerPortTest() { assertEquals(8794, RemoteServer.PORT) }
    @Test fun deepLinkSchemeTest() { assertEquals("flux2", AppIdentity.DEEP_LINK_SCHEME) }
    @Test fun nsdTypeIsOwn() { assertEquals("_flux2tv._tcp.", AppIdentity.NSD_TYPE) }
    @Test fun homeRowOpensThisApp() = assertEquals("flux2://home", com.danilo.fluxiptv.data.TvHome.HOME_LINK)
    @Test fun findsItsOwnTvsOnly() {
        assertEquals(true, com.danilo.fluxiptv.player.FluxLink.isOwnService("._flux2tv._tcp"))
        assertEquals(false, com.danilo.fluxiptv.player.FluxLink.isOwnService("._fluxfamtv._tcp"))
    }
    /** La cuenta es solo de Flux Familia: aquí no van ni las claves */
    @Test fun hasNoAccounts() { assertEquals("", BuildConfig.FB_KEY + BuildConfig.FB_PROJECT + BuildConfig.GOOGLE_TV_ID + BuildConfig.GOOGLE_TV_SECRET) }
    @Test fun updatesComeFromOwnRepo() { assertEquals("galazdanilo-dot/FluxReproductor", Updater.REPO) }
}
