package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TeamCrestsTest {
    private val idx = TeamCrests.Index(listOf(
        "chi.1;~soccer/500/4129.png;212121;000000;Everton CD",
        "chi.1;~soccer/500/2688.png;050505;000000;Colo Colo",
        "eng.1;~soccer/500/368.png;0606fa;ffffff;Everton",
        "eng.1;~soccer/500/359.png;e20520;003399;Arsenal",
        "esp.1;~soccer/500/83.png;990000;FCE38A;Barcelona",
        "uefa.champions;~soccer/500/83.png;990000;FCE38A;Barcelona",
        "mens-college-basketball;~ncaa/500/93.png;002148;000e00;Murray State Racers|Murray St|Murray State",
        "nba;~nba/500/lal.png;552583;fdb927;Los Angeles Lakers|Lakers|Los Angeles",
        "nba;~nba/500/lac.png;12173f;c8102e;LA Clippers|Clippers|Los Angeles",
    ))

    @Test fun findsByAnyNameIgnoringAccentsAndSuffix() {
        assertEquals("https://a.espncdn.com/i/teamlogos/ncaa/500/93.png", idx.pair(listOf("Murray State"), listOf("x")).first?.logo)
        assertEquals("https://a.espncdn.com/i/teamlogos/soccer/500/2688.png", idx.pair(listOf("COLO COLO"), listOf("x")).first?.logo)
        assertEquals("https://a.espncdn.com/i/teamlogos/soccer/500/83.png", idx.pair(listOf("x"), listOf("FC Barcelona")).second?.logo)
    }

    @Test fun sameNameInTwoCountriesUsesTheRival() {
        assertTrue(idx.pair(listOf("Everton"), listOf("Colo Colo")).first!!.logo.endsWith("4129.png"))
        assertTrue(idx.pair(listOf("Everton"), listOf("Arsenal")).first!!.logo.endsWith("368.png"))
        // sin saber cuál de los dos es: mejor las iniciales que el escudo equivocado
        assertNull(idx.pair(listOf("Everton"), listOf("Equipo Raro")).first)
    }

    @Test fun ambiguousCityIsNotGuessed() = assertNull(idx.pair(listOf("Los Angeles"), listOf("x")).first)
    @Test fun sameTeamInTwoLeaguesIsNotAmbiguous() = assertEquals("990000", idx.pair(listOf("Barcelona"), listOf("x")).first?.color)
    @Test fun womenAndYouthUseTheClubCrest() = assertTrue(idx.pair(listOf("Colo Colo Femenino"), listOf("x")).first!!.logo.endsWith("2688.png"))
    @Test fun unknownIsNull() = assertNull(idx.pair(listOf("Equipo Raro"), listOf("")).first)

    @Test fun nameColorIsStableReadableAndVaried() {
        val names = listOf("Murray State", "Ohio", "Santa Cruz", "Rangers", "Deportes Temuco", "Cobreloa")
        names.forEach { assertEquals(MatchArt.nameColor(it), MatchArt.nameColor(it.uppercase())); assertTrue(it, MatchArt.luminance(MatchArt.nameColor(it)) in 0.02..0.30) }
        assertNotEquals(MatchArt.nameColor("Rangers"), MatchArt.nameColor("Cobreloa"))
    }

    @Test fun shippedListLoads() {
        val f = java.io.File("src/main/assets/equipos.txt")
        val real = TeamCrests.Index(f.readLines())
        val (h, a) = real.pair(listOf("Colo Colo"), listOf("Universidad de Chile"))
        assertTrue(h != null && a != null)
        assertTrue(real.pair(listOf("Lakers"), listOf("Celtics")).first!!.logo.contains("nba"))
    }
}
