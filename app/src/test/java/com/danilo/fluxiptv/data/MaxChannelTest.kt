package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Test

/** Copa Chile por «HBO MAX» en la página; en la lista es «TNT SPORTS EN MAX (Eventos)» (09/12/2026) */
class MaxChannelTest {
    private val page = WebChannel.key("HBO MAX")

    @Test fun hboMaxIsTntSportsEnMax() {
        assertEquals(page, WebChannel.key("DEP|  TNT SPORTS EN MAX (Eventos)"))
        assertEquals(page, WebChannel.key("DEP| TNT SPORTS EN MAX (Eventos) 2MB"))
    }

    @Test fun twoMbIsTheLightVersion() {
        // en la tarjeta salía la de 2MB; la normal es mejor, la liviana queda de respaldo
        assertEquals(1, com.danilo.fluxiptv.player.Variants.rank("DEP| TNT SPORTS EN MAX (Eventos) 2MB"))
        assertEquals(2, com.danilo.fluxiptv.player.Variants.rank("DEP|  TNT SPORTS EN MAX (Eventos)"))
    }

    @Test fun otherMaxChannelsStayApart() {
        assertNotEquals(page, WebChannel.key("DEP| MAX 2 (Eventos)"))
        assertNotEquals(page, WebChannel.key("Cinemax"))
        // «CA | MAX» de otra lista: no se sabe si es el de la Copa Chile (10/12/2026, salía primero en la ficha)
        assertNotEquals(page, WebChannel.key("CA | MAX"))
        assertNotEquals(page, WebChannel.key("CL | TNT Sports Premium HD (SOLO EVENTOS)"))
    }
}
