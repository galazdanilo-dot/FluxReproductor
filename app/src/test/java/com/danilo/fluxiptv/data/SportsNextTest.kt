package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class SportsNextTest {
    private fun rows(n: Int) = (1..n).map { SportsBoard.Row("k$it", "t", null, emptyList()) }
    @Test fun fewRowsLeaveRoomForTheNextDays() {
        assertEquals(2, SportsBoard.roomForNext(rows(0)))
        assertEquals(1, SportsBoard.roomForNext(rows(1)))
        assertEquals(1, SportsBoard.roomForNext(rows(2)))
        assertEquals(0, SportsBoard.roomForNext(rows(3)))
    }
}
