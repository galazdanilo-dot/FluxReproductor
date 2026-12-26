package com.danilo.fluxiptv

import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.Leagues
import com.danilo.fluxiptv.data.SportsBoard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SportsBoardTest {
    private fun g(id: String, home: String, away: String, start: Long, league: String?, slug: String? = null) =
        Leagues.Game(id, listOf(home), listOf(away), start, "pre", "", null, null, league = league, leagueSlug = slug)

    private fun item(title: String, start: Long) = AgendaItem(title, start, start + 7_200_000L, emptyList(), isMatch = true)

    private val t0 = 1_800_000_000_000L
    private val cc = g("1", "Colo Colo", "Universidad Católica", t0, "640")
    private val hua = g("2", "Huachipato", "Deportes Concepcion", t0 - 3_600_000L, "640")
    private val rm = g("3", "Real Madrid", "Barcelona", t0, "740")
    private val nba = g("4", "Lakers", "Celtics", t0, "46")
    private val odd = g("5", "Alpha FC", "Beta FC", t0, "99999", "2025-26-liga-de-prueba")

    @Test fun parseReadsCompetitionName() {
        // el nombre de la competición de ESPN (altGameNote) va antes que la temporada
        val games = Leagues.parse(javaClass.getResource("/espn_chi1.json")!!.readText())
        assertEquals("Primera", games.first().leagueSlug)
    }

    @Test fun leagueNames() {
        assertEquals("Chile · Primera División", SportsBoard.leagueName("640", null))
        assertEquals("NBA", SportsBoard.leagueName("46", null))
        assertEquals("Liga de prueba", SportsBoard.leagueName("99999", "2025-26-liga-de-prueba"))
        assertEquals("Otra liga", SportsBoard.leagueName(null, null))
    }

    @Test fun pairJoinsGuideChannelsAndKeepsLeftovers() {
        val cards = SportsBoard.pair(listOf(item("Colo Colo vs U. Católica", t0), item("Santiago Wanderers vs Cobreloa", t0)), listOf(cc, hua))
        val ccCard = cards.first { it.game?.id == "1" }
        assertEquals("Colo Colo vs U. Católica", ccCard.item?.title)
        assertNull(cards.first { it.game?.id == "2" }.item)
        // el de la guía que ESPN no trae queda solo
        assertTrue(cards.any { it.game == null && it.item?.title == "Santiago Wanderers vs Cobreloa" })
        assertEquals(3, cards.size)
    }

    @Test fun rowsMineFirstThenLeaguesInOrderThenOthers() {
        val cards = SportsBoard.pair(listOf(item("Wanderers vs Cobreloa", t0)), listOf(cc, hua, rm, nba))
        val rows = SportsBoard.rows(cards, order = listOf("740", "640"), hidden = emptySet(), mine = { it.contains("Colo Colo") }, onlyMine = false)
        // el fútbol chileno va primero aunque el orden guardado ponga LaLiga antes (pedido del 09/12/2026)
        assertEquals(listOf("mine", "640", "740", "46", "otros"), rows.map { it.key })
        // los partidos sin ficha de ESPN vienen de las listas (canales-evento o la guía)
        assertEquals("De tus listas", rows.last().title)
        assertEquals("Tus equipos", rows[0].title)
        // en su liga también aparece
        assertEquals(listOf("2", "1"), rows.first { it.key == "640" }.cards.map { it.game?.id })
        assertEquals("https://a.espncdn.com/i/leaguelogos/soccer/500-dark/15.png", rows.first { it.key == "740" }.logo)
    }

    @Test fun hiddenLeagueGoneButMineStays() {
        val rows = SportsBoard.rows(SportsBoard.pair(emptyList(), listOf(cc, rm)), emptyList(), setOf("640"), { it.contains("Colo Colo") }, false)
        assertEquals(listOf("mine", "740"), rows.map { it.key })
    }

    @Test fun onlyMine() {
        val rows = SportsBoard.rows(SportsBoard.pair(emptyList(), listOf(cc, rm, odd)), emptyList(), emptySet(), { it.contains("Colo Colo") }, true)
        assertEquals(listOf("mine"), rows.map { it.key })
    }

    @Test fun unknownLeaguesAfterOrderedOnes() {
        val rows = SportsBoard.rows(SportsBoard.pair(emptyList(), listOf(odd, rm)), listOf("740"), emptySet(), { false }, false)
        assertEquals(listOf("740", "99999"), rows.map { it.key })
    }

    @Test fun moveInOrder() {
        val all = listOf("640", "740", "46")
        assertEquals(listOf("740", "640", "46"), SportsBoard.move(all, "740", -1))
        assertEquals(listOf("640", "46", "740"), SportsBoard.move(all, "740", 1))
        assertEquals(all, SportsBoard.move(all, "640", -1))
        assertEquals(all, SportsBoard.move(all, "nope", 1))
    }

    // la guía repite el partido más tarde: no es otro partido (Deportes mostraba la repetición en «Tus equipos»)
    @Test fun replayOfARealMatchIsDropped() {
        val h = 3_600_000L
        val cards = SportsBoard.pair(listOf(item("Colo Colo vs La Serena", t0), item("Colo Colo vs Deportes La Serena", t0 + 3 * h)),
            listOf(g("1", "Colo Colo", "La Serena", t0, "640")))
        assertEquals(1, cards.size)
        assertEquals("1", cards.single().game?.id)
    }

    @Test fun guideMatchWithoutEspnStays() {
        val cards = SportsBoard.pair(listOf(item("Magallanes vs San Marcos", t0)), listOf(g("1", "Colo Colo", "La Serena", t0, "640")))
        assertEquals(2, cards.size)
    }

    @Test fun replayWrittenInPortugueseIsDropped() {
        val cards = SportsBoard.pair(listOf(item("Espanha vs Chile", t0 + 6 * 3_600_000L)), listOf(g("9", "España", "Chile", t0, "fifa")))
        assertEquals(listOf("9"), cards.map { it.game?.id })
    }

    // 14/12/2026: la guía de Redworld daba Levante vs Alavés (jugado el 12/12) a las 17:30 en ESPN 3 y Deportes decía «EN DIRECTO»
    @Test fun guideMatchPlayedOnAnotherDayIsAReplay() {
        val d = 86_400_000L
        val past = listOf(g("7", "Levante", "Alavés", t0 - 2 * d, "740"))
        val cards = SportsBoard.pair(listOf(item("Levante vs Deportivo Alavés", t0), item("Magallanes vs San Marcos", t0)), emptyList(), past)
        val levante = cards.single { it.title.startsWith("Levante") }
        assertEquals(t0 - 2 * d, levante.replayOf)
        assertNull(cards.single { it.title.startsWith("Magallanes") }.replayOf)
    }

    @Test fun eventChannelIsNotMarkedAsReplay() {
        // un canal-evento no es la guía: si el nombre es viejo, lo filtra EventSeen
        val past = listOf(g("7", "Levante", "Alavés", t0 - 86_400_000L, "740"))
        val ev = item("Levante vs Alavés", t0).copy(isEvent = true)
        assertNull(SportsBoard.pair(listOf(ev), emptyList(), past).single().replayOf)
    }

    @Test fun replaysGoLastInTheirRow() {
        val past = listOf(g("7", "Levante", "Alavés", t0 - 86_400_000L, "740"))
        val cards = SportsBoard.pair(listOf(item("Levante vs Alavés", t0), item("Magallanes vs San Marcos", t0 + 3_600_000L)), emptyList(), past)
        val row = SportsBoard.rows(cards, emptyList(), emptySet(), { false }, false).single()
        assertEquals(listOf("Magallanes vs San Marcos", "Levante vs Alavés"), row.cards.map { it.title })
    }

    @Test fun playedLineSaysTheDay() {
        val c = java.util.Calendar.getInstance().apply { clear(); set(2026, 11, 12, 10, 0) }
        assertEquals("Jugado sáb 12/12", SportsBoard.playedLine(c.timeInMillis))
    }

    // 14/12/2026: Pto. Montt vs Valdivia (Primera B, ESPN no la tiene) a las 19:30 y otra vez a las 21:30 en la guía
    @Test fun sameMatchLaterTheSameDayIsAReplay() {
        val h = 3_600_000L
        val cards = SportsBoard.pair(listOf(item("Pto. Montt vs CD Valdivia", t0 + 2 * h), item("Puerto Montt vs Valdivia", t0)), emptyList())
        assertNull(cards.single { it.start == t0 }.replayOf)
        assertEquals(t0, cards.single { it.start == t0 + 2 * h }.replayOf)
    }

    @Test fun theOneFromThePageIsTheLiveOne() {
        // la página dice la hora real: si la guía lo da antes, lo de antes era otra cosa (la previa repetida)
        val h = 3_600_000L
        val web = item("Puerto Montt vs Valdivia", t0 + 2 * h).copy(isWeb = true)
        val cards = SportsBoard.pair(listOf(item("Pto. Montt vs CD Valdivia", t0), web), emptyList())
        assertNull(cards.single { it.start == t0 + 2 * h }.replayOf)
        assertEquals(t0 + 2 * h, cards.single { it.start == t0 }.replayOf)
    }

    @Test fun sameMatchCloseInTimeIsNotAReplay() {
        // dos canales con el mismo partido a 30 min (cada guía lo pone a su manera): los dos en vivo
        val cards = SportsBoard.pair(listOf(item("Pto. Montt vs Valdivia", t0), item("Puerto Montt vs Valdivia", t0 + 30 * 60_000L)), emptyList())
        assertTrue(cards.all { it.replayOf == null })
    }

    @Test fun playedLineSaysTodayWithTheHour() {
        val c = java.util.Calendar.getInstance().apply { clear(); set(2026, 11, 14, 19, 30) }
        assertEquals("Jugado hoy 19:30", SportsBoard.playedLine(c.timeInMillis, c.timeInMillis + 2 * 3_600_000L))
    }
}
