package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

/** El canal de un partido lo eliges tú y Flux lo recuerda (10/12/2026) */
class ChannelChoicesTest {
    @Test fun pageNameLearnsYourChannel() {
        val c = ChannelChoices.Data()
        val next = c.learn(pageChannels = listOf("Paramount+"), chosenName = "DEP| PARAMOUNT PLUS EVENTOS 1")
        // la página escribe «Paramount+»: ahora también se busca el canal que elegiste
        assertEquals(listOf("PARAMOUNT PLUS", WebChannel.key("DEP| PARAMOUNT PLUS EVENTOS 1")), next.keysFor("Paramount+"))
        assertEquals(listOf("ESPN"), next.keysFor("ESPN"))
    }

    @Test fun sameNameNeedsNoAlias() {
        val c = ChannelChoices.Data().learn(listOf("HBO MAX"), "DEP| TNT SPORTS EN MAX (Eventos)")
        assertEquals(emptyMap<String, String>(), c.aliases)
    }

    @Test fun matchKeepsYourPick() {
        val c = ChannelChoices.Data().pick("365:123", ChannelChoices.Pick(7, "8697", 1_000))
        assertEquals(ChannelChoices.Pick(7, "8697", 1_000), c.picks["365:123"])
    }

    @Test fun oldPicksAreDropped() {
        val c = ChannelChoices.Data().pick("viejo", ChannelChoices.Pick(7, "1", 0)).pick("nuevo", ChannelChoices.Pick(7, "2", 10 * 86_400_000L))
        assertEquals(setOf("nuevo"), c.prune(now = 10 * 86_400_000L).picks.keys)
    }

    @Test fun survivesSaving() {
        val c = ChannelChoices.Data().learn(listOf("Paramount+"), "PARAMOUNT PLUS 1").pick("g1", ChannelChoices.Pick(3, "44", 99))
        assertEquals(c, ChannelChoices.Data.decode(c.encode()))
    }
}
