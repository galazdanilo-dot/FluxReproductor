package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ProbableChannelTest {
    private fun nba(vararg b: String, league: String? = "46") = Leagues.Game("1", listOf("Washington Wizards"), listOf("Boston Celtics"), 0, "pre", "", null, null,
        league = league, broadcasts = b.toList())

    @Test fun nbaOnNbcGoesOnTntSportsPremium() {
        assertEquals(listOf("TNT Sports Premium"), Leagues.probableChannels(nba("NBC")))
        assertEquals(listOf("TNT Sports Premium"), Leagues.probableChannels(nba("NBCSN", "DAZN MIN")))
    }

    @Test fun localBroadcastsOrOtherLeaguesGiveNothing() {
        assertEquals(emptyList<String>(), Leagues.probableChannels(nba("DAZN CLE", "KFAA-TV")))
        assertEquals(emptyList<String>(), Leagues.probableChannels(nba()))
        assertEquals(emptyList<String>(), Leagues.probableChannels(nba("NBC", league = "28")))
    }

    @Test fun readsBroadcastsFromEspn() {
        val body = """{"events":[{"id":"9","uid":"s:40~l:46~e:9","date":"2026-11-25T01:00Z","competitions":[{
            "competitors":[{"homeAway":"home","team":{"displayName":"Washington Wizards"}},{"homeAway":"away","team":{"displayName":"Boston Celtics"}}],
            "broadcasts":[{"market":"national","names":["NBC"]},{"market":"home","names":["MNMT"]}],
            "status":{"type":{"state":"pre","shortDetail":"x"}}}]}]}"""
        val g = Leagues.parse(body).single()
        assertEquals(listOf("NBC", "MNMT"), g.broadcasts)
        assertEquals(listOf("TNT Sports Premium"), Leagues.probableChannels(g))
    }

    /** DSports da en Chile los mundiales juveniles y femeninos (futbolenvivochile: 198 del Sub-17, 192 del Sub-20) */
    @Test fun fifaYouthAndWomenGoOnDsports() {
        val ds = listOf("DSports", "DSports 2", "DSports+")
        for (l in listOf("5697", "5694", "795")) assertEquals(ds, Leagues.probableChannels(nba(league = l)))
        assertEquals("Mundial Sub-17", Leagues.probableMatch(nba(league = "5697"))?.competition)
        assertEquals(null, Leagues.probableMatch(nba(league = "730")))
        // los nombres de la página y de las listas calzan con estos
        assertEquals(WebChannel.key("D.SPORTS 1 HD"), WebChannel.key("DSports"))
        assertEquals(WebChannel.key("DSPORTS 2"), WebChannel.key("DSports 2"))
        assertEquals(WebChannel.key("DSPORTS+ HD"), WebChannel.key("DSports+"))
    }
}
