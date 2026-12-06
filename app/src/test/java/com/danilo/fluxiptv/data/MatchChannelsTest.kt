package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Títulos reales de la guía del 06/12/2026 (Tottenham–Arsenal, 13:30 en Chile) */
class MatchChannelsTest {
    private val fmt = java.text.SimpleDateFormat("yyyy-MM-dd HH:mm").apply { timeZone = java.util.TimeZone.getTimeZone("America/Santiago") }
    private fun t(h: String) = fmt.parse("2026-12-06 $h")!!.time
    private var n = 0
    private fun hit(at: String, ch: String, title: String, epg: String = "e$n", sid: String = "s${n}") = ProgramHit(
        Program(playlistId = 10, channelEpgId = epg, start = t(at), stop = t(at) + 2 * 3_600_000L, title = title, desc = null, gen = 0),
        sStreamId = sid.also { n++ }, sName = ch, sLogo = null, sNum = n, sCategoryId = "c", sArchiveDays = 0)

    private val spurs = Leagues.Game(id = "x", home = listOf("Tottenham Hotspur", "Tottenham"), away = listOf("Arsenal"), start = t("13:30"),
        state = "pre", detail = "", scoreHome = null, scoreAway = null)
    private val tnt = "Tottenham Hotspur vs. Arsenal, Fecha 14, Tottenham Hotspur Stadium"

    @Test fun pickFindsAllTottenhamChannels() {
        val hits = listOf(
            hit("13:00", "TNT *FHD", tnt),
            hit("13:20", "ESPN 2 CO *HD", tnt),
            hit("13:20", "DEP | Dazn 1 FHD (ES)", "DIRECTO Jornada 14: Tottenham - Arsenal T26/27 · Premier League"),
            hit("13:30", "SP | ARENA 1 PREMIUM", "Fudbal - Engleska liga: Tottenham - Arsenal"),
            hit("14:20", "ESPN SUR *FHD", "Tottenham vs. Arsenal"),
            hit("14:20", "ESPN AR *FHD", "Tottenham vs. Arsenal"),
            hit("14:20", "ESPN LATINOAMERICA *HD", "Tottenham vs. Arsenal"),
            hit("14:20", "SP | DAZN 1 ES *HD", "Premier League: Tottenham - Arsenal"),
        )
        val got = MatchChannels.pick(spurs, hits, emptyList())
        assertEquals(8, got.size)
        assertEquals(8, got.map { it.sStreamId }.distinct().size)
    }

    @Test fun pickDropsLateReplay() {
        val got = MatchChannels.pick(spurs, listOf(hit("21:00", "ESPN CO *HD", tnt)), emptyList())
        assertTrue(got.isEmpty())
    }

    @Test fun pickKeepsNearestPerChannel() {
        val hits = listOf(
            hit("13:00", "SP | ARENA 1 PREMIUM", "Fudbal - Klasici Premijer Lige: Tottenham - Arsenal 2015/16", sid = "arena"),
            hit("13:30", "SP | ARENA 1 PREMIUM", "Fudbal - Engleska liga: Tottenham - Arsenal", sid = "arena"),
        )
        val got = MatchChannels.pick(spurs, hits, emptyList())
        assertEquals(1, got.size)
        assertEquals(t("13:30"), got.single().program.start)
    }

    @Test fun pickNeedsBothTeams() {
        val got = MatchChannels.pick(spurs, listOf(hit("13:30", "ESPN 3 *HD", "Tottenham Hotspur vs. Chelsea")), emptyList())
        assertTrue(got.isEmpty())
    }

    @Test fun pickMatchesAbbreviatedNames() {
        val uc = Leagues.Game(id = "y", home = listOf("Universidad Católica", "U. Católica"), away = listOf("Universidad de Concepción"),
            start = t("12:00"), state = "pre", detail = "", scoreHome = null, scoreAway = null)
        val got = MatchChannels.pick(uc, listOf(hit("12:00", "TNT SPORTS CHILE", "U. Católica vs U. de Concepción")), emptyList())
        assertEquals(1, got.size)
    }

    @Test fun pickKeepsWebAndEvents() {
        val web = hit("13:30", "ESPN CHILE", "Tottenham vs Arsenal", epg = Agenda.WEB_EPG)
        val ev = hit("11:30", "EVENTOS 3", "Tottenham vs Arsenal", epg = Agenda.EVENT_EPG)
        val got = MatchChannels.pick(spurs, listOf(web), listOf(ev))
        assertEquals(setOf(web.sStreamId, ev.sStreamId), got.map { it.sStreamId }.toSet())
    }

