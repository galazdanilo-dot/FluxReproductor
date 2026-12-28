package com.danilo.fluxiptv.player

import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.XtreamApi
import com.danilo.fluxiptv.ui.VodLang
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VodBackupTest {
    private fun s(pid: Long, name: String) = Stream(pid, Kind.MOVIE, "$pid", name, null, "1", null, null, 0, 0, null, null, null, null, 0)
    private val tags = { s: Stream -> listOf("Latino", "Castellano", "Dual").filter { it in s.name } }

    @Test fun whenToLook() {
        assertTrue(VodBackup.shouldLook(1, played = false, tryingFormat = false))
        assertFalse(VodBackup.shouldLook(2, played = true, tryingFormat = false)); assertTrue(VodBackup.shouldLook(3, played = true, tryingFormat = false))
        assertFalse(VodBackup.shouldLook(3, played = false, tryingFormat = true))
    }

    @Test fun keepsYourLanguage() {
        val all = listOf(s(1, "Dune Castellano"), s(2, "Dune"), s(3, "Dune Latino"), s(4, "Dune Dual"), s(5, "Dune Latino"))
        // el 5 está en el servidor que falla: al final
        assertEquals(listOf(3L, 2L, 4L, 5L), VodBackup.order(all, listOf("Latino"), null, tags) { it.playlistId == 5L }.map { it.playlistId })
        // no se sabe en qué idioma se veía: el que elegiste en la ficha
        assertEquals(listOf(3L, 5L, 4L, 2L), VodBackup.order(all, emptyList(), VodLang.LAT, tags) { false }.map { it.playlistId })
        assertEquals(5, VodBackup.order(all, emptyList(), null, tags) { false }.size)
    }

    @Test fun findsTheSameEpisode() {
        fun e(n: Int, d: String?) = XtreamApi.Episode("$n", 1, n, "", null, null, null, d)
        val info = XtreamApi.SeriesInfo(null, null, mapOf(1 to listOf(e(1, "00:44:00"), e(3, "01:28:00"))))
        assertEquals(1, VodBackup.episode(info, 1, 3, 0)!!.second)
        assertNull(VodBackup.episode(info, 1, 2, 0)); assertNull(VodBackup.episode(info, 2, 1, 0))
        // dura el doble: son dos episodios juntos
        assertNull(VodBackup.episode(info, 1, 3, 44 * 60_000L))
        assertEquals("a.tv", VodBackup.host("http://A.tv:8080/x")); assertNull(VodBackup.host(null))
    }
}
