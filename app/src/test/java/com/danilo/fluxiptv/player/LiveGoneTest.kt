package com.danilo.fluxiptv.player

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class LiveGoneTest {
    @Test fun firstGoneTriesOtherFormatThenOtherVersion() {
        assertEquals(LiveGone.Action.OTHER_FORMAT, LiveGone.next(1, canSwitchFormat = true, hasOtherVersion = true))
        assertEquals(LiveGone.Action.OTHER_VERSION, LiveGone.next(2, canSwitchFormat = true, hasOtherVersion = true))
    }

    @Test fun withoutFormatSwitchGoesStraightToOtherVersion() =
        assertEquals(LiveGone.Action.OTHER_VERSION, LiveGone.next(1, canSwitchFormat = false, hasOtherVersion = true))

    @Test fun nothingElseKeepsRetrying() =
        assertEquals(LiveGone.Action.RETRY, LiveGone.next(3, canSwitchFormat = true, hasOtherVersion = false))

    @Test fun playerRetriesA404OnlyOnce() {
        assertTrue(LiveGone.retryLive404(1)); assertFalse(LiveGone.retryLive404(2))
    }
}
