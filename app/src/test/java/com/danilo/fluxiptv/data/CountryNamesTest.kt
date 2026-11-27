package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Inicio mostraba dos veces «España vs Chile» / «Spain vs Chile» (27/11, MEGA): ESPN y la página nombran distinto */
class CountryNamesTest {
    @Test fun espanaYSpainSonElMismoPartido() = assertEquals(1, Agenda.teamsOrder("España vs Chile", "Spain vs Chile"))
    @Test fun otrosPaises() {
        assertTrue(Agenda.sameTeams("Germany vs Brazil", "Alemania vs Brasil"))
        assertTrue(Agenda.sameTeams("England - Netherlands", "Inglaterra vs Países Bajos"))
        assertTrue(Agenda.sameTeams("United States vs Mexico", "Estados Unidos vs México"))
        assertTrue(Agenda.sameTeams("South Korea vs Japan", "Corea del Sur vs Japón"))
    }
    @Test fun noJuntaPaisesDistintos() = assertEquals(0, Agenda.teamsOrder("España vs Chile", "Francia vs Chile"))
}
