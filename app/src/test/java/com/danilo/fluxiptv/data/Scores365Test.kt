package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

/** Marcadores chilenos de 365Scores: Primera B y básquetbol (02/12/2026, FotMob pide firma) */
class Scores365Test {
    private val football = """{"competitions":[{"id":622,"countryId":28,"name":"Liga de Ascenso"},{"id":129,"countryId":26,"name":"Premier League"}],
      "games":[
       {"id":4902860,"sportId":1,"competitionId":622,"startTime":"2026-12-02T19:00:00-03:00","statusGroup":4,"statusText":"Finalizado","shortStatusText":"Final","gameTime":90.0,"gameTimeDisplay":"",
        "homeCompetitor":{"id":49303,"countryId":28,"name":"Deportes Recoleta","score":2.0,"imageVersion":2,"color":"#0C69B2"},
        "awayCompetitor":{"id":7097,"countryId":28,"name":"San Luis de Quillota","shortName":"San Luis","score":3.0}},
       {"id":4902859,"sportId":1,"competitionId":622,"startTime":"2026-12-02T21:30:00-03:00","statusGroup":3,"statusText":"Segundo Tiempo","shortStatusText":"2°","gameTime":86.0,"gameTimeDisplay":"86'",
        "homeCompetitor":{"id":8628,"countryId":28,"name":"San Marcos","longName":"San Marcos de Arica","score":1.0},
        "awayCompetitor":{"id":1241,"countryId":28,"name":"Deportes Antofagasta","score":2.0}},
       {"id":5,"sportId":1,"competitionId":129,"startTime":"2026-12-02T08:00:00-03:00","statusGroup":4,"shortStatusText":"Final",
        "homeCompetitor":{"id":1,"countryId":26,"name":"Dinamo Kiev","score":0.0},"awayCompetitor":{"id":2,"countryId":26,"name":"Livyi Bereh","score":0.0}}]}"""

    private val basket = """{"competitions":[{"id":6816,"countryId":28,"name":"Liga Chery"}],
      "games":[{"id":4895397,"sportId":2,"competitionId":6816,"startTime":"2026-12-02T21:30:00-03:00","statusGroup":3,"statusText":"4C","shortStatusText":"4C","gameTime":5.0,"gameTimeDisplay":"04:21",
        "homeCompetitor":{"id":45748,"countryId":28,"name":"CD Valdivia","score":73.0,"color":"#7f97ab"},
        "awayCompetitor":{"id":94616,"countryId":28,"name":"Puerto Montt Básquetbol","score":60.0}}]}"""

    @Test fun parseKeepsOnlyChile() {
        val l = Scores365.parse(football)
        assertEquals(listOf("Deportes Recoleta", "San Marcos"), l.map { it.home.first() })
        assertEquals("post", l[0].state); assertEquals("2", l[0].scoreHome); assertEquals("3", l[0].scoreAway)
        assertEquals("Finalizado", MatchArt.statusLine(l[0]))
        // en juego: minuto y segundo tiempo (para que el minuto avance hasta el 90')
        assertEquals("in", l[1].state); assertEquals("86'", l[1].detail); assertEquals("STATUS_SECOND_HALF", l[1].statusName)
        assertEquals("San Marcos de Arica", l[1].home[1])
        assertEquals(1796257800000L, l[1].start) // 21:30 de Chile = 00:30 UTC
    }

    @Test fun basketballShowsClockAndQuarter() {
        val g = Scores365.parse(basket).single()
        assertEquals("73", g.scoreHome); assertEquals("60", g.scoreAway)
        assertEquals("04:21 - 4°", g.detail)
        assertEquals("04:21 - 4°", MatchArt.statusLine(g, g.at + 5 * 60_000L))
        assertEquals("7f97ab", g.homeColor)
        assertNotNull(g.homeLogo)
    }

    // la tarjeta de «Partidos de hoy» sale del nombre del canal: «Dep. Valdivia vs Puerto Montt Básquetbol» a las 20:20
    @Test fun channelCardFindsBasketballGame() {
        val g = Scores365.parse(basket)
        val found = MatchArt.find(g, "Dep. Valdivia vs Puerto Montt Básquetbol", 1796257800000L - 70 * 60_000L)
        assertEquals("365:4895397", found?.id)
    }

    @Test fun detailCases() {
        assertEquals("HT", Scores365.detail(1, "in", "ET", "", 0.0))
        assertEquals("Entretiempo", MatchArt.statusLine(Leagues.Game("1", listOf("A"), listOf("B"), 0L, "in", "HT", "0", "0")))
        assertEquals("35'", Scores365.detail(1, "in", "1°", "", 35.0))
        assertEquals("", Scores365.detail(1, "pre", "Prog.", "", -1.0))
        assertEquals("2°", Scores365.detail(2, "in", "2C", "", 1.0))
    }

    @Test fun notStartedHasNoScore() {
        val pre = football.replace("\"statusGroup\":4,\"statusText\":\"Finalizado\"", "\"statusGroup\":2,\"statusText\":\"Prog.\"")
        assertNull(Scores365.parse(pre)[0].scoreHome)
    }

    @Test fun chileanCompetitionsGetTheirLeague() {
        val l = Scores365.parse(football)
        // «Liga de Ascenso» es la Primera B
        assertEquals("3909", l[0].league)
        assertEquals("365b:6816", Scores365.parse(basket).single().league)
        val other = football.replace("Liga de Ascenso", "Segunda División Profesional")
        assertEquals("365f:622", Scores365.parse(other)[0].league)
        assertEquals("Chile · Segunda División Profesional", SportsBoard.leagueName(Scores365.parse(other)[0].league, Scores365.parse(other)[0].leagueSlug))
    }
}

