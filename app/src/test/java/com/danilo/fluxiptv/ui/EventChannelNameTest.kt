package com.danilo.fluxiptv.ui

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Test

class EventChannelNameTest {
    @Test fun eventNameWithoutTimeNorEmptyBoxes() {
        val n = channelName("12:00 ◘ Everton vs. Sunderland ◘ Premier League ◘")
        assertFalse(n, n.contains('◘') || n.contains("12"))
        assertEquals("Everton", n.substringBefore(' '))
    }

    @Test fun normalNamesStayTheSame() = assertEquals("ESPN 6", channelName("ESPN 6 *FHD"))
}
