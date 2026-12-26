package com.danilo.fluxiptv.data

import com.danilo.fluxiptv.data.MatchDetail.Event
import com.danilo.fluxiptv.data.MatchDetail.EventKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Goles, tarjetas y cambios reales: ESPN Aston Villa 2–0 Leeds (401878737) y 365Scores Concepción 1–5 U. de Chile (4650500) */
class MatchEventsTest {
    private fun res(name: String) = javaClass.classLoader!!.getResource(name)!!.readText()
    private val espn by lazy { MatchDetail.parseEspn(res("espn_events.json"), "362", "357") }
    private val s365 by lazy { MatchDetail.parse365(res("s365_events.json"), null, null) }

    @Test fun espnGoalWithAssistAndRunningScore() =
        assertEquals(Event("16'", EventKind.GOAL, true, "Nicolas Jackson", "Johan Manzambi", "1–0"), espn.events.first())

    @Test fun espnOwnGoalCountsForTheOtherTeam() =
        assertEquals(Event("28'", EventKind.OWN_GOAL, true, "Ilia Gruev", null, "2–0"), espn.events.first { it.kind == EventKind.OWN_GOAL })

    @Test fun espnCardsAndChangesButNotKickoffNorHalftime() {
        assertEquals(Event("23'", EventKind.YELLOW, false, "Melvin Bard", null, null), espn.events[1])
        assertEquals(Event("62'", EventKind.CHANGE, false, "Noah Okafor", "Ilia Gruev", null), espn.events.first { it.kind == EventKind.CHANGE })
        assertTrue(espn.events.none { it.player.isBlank() })
    }

    @Test fun s365PenaltyAssistAndFinalScore() {
        assertEquals(Event("19'", EventKind.PENALTY, false, "Charles Aránguiz", null, "0–1"), s365.events.first())
        assertEquals(Event("23'", EventKind.GOAL, false, "Nicolas Fernandez", "Tobías Reinhart", "0–2"), s365.events[1])
        assertEquals("1–5", s365.events.last { it.score != null }.score)
        assertEquals("90'+4'", s365.events.last().minute)
        assertEquals(Event("35'", EventKind.CHANGE, true, "Jorge Henríquez", "Ariel Cáceres", null), s365.events.first { it.kind == EventKind.CHANGE })
    }

    @Test fun s365OwnGoalGoesToTheTeamThatTheScoreSays() {
        val json = """{"game":{"homeCompetitor":{"id":1,"score":1.0},"awayCompetitor":{"id":2,"score":0.0},"statusGroup":4,
            "members":[{"id":9,"name":"Juan Pérez"}],"events":[{"competitorId":2,"gameTimeDisplay":"10'","playerId":9,
            "eventType":{"id":1,"name":"Gol","subTypeId":2,"subTypeName":"Autogol"}}]}}"""
        assertEquals(Event("10'", EventKind.OWN_GOAL, true, "Juan Pérez", null, "1–0"), MatchDetail.parse365(json, null, null).events.single())
    }

    @Test fun summaryTabGoesFirstAndSurvivesAnEmptyRefresh() {
        assertEquals("Resumen", MatchDetail.tabsOf(espn).first())
        assertEquals(espn.events, MatchDetail.keep(espn, espn.copy(events = emptyList())).events)
    }

    @Test fun shootoutKicksAreNotGoals() {
        val j = """{"keyEvents":[{"type":{"type":"goal"},"scoringPlay":true,"shootout":true,"clock":{"displayValue":"120'"},"team":{"id":"1"},"participants":[{"athlete":{"displayName":"X"}}]}]}"""
        assertTrue(MatchDetail.parseEspn(j, "1", "2").events.isEmpty())
    }
}
