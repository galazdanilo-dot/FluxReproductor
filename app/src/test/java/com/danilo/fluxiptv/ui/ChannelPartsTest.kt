package com.danilo.fluxiptv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class ChannelPartsTest {
    /** 26/12/2026, Mi Box: «◘» no está en la letra de la TV y salía un cuadrito */
    @Test fun symbolsTheTvCannotDrawBecomeDots() {
        assertEquals("12:00 · San Antonio Spurs vs. New York Knicks · NBA", channelParts("12:00 ◘ San Antonio Spurs vs. New York Knicks ◘ NBA ◘").title)
        assertEquals("13:00 · Packers vs. Bears · NFL · Spanish", channelParts("13:00 ◘ Packers vs. Bears ◘ NFL ◘ Spanish").title)
    }

    @Test fun usualNamesStayTheSame() {
        assertEquals(ChannelParts("#VAMOS", "SP", "FHD"), channelParts("SP | #VAMOS *FHD"))
        assertEquals("24 HORAS | 31 MINUTOS", channelParts("24 HORAS | 31 MINUTOS").title)
    }
}
