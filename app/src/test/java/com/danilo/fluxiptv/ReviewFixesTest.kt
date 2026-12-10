package com.danilo.fluxiptv

import com.danilo.fluxiptv.data.TvHome
import com.danilo.fluxiptv.data.Updater
import com.danilo.fluxiptv.player.FluxLink
import com.danilo.fluxiptv.ui.Section
import com.danilo.fluxiptv.ui.moderna.ModernTab
import com.danilo.fluxiptv.ui.moderna.subSections
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ReviewFixesTest {
    // la fila de la pantalla de inicio de Android TV debe abrir Flux 2, no Flux
    @Test fun tvChannelLinkOpensFlux2() = assertEquals("flux2://home", TvHome.HOME_LINK)

    // "Enviar a la TV" debe encontrar equipos Flux 2 y no los de Flux
    @Test fun discoveryAcceptsFlux2() = assertTrue(FluxLink.isOwnService("._flux2tv._tcp"))
    @Test fun discoveryRejectsFlux() = assertFalse(FluxLink.isOwnService("._fluxtv._tcp"))

    // ninguna URL guardada puede hacer que Flux 2 ofrezca (e instale) el APK de Flux
    @Test fun updatesAreOff() = assertFalse(Updater.ENABLED)

    // Guía, Ligas y Favoritos siguen accesibles dentro de su pestaña
    @Test fun liveHoldsGuide() = assertEquals(listOf(Section.LIVE, Section.GUIDE), subSections(ModernTab.LIVE))
    // Deportes por pestañas (09/12/2026): Fútbol · NBA · F1 · UFC · Tenis · Gestionar
    @Test fun sportsHoldsLeagues() = assertEquals(
        listOf(Section.AGENDA, Section.SPORT_NBA, Section.SPORT_F1, Section.SPORT_UFC, Section.SPORT_TENNIS, Section.SPORT_NFL, Section.LEAGUES),
        subSections(ModernTab.SPORTS))
    @Test fun homeHoldsFavorites() = assertEquals(listOf(Section.HOME, Section.FAVORITES), subSections(ModernTab.HOME))
    @Test fun moviesHasNoSubs() = assertEquals(listOf(Section.MOVIES), subSections(ModernTab.MOVIES))
}
