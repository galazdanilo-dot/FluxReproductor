package com.danilo.fluxiptv.player

import com.danilo.fluxiptv.player.IntroLearn.Obs
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IntroLearnTest {
    @Test fun withoutKnowledgeItIsTheUsualJump() {
        assertEquals(95_000, IntroLearn.target(emptyList(), 10_000))
        assertTrue(IntroLearn.offered(emptyList(), 10_000)); assertFalse(IntroLearn.offered(emptyList(), 201_000))
    }

    @Test fun oneCorrectionTeachesTheLength() {
        assertEquals(150_000, IntroLearn.target(listOf(Obs(60_000, 110_000)), 100_000))
    }

    @Test fun sameEndTwiceIsAFixedPoint() {
        val o = listOf(Obs(20_000, 80_000), Obs(35_000, 84_000))
        assertEquals(84_000, IntroLearn.target(o, 50_000))
        assertTrue(IntroLearn.offered(o, 15_000)); assertFalse(IntroLearn.offered(o, 79_000))
        assertFalse(IntroLearn.offered(o, 4_000))
    }

    @Test fun theJumpAndItsCorrectionsAreOne() {
        val w = IntroLearn.Watch()
        w.seek(12_000, 97_000, 0); w.seek(99_000, 79_000, 3_000)
        assertNull(w.settled(10_000))
        assertEquals(Obs(12_000, 79_000), w.settled(19_000))
        // solo una vez por episodio
        w.seek(100_000, 200_000, 30_000); assertNull(w.settled(60_000))
        w.reset(); w.seek(10_000, 60_000, 0); assertEquals(Obs(10_000, 60_000), w.settled(15_000))
    }

    @Test fun lookingForAnotherSceneTeachesNothing() {
        val w = IntroLearn.Watch()
        w.seek(10_000, 1_500_000, 0); assertNull(w.settled(20_000))
        w.seek(900_000, 960_000, 30_000); assertNull(w.settled(60_000))
        w.seek(50_000, 20_000, 70_000); assertNull(w.settled(90_000))
    }

    @Test fun savedAndRead() {
        val l = listOf(Obs(1, 2), Obs(3, 4))
        assertEquals(l, IntroLearn.decode(IntroLearn.encode(l))); assertTrue(IntroLearn.decode(null).isEmpty())
        assertEquals(4, (1..6).fold(emptyList<Obs>()) { a, i -> IntroLearn.add(a, Obs(i.toLong(), 9)) }.size)
    }
}
