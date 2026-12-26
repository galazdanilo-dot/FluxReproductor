package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.Tmdb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TitleSearchTest {
    @Test fun bestMatchFirst() {
        val keys = listOf("el dia de moana", "moana 2", "moanacita", "moana", "supermoana", "otra cosa")
        assertEquals(listOf("moana", "moana 2", "moanacita", "el dia de moana", "supermoana"), TitleSearch.pick(keys, "Moana", 10))
        assertEquals(listOf("moana"), TitleSearch.pick(keys, "moana", 1))
    }

    @Test fun accentsAndOrderDoNotMatter() {
        assertEquals(listOf("el nino y la garza"), TitleSearch.pick(listOf("el nino y la garza"), "Niño garza", 5))
        assertEquals(listOf("emily en paris"), TitleSearch.pick(listOf("emily en paris"), "paris emily", 5))
        assertEquals(emptyList<String>(), TitleSearch.pick(listOf("emily en paris"), "emily roma", 5))
    }

    @Test fun yearInTheQueryIsNotPartOfTheTitle() {
        assertEquals("moana" to 2016, TitleSearch.query("Moana 2016"))
        assertEquals("moana" to null, TitleSearch.query("moana"))
        // solo el número: es el título («1917», «2012»)
        assertEquals("" to null, TitleSearch.query("1917"))
    }

    @Test fun channelsIgnoreAccents() {
        assertTrue(TitleSearch.channelMatches("TyC FÚTBOL HD", "futbol"))
        assertTrue(TitleSearch.channelMatches("ESPN 2 *HD", "espn 2"))
        assertTrue(!TitleSearch.channelMatches("ESPN 3 *HD", "espn 2"))
    }

    @Test fun manyTitlesAreFast() {
        val keys = (1..200_000).map { "pelicula numero $it de prueba" }
        val t = System.nanoTime(); TitleSearch.pick(keys, "numero 1999", 200)
        val ms = (System.nanoTime() - t) / 1_000_000
        assertTrue("tardó $ms ms", ms < 1500)
    }

    @Test fun otherNamesFromTmdb() {
        val j = """{"results":[{"media_type":"movie","title":"Vaiana","original_title":"Moana","release_date":"2016-10-13"},
            {"media_type":"person","name":"X"},{"media_type":"tv","name":"Vaiana S","original_name":"Vaiana S","first_air_date":""}]}"""
        assertEquals(listOf(true to Tmdb.Trend(listOf("Vaiana S"), null)), Tmdb.parseNames(j).filter { it.first })
        assertEquals(listOf(false to Tmdb.Trend(listOf("Vaiana", "Moana"), 2016)), Tmdb.parseNames(j).filter { !it.first })
        assertNull(Tmdb.parseNames("{}").firstOrNull())
    }
}
