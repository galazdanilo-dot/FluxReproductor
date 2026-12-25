package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class OtherListsTest {
    private val h = 3_600_000L
    private val now = 1_000 * h
    private val space = 2_000_000_000L

    @Test fun catalogOnceADay() {
        assertTrue(OtherLists.catalogDue(now, lastFull = now - 25 * h, lastTry = 0, free = space))
        assertFalse(OtherLists.catalogDue(now, lastFull = now - 23 * h, lastTry = 0, free = space))
    }

    @Test fun aFailedListWaitsBeforeTryingAgain() {
        assertFalse(OtherLists.catalogDue(now, lastFull = now - 50 * h, lastTry = now - 2 * h, free = space))
        assertTrue(OtherLists.catalogDue(now, lastFull = now - 50 * h, lastTry = now - 7 * h, free = space))
    }

    @Test fun notWhenTheDeviceIsAlmostFull() {
        assertFalse(OtherLists.catalogDue(now, lastFull = 0, lastTry = 0, free = 100_000_000L))
    }

    @Test fun anEmptyAnswerDoesNotWipeWhatWasSaved() {
        assertTrue(OtherLists.suspicious(received = 0, saved = 4000))
        assertFalse(OtherLists.suspicious(received = 0, saved = 0))
        assertFalse(OtherLists.suspicious(received = 3990, saved = 4000))
    }

    @Test fun watchingWhileAnyPlayerIsOnScreen() {
        val w = Watching()
        assertFalse(w.now)
        w.started(); w.started(); w.stopped()
        assertTrue(w.now)
        w.stopped()
        assertFalse(w.now)
    }

    @Test fun episodesAreAskedAgainAfterAWhile() {
        val c = AgedCache<String>(h)
        c.put("a", "2 episodios", now)
        assertEquals("2 episodios", c.get("a", now + h / 2))
        assertNull(c.get("a", now + h + 1))
    }
}
