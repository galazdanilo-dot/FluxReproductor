package com.danilo.fluxiptv

import com.danilo.fluxiptv.data.ForYou
import com.danilo.fluxiptv.data.HomeRows
import com.danilo.fluxiptv.data.StreamLite
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class HomeRowsTest {
    @Test fun defaultIsAllVisibleInDefaultOrder() {
        val rows = HomeRows.parse("")
        assertEquals(HomeRows.all.map { it.first }, rows.map { it.first })
        assertTrue(rows.all { it.second })
        assertEquals("team", rows.first().first)
    }

    @Test fun teamAlwaysFirstEvenWithOldSavedOrder() {
        // orden guardado antes, con «Tu equipo» más abajo: igual va primero
        assertEquals("team", HomeRows.visible("rec,cont,team,matches").first())
        assertEquals(listOf("team", "rec", "cont", "newEp", "news", "matches"), HomeRows.parse("rec,cont,team,matches").take(6).map { it.first })
        // si se ocultó, sigue oculta
        assertFalse("team" in HomeRows.visible("rec,-team"))
    }

    @Test fun savedOrderAndHiddenAreKept() {
        val rows = HomeRows.parse("team,-rec,cont")
        assertEquals(listOf("team", "rec", "cont"), rows.take(3).map { it.first })
        assertFalse(rows[1].second)
        // las que faltaban (filas nuevas) quedan al final, visibles
        assertEquals(HomeRows.all.size, rows.size)
        assertTrue(rows.drop(3).all { it.second })
    }

    @Test fun unknownKeysDropped() {
        assertFalse(HomeRows.parse("zzz,team").any { it.first == "zzz" })
    }

    @Test fun roundTripAndVisible() {
        val rows = HomeRows.parse("team,-rec")
        assertEquals(rows, HomeRows.parse(HomeRows.encode(rows)))
        assertFalse("rec" in HomeRows.visible(HomeRows.encode(rows)))
        assertEquals("team", HomeRows.visible(HomeRows.encode(rows)).first())
    }

    @Test fun toggleAndMove() {
        val rows = HomeRows.parse("")
        val t = HomeRows.toggle(rows, "rec")
        assertFalse(t.first { it.first == "rec" }.second)
        val m = HomeRows.move(rows, "cont", -1)
        assertEquals(listOf("team", "cont", "rec"), m.take(3).map { it.first })
        assertEquals(rows, HomeRows.move(rows, "team", -1))
    }
}

class ForYouTest {
    private fun s(id: String, genre: String?, cat: String = "c", rating: String? = null) = StreamLite(id, genre, cat, rating)

    @Test fun picksSameGenresBestRatedFirstWithoutSeedsOrExcluded() {
        val all = listOf(
            s("a", "Acción, Drama"), s("b", "Acción", rating = "6.0"), s("c", "Acción", rating = "8.1"),
            s("d", "Comedia", rating = "9.0"), s("e", "Drama", rating = "7.0"), s("f", "Acción", rating = "9.5"),
        )
        val out = ForYou.pick(seeds = listOf(all[0]), all = all, exclude = setOf("f"), n = 10)
        // Acción y Drama pesan 1 cada una: c (8.1) y e (7.0) y b (6.0); nada de comedia, ni la semilla ni lo excluido
        assertEquals(listOf("c", "e", "b"), out)
    }

    @Test fun moreWatchedGenreWeighsMore() {
        val all = listOf(s("s1", "Terror"), s("s2", "Terror"), s("s3", "Drama"), s("x", "Drama", rating = "9.9"), s("y", "Terror", rating = "5.0"))
        assertEquals(listOf("y", "x"), ForYou.pick(listOf(all[0], all[1], all[2]), all, emptySet(), 10))
    }

    @Test fun withoutGenreUsesCategory() {
        val all = listOf(s("a", null, "accion"), s("b", null, "accion"), s("c", null, "drama"))
        assertEquals(listOf("b"), ForYou.pick(listOf(all[0]), all, emptySet(), 10))
    }

    @Test fun emptySeedsGiveNothing() {
        assertTrue(ForYou.pick(emptyList(), listOf(s("a", "Acción")), emptySet(), 10).isEmpty())
    }

    @Test fun limitN() {
        val all = (1..30).map { s("m$it", "Acción") }
        assertEquals(5, ForYou.pick(listOf(all[0]), all, emptySet(), 5).size)
    }
}
