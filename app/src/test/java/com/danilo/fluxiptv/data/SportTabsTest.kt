package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Deportes con pestañas: Fútbol · NBA · F1 · UFC · Tenis (09/12/2026) */
class SportTabsTest {
    private fun game(league: String?) = SportsBoard.Card(Leagues.Game("x", listOf("A"), listOf("B"), 0, "pre", "", null, null, league = league), null)
    private fun item(sport: Sport) = SportsBoard.Card(null, AgendaItem("A vs B", 0, 1, emptyList(), isMatch = true, sport = sport))

    @Test fun byLeague() {
        assertEquals(SportKind.FUTBOL, SportsBoard.kindOf(game("640")))
        assertEquals(SportKind.FUTBOL, SportsBoard.kindOf(game("365f:622")))
        assertEquals(SportKind.FUTBOL, SportsBoard.kindOf(game(null)))
        assertEquals(SportKind.NBA, SportsBoard.kindOf(game("46")))
        assertEquals(SportKind.NBA, SportsBoard.kindOf(game("365b:6816")))
        assertEquals(SportKind.F1, SportsBoard.kindOf(game("2030")))
        assertEquals(SportKind.UFC, SportsBoard.kindOf(game("3321")))
        assertEquals(SportKind.TENIS, SportsBoard.kindOf(game("ten:865-2026")))
    }

    @Test fun nflHasItsOwnTab() {
        assertEquals(SportKind.NFL, SportsBoard.kindOf(game("28")))
    }

    @Test fun guideOnlyMatchesBySport() {
        assertEquals(SportKind.FUTBOL, SportsBoard.kindOf(item(Sport.FUTBOL)))
        assertEquals(SportKind.FUTBOL, SportsBoard.kindOf(item(Sport.OTRO)))
        assertEquals(SportKind.NBA, SportsBoard.kindOf(item(Sport.BASKET)))
        assertEquals(SportKind.F1, SportsBoard.kindOf(item(Sport.MOTOR)))
        assertEquals(SportKind.UFC, SportsBoard.kindOf(item(Sport.COMBATE)))
        assertEquals(SportKind.TENIS, SportsBoard.kindOf(item(Sport.TENIS)))
    }

    private val atp = """{"events":[{"id":"865-2026","name":"Next Gen ATP Finals","groupings":[{"grouping":{"displayName":"Singles varonil"},"competitions":[
      {"id":"187753","date":"2026-12-09T18:35Z","status":{"type":{"name":"STATUS_FINAL","state":"post","shortDetail":"Final"}},
       "competitors":[{"winner":false,"athlete":{"displayName":"Darwin Blanch","flag":{"href":"https://a.espncdn.com/usa.png"}},
         "linescores":[{"value":2.0,"winner":false},{"value":2.0,"winner":false},{"value":4.0,"winner":true},{"value":4.0,"tiebreak":11,"winner":true},{"value":4.0,"tiebreak":9,"winner":true}]},
        {"winner":true,"athlete":{"displayName":"Federico Cina"},
         "linescores":[{"value":4.0,"winner":true},{"value":4.0,"winner":true},{"value":1.0,"winner":false},{"value":3.0,"tiebreak":9,"winner":false},{"value":3.0,"tiebreak":7,"winner":false}]}]},
      {"id":"187760","date":"2026-12-10T13:10Z","status":{"type":{"name":"STATUS_SCHEDULED","state":"pre"}},
       "competitors":[{"athlete":{"displayName":"Rei Sakamoto"}},{"athlete":{}}]}]}]}]}"""

    @Test fun tennisMatchesByTournament() {
        val l = Leagues.parseTennis(atp)
        assertEquals(1, l.size)   // el segundo no tiene rival todavía
        val g = l[0]
        assertEquals("ten:187753", g.id)
        assertEquals("Darwin Blanch", g.home.first()); assertEquals("Federico Cina", g.away.first())
        assertEquals("ten:865-2026", g.league)
        assertEquals("Next Gen ATP Finals", SportsBoard.leagueName(g.league, g.leagueSlug))
        assertEquals("https://a.espncdn.com/usa.png", g.homeLogo)
        assertEquals("post", g.state)
    }

    @Test fun fightingIrishIsNotAFight() {
        assertEquals(false, Agenda.sportOf("UConn Huskies vs Notre Dame Fighting Irish", "") == Sport.COMBATE)
        assertEquals(Sport.COMBATE, Agenda.sportOf("Ultimate Fighting Championship 335", ""))
        assertEquals(Sport.COMBATE, Agenda.sportOf("UFC Fight Night: Adesanya vs Kopylov", ""))
    }

    @Test fun finishedTennisShowsSetsAndGames() {
        val g = Leagues.parseTennis(atp)[0]
        assertEquals("3", g.scoreHome); assertEquals("2", g.scoreAway)
        assertEquals("2-4 2-4 4-1 4-3 4-3", g.detail)
        assertEquals("2-4 2-4 4-1 4-3 4-3", SportsBoard.doneLine(g))
    }

    @Test fun finishedFootballStillSaysFinished() {
        val g = Leagues.Game("1", listOf("A"), listOf("B"), 0, "post", "FT", "1", "0", league = "640")
        assertEquals("Finalizado", SportsBoard.doneLine(g))
    }
}

