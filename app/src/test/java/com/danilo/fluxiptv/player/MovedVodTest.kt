package com.danilo.fluxiptv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MovedVodTest {
    @Test fun vodUrlsAreMoviesAndSeries() {
        assertTrue(MovedVod.isVodUrl("/movie/u/p/123.mkv"))
        assertTrue(MovedVod.isVodUrl("/series/u/p/55.mp4"))
        assertFalse(MovedVod.isVodUrl("/live/u/p/9.ts"))
        assertFalse(MovedVod.isVodUrl("/hls/seg-404.ts"))
    }

    @Test fun goneIs404Or410() {
        assertTrue(MovedVod.gone(404)); assertTrue(MovedVod.gone(410))
        assertFalse(MovedVod.gone(403)); assertFalse(MovedVod.gone(500))
    }

    @Test fun picksSameNameWithNewId() {
        val c = listOf("1" to "Avatar (2009)", "77" to "Avatar (2009) 4K", "78" to "Avatar: El camino del agua 4K")
        // Avatar 4K cambió de número: 12 -> 77
        assertEquals("77", MovedVod.pick("Avatar (2009) 4K", "12", c))
        assertEquals("77", MovedVod.pick("  avatar (2009) 4k ", "12", c))
    }

    @Test fun noPickWhenOnlySameIdOrNoExactName() {
        assertNull(MovedVod.pick("Avatar (2009) 4K", "77", listOf("77" to "Avatar (2009) 4K")))
        assertNull(MovedVod.pick("Avatar (2009) 4K", "12", listOf("1" to "Avatar (2009)")))
    }

    @Test fun progressKeyMovesToNewId() {
        assertEquals("movie:77", MovedVod.newKey("movie:12", "77"))
    }
}
