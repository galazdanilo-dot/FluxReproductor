package com.danilo.fluxiptv.data

import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.fail
import org.junit.Before
import org.junit.Test

class StalkerLinksTest {
    private val portal = Playlist(id = 7, name = "Portal", type = PlaylistType.STALKER, url = "http://portal.test/c/", username = "00:1A:79:00:00:01")
    private val asked = ArrayList<String>()

    @Before fun setUp() {
        StalkerSessions.clear()
        StalkerSessions.http = PortalHttp { url, _, _ ->
            asked += url
            when {
                url.contains("action=handshake") -> 200 to """{"js":{"token":"T"}}"""
                url.contains("action=get_profile") -> 200 to """{"js":{"status":0}}"""
                url.contains("action=create_link") -> 200 to """{"js":{"cmd":"ffmpeg http://portal.test/play/ok?ext=.ts"}}"""
                else -> 404 to ""
            }
        }
        StalkerLinks.playlistOf = { id -> if (id == 7L) portal else null }
    }

    @After fun tearDown() {
        StalkerSessions.http = okHttpPortal
        StalkerSessions.clear()
    }

    @Test fun plainUrlUntouched() {
        assertEquals("http://x/y.ts", StalkerLinks.resolve("http://x/y.ts"))
        assertEquals(0, asked.size)
    }

    @Test fun stalkerUrlResolvedWithItsPlaylist() {
        val u = StalkerApi.linkUrl(7, "ffmpeg http://localhost/ch/263037_")
        assertEquals("http://portal.test/play/ok?ext=.ts", StalkerLinks.resolve(u))
        assertEquals(1, asked.count { it.contains("cmd=ffmpeg") && it.contains("263037_") })
    }

    @Test fun unknownPlaylistThrows() {
        try {
            StalkerLinks.resolve(StalkerApi.linkUrl(99, "ffmpeg http://localhost/ch/1_")); fail()
        } catch (e: StalkerException) {
            assertEquals("La lista del portal ya no existe", e.message)
        }
    }

    @Test fun freshLinkForAKnownPortalLink() {
        val orig = StalkerApi.linkUrl(7, "ffmpeg http://localhost/ch/263037_")
        val aliases = java.util.concurrent.ConcurrentHashMap(mapOf("http://portal.test/play/old?ext=.ts" to orig))
        assertEquals("http://portal.test/play/ok?ext=.ts", StalkerLinks.fresh("http://portal.test/play/old?ext=.ts", aliases))
        assertEquals(orig, aliases["http://portal.test/play/ok?ext=.ts"])
        assertEquals(null, StalkerLinks.fresh("http://x/y.ts", aliases))
    }
}
