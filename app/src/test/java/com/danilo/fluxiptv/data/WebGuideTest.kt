package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebGuideTest {
    private fun same(list: String, cat: String, web: String, file: String) = assertEquals(web, WebGuide.wanted(list, cat), WebGuide.channel(web, file))
    private fun other(list: String, cat: String, web: String, file: String) = assertNotEquals(web, WebGuide.wanted(list, cat), WebGuide.channel(web, file))

    /** Nombres reales de los archivos y de las listas (26/12/2026) */
    @Test fun sameChannel() {
        same("CHI | CANAL 13", "Chile", "Canal 13 de Chile", "CL")
        same("CL• CANAL 13 (HD) »4«", "", "Canal 13 de Chile", "CL")
        same("CL: CHV HD", "Chile", "Canal Chilevisión (CHV)", "CL")
        same("CHI | 24 HORASᴴᴰ", "Chile", "Canal 24 Horas (Chile)", "CL")
        same("CH: TVN FHD", "Chile", "Canal TVN (Chile)", "CL")
        same("FCL• ESPN (HD) »2«", "", "Canal ESPN (Chile)", "CL")
        same("ESPN 1 MX *FHD", "", "ESPN MX", "MX")
        same("ESPN 3 AR", "", "Canal ESPN 3 (Argentina)", "AR")
        same("AR | EL TRECE HD", "", "Canal 13 de Argentina (El Trece)", "AR")
        same("CL | LA RED *FHD", "", "Canal La Red (Chile)", "CL")
        same("ESPN2 COLOMBIA", "", "ESPN 2", "CO")
        same("Nu9ve |MX", "", "Canal 9 de México (XEQ-TDT)", "MX")
        same("CANAL 5", "Mexico", "Canal 5 de México (XHGC)", "CL")
        same("DEP| ESPN 3 HD", "Deportes Premium", "Canal ESPN 3 (Chile)", "CL")
        same("HISTORY", "LAT | Documentales", "Canal History (Chile)", "CL")
        same("A&E HD", "Cine Premium", "Canal A&E (Chile)", "CL")
        same("WARNER CHANNEL", "", "Canal Warner TV (Chile)", "CL")
        same("GNT HD", "Brasil", "São Paulo/SP  GNT HD ³", "BR")
        same("TNT SÉRIES", "MEXICO", "Canal TNT Series (México)", "MX")
        same("ESPN 2 PE", "", "ESPN 2 (ESPN2 Peru)", "PE")
    }

    @Test fun neverAnotherCountryOrChannel() {
        other("ESPN 2 AR", "", "Canal ESPN 2 (Chile)", "CL")
        other("ESPN 2 AR", "", "Canal ESPN 2 (Bolivia)", "AR")
        other("ESPN PREMIUM", "Argentina", "Canal ESPN (Argentina)", "AR")
        other("ESPN 2", "", "Canal ESPN (Chile)", "CL")
        other("CANAL 13C", "Chile", "Canal 13 de Chile", "CL")
        other("Canal 13 Nicaragua", "", "Canal 13 de Chile", "CL")
        other("24 HORAS CL", "", "Canal 24 Horas (TVE)", "AR")
        other("ESPN2 COLOMBIA", "", "Canal ESPN 2 (Chile)", "CL")
        other("ESPN 2 NORTE", "", "Canal ESPN 2 (Chile)", "CL")
        other("Canal Red (1080p)", "", "Canal La Red (Chile)", "CL")
        // canales de afuera: nunca la guía de Chile
        other("TR: HISTORY", "", "Canal History (Chile)", "CL")
        other("HISTORY HD", "Poland", "Canal History (Chile)", "CL")
        other("HISTORY HD", "Alemania", "Canal History (Chile)", "CL")
        other("DISCOVERY", "UK | Documentaries", "Canal Discovery Channel (Chile)", "CL")
        other("CH: HISTORY", "", "Canal History (Chile)", "CL")
        other("CNN", "Sports - USA", "Canal CNN Chile", "CL")
    }

    @Test fun fillerIsNotAGuide() {
        assertEquals(emptyList<String>(), WebGuide.real(listOf("ESPN", "ESPN", "ESPN")) { it })
        assertEquals(emptyList<String>(), WebGuide.real(listOf("Será Anunciado", "Será Anunciado", "Noticias")) { it })
        assertEquals(listOf("A", "B"), WebGuide.real(listOf("A", "To Be Announced", "B")) { it })
    }

    @Test fun nothingToSearch() {
        assertNull(WebGuide.wanted("HD", "Chile"))
        assertEquals("flux:web:cl:espn2", WebGuide.lentId("ESPN2" to "CL"))
    }
}
