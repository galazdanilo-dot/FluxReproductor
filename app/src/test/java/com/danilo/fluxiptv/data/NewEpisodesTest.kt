package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class NewEpisodesTest {
    private fun eps(season: Int, n: IntRange) = n.map { NewEpisodes.code(season, it) }

    @Test fun firstTimeNothingIsNew() = assertEquals(0, NewEpisodes.update(null, eps(1, 1..8), 5)!!.fresh)

    @Test fun laterEpisodesAreNewUntilOpened() {
        val a = NewEpisodes.update(null, eps(1, 1..8), 1)
        val b = NewEpisodes.update(a, eps(1, 1..10), 2)!!
        assertEquals(2, b.fresh)
        // se siguen sumando, y mirar otra vez no los borra
        val c = NewEpisodes.update(b, eps(1, 1..10) + eps(2, 1..1), 3)!!
        assertEquals(3, c.fresh)
        val seen = NewEpisodes.opened(eps(1, 1..10) + eps(2, 1..1), c, 4)
        assertEquals(0, seen!!.fresh)
        assertEquals(0, NewEpisodes.update(seen, eps(1, 1..10) + eps(2, 1..1), 5)!!.fresh)
    }

    @Test fun anOldOneThatWasMissingIsNotNew() {
        val a = NewEpisodes.update(null, eps(2, 1..5), 1)
        assertEquals(0, NewEpisodes.update(a, eps(1, 1..8) + eps(2, 1..5) + NewEpisodes.code(0, 3), 2)!!.fresh)
    }

    @Test fun repeatedEpisodesCountOnce() {
        val a = NewEpisodes.update(null, eps(1, 1..5), 1)
        assertEquals(1, NewEpisodes.update(a, eps(1, 1..6) + eps(1, 6..6), 2)!!.fresh)
    }

    @Test fun anEmptyAnswerChangesNothing() {
        assertNull(NewEpisodes.update(null, emptyList(), 1))
        val a = NewEpisodes.State(10_005, 10_007, 2, 1)
        assertEquals(a.copy(at = 9), NewEpisodes.update(a, emptyList(), 9))
        // una respuesta a medias tampoco hace olvidar lo que ya conocías
        assertEquals(10_005, NewEpisodes.opened(eps(1, 1..2), a, 9)!!.seen)
    }
}
