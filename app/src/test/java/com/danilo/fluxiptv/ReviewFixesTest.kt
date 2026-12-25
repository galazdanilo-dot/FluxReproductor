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

    // Flux 2 nunca ofrece (ni instala) el APK de la otra app, Flux
    @Test fun otherAppsReleaseIsNotOffered() = assertEquals(null, Updater.parse("""{"tag_name":"v9.0","assets":[
        {"name":"Flux-Reproductor.apk","browser_download_url":"https://github.com/galazdanilo-dot/FluxIPTV/releases/download/v9.0/Flux-Reproductor.apk","digest":"sha256:${"a".repeat(64)}"}]}"""))

    // Guía, Ligas y Favoritos siguen accesibles dentro de su pestaña
    @Test fun liveHoldsGuide() = assertEquals(listOf(Section.LIVE, Section.GUIDE), subSections(ModernTab.LIVE))
    // Deportes por pestañas (09/12/2026): Fútbol · NBA · F1 · UFC · Tenis · Gestionar
    @Test fun sportsHoldsLeagues() = assertEquals(
        listOf(Section.AGENDA, Section.SPORT_NBA, Section.SPORT_F1, Section.SPORT_UFC, Section.SPORT_TENNIS, Section.SPORT_NFL, Section.LEAGUES),
        subSections(ModernTab.SPORTS))
    @Test fun homeHoldsFavorites() = assertEquals(listOf(Section.HOME, Section.FAVORITES), subSections(ModernTab.HOME))
    @Test fun moviesHasNoSubs() = assertEquals(listOf(Section.MOVIES), subSections(ModernTab.MOVIES))
}