    @Test fun pickSkipsReplayTitles() {
        val got = MatchChannels.pick(spurs, listOf(hit("13:40", "ESPN 4", "Tottenham vs. Arsenal (R)")), emptyList())
        assertFalse(got.any { it.sName == "ESPN 4" })
    }

    /** LIKE de SQLite para probar sin base de datos: % = lo que sea, _ = un carácter, sin mayúsculas */
    private fun like(title: String, pat: String) =
        Regex(pat.split('%').joinToString(".*") { part -> part.split('_').joinToString(".") { Regex.escape(it) } }, RegexOption.IGNORE_CASE)
            .matches(title)
    private fun clauseMatches(title: String, g: Leagues.Game): Boolean {
        val p = MatchChannels.teamPatterns(g)
        return p.home.any { like(title, it) } && p.away.any { like(title, it) } || p.solo.any { like(title, it) }
    }
    private fun game(home: List<String>, away: List<String>) =
        Leagues.Game(id = "z", home = home, away = away, start = t("13:30"), state = "pre", detail = "", scoreHome = null, scoreAway = null)

    /** «Peñarol» quedaba %p_n_r_l% y la ñ de la guía no calza con n: el partido se perdía entero */
    @Test fun guideClauseAccentedConsonants() {
        assertTrue(clauseMatches("Peñarol vs Nacional", game(listOf("Peñarol"), listOf("Nacional"))))
        assertTrue(clauseMatches("ÑUBLENSE - COLO COLO", game(listOf("Ñublense"), listOf("Colo-Colo"))))
        assertTrue(clauseMatches("Fenerbahçe - Beşiktaş", game(listOf("Fenerbahçe"), listOf("Beşiktaş"))))
        // y al revés: la fuente con ñ, la guía sin ella
        assertTrue(clauseMatches("Penarol vs Nacional", game(listOf("Peñarol"), listOf("Nacional"))))
    }

    /** «Man Utd vs Chelsea»: pick lo acepta (Chelsea exacto y «man» parecido); la consulta no debe botarlo antes */
    @Test fun guideClauseKeepsAbbreviatedTitles() {
        assertTrue(clauseMatches("Man Utd vs Chelsea", game(listOf("Manchester United", "Man United"), listOf("Chelsea"))))
    }

    /** Todo lo que pick acepta en estos tests también pasa la consulta (la consulta corre primero) */
    @Test fun guideClauseAgreesWithPick() {
        val uc = game(listOf("Universidad Católica", "U. Católica"), listOf("Universidad de Concepción"))
        assertTrue(clauseMatches("U. Católica vs U. de Concepción", uc))
        for (title in listOf(tnt, "DIRECTO Jornada 14: Tottenham - Arsenal T26/27 · Premier League", "Fudbal - Engleska liga: Tottenham - Arsenal",
                "Tottenham vs. Arsenal", "Premier League: Tottenham - Arsenal")) assertTrue(title, clauseMatches(title, spurs))
    }

    private val roma = Leagues.Game(id = "r", home = listOf("Roma"), away = listOf("Lazio"), start = t("13:30"),
        state = "pre", detail = "", scoreHome = null, scoreAway = null)

    /** Xdplayer: «Roma» con vocales comodín (%r_m_%) traía «Programa pagado» y llenaba las 5000 filas */
    @Test fun guideClauseNeedsBothTeams() {
        assertFalse(clauseMatches("Programa pagado", roma))
        assertFalse(clauseMatches("Roma vs Milan", roma))
        assertTrue(clauseMatches("Serie A: Roma - Lazio", roma))
    }

    /** Cada forma del nombre: «Tottenham» sin «Hotspur», «U. Católica» abreviado */
    @Test fun guideClauseTriesEveryName() {
        assertTrue(clauseMatches("Tottenham vs. Arsenal", spurs))
        assertTrue(clauseMatches("Fudbal - Engleska liga: Tottenham - Arsenal", spurs))
        val uc = Leagues.Game(id = "y", home = listOf("Universidad Católica", "U. Católica"), away = listOf("Universidad de Concepción", "U. de Concepción"),
            start = t("12:00"), state = "pre", detail = "", scoreHome = null, scoreAway = null)
        assertTrue(clauseMatches("U. Católica vs U. de Concepción", uc))
    }

