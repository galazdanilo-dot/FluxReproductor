package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.TimeZone

/** Todos los canales que dan un partido: nombres y programas reales de las listas del 26/12/2026 */
class AllChannelsTest {
    private val h = 3_600_000L
    private val kick = 1_798_300_800_000L
    private fun game(home: List<String>, away: List<String>) = Leagues.Game("1", home, away, kick, "pre", "", null, null)
    private val everton = game(listOf("Everton"), listOf("Sunderland"))
    private fun prog(title: String, desc: String?, from: Long = -600_000L, len: Long = 130 * 60_000L) =
        Program(playlistId = 1, channelEpgId = "x", start = kick + from, stop = kick + from + len, title = title, desc = desc, gen = 0)

    @Test fun teamsOnlyInTheDescription() {
        assertTrue(MatchChannels.inDescription(everton, prog("Fútbol Premier League", "Jornada 17 de la temporada 2026-27 de la Premier League. Everton se enfrenta a Sunderland. Desde el estadio Hill")))
        assertTrue(MatchChannels.inDescription(everton, prog("Premier League Soccer", "Everton host Sunderland in the Premier League at Hill Dickinson Stadium.")))
        // otro partido de la misma fecha
        assertFalse(MatchChannels.inDescription(everton, prog("Fútbol Premier League", "Jornada 17. Fulham se enfrenta a Brighton.")))
    }

    @Test fun manchesterCityIsNotManchesterUnited() {
        val g = game(listOf("Newcastle United", "Newcastle"), listOf("Manchester City", "Man City"))
        assertTrue(MatchChannels.inDescription(g, prog("Live: Saturday Night Football", "Newcastle United play host to Manchester City at St James' Park.")))
        assertFalse(MatchChannels.inDescription(g, prog("Live: Saturday Night Football", "Newcastle United play host to Manchester United at St James' Park.")))
    }

    @Test fun highlightsAndShortProgramsAreNotTheMatch() {
        val d = "Everton y Sunderland"
        assertFalse(MatchChannels.inDescription(everton, prog("English Football League Highlights", d)))
        assertFalse(MatchChannels.inDescription(everton, prog("Fútbol Premier League", "Resumen del partido entre $d")))
        assertFalse(MatchChannels.inDescription(everton, prog("Fútbol Premier League", d, len = 30 * 60_000L)))
        // terminó antes de que empezara el partido, o empezó cuando ya iba la mitad
        assertFalse(MatchChannels.inDescription(everton, prog("Fútbol Premier League", d, from = -2 * h, len = 2 * h)))
        assertFalse(MatchChannels.inDescription(everton, prog("Fútbol Premier League", d, from = h)))
    }

    @Test fun aChannelWhoseOwnGuideSaysSomethingElseIsNotOffered() {
        assertTrue(MatchChannels.contradicts(everton, prog("Fulham vs Brighton", null)))
        assertTrue(MatchChannels.contradicts(everton, prog("Law & Order", "Un caso")))
        assertTrue(MatchChannels.contradicts(everton, prog("Fútbol Premier League", "Fulham se enfrenta a Brighton.")))
        assertFalse(MatchChannels.contradicts(everton, prog("Everton vs Sunderland", null)))
        assertFalse(MatchChannels.contradicts(everton, prog("Fútbol Premier League", "Everton se enfrenta a Sunderland.")))
        // no dice qué partido: puede ser
        assertFalse(MatchChannels.contradicts(everton, prog("Fútbol Premier League", "Jornada 17.")))
    }

    @Test fun oneGuideForAllTheEspnIsNotTrusted() {
        val p = prog("Fútbol Premier League", "Jornada 17 de la Premier League. Everton se enfrenta a Sunderland.")
        fun hits(vararg n: String) = n.mapIndexed { i, s -> ProgramHit(p, "$i", s, null, 0, "", 0) }
        fun names(vararg n: String) = MatchChannels.trusted(hits(*n)).map { it.sName }
        assertEquals(emptyList<String>(), names("Arg| ESPN 1 FHD", "Arg| ESPN 2 HD", "Arg| ESPN 3 FHD"))
        assertEquals(listOf("ESPN CL *FHD", "ESPN 1 HD", "ESPN 6 HD"), names("ESPN CL *FHD", "ESPN 1 HD", "ESPN 6 HD"))
        // guía en español en un ESPN de EE. UU.: es la de Sudamérica
        assertEquals(listOf("ESPN SUR HD"), names("ESPN SUR HD", "USA: ESPN HD"))
        assertEquals(emptyList<String>(), names("ESPN U HD"))
    }

    // 26/12/2026: la guía ponía Everton en ESPN 6 y ESPN 6 daba Moto2; la página decía ESPN
    @Test fun thePageSaysWhichEspn() {
        val page = listOf("Disney+ Premium", "ESPN")
        fun ok(n: String, p: List<String> = page) = MatchChannels.pageAgrees(n, p)
        assertFalse(ok("ESPN 6 CL *FHD"))
        assertFalse(ok("MX |* ESPN 2 HD"))
        assertTrue(ok("ESPN CL *FHD"))
        assertTrue(ok("PE | ESPN 1 SD"))
        assertTrue(ok("ESPN SUR HD"))
        assertTrue(ok("UNIVERSO"))
        // la página no nombra ningún ESPN: no se sabe
        assertTrue(ok("ESPN 6 HD", listOf("Disney+ Premium")))
        assertTrue(ok("ESPN 5 CL *HD", listOf("ESPN 5", "ESPN")))
    }

