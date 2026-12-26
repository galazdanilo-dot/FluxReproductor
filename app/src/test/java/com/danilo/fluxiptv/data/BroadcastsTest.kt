package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Quién da el partido cuando ninguna lista lo tiene (26/12/2026: Charlton vs Southampton) */
class BroadcastsTest {
    private val t = 1798297200000L // 26/12/2026 15:00 UTC
    private fun ukRow(h: String, a: String, vararg ch: String) = """<tr>
<td class="home-team">
	<a title="$h v $a TV Viewing Options" class="mobile-buy-pass" href="x"><img alt="x" /></a>
</td>
<td class="start-details"><time class="sr-only" datetime="2026-12-26T15:00:00Z">Sat 26th December 2026</time></td>
<td class="channel-details">${ch.joinToString("") { """<img class="channel" alt="$h v $a Broadcast on $it" />""" }}</td></tr><tr><td class="tbhr"></td></tr>"""
    private fun usEvent(h: String, a: String, ch: String) =
        """<script type="application/ld+json">{"@context":"https://schema.org","@type":"BroadcastEvent","name":"$h vs $a","startDate":"2026-12-26T10:00:00-05:00","publishedOn":[{"@type":"BroadcastService","name":"$ch"}],"broadcastOfEvent":{"@type":"SportsEvent","homeTeam":{"name":"$h"},"awayTeam":{"name":"$a"}}}</script>"""

    private val uk = Broadcasts.parseUk(ukRow("Charlton Athletic", "Southampton", "Sky Sports+") +
        ukRow("Brighton &amp; Hove Albion", "Leeds", "TNT Sports 1", "HBO Max"))
    private val us = Broadcasts.parseUs(usEvent("Charlton Athletic", "Southampton", "Paramount+") + usEvent("Stoke City", "Wrexham", "Paramount+"))

    @Test fun readsTheUkPage() {
        assertEquals(2, uk.size)
        assertEquals(t, uk[0].start)
        assertEquals("Brighton & Hove Albion", uk[1].home)
        assertEquals(listOf("TNT Sports 1", "HBO Max"), uk[1].abroad["GB"])
    }

    @Test fun readsTheUsPage() {
        assertEquals(2, us.size)
        assertEquals(t, us[0].start)
        assertEquals(listOf("Paramount+"), us[0].abroad["US"])
    }

    @Test fun saysWhoHasIt() = assertEquals("Lo dan Sky Sports+ (Reino Unido) y Paramount+ (EE.UU.)",
        Broadcasts.text(Broadcasts.find(us + uk, "Charlton Athletic vs Southampton", t)))

    @Test fun chileGoesFirst() {
        val cl = WebAgenda.Match("Stoke City", "Wrexham", "Championship", t, listOf("Disney+ Premium"))
        assertEquals("Lo dan Disney+ Premium (Chile) y Paramount+ (EE.UU.)", Broadcasts.text(Broadcasts.find(us + cl, "Stoke City vs Wrexham", t)))
    }

    @Test fun anotherDayOrNobodySaysNothing() {
        assertNull(Broadcasts.text(Broadcasts.find(us + uk, "Charlton Athletic vs Southampton", t + 86_400_000L)))
        assertNull(Broadcasts.text(Broadcasts.find(us + uk, "Lincoln City vs Watford", t)))
    }

    @Test fun brokenPagesGiveNothing() {
        assertEquals(0, Broadcasts.parseUk("<html>403</html>").size)
        assertEquals(0, Broadcasts.parseUs("""{"@context":"https://schema.org","@type":"BroadcastEvent" roto</script>""").size)
    }
}
