package com.danilo.fluxiptv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MatchChannelNameTest {
    @Test fun eventChannelsDoNotRepeatTheMatch() {
        assertEquals("Canal del evento", matchChannelName("12:00 | Tottenham Hotspur Vs Bournemouth | Premier League"))
        assertEquals("ESPN 2", matchChannelName("ESPN 2"))
    }
}
