package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test
import java.util.TimeZone

class AccountLineTest {
    private val utc = TimeZone.getTimeZone("UTC")

    @Test fun connections_in_use_and_max() =
        assertEquals("1 de 2 en uso", XtreamApi.connectionsText(1, 2))

    @Test fun unknown_active_shows_only_max() =
        assertEquals("máximo 3", XtreamApi.connectionsText(-1, 3))

    @Test fun unknown_everything_is_null() =
        assertEquals(null, XtreamApi.connectionsText(-1, 0))

    @Test fun expiry_date() =
        assertEquals("15/01/2027", XtreamApi.expiryText(1_799_971_200L, utc)) // 2027-01-15 00:00 UTC

    @Test fun no_expiry_is_unlimited() =
        assertEquals("sin vencimiento", XtreamApi.expiryText(null, utc))
}
