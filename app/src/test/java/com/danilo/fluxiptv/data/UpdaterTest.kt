package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class UpdaterTest {
    private val hash = "a".repeat(64)
    private val url = "https://github.com/galazdanilo-dot/FluxReproductor/releases/download/v0.27/Flux-Reproductor.apk"
    private fun release(tag: String = "v0.27", asset: String = "Flux-Reproductor.apk", link: String = url, digest: String = "\"sha256:$hash\"") =
        """{"tag_name":"$tag","draft":false,"prerelease":false,"body":"- Novedad","assets":[
           {"name":"notas.txt","browser_download_url":"https://github.com/x"},
           {"name":"$asset","browser_download_url":"$link","digest":$digest}]}"""

    @Test fun readsTheGithubRelease() {
        assertEquals(Updater.Info("0.27", url, "- Novedad", hash), Updater.parse(release()))
    }

    @Test fun releaseWithoutTheApkIsIgnored() { assertNull(Updater.parse(release(asset = "otro.zip"))) }

    @Test fun apkFromAnotherSiteIsIgnored() {
        assertNull(Updater.parse(release(link = "https://example.com/Flux-Reproductor.apk")))
    }

    @Test fun apkThatCannotBeVerifiedIsIgnored() { assertNull(Updater.parse(release(digest = "null"))) }

    @Test fun versionsCompareAsNumbers() {
        assertTrue(Updater.isNewer("0.27", "0.26"))
        assertTrue(Updater.isNewer("0.100", "0.99"))
        assertTrue(Updater.isNewer("1.0", "0.99"))
        assertTrue(Updater.isNewer("0.27.1", "0.27"))
        assertFalse(Updater.isNewer("0.26", "0.26"))
        assertFalse(Updater.isNewer("0.9", "0.26"))
        assertFalse(Updater.isNewer("0.27", "0.27.0"))
        assertFalse(Updater.isNewer("prueba", "0.26"))
    }

    @Test fun laterWaitsADayButANewerOneIsShown() {
        val h = 3_600_000L
        assertFalse(Updater.shouldAsk("0.27", snoozed = "0.27", at = 0, now = 5 * h))
        assertTrue(Updater.shouldAsk("0.27", snoozed = "0.27", at = 0, now = 25 * h))
        assertTrue(Updater.shouldAsk("0.28", snoozed = "0.27", at = 0, now = 5 * h))
        assertTrue(Updater.shouldAsk("0.27", snoozed = null, at = 0, now = 5 * h))
    }
}
