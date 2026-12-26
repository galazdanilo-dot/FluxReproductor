package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Los marcadores que se muestran sobre el video */
class LiveStripTest {
    private val h = 3_600_000L
    private val t = 1_798_300_000_000L
    private fun g(id: String, state: String, league: String, start: Long = t - h, home: String = id) =
        Leagues.Game(id, listOf(home), listOf("Rival"), start, state, "", "1", "0", league = league)
    private fun pick(games: List<Leagues.Game>, hidden: Set<String> = emptySet(), mine: (String) -> Boolean = { false }, ch: Set<String> = emptySet()) =
        LiveStrip.pick(games, listOf("L1", "L2"), hidden, mine, ch, t).map { it.id }

    @Test fun liveInLeagueOrder() =
        assertEquals(listOf("b", "a"), pick(listOf(g("a", "in", "L2"), g("b", "in", "L1"), g("c", "post", "L1"))))

    @Test fun myTeamFirstEvenInAHiddenLeague() =
        assertEquals(listOf("mio", "b"), pick(listOf(g("b", "in", "L1"), g("mio", "in", "L2"), g("x", "in", "L2")), hidden = setOf("L2"), mine = { "mio" in it }))

    @Test fun thoseWithChannelBeforeThoseWithout() =
        assertEquals(listOf("a", "b"), pick(listOf(g("b", "in", "L1"), g("a", "in", "L2")), ch = setOf("a")))

    @Test fun theNextOnesAfterTheLiveOnes() =
        assertEquals(listOf("a", "p1", "p2"), pick(listOf(g("p2", "pre", "L1", t + 2 * h), g("p1", "pre", "L2", t + h), g("lejos", "pre", "L1", t + 9 * h), g("a", "in", "L2"))))

    @Test fun noRepeats() = assertEquals(listOf("a"), pick(listOf(g("a", "in", "L1"), g("a", "in", "L1"))))

    private fun s(id: String, name: String, cat: String = "1") =
        Stream(playlistId = 1, kind = Kind.LIVE, streamId = id, name = name, categoryId = cat, logo = null, num = 0, epgId = null, url = null, sortOrder = 0, ext = null, plot = null, rating = null, userAgent = null, gen = 0)

    @Test fun theChannelOfEachMatchComesFromTheAgenda() {
        val game = g("a", "in", "L1", home = "Colo Colo").copy(away = listOf("Cobresal"))
        val page = WebAgenda.Match("Colo Colo", "Cobresal", "Primera", t - h, listOf("TNT Sports Premium"), abroad = mapOf("AR" to listOf("ESPN 3")))
        val names = mapOf("1" to "Deportes", "2" to "Argentina")
        val list = listOf(s("ar", "TNT SPORTS PREMIUM FHD", "2"), s("sd", "TNT SPORTS PREMIUM SD"), s("fhd", "TNT SPORTS PREMIUM FHD"), s("e3", "ESPN 3", "2"))
        assertEquals("fhd", LiveStrip.channels(listOf(game), listOf(page), list, names)["a"]?.streamId)
        // sin el de Chile, el del país que también lo da
        assertEquals("e3", LiveStrip.channels(listOf(game), listOf(page), listOf(list[0], list[3]), names)["a"]?.streamId)
        assertEquals(emptyMap<String, Stream>(), LiveStrip.channels(listOf(g("z", "in", "L1")), listOf(page), list, names))
    }
}