    @Test fun guideQueryHasOneClausePerGame() {
        val (sql, args) = MatchChannels.guideQuery(10, 1_000L, 2_000L, listOf(spurs, roma))
        val n = MatchChannels.teamPatterns(spurs).let { it.home.size + it.away.size + it.solo.size } + 2
        assertEquals(n, Regex("p\\.title LIKE \\?").findAll(sql).count())
        assertEquals(listOf<Any>(10L, 1_000L, maxOf(spurs.start, roma.start) + MatchChannels.AFTER_MS, 1_000L), args.take(4))
        assertEquals(4 + n + 2 * 2, args.size)
        assertTrue(sql.contains(") AND ("))
    }

    /** Cada partido con su ventana: los LIKE solo corren cerca de su hora (Xdplayer: 89 partidos, 9 s) */
    @Test fun guideQueryWindowPerGame() {
        val (sql, args) = MatchChannels.guideQuery(10, 1_000L, 2_000L, listOf(spurs, roma))
        assertEquals(2, Regex("p\\.start BETWEEN \\? AND \\?").findAll(sql).count())
        val a = args.toList()
        val i = a.indexOf(spurs.start - MatchChannels.BEFORE_MS)
        assertTrue(i >= 4)
        assertEquals(spurs.start + MatchChannels.AFTER_MS, a[i + 1])
    }

    /** [from] ya trae las 3 h antes del pitazo: sin las 6 h extra de titleLike */
    @Test fun guideQueryStartsAtFrom() {
        val (sql, _) = MatchChannels.guideQuery(10, 1_000L, 2_000L, listOf(roma))
        assertFalse(sql.contains("21600000"))
        assertTrue(sql.contains("p.start >= ? AND"))
    }

    @Test fun guideQueryWithoutGamesIsNull() {
        assertEquals(null, MatchChannels.guideQueryOrNull(10, 1_000L, 2_000L, emptyList()))
    }

    /** Canales-evento sin hora: el índice por palabra da lo mismo que comparar cada canal con cada partido */
    @Test fun bareMatchesSameAsBruteForce() {
        val uc = Leagues.Game(id = "y", home = listOf("Universidad Católica", "U. Católica"), away = listOf("Universidad de Concepción"),
            start = t("12:00"), state = "pre", detail = "", scoreHome = null, scoreAway = null)
        val games = listOf(spurs, roma, uc)
        val names = listOf("⭐️ TOTTENHAM VS ARSENAL ⭐️", "Roma vs Lazio", "Roma vs Milan", "U. Católica vs U. de Concepción",
            "Colo Colo vs U. de Chile", "EVENTO 3: Arsenal - Tottenham")
        val teams = games.associateWith { MatchChannels.gameTeams(it) }
        val bare = names.mapNotNull { n -> Agenda.teamsOf(n)?.let { n to it } }
        val got = MatchChannels.bareMatches(teams, bare)
        for (g in games) {
            val brute = bare.filter { (_, st) -> teams.getValue(g).any { Agenda.sameTeams(it, st) } }.map { it.first }
            assertEquals(g.id, brute.toSet(), got[g].orEmpty().toSet())
        }
        assertEquals(setOf("⭐️ TOTTENHAM VS ARSENAL ⭐️", "EVENTO 3: Arsenal - Tottenham"), got[spurs].orEmpty().toSet())
    }

    /** FHD, HD y SAT con la misma guía: un renglón por canal, no uno por programa */
    @Test fun guideQueryKeepsEveryStream() {
        val (sql, _) = MatchChannels.guideQuery(10, 1_000L, 2_000L, listOf(spurs))
        assertTrue(sql.contains("GROUP BY p.id, s.streamId"))
    }

    /** Partido a las 23:30: la guía de las 00:10 también cuenta (antes el tope era la medianoche) */
    @Test fun guideQueryReachesPastMidnight() {
        val late = spurs.copy(start = t("23:30"))
        val midnight = t("23:59") + 60_000L
        val (_, args) = MatchChannels.guideQuery(10, t("20:00"), midnight, listOf(late))
        assertEquals(late.start + MatchChannels.AFTER_MS, args[2])
    }
}
