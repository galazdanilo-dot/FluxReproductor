package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StalkerApiTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()

    @Test fun macIsNormalized() {
        assertEquals("00:1A:79:00:00:02", StalkerApi.normalizeMac("00-1a-79-00-00-02"))
        assertEquals("00:1A:79:00:00:02", StalkerApi.normalizeMac("001A79000002"))
        assertEquals("00:1A:79:00:00:02", StalkerApi.normalizeMac(" 00:1a:79:00:00:02 "))
        assertNull(StalkerApi.normalizeMac("00:1A:79"))
        assertNull(StalkerApi.normalizeMac("ZZ1A79000002"))
    }

    @Test fun baseUrlVariants() {
        assertEquals("http://portal.test:80", StalkerApi.rootOf("http://portal.test:80/c/"))
        assertEquals("http://portal.test", StalkerApi.rootOf("portal.test/c"))
        assertEquals("http://portal.test", StalkerApi.rootOf("http://portal.test/"))
        val e = StalkerApi.endpoints("http://portal.test/c/")
        assertEquals(
            listOf(
                "http://portal.test/portal.php", "http://portal.test/c/portal.php",
                "http://portal.test/server/load.php", "http://portal.test/stalker_portal/server/load.php",
            ), e,
        )
    }

    @Test fun cleanNameRemovesSubscriptDigits() {
        assertEquals("|CL| CDF HD", StalkerApi.cleanName("|CL| CDF HD ₄₁₀₁₅₉"))
        assertEquals("ESPN HDᴾ", StalkerApi.cleanName("ESPN HDᴾ₄₀₀₂₄₆"))
        assertEquals("TNT Sports 3", StalkerApi.cleanName("TNT Sports  3"))
    }

    @Test fun genresSkipAllAndDecode() {
        val g = StalkerApi.readGenres(res("stalker_genres.json"))
        assertEquals(listOf("75", "135", "231"), g.map { it.first })
        assertEquals("CHiLE", g[0].second)
        assertEquals("F1🏁⭐TODAY⭐ EVENTS", g[2].second)
    }

    @Test fun channelsAndLinkFromFixtures() {
        val c = StalkerApi.readChannels(res("stalker_channels.json"))
        assertEquals(4, c.size)
        val cdf = c[1]
        assertEquals("|CL| CDF HD ₄₁₀₁₅₉", cdf.name)
        assertEquals("75", cdf.genreId)
        assertTrue(cdf.cmd.startsWith("ffmpeg http://localhost/ch/"))
        assertNull(cdf.xmltvId)
        assertEquals("The.Weather.Channel.HD.us2", c[0].xmltvId)
        assertEquals(1, c[0].number)
        assertEquals("http://portal.test:80/play/abc?ext=.ts", StalkerApi.readLink(res("stalker_link.json")))
        assertEquals("tok123", StalkerApi.readToken("""{"js":{"token":"tok123"}}"""))
        assertNull(StalkerApi.readToken("""{"js":[]}"""))
    }

    @Test fun libraryPutsOrphansInOtros() {
        val g = StalkerApi.readGenres(res("stalker_genres.json"))
        val c = StalkerApi.readChannels(res("stalker_channels.json"))
        val (cats, streams) = StalkerApi.toLibrary(7, 99, g, c)
        assertEquals(listOf("75", "135", "231", StalkerApi.OTHERS), cats.map { it.categoryId })
        assertEquals("Otros", cats.last().name)
        assertEquals(StalkerApi.OTHERS, streams[3].categoryId)
        assertEquals("|CL| CDF HD", streams[1].name)
        assertEquals("the.weather.channel.hd.us2", streams[0].epgId)
        assertNull(streams[1].epgId)
        assertTrue(streams.all { it.url!!.startsWith("stalker://7/") && it.kind == Kind.LIVE && it.gen == 99L })
        assertEquals(listOf(0, 1, 2, 3), streams.map { it.sortOrder })
    }

    @Test fun noOtrosWhenAllChannelsHaveCategory() {
        val g = StalkerApi.readGenres(res("stalker_genres.json"))
        val c = StalkerApi.readChannels(res("stalker_channels.json")).take(3)
        assertFalse(StalkerApi.toLibrary(7, 1, g, c).first.any { it.categoryId == StalkerApi.OTHERS })
    }

    @Test fun stalkerUrlRoundTrip() {
        val cmd = "ffmpeg http://localhost/ch/263037_?a=1&b=2"
        val u = StalkerApi.linkUrl(12, cmd)
        assertTrue(u.startsWith("stalker://12/"))
        assertEquals(12L to cmd, StalkerApi.parseLinkUrl(u))
        assertNull(StalkerApi.parseLinkUrl("http://x/y.ts"))
    }

    @Test fun profileBlocked() {
        assertEquals(StalkerApi.ProfileInfo(0, false), StalkerApi.readProfile(res("stalker_profile.json")))
        assertEquals(StalkerApi.ProfileInfo(0, true), StalkerApi.readProfile("""{"js":{"status":0,"blocked":"1"}}"""))
        assertEquals("July 9, 2027, 12:32 pm", StalkerApi.readExpiry("""{"js":{"phone":"July 9, 2027, 12:32 pm"}}"""))
    }

    @Test fun authFailureDetected() {
        assertTrue(StalkerApi.isAuthFailure(401, ""))
        assertTrue(StalkerApi.isAuthFailure(200, "Authorization failed."))
        assertTrue(StalkerApi.isAuthFailure(200, "{}"))
        assertFalse(StalkerApi.isAuthFailure(522, "error code: 522"))
        assertFalse(StalkerApi.isAuthFailure(200, """{"js":[]}"""))
    }

    @Test fun expiryToSeconds() {
        val utc = java.util.TimeZone.getTimeZone("UTC")
        assertEquals(1815136320L, StalkerApi.expirySeconds("July 9, 2027, 12:32 pm", utc))
        assertEquals(1815136320L, StalkerApi.expirySeconds("2027-07-09 12:32:00", utc))
        assertNull(StalkerApi.expirySeconds("Unlimited", utc))
    }

    @Test fun formBuildsStalkerPlaylist() {
        val p = StalkerApi.playlistFromForm("", " http://portal.test/c/ ", "001a79000001", "").getOrThrow()
        assertEquals("00:1A:79:00:00:01", p.username)
        assertEquals("", p.password)
        assertEquals(PlaylistType.STALKER, p.type)
        assertEquals("http://portal.test/c/", p.url)
        assertEquals("Portal", p.name)
        val bad = StalkerApi.playlistFromForm("x", "http://portal.test/c/", "001A79", "")
        assertEquals("La MAC debe tener 12 caracteres (0-9 y A-F)", bad.exceptionOrNull()?.message)
    }
}
