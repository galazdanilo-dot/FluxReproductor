package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.WatchProgress
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedProgressTest {
    private val min = 60_000L
    private fun w(pid: Long, key: String, title: String, pos: Long, dur: Long, at: Long) = WatchProgress(pid, key, title, pos * min, dur * min, at)
    private fun view(vararg l: WatchProgress) = SharedProgress.view(l.toList()) { it }

    @Test fun anEpisodeContinuesInAnotherList() {
        val v = view(w(1, "ep:10", "ES - Tulsa King (2022) · T4E3 Algo", 20, 44, 5))
        val r = v.last(2, "ep:77", SharedProgress.episode("Tulsa King", 4, 3), 45 * min)
        assertEquals(20 * min, r!!.pos)
        assertNull(v.last(2, "ep:78", SharedProgress.episode("Tulsa King", 4, 4)))
    }

    @Test fun theOtherNameOfTheShowCounts() {
        SharedProgress.Alias.clear()
        val v = view(w(1, "ep:10", "Dexter: Resurreccion · T1E4 Llamame", 2, 60, 5), w(2, "ep:3", "Dexter Resurrection · T1E2 Uno", 9, 60, 3))
        assertNull(v.last(2, "ep:5", SharedProgress.episode("Dexter: Resurrection (2025)", 1, 4)))
        // el nombre de la lista tiene que ser uno de los de TMDB
        assertFalse(SharedProgress.Alias.link(true, "Dexter", listOf("Dexter: Resurrección", "Dexter: Resurrection")))
        assertTrue(SharedProgress.Alias.link(true, "Dexter: Resurrection", listOf("Dexter: Resurrección", "Dexter: Resurrection")))
        assertFalse(SharedProgress.Alias.link(true, "Dexter: Resurrection", listOf("Dexter: Resurrección", "Dexter: Resurrection")))
        assertEquals(2 * min, v.last(2, "ep:5", SharedProgress.episode("Dexter: Resurrection (2025)", 1, 4))!!.pos)
        assertEquals(1, SharedProgress.unfinished(v).size)
        SharedProgress.Alias.clear()
    }

    @Test fun accentWrittenApartIsTheSameName() = assertEquals(matchKey("Dexter: Resurrección"), matchKey("Dexter: Resurreccio\u0301n"))

    @Test fun theLastThingYouDidWins() {
        val v = view(w(1, "movie:1", "Dune (2021)", 90, 100, 5), w(2, "movie:9", "LAT - Dune 4K", 30, 100, 9))
        assertEquals(30 * min, v.last(1, "movie:1", SharedProgress.movie("Dune (2021)"))!!.pos)
        // marcada como no vista después: vale para todas
        val u = view(w(1, "movie:1", "Dune (2021)", 100, 100, 5), w(2, "movie:9", "Dune", 0, 0, 9))
        assertNull(u.last(1, "movie:1", SharedProgress.movie("Dune (2021)"))!!.frac)
    }

    @Test fun otherMovieWithTheSameNameIsNotMixed() {
        val v = view(w(1, "movie:1", "Moana (2016)", 50, 107, 5))
        assertNull(v.last(2, "movie:2", SharedProgress.movie("Moana (2026)")))
        // dos episodios juntos en uno: dura el doble
        assertFalse(SharedProgress.same(null, 44 * min, null, 88 * min))
        assertTrue(SharedProgress.same(null, 44 * min, null, 46 * min))
        assertTrue(SharedProgress.same(null, 1, null, 88 * min))
    }

    @Test fun continueRowHasEachShowOnce() {
        val v = view(
            w(1, "ep:1", "Lost · T1E1 A", 10, 40, 1), w(1, "ep:2", "Lost · T1E2 B", 10, 40, 7),
            w(1, "movie:1", "Dune (2021)", 30, 150, 3), w(2, "movie:5", "Dune (2021)", 150, 150, 6),   // terminada en otra lista
            w(2, "movie:6", "Heat", 30, 150, 4), w(1, "rec:x.ts", "Grabación", 5, 60, 2),
        )
        assertEquals(listOf("ep:2", "movie:6", "rec:x.ts"), SharedProgress.unfinished(v).map { it.key })
    }

    @Test fun durations() {
        assertEquals(44 * min, SharedProgress.durationMs("00:44:00"))
        assertEquals(44 * min, SharedProgress.durationMs("0:44"))
        assertEquals(0, SharedProgress.durationMs("44 min")); assertEquals(0, SharedProgress.durationMs(null))
    }
}
