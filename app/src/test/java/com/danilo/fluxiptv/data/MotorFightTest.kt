package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fórmula 1 y UFC en Deportes (ESPN, 09/12/2026) */
class MotorFightTest {
    private val f1 = """{"events":[{"id":"600","uid":"s:2000~l:2030~e:600","name":"Etihad Airways Abu Dhabi Grand Prix",
      "circuit":{"address":{"city":"Abu Dhabi","country":"Emiratos Árabes Unidos"}},
      "competitions":[
       {"id":"1","date":"2026-12-04T09:30Z","type":{"abbreviation":"FP1"},"status":{"type":{"name":"STATUS_FINAL","state":"post"}},"competitors":[]},
       {"id":"4","date":"2026-12-05T14:00Z","type":{"abbreviation":"Qual"},"status":{"type":{"name":"STATUS_FINAL","state":"post","shortDetail":"Final"}},"competitors":[]},
       {"id":"5","date":"2026-12-06T13:00Z","type":{"abbreviation":"Race"},"status":{"type":{"name":"STATUS_SCHEDULED","state":"pre","shortDetail":"6/12"}},"competitors":[]}]},
      {"id":"601","uid":"s:2000~l:2030~e:601","name":"Heineken Las Vegas Grand Prix","circuit":{"address":{"city":"Nevada","country":"USA"}},
      "competitions":[{"id":"9","date":"2026-11-22T04:00Z","type":{"abbreviation":"Race"},"status":{"type":{"name":"STATUS_FINAL","state":"post"}},"competitors":[]}]},
      {"id":"602","uid":"s:2000~l:2030~e:602","name":"MSC Cruises São Paulo Grand Prix","circuit":{"address":{"city":"Sao Paulo","country":"Brasil"}},
      "competitions":[{"id":"10","date":"2026-11-08T17:00Z","type":{"abbreviation":"Race"},"status":{"type":{"name":"STATUS_FINAL","state":"post"}},"competitors":[]}]}]}"""

    private val ufc = """{"events":[{"id":"700","uid":"s:3301~l:3321~e:700","name":"UFC 335: Oliveira vs. Lopes","competitions":[
       {"id":"71","date":"2026-12-12T22:00Z","type":{"abbreviation":"Flyweight"},"status":{"type":{"name":"STATUS_SCHEDULED","state":"pre"}},
        "competitors":[{"order":1,"athlete":{"displayName":"Roque Conceição","flag":{"href":"https://a.espncdn.com/bra.png"}}},{"order":2,"athlete":{"displayName":"Nilson Rojas"}}]},
       {"id":"79","date":"2026-12-13T02:00Z","type":{"abbreviation":"Lightweight"},"status":{"type":{"name":"STATUS_SCHEDULED","state":"pre","shortDetail":"12/12"}},
        "broadcasts":[{"names":["Paramount+"]}],
        "competitors":[{"order":1,"athlete":{"displayName":"Charles Oliveira","shortName":"C. Oliveira","flag":{"href":"https://a.espncdn.com/bra.png"}}},
                       {"order":2,"athlete":{"displayName":"Diego Lopes","flag":{"href":"https://a.espncdn.com/bra.png"}}}]}]}]}"""

    @Test fun f1QualifyingAndRaceButNoPractice() {
        val l = Leagues.parseRaces(f1)
        assertEquals(listOf("f1:4", "f1:5", "f1:9", "f1:10"), l.map { it.id })
        assertEquals(listOf("GP Abu Dhabi"), l[0].home.take(1))
        assertEquals("Clasificación", l[0].away.first())
        assertEquals("Carrera", l[1].away.first())
        assertEquals("2030", l[1].league)
        assertEquals("pre", l[1].state)
    }

    @Test fun f1PlaceWithoutSponsor() {
        val l = Leagues.parseRaces(f1)
        assertEquals("GP Las Vegas", l[2].home.first())
        assertEquals("GP São Paulo", l[3].home.first())
    }

    @Test fun ufcMainEventIsTheCard() {
        val g = Leagues.parseFights(ufc).single()
        assertEquals("ufc:700", g.id)
        assertEquals("Charles Oliveira", g.home.first()); assertEquals("Diego Lopes", g.away.first())
        assertTrue("Oliveira" in g.home)
        assertEquals(1_797_127_200_000L, g.start)   // la pelea estelar: 23:00 de Chile
        assertEquals("3321", g.league)
        assertEquals("https://a.espncdn.com/bra.png", g.homeLogo)
        assertEquals(listOf("Paramount+"), g.broadcasts)
    }

    @Test fun namesInDeportes() {
        assertEquals("Fórmula 1", SportsBoard.leagueName("2030", null))
        assertEquals("UFC", SportsBoard.leagueName("3321", null))
    }
}