    // la carpeta «DEPORTES ESPN | FOX | D SPORTS» de una lista: Sur, el número 1 y las opciones
    @Test fun theSportsFolderIsRecognized() {
        val cat = "DEPORTES ESPN | FOX | D SPORTS"
        for (n in listOf("ESPN 5 CL *FHD", "ESPN 5 *FHD", "ESPN 5 SUR *FHD", "ESPN 5 SUR *HD | op2", "ESPN 5 SUR *LQ")) {
            assertEquals(n, WebChannel.matchKey("ESPN 5"), WebChannel.matchKey(n))
            assertTrue(n, WebChannel.isLocal(n, cat))
        }
        for (n in listOf("ESPN 5 CO *HD", "ESPN 6 PE *HD", "ESPN MX *FHD")) assertFalse(n, WebChannel.isLocal(n, cat))
        assertFalse(WebChannel.isLocal("ESPN 5", "BRASIL | ESPORTES"))
        assertEquals(WebChannel.matchKey("ESPN"), WebChannel.matchKey("DHD | ESPN 1 CHI"))
        assertEquals(WebChannel.matchKey("FOX Sports"), WebChannel.matchKey("FOX SPORTS 1 AR *FHD"))
        assertEquals(WebChannel.matchKey("DSports"), WebChannel.matchKey("D.SPORTS 1 *HD | op2"))
        assertEquals(WebChannel.matchKey("DSports 2"), WebChannel.matchKey("DIRECTV SPORTS 2 *FHD"))
        assertFalse(WebChannel.matchKey("ESPN") == WebChannel.matchKey("ESPN 2 SUR"))
    }

    @Test fun eventNamesWithADash() {
        assertEquals("12:00 | Everton vs Sunderland (TNT MX)", EventName.dashed("12:00 - Everton - Sunderland (TNT MX)"))
        assertEquals("17:00 | Newcastle Utd vs Manchester City (Star+)", EventName.dashed("17:00 - Newcastle Utd - Manchester City (Star+)"))
        assertNull(EventName.dashed("12:00 | Everton vs Sunderland - Premier League"))
        assertNull(EventName.dashed("ESPN 2 - Deportes"))
        assertNull(EventName.dashed("20:00 | Mundial - Moto - GP"))
    }

    @Test fun sameChannelInAnotherList() {
        fun same(a: String, ca: String, b: String, cb: String) = WebChannel.sameSignal(a, ca, b, cb)
        assertTrue(same("ESPN SUR *FHD", "DEPORTES", "ESPN SUR HD", "ESPN"))
        assertTrue(same("ESPN 2 MX *FHD", "", "ESPN 2 | FHD", "MEXICO DEPORTES"))
        assertTrue(same("SP | SKY SPORTS MAIN EVENT", "UK", "UK | SKY SPORTS MAIN EVENT HD", "SPORTS"))
        // el ESPN 2 de cada país da otra cosa, y si no se sabe el país no se adivina
        assertFalse(same("ESPN 2 MX", "", "ESPN 2 AR", ""))
        assertFalse(same("ESPN 2 MX", "", "ESPN 2", "DEPORTES"))
        assertFalse(same("ESPN SUR", "", "ESPN MX", ""))
        // una marca de un solo país: basta el nombre
        assertTrue(same("USA | USA NETWORK", "", "USA NETWORK HD", "ENTERTAINMENT"))
        assertFalse(same("USA NETWORK", "", "UNIVERSO", ""))
    }

    @Test fun pagesOfOtherCountriesUseTheirOwnClock() {
        val html = """<tr class="cabeceraTabla"><td>Partidos de hoy sábado, 26/12/2026</td></tr>
            <tr class="cabeceraCompericion"><td colspan="5"> Premier League </td></tr>
            <tr><td class="hora ">  09:00 </td><td class="local"><span title="Everton">Everton</span></td>
            <td class="visitante"><span title="Sunderland">Sunderland</span></td>
            <td><ul class="listaCanales"><li title="FOX">FOX</li><li title="FOX One">FOX One</li></ul></td></tr>"""
        val m = WebAgenda.parse(html, TimeZone.getTimeZone("America/Mexico_City")).single()
        assertEquals(WebAgenda.parse(html.replace("09:00", "12:00")).single().start, m.start)
        assertEquals(listOf("FOX", "FOX One"), WebAgenda.abroad(listOf(m), "MX").single().abroad["MX"])
    }

    @Test fun spanishPageNamesAreCleaned() {
        val m = WebAgenda.Match("A", "B", "", kick, listOf("DAZN (Ver en directo)", "DAZN 1 (M72)", "Movistar Plus+ (M8): VER PARTIDO", "DAZN App Gratis (Ver gratis)"))
        // «DAZN» a secas es la aplicación, no un canal
        assertEquals(listOf("DAZN 1", "Movistar Plus+"), WebAgenda.abroad(listOf(m), "ES").single().abroad["ES"])
    }
}
