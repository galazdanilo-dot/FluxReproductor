package com.danilo.fluxiptv.data.cloud

import com.danilo.fluxiptv.data.UserStore.Profile
import com.danilo.fluxiptv.data.cloud.SyncPlan.Mark
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncPlanTest {
    private fun m(at: Long, sig: String, gone: Boolean = false) = Mark(at, sig, gone)
    private fun plan(local: Map<String, Mark>, base: Map<String, Mark>, remote: Map<String, Mark>, mayDelete: (String) -> Boolean = { true }) =
        SyncPlan.plan(local, base, remote, mayDelete)

    @Test fun nothingNewDoesNothing() {
        val s = mapOf("a" to m(5, "x"))
        assertTrue(plan(s, s, emptyMap()).empty)
        assertTrue("lo que yo mismo subí", plan(s, s, s).empty)
    }

    @Test fun mostRecentWins() {
        val base = mapOf("a" to m(5, "x"))
        assertEquals(listOf("a"), plan(mapOf("a" to m(9, "y")), base, mapOf("a" to m(7, "z"))).push)
        assertEquals(listOf("a"), plan(mapOf("a" to m(6, "y")), base, mapOf("a" to m(7, "z"))).pull)
        assertEquals(listOf("a"), plan(base, base, mapOf("a" to m(7, "z"))).pull)
    }

    @Test fun differentTitlesDoNotStepOnEachOther() {
        val p = plan(mapOf("a" to m(9, "y")), emptyMap(), mapOf("b" to m(9, "z")))
        assertEquals(listOf("a"), p.push); assertEquals(listOf("b"), p.pull)
    }

    @Test fun deletedStaysDeleted() {
        val s = mapOf("a" to m(5, "x"))
        assertEquals(listOf("a"), plan(emptyMap(), s, emptyMap()).erase)
        assertEquals("borrado en el otro equipo", listOf("a"), plan(s, s, mapOf("a" to m(8, "", true))).pull)
        // ya borrado en los dos lados: ni vuelve ni se repite
        assertTrue(plan(emptyMap(), mapOf("a" to m(8, "", true)), mapOf("a" to m(8, "", true))).empty)
        // lo volví a agregar después
        assertEquals(listOf("a"), plan(mapOf("a" to m(9, "x")), mapOf("a" to m(8, "", true)), emptyMap()).push)
        // lo borré aquí, pero el otro lo cambió después de lo último que vi
        assertEquals(listOf("a"), plan(emptyMap(), s, mapOf("a" to m(9, "y"))).pull)
    }

    @Test fun removingAListDoesNotEraseTheCloud() {
        assertTrue(plan(emptyMap(), mapOf("a" to m(5, "x")), emptyMap()) { false }.empty)
    }

    @Test fun wrongClockCannotWinForever() {
        // TV adelantada un año: se corrige con la hora del servidor y nunca queda en el futuro
        val year = 365L * 86_400_000
        assertEquals(1000L, SyncPlan.serverTime(1000 + year, -year, 2000))
        assertEquals(2000L, SyncPlan.serverTime(5000, 0, 2000))
    }

    @Test fun profilesJoinByName() {
        val local = listOf(Profile(0, "Principal", false, 0), Profile(1, "Ana", false, 1), Profile(2, "Niños", true, 2))
        val remote = mapOf("main" to "Principal", "r1" to " ana ", "r2" to "Beto")
        val j = SyncPlan.joinProfiles(local, emptyMap(), remote) { "nuevo" }
        assertEquals(mapOf(0L to "main", 1L to "r1", 2L to "nuevo"), j)
        // ya enlazado: aunque cambie de nombre sigue siendo el mismo
        assertEquals("r1", SyncPlan.joinProfiles(listOf(Profile(1, "Anita", false, 1)), mapOf(1L to "r1"), remote) { "nuevo" }[1L])
        // dos con el mismo nombre no caen en el mismo
        assertEquals(setOf("r1", "nuevo"), SyncPlan.joinProfiles(listOf(Profile(1, "Ana", false, 1), Profile(3, "Ana", false, 1)), emptyMap(), remote) { "nuevo" }.values.toSet())
    }

    @Test fun recentsMixWithoutRepeating() {
        assertEquals(listOf("a", "b", "c"), SyncPlan.mixRecents(listOf("a", "b"), listOf("b", "c"), 20))
        assertEquals(2, SyncPlan.mixRecents(listOf("a", "b"), listOf("c"), 2).size)
    }
}
