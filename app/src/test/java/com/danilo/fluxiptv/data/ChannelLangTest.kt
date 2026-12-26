package com.danilo.fluxiptv.data

import com.danilo.fluxiptv.ui.channelRows
import org.junit.Assert.assertEquals
import org.junit.Test

/** En qué idioma relata cada canal: nombres y categorías reales de las listas (26/12/2026) */
class ChannelLangTest {
    private fun l(name: String, cat: String = "") = ChannelLang.of(name, cat)

    @Test fun portuguese() {
        for ((n, c) in listOf("BRA| ESPN HD" to "", "DHD | ESPN 5 BRA" to "⚽ DEPORTES ʜᴅ", "ESPN 5 FHD" to "BRASIL | ESPORTES", "ESPN BRASIL 2" to "",
            "ESPN 5 HD" to "BRASIL", "PT : SPORT TV 4 HD" to "", "PREMIERE 2 FHD" to "", "SPORTV 3" to ""))
            assertEquals("$n/$c", ChannelLang.PT, l(n, c))
    }

    @Test fun english() {
        for ((n, c) in listOf("USA: ESPN" to "", "SP | SKY SPORTS MAIN EVENT" to "", "USA NETWORK" to "ENTERTAINMENT", "TNT SPORTS 1" to "UK | SPORTS",
            "12:00 ◘ Everton vs. Sunderland ◘ Premier League ◘ English" to "⚽PPV-EVENTOS", "26/12 12:00 Stoke City vs Wrexham = CBS SPORTS GOLAZO *" to ""))
            assertEquals("$n/$c", ChannelLang.EN, l(n, c))
    }

    @Test fun spanish() {
        for ((n, c) in listOf("ESPN CL *FHD" to "DEPORTES", "ESPN 2 HD" to "", "MX |* SKY SPORTS HD" to "", "USA | ESPN DEPORTES" to "", "UNIVERSO 4K" to "USA",
            "20:00 | En Español: AEW Collision" to "", "ESPN PE" to "", "DAZN 1 FHD" to "→ ESPAÑA DEPORTES ←", "DEP• ESPN LAT (HD) »1«" to "→ DEPORTES LATINOS ←"))
            assertEquals("$n/$c", ChannelLang.ES, l(n, c))
    }

    @Test fun unknownIsNotGuessed() {
        assertEquals(null, l("12:00 | Everton vs Sunderland", "EVENTOS"))
        assertEquals(null, l("DAZN 1", ""))
        assertEquals(null, l("EN VIVO 3", ""))
    }

    @Test fun espnBrasilIsEspnOfBrazil() {
        assertEquals("ESPN", WebChannel.key("ESPN BRASIL FHD"))
        assertEquals("ESPN 2", WebChannel.key("ESPN BRASIL 2 HD"))
        assertEquals("ESPN 5", WebChannel.key("DHD | ESPN 5 BRA"))
        assertEquals("BR", WebChannel.countryOf("ESPN 5", "BRASIL | ESPORTES"))
    }

    @Test fun theOneFromTheBrazilianPageGoesAfter() {
        fun h(desc: String) = ProgramHit(Program(playlistId = 1, channelEpgId = Agenda.WEB_EPG, start = 0, stop = 1, title = "A vs B", desc = desc, gen = 0), "1", "ESPN FHD", null, 0, "", 0)
        org.junit.Assert.assertTrue(com.danilo.fluxiptv.ui.channelScore(h("Premier · según la página de Brasil")) <
            com.danilo.fluxiptv.ui.channelScore(h("Premier · según futbolenvivochile.com")))
    }

    @Test fun sameNameInTwoLanguagesAreTwoRows() {
        fun h(id: String, name: String) = ProgramHit(Program(playlistId = 1, channelEpgId = Agenda.WEB_EPG, start = 0, stop = 1, title = "A vs B", desc = null, gen = 0),
            id, name, null, 0, "", 0)
        val hits = listOf(h("cl", "ESPN FHD"), h("cl2", "ESPN HD"), h("br", "ESPN HD"))
        val rows = channelRows(hits, 1, emptyMap()) { if (it.sStreamId == "br") ChannelLang.PT else ChannelLang.ES }.single().second
        assertEquals(listOf(listOf("cl", "cl2"), listOf("br")), rows.map { r -> r.map { it.sStreamId } })
    }
}
