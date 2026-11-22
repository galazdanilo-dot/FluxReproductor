package com.danilo.fluxiptv.ui.moderna

import com.danilo.fluxiptv.ui.Section
import com.danilo.fluxiptv.ui.moderna.ModernTab.*
import org.junit.Assert.assertEquals
import org.junit.Test

class ModernNavTest {
    @Test fun tvOrder() = assertEquals(listOf(SEARCH, HOME, MOVIES, SERIES, LIVE, SPORTS, SETTINGS), tvTabs())
    @Test fun phoneOrder() = assertEquals(listOf(HOME, MOVIES, SERIES, SEARCH, MORE), phoneTabs())
    @Test fun moreHolds() = assertEquals(listOf(LIVE, SPORTS, SETTINGS), moreItems())
    @Test fun sportsOpensAgenda() = assertEquals(Section.AGENDA, SPORTS.section)
    @Test fun guideMarksLiveOnTv() = assertEquals(LIVE, tabFor(Section.GUIDE, phone = false))
    @Test fun leaguesMarksSportsOnTv() = assertEquals(SPORTS, tabFor(Section.LEAGUES, phone = false))
    @Test fun favoritesMarksHome() = assertEquals(HOME, tabFor(Section.FAVORITES, phone = true))
    @Test fun settingsMarksMoreOnPhone() = assertEquals(MORE, tabFor(Section.SETTINGS, phone = true))
}

class LiveTabTest {
    @Test fun labels() {
        assertEquals("Guía", subLabel(Section.GUIDE))
        assertEquals("Lista", subLabel(Section.LIVE))
    }
    @Test fun tvOpensGuidePhoneOpensList() {
        assertEquals(Section.GUIDE, defaultSection(LIVE, phone = false))
        assertEquals(Section.LIVE, defaultSection(LIVE, phone = true))
        assertEquals(Section.HOME, defaultSection(HOME, phone = false))
    }
}
