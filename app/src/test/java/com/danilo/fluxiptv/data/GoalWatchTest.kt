package com.danilo.fluxiptv.data

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class GoalWatchTest {
    @Test fun sameChannelOtherListOrVersion() =
        assertTrue(WebChannel.isAnyOf("TNT SPORTS PREMIUM CHILE *FHD", listOf("FCL• TNT SPORTS PREMIUM (HD) »3«")))

    @Test fun channelOfTheMatchFromThePage() =
        assertTrue(WebChannel.isAnyOf("CL• TNT SPORTS PREMIUM »1«", listOf("TNT Sports Premium", "HBO MAX")))

    @Test fun otherChannel() =
        assertFalse(WebChannel.isAnyOf("ESPN 2 CL *HD", listOf("TNT Sports Premium", "HBO MAX")))

    @Test fun nothingPlaying() =
        assertFalse(WebChannel.isAnyOf(null, listOf("TNT Sports Premium")))
}
