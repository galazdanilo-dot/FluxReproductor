package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class VodFilterTest {
    @Test fun terrorSince2020() {
        assertEquals("discover/movie?sort_by=vote_count.desc&with_genres=27&primary_release_date.gte=2020-01-01&vote_average.gte=7&vote_count.gte=50",
            VodFilter(false, 27, 2020..9999, 7).query())
        assertEquals("discover/tv?sort_by=vote_count.desc&first_air_date.lte=1999-12-31", VodFilter(true, years = 0..1999).query())
    }

    @Test fun sagaInOrderWithoutTheFuture() {
        val s = Tmdb.parseSaga("""{"name":"Rocky - Colección","parts":[
            {"title":"Rocky II","original_title":"Rocky II","release_date":"1979-06-15","poster_path":"/2.jpg"},
            {"title":"Rocky","original_title":"Rocky","release_date":"1976-11-21","poster_path":null},
            {"title":"Rocky X","original_title":"Rocky X","release_date":"2030-01-01"}, {"title":"Rocky Y","release_date":""}]}""", "2026-12-27")!!
        assertEquals("Rocky", s.name)
        assertEquals(listOf(1976, 1979), s.parts.map { it.title.year })
        assertNull(s.parts[0].poster)
        assertNull(Tmdb.parseSaga("""{"name":"Sola","parts":[{"title":"A","release_date":"2000-01-01"}]}""", "2026-12-27"))
    }

    @Test fun recommendedTwiceGoesFirst() {
        fun t(n: String) = Tmdb.Trend(listOf(n), 2000)
        assertEquals(listOf("b", "a"), Taste.rank(listOf(listOf(t("a"), t("b")), listOf(t("b"), t("c")))) { it.names[0] != "c" }.map { it.names[0] })
    }

    @Test fun theSameNameBeatsTheMorePopularSequel() {
        val res = org.json.JSONArray("""[{"id":1,"name":"Dexter: Resurrección","original_name":"Dexter: Resurrection"},{"id":2,"name":"Dexter","original_name":"Dexter"}]""")
        assertEquals(2L, Tmdb.best(res, "Dexter", true)!!.getLong("id"))
        assertEquals(1L, Tmdb.best(res, "Dexter Resurrection", true)!!.getLong("id"))
        assertEquals(1L, Tmdb.best(res, "Otra cosa", true)!!.getLong("id"))
        assertTrue(Tmdb.stale("""{"t":"Dexter: Resurrección"}""", "Dexter (Latino)"))
        assertFalse(Tmdb.stale("""{"t":"Dexter: Resurrección","v":2}""", "Dexter (Latino)"))
        assertFalse(Tmdb.stale("""{"t":"Dexter"}""", "Dexter (Latino)"))
    }
}
