package com.danilo.fluxiptv

import com.danilo.fluxiptv.data.RemoteServer
import com.danilo.fluxiptv.data.Updater
import org.junit.Assert.assertEquals
import org.junit.Test

class AppIdentityTest {
    @Test fun remoteServerPortTest() { assertEquals(8794, RemoteServer.PORT) }
    @Test fun deepLinkSchemeTest() { assertEquals("flux2", AppIdentity.DEEP_LINK_SCHEME) }
    @Test fun nsdTypeIsOwn() { assertEquals("_flux2tv._tcp.", AppIdentity.NSD_TYPE) }
    @Test fun updatesComeFromOwnRepo() { assertEquals("galazdanilo-dot/FluxReproductor", Updater.REPO) }
}
