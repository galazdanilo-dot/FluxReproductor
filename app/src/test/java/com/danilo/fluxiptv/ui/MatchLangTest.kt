package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.Agenda
import com.danilo.fluxiptv.data.AgendaItem
import com.danilo.fluxiptv.data.ChannelLang
import com.danilo.fluxiptv.data.Program
import com.danilo.fluxiptv.data.ProgramHit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Test

/** La tarjeta del partido propone un canal en el idioma que elegiste */
class MatchLangTest {
    private fun h(pid: Long, id: String, name: String, epg: String = "guia") =
        ProgramHit(Program(playlistId = pid, channelEpgId = epg, start = 0, stop = 1, title = "A vs B", desc = null, gen = 0), id, name, null, 0, "", 0)
    private val cl = h(1, "cl", "ESPN CL FHD")
    private val br = h(2, "br", "ESPN HD")
    private val uk = h(2, "uk", "SKY SPORTS MAIN EVENT")
    private fun item(vararg c: ProgramHit) = AgendaItem("A vs B", 0, 1, c.toList(), isMatch = true)

    init { MatchLang.learn(mapOf((2L to "br") to ChannelLang.PT)) }
    @After fun clean() { MatchLang.current = null }

    @Test fun withoutChoiceNothingChanges() {
        assertEquals("cl", bestChannel(item(br, cl, uk)).sStreamId)
        assertEquals("cl", teamChannel(item(br, cl, uk), 1).sStreamId)
    }

    @Test fun theChosenLanguageGoesFirstEvenInAnotherList() {
        MatchLang.current = ChannelLang.PT
        assertEquals("br", bestChannel(item(cl, br, uk)).sStreamId)
        assertEquals("br", teamChannel(item(cl, br, uk), 1).sStreamId)
        MatchLang.current = ChannelLang.EN
        assertEquals("uk", bestChannel(item(cl, br, uk)).sStreamId)
    }

    @Test fun withoutThatLanguageTheBestOfAll() {
        MatchLang.current = ChannelLang.EN
        assertEquals("cl", bestChannel(item(br, cl)).sStreamId)
    }

    @Test fun theChannelYouPickedByHandWins() {
        MatchLang.current = ChannelLang.PT
        assertEquals("mio", bestChannel(item(cl, br, h(1, "mio", "ESPN 6 HD", Agenda.PICK_EPG))).sStreamId)
    }

    // 26/12/2026: con Español, Fulham proponía TEN (guía de una lista) y no DAZN 1 (página de España)
    @Test fun inYourLanguageTheConfirmedByThePageGoesFirst() {
        val ten = h(1, "ten", "TEN FHD"); val dazn = h(1, "dazn", "DAZN 1 FHD", Agenda.WEB_EPG).let { it.copy(program = it.program.copy(desc = "Premier League · según la página de España")) }
        MatchLang.learn(mapOf((1L to "ten") to ChannelLang.ES, (1L to "dazn") to ChannelLang.ES))
        MatchLang.current = ChannelLang.ES
        assertEquals("dazn", bestChannel(item(ten, dazn)).sStreamId)
    }

    @Test fun theCardSaysTheLanguageWhenItIsNotSpanish() {
        assertEquals("ESPN HD · Portugués", cardChannel(br))
        assertEquals("ESPN CL FHD", cardChannel(cl))
    }
}
