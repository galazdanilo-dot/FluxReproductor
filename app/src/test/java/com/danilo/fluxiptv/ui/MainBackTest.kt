package com.danilo.fluxiptv.ui

import org.junit.Assert.assertEquals
import org.junit.Test

class MainBackTest {
    @Test fun fromTheMiddleOfMoviesGoesUpToTheTabBar() {
        assertEquals(MainBack.Action.FOCUS_BAR, MainBack.decide(onHome = false, inBar = false, exitArmed = false, wide = true))
    }

    @Test fun alreadyOnTheTabBarGoesHome() {
        assertEquals(MainBack.Action.GO_HOME, MainBack.decide(onHome = false, inBar = true, exitArmed = false, wide = true))
    }

    @Test fun fromTheMiddleOfHomeAlsoGoesUpToTheTabBar() {
        assertEquals(MainBack.Action.FOCUS_BAR, MainBack.decide(onHome = true, inBar = false, exitArmed = false, wide = true))
    }

    @Test fun onHomeTabBarAsksToConfirmExit() {
        assertEquals(MainBack.Action.ARM_EXIT, MainBack.decide(onHome = true, inBar = true, exitArmed = false, wide = true))
    }

    @Test fun onHomeTabBarSecondBackExits() {
        assertEquals(MainBack.Action.EXIT, MainBack.decide(onHome = true, inBar = true, exitArmed = true, wide = true))
    }

    @Test fun phoneKeepsGoingHomeAsBefore() {
        assertEquals(MainBack.Action.GO_HOME, MainBack.decide(onHome = false, inBar = false, exitArmed = false, wide = false))
    }
}
