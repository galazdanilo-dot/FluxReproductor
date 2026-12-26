package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class FotMobTest {
    private val other = listOf(
        WebAgenda.Match("Club Brugge", "Liverpool", "Champions League", 1795636800000L, listOf("ESPN 2", "Disney+ Premium"), "otra"),
        WebAgenda.Match("Colo-Colo", "Universidad Católica", "Primera División", 1795735800000L, listOf("TNT Sports Premium"), "otra"))

    @Test fun channelNamesMatchListNames() {
        assertEquals(WebChannel.key("ESPN 2 CL *FHD"), WebChannel.key("ESPN 2"))
        assertEquals(WebChannel.key("CL• DISNEY+ PREMIUM »1«"), WebChannel.key("Disney+ Premium"))
    }

    @Test fun sameMatchInPageAndFotMobIsOneWithBothChannels() {
        val page = listOf(WebAgenda.Match("Colo Colo", "U. Católica", "Primera División", 1795735800000L, listOf("TNT Sports Premium", "HBO Max")))
        val all = WebAgenda.merge(page, other)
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
            listOf("TNT Sports Premium", "HBO Max"), "otra"))
        val m = WebAgenda.merge(page, fm).single()
        assertEquals(WebAgenda.SRC_PAGE, WebAgenda.sourceOf(m, "TNT Sports Premium"))
        assertEquals("otra", WebAgenda.sourceOf(m, "HBO Max"))
        assertEquals("otra", WebAgenda.sourceOf(other.first(), "ESPN 2"))
    }
}
