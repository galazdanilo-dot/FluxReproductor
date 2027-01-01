package com.danilo.fluxiptv.data

import com.danilo.fluxiptv.data.VodSource.Option
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VodSourceTest {
    @Test fun whenTheListLacksThem() {
        assertTrue(VodSource.lacks(PlaylistType.STALKER, 0, 0))
        assertTrue(VodSource.lacks(PlaylistType.M3U, 5, 0))
        // recién agregada, todavía cargando: se espera a las suyas
        assertFalse(VodSource.lacks(PlaylistType.XTREAM, 0, 0))
        assertFalse(VodSource.lacks(PlaylistType.XTREAM, 5, 10))
    }

    @Test fun picksTheBest() {
        val m3u = Option(1, false, 90_000, false); val bad = Option(2, true, 50_000, true)
        val small = Option(3, true, 5_000, false); val big = Option(4, true, 20_000, false); val none = Option(5, true, 0, false)
        val all = listOf(m3u, bad, small, big, none)
        assertEquals(4L, VodSource.pick(all, null)); assertEquals(4L, VodSource.pick(all, 0))
        assertEquals(3L, VodSource.pick(all, 3))
        // la elegida ya no trae o se borró: automática
        assertEquals(4L, VodSource.pick(all, 5)); assertEquals(4L, VodSource.pick(all, 99))
        assertEquals(2L, VodSource.pick(listOf(bad), null)); assertNull(VodSource.pick(listOf(none), null))
    }
}
