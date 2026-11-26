package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FotMobTest {
    private val json = """{"20261125":[{"key":1,"leagueId":42,"leagueName":"Champions League","matches":[
        {"id":1,"utcTime":"2026-11-25T20:00:00.000Z","home":{"id":1,"name":"Club Brugge"},"away":{"id":2,"name":"Liverpool"},
         "leagueName":"Champions League","channels":[{"name":"ESPN 2","imageUrl":null},{"name":"Disney+ Premium","imageUrl":null}]},
        {"id":2,"utcTime":"2026-11-25T20:00:00.000Z","home":{"id":3,"name":"Lille"},"away":{"id":4,"name":"Bayern München"},
         "leagueName":"Champions League","channels":[]}]}],
       "20261126":[{"key":2,"leagueName":"Primera División","matches":[
        {"id":3,"utcTime":"2026-11-26T23:30:00.000Z","home":{"id":5,"name":"Colo-Colo"},"away":{"id":6,"name":"Universidad Católica"},
         "leagueName":"Primera División","channels":[{"name":"TNT Sports Premium"}]}]}]}"""

    @Test fun readsMatchesWithChileanChannels() {
        val l = WebAgenda.FotMob.parse(json)
        // el de Lille no tiene canal en Chile: no sirve para buscar
        assertEquals(2, l.size)
        val m = l.first { it.home == "Club Brugge" }
        assertEquals("Liverpool", m.away)
        assertEquals("Champions League", m.competition)
        assertEquals(listOf("ESPN 2", "Disney+ Premium"), m.channels)
        assertEquals(1795636800000L, m.start) // 2026-11-25 20:00 UTC = 17:00 en Chile
    }

    @Test fun channelNamesMatchListNames() {
        assertEquals(WebChannel.key("ESPN 2 CL *FHD"), WebChannel.key("ESPN 2"))
        assertEquals(WebChannel.key("CL• DISNEY+ PREMIUM »1«"), WebChannel.key("Disney+ Premium"))
    }

    @Test fun sameMatchInPageAndFotMobIsOneWithBothChannels() {
        val page = listOf(WebAgenda.Match("Colo Colo", "U. Católica", "Primera División", 1795735800000L, listOf("TNT Sports Premium", "HBO Max")))
        val all = WebAgenda.merge(page, WebAgenda.FotMob.parse(json))
        assertEquals(2, all.size)
        assertEquals(listOf("TNT Sports Premium", "HBO Max"), all.first { it.home == "Colo Colo" }.channels)
        assertTrue(all.any { it.home == "Club Brugge" })
    }

    // nombres de FotMob (inglés) contra los de ESPN en español: así se le pone canal a la tarjeta de Deportes
    @Test fun fotMobNamesMatchEspnNames() {
        val pairs = listOf(
            "Club Brugge vs Liverpool" to listOf("Club Brujas vs Liverpool"),
            "Inter vs VfB Stuttgart" to listOf("Internazionale vs VfB Stuttgart", "Inter vs Stuttgart"),
            "Lille vs Bayern München" to listOf("Lille vs Bayern Munich", "Lille vs Bayern"),
            "Atlético Madrid vs Viking" to listOf("Atlético de Madrid vs Viking FK", "Atlético vs Viking FK"),
            "Paris Saint-Germain vs Roma" to listOf("Paris Saint-Germain vs AS Roma", "PSG vs AS Roma"),
            "Sporting CP vs Manchester United" to listOf("Sporting CP vs Manchester United"),
            "Slavia Prague vs Villarreal" to listOf("Slavia Praga vs Villarreal"),
            "Club Brugge vs Marseille" to listOf("Club Brujas vs Marsella"),
            "1. FC Köln vs Bayern München" to listOf("FC Colonia vs Bayern Múnich"),
        )
        val bad = pairs.filter { (fm, espn) -> espn.none { Agenda.sameTeams(it, fm) } }
        assertTrue("no calzan: $bad", bad.isEmpty())
    }

    @Test fun eachChannelKeepsWhereItCameFrom() {
        val page = listOf(WebAgenda.Match("Colo Colo", "U. Católica", "Primera División", 1795735800000L, listOf("TNT Sports Premium")))
        val fm = listOf(WebAgenda.Match("Colo-Colo", "Universidad Católica", "Primera División", 1795735800000L,
            listOf("TNT Sports Premium", "HBO Max"), WebAgenda.SRC_FOTMOB))
        val m = WebAgenda.merge(page, fm).single()
        assertEquals(WebAgenda.SRC_PAGE, WebAgenda.sourceOf(m, "TNT Sports Premium"))
        assertEquals(WebAgenda.SRC_FOTMOB, WebAgenda.sourceOf(m, "HBO Max"))
        assertEquals(WebAgenda.SRC_FOTMOB, WebAgenda.sourceOf(WebAgenda.FotMob.parse(json).first(), "ESPN 2"))
    }
}
