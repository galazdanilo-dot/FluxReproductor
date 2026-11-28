package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class FotMobAbroadTest {
    private val json = """{"20261125":[{"leagueName":"Champions League","matches":[
        {"utcTime":"2026-11-25T20:00:00.000Z","home":{"name":"Club Brugge"},"away":{"name":"Liverpool"},
         "leagueName":"Champions League","channels":[{"name":"ESPN 2"},{"name":"Disney+ Premium"}]}]}]}"""
    private val t = 1795735800000L

    @Test fun parseAbroad_putsChannelsUnderCountry() {
        val m = WebAgenda.FotMob.parseAbroad(json, "AR").single()
        assertEquals(emptyList<String>(), m.channels)
        assertEquals(mapOf("AR" to listOf("ESPN 2", "Disney+ Premium")), m.abroad)
    }

    @Test fun mergeAbroad_joinsSameMatch() {
        val base = listOf(WebAgenda.Match("Colo Colo", "U. Católica", "Primera", t, listOf("TNT Sports Premium")))
        val ab = listOf(WebAgenda.Match("Colo-Colo", "Universidad Católica", "Primera", t, emptyList(), abroad = mapOf("AR" to listOf("ESPN"))))
        val m = WebAgenda.mergeAbroad(base, ab).single()
        assertEquals(listOf("TNT Sports Premium"), m.channels)
        assertEquals(listOf("ESPN"), m.abroad["AR"])
    }

    @Test fun mergeAbroad_twoCountriesAccumulate() {
        val ab = listOf(
            WebAgenda.Match("Everton", "Liverpool", "PL", t, emptyList(), abroad = mapOf("AR" to listOf("ESPN"))),
            WebAgenda.Match("Everton", "Liverpool", "PL", t, emptyList(), abroad = mapOf("BR" to listOf("ESPN 4"))),
        )
        val m = WebAgenda.mergeAbroad(emptyList(), ab).single()
        assertEquals(setOf("AR", "BR"), m.abroad.keys)
    }

    @Test fun mergeAbroad_addsMatchWithoutChile() {
        val base = listOf(WebAgenda.Match("Colo Colo", "La Serena", "Primera", t, listOf("TNT Sports Premium")))
        val ab = listOf(WebAgenda.Match("Vélez Sarsfield", "Independiente", "Liga", t, emptyList(), abroad = mapOf("AR" to listOf("TNT Sports Premium"))))
        val all = WebAgenda.mergeAbroad(base, ab)
        assertEquals(2, all.size)
        assertEquals(emptyList<String>(), all.first { it.home.startsWith("Vélez") }.channels)
    }

    @Test fun json_roundTripKeepsAbroad() {
        val m = WebAgenda.Match("A", "B", "C", t, listOf("ESPN"), abroad = mapOf("BR" to listOf("ESPN 4")))
        assertEquals(mapOf("BR" to listOf("ESPN 4")), WebAgenda.fromJson(WebAgenda.toJson(listOf(m))).single().abroad)
    }

    @Test fun json_oldFormatWithoutAb_readsEmptyAbroad() {
        val old = """[{"h":"A","a":"B","c":"C","s":$t,"ch":["ESPN"]}]"""
        assertEquals(emptyMap<String, List<String>>(), WebAgenda.fromJson(old).single().abroad)
    }
}
