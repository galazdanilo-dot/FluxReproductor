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

    /** «FCL• ESPN (HD) »2«», «CANAL 13Cᴴᴰ»: adornos de las listas (26/12/2026, Mi Box) */
    @Test fun listMarksAreNotPartOfTheName() {
        assertEquals(ChannelParts("ESPN op2", "CL", "HD"), channelParts("FCL• ESPN (HD) »2«"))
        assertEquals(ChannelParts("CANAL 13", "CL", "HD"), channelParts("CL• CANAL 13 (HD)"))
        assertEquals(ChannelParts("CANAL 13C", null, "HD"), channelParts("CANAL 13Cᴴᴰ"))
        assertEquals(ChannelParts("Nu9ve", "MX", null), channelParts("Nu9ve |MX"))
        assertEquals("Disney²", channelParts("Disney²").title)
    }

    @Test fun labelKeepsTheQualityToTellVersionsApart() {
        assertEquals("24 HORAS · HD  🇨🇱", channelLabel("CHI | 24 HORASᴴᴰ"))
        assertEquals("24 HORAS", channelLabel("24 HORAS"))
        assertEquals("ESPN 1 · FHD  🇲🇽", channelLabel("ESPN 1 MX *FHD"))
    }
}
