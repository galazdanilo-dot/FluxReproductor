package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** Al instalar, lo de adultos sale bloqueado; al crear la clave se puede desbloquear (09/12/2026) */
class AdultDefaultTest {
    @Test fun freshInstallStartsWithAdultsHidden() {
        assertEquals(true, Parental.initialAdultFilter(freshInstall = true, alreadySet = false))
    }

    @Test fun updateDoesNotTouchIt() {
        assertEquals(null, Parental.initialAdultFilter(freshInstall = false, alreadySet = false))
        assertEquals(null, Parental.initialAdultFilter(freshInstall = true, alreadySet = true))
    }

    @Test fun withoutPinAdultsStayHidden() {
        assertEquals(true, Parental.on(kids = false, hasPin = false, unlocked = false, adultFilter = true))
    }

    @Test fun creatingThePinUnlocks() {
        assertEquals(false, Parental.on(kids = false, hasPin = true, unlocked = true, adultFilter = true))
        assertEquals(true, Parental.on(kids = false, hasPin = true, unlocked = false, adultFilter = true))
    }

    @Test fun noPinNoFilterNothingHidden() {
        assertEquals(false, Parental.on(kids = false, hasPin = false, unlocked = false, adultFilter = false))
        assertEquals(true, Parental.on(kids = true, hasPin = false, unlocked = false, adultFilter = false))
    }
}
