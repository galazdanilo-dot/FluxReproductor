package com.danilo.fluxiptv

import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.MatchArt
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MatchArtTest {
    private fun sample() = Leagues.parse(javaClass.getResource("/espn_chi1.json")!!.readText())

    @Test fun parseKeepsCrestsColorsAndLeague() {
        val g = sample().first { it.home.first() == "Huachipato" }
        assertEquals("https://a.espncdn.com/i/teamlogos/soccer/500/4134.png", g.homeLogo)
        assertEquals("https://a.espncdn.com/i/teamlogos/soccer/500/8110.png", g.awayLogo)
        assertEquals("023396", g.homeColor)
        assertEquals("800080", g.awayColor)
        assertEquals("FFFFFF", g.awayAlt)
        assertEquals("640", g.league)
    }

    @Test fun knownLeagueHasLogo() {
        assertEquals("https://a.espncdn.com/i/leaguelogos/soccer/500-dark/86.png", Leagues.leagueLogo("640"))
        assertNull(Leagues.leagueLogo("999999"))
        assertNull(Leagues.leagueLogo(null))
    }

    @Test fun cardColorUsesMainColorWhenVisible() {
        assertEquals(0xFF0A4F8D.toInt(), MatchArt.cardColor("0a4f8d", "000000"))
    }

    @Test fun cardColorAvoidsBlack() {
        // Colo Colo: principal casi negro y alternativo negro -> se aclara, no queda negro
        val c = MatchArt.cardColor("050505", "000000")!!
        assertTrue(MatchArt.luminance(c) >= 0.04)
        // si el alternativo se ve, se usa ese
        assertEquals(0xFF800080.toInt(), MatchArt.cardColor("000000", "800080"))
    }

    @Test fun cardColorAvoidsWhite() {
        val c = MatchArt.cardColor("ffffff", null)!!
        assertTrue(MatchArt.luminance(c) <= 0.45)
    }

    @Test fun cardColorBadInputIsNull() {
        assertNull(MatchArt.cardColor(null, null))
        assertNull(MatchArt.cardColor("zzz", ""))
    }

    @Test fun initials() {
        assertEquals("CC", MatchArt.initials("Colo Colo"))
        assertEquals("UC", MatchArt.initials("Universidad Católica"))
        assertEquals("HU", MatchArt.initials("Huachipato"))
        assertEquals("?", MatchArt.initials("  "))
    }

    @Test fun findMatchesSameTeamsNearTime() {
        val games = sample()
        val cc = games.first { it.home.first() == "Colo Colo" }
        assertNotNull(MatchArt.find(games, "Colo Colo vs U. Católica", cc.start + 10 * 60_000L))
        assertEquals(cc.id, MatchArt.find(games, "Colo-Colo - Universidad Católica", cc.start)?.id)
        // otro día (repetición) no calza
        assertNull(MatchArt.find(games, "Colo Colo vs Universidad Católica", cc.start + 26 * 3_600_000L))
        assertNull(MatchArt.find(games, "Audax Italiano vs Palestino", cc.start))
    }
}
