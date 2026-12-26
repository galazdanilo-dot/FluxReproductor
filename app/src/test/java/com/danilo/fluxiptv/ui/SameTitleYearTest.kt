package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Stream
import com.danilo.fluxiptv.data.StreamName
import com.danilo.fluxiptv.data.Tmdb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** «Moana» de 2026, 2016 y 2009 son películas distintas aunque se llamen igual */
class SameTitleYearTest {
    private fun m(pid: Long, name: String) =
        Stream(pid, Kind.MOVIE, "$pid-$name", name, null, "c", null, null, 1, 0, null, null, null, null, 0)
    private fun names(l: List<Stream>) = l.map { it.name }

    @Test fun yearOnlyWhenTheListMarksIt() {
        assertEquals(2016, CrossCatalog.yearOf("Moana (2016)"))
        assertEquals(2009, CrossCatalog.yearOf("LAT - Moana [2009] 4K"))
        assertEquals(2016, CrossCatalog.yearOf("Moana - 2016"))
        assertNull(CrossCatalog.yearOf("Moana"))
        // el número es parte del título, no el año
        assertNull(CrossCatalog.yearOf("Blade Runner 2049"))
        assertNull(CrossCatalog.yearOf("Wonder Woman 1984"))
        assertEquals(2020, CrossCatalog.yearOf("Wonder Woman 1984 (2020)"))
    }

    @Test fun versionsAreOnlyOfTheSameMovie() {
        val l = listOf(m(2, "Moana"), m(3, "Moana (2016)"), m(4, "Moana (2009)"), m(5, "Moana (2026)"), m(6, "Moana (2025)"))
        // un año de diferencia es la misma (estreno en festivales o en otro país); sin año, no se sabe y se queda
        assertEquals(listOf("Moana", "Moana (2026)", "Moana (2025)"), names(CrossCatalog.sameWork(l, 2026)))
        assertEquals(listOf("Moana", "Moana (2016)"), names(CrossCatalog.sameWork(l, 2016)))
        assertEquals(5, CrossCatalog.sameWork(l, null).size)
    }

    @Test fun searchKeepsEachMovieApart() {
        val l = listOf(m(1, "Moana"), m(2, "Moana (2016)"), m(3, "Moana (2026)"), m(4, "Moana [2016] 4K"))
        assertEquals(listOf(listOf("Moana"), listOf("Moana (2016)", "Moana [2016] 4K"), listOf("Moana (2026)")),
            CrossCatalog.splitByYear(l).map(::names))
    }

    @Test fun searchStillJoinsOneMovie() {
        val l = listOf(m(1, "Dune 2"), m(2, "Dune 2 (2024)"), m(3, "Dune 2 (2023)"))
        assertEquals(1, CrossCatalog.splitByYear(l).size)
        assertEquals(1, CrossCatalog.splitByYear(listOf(m(1, "Dune 2"), m(2, "Dune 2"))).size)
    }

    @Test fun labelTellsThemApart() {
        assertEquals("Moana (2016)", TitleGroup(Kind.MOVIE, "x", listOf(m(1, "LAT - Moana (2016) 4K"))).label)
        assertEquals("Dune 2 (2024)", TitleGroup(Kind.MOVIE, "x", listOf(m(1, "Dune 2"), m(2, "Dune 2 (2024)"))).label)
        assertEquals("Moana", TitleGroup(Kind.MOVIE, "x", listOf(m(1, "Moana"))).label)
    }

    @Test fun trendingPicksTheRightYear() {
        val l = listOf(StreamName("a", "Moana (2016)"), StreamName("b", "Moana"), StreamName("c", "Moana (2026)"))
        assertEquals("c", pickByYear(l, 2026)?.streamId)
        assertEquals("b", pickByYear(l.take(2), 2026)?.streamId)
        assertNull(pickByYear(l.take(1), 2026))
        assertEquals("a", pickByYear(l, null)?.streamId)
    }

    @Test fun trendingBringsTheYear() {
        val j = """{"results":[{"title":"Vaiana","original_title":"Moana","release_date":"2026-07-08"},{"title":"X","original_title":"X","release_date":""}]}"""
        assertEquals(listOf(Tmdb.Trend(listOf("Vaiana", "Moana"), 2026), Tmdb.Trend(listOf("X"), null)), Tmdb.parseTrending(j, series = false))
    }

    @Test fun savedTrendingComesBackTheSame() {
        for (t in listOf(Tmdb.Trend(listOf("Vaiana", "Moana"), 2026), Tmdb.Trend(listOf("X"), null)))
            assertEquals(t, Tmdb.Trend.parse(t.encode()))
    }

    @Test fun aTitleWithoutYearGoesInOnlyOneMovie() {
        val used = HashSet<String>()
        assertEquals(listOf("Moana", "Moana (2016)"), names(CrossCatalog.fresh(listOf(m(1, "Moana"), m(2, "Moana (2016)")), used)))
        assertEquals(listOf("Moana (2026)"), names(CrossCatalog.fresh(listOf(m(1, "Moana"), m(3, "Moana (2026)")), used)))
    }
}
