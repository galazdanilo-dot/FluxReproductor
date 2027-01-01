package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class StalkerVodTest {
    private val page = """{"js":{"total_items":61054,"max_page_items":14,"data":[
        {"id":"77","name":"Primavera (LAT)","year":"2026-03-01","description":"Algo","screenshot_uri":"/img/a.jpg","category_id":"9","genres_str":"Drama","rating_imdb":"7.10","added":"2026-12-30 10:00:00","cmd":"abc=","is_series":"0"},
        {"id":"78","name":"Vieja (1999)","year":"1999","description":"N/A","pic":"http://x/b.jpg","category_id":"9","added":"","rating_imdb":"0"},
        {"id":"79","name":"Una serie metida","category_id":"9","is_series":"1","series":[1,2]},
        {"name":"sin id"}]}}"""

    @Test fun readsMovies() {
        val r = StalkerApi.readVodPage(page, 13, Kind.MOVIE, null, "http://portal.test", 5, 14)
        assertEquals(61054, r.total); assertEquals(4361, r.pages); assertEquals(4, r.raw)
        assertEquals(listOf("77", "78"), r.items.map { it.streamId })
        val a = r.items[0]
        assertEquals("Primavera (LAT) (2026)", a.name); assertEquals("http://portal.test/img/a.jpg", a.logo)
        assertEquals("7.1", a.rating); assertEquals("9", a.categoryId); assertEquals("Drama", a.genre)
        assertTrue(a.added > 1_798_000_000); assertEquals(-a.added.toInt(), a.sortOrder)
        val (pid, ref) = StalkerApi.parseLinkUrl(a.url!!)!!
        assertEquals(13L, pid)
        assertEquals(StalkerApi.VodRef("vod", "77", "0", "0", "", "abc="), StalkerApi.VodRef.parse(ref))
        // sin fecha: en el orden en que los da el portal; el año no se repite
        assertEquals("Vieja (1999)", r.items[1].name); assertEquals(15, r.items[1].sortOrder); assertNull(r.items[1].rating); assertNull(r.items[1].plot)
    }

    @Test fun refKeepsTheCommandWhole() {
        val r = StalkerApi.VodRef("series", "5:5", "5:1", "0", "3", "ffmpeg http://h/a|b c")
        assertEquals(r, StalkerApi.VodRef.parse(r.toString()))
        assertNull(StalkerApi.VodRef.parse("ffmpeg http://localhost/ch/1_"))
    }

    private fun session(answer: (String) -> String) = StalkerSession("http://portal.test/c/", "00:1A:79:00:00:01", { url, _, _ ->
        200 to when {
            "action=handshake" in url -> """{"js":{"token":"T"}}"""
            "action=get_profile" in url -> """{"js":{"status":0,"blocked":"0"}}"""
            else -> answer(url)
        }
    })

    @Test fun seasonsThatListTheirEpisodes() {
        val s = session { """{"js":{"total_items":2,"max_page_items":14,"data":[
            {"id":"5:2","name":"Season 2","cmd":"dos","series":[1]},{"id":"5:1","name":"Season 1","cmd":"uno","series":["1","2"]}]}}""" }
        val r = s.seasons(13, "5")
        assertEquals(listOf(1, 2), r.keys.toList())
        assertEquals(listOf(1, 2), r[1]!!.map { it.number })
        assertEquals(StalkerApi.VodRef("series", "5", "5:1", "0", "2", "uno"), StalkerApi.VodRef.parse(StalkerApi.parseLinkUrl(r[1]!![1].id)!!.second))
    }

    @Test fun seasonsWithEpisodesApart() {
        val s = session { url ->
            if ("season_id=0" in url) """{"js":{"total_items":1,"max_page_items":14,"data":[{"id":"8","name":"Temporada 3","is_season":true}]}}"""
            else """{"js":{"total_items":1,"max_page_items":14,"data":[{"id":"81","name":"El regreso","series_number":"4","is_episode":true}]}}"""
        }
        val e = s.seasons(13, "5")[3]!!.single()
        assertEquals(4, e.number); assertEquals("El regreso", e.title)
        assertEquals(StalkerApi.VodRef("series", "5", "8", "81", "", ""), StalkerApi.VodRef.parse(StalkerApi.parseLinkUrl(e.id)!!.second))
    }

    @Test fun movieWithoutCommandAsksForItsFile() {
        val asked = ArrayList<String>()
        val s = session { url -> asked += url
            if ("create_link" in url) """{"js":{"cmd":"ffmpeg http://h/movie/1.mkv"}}"""
            else """{"js":{"data":[{"id":"f1","cmd":"/media/file_1.mpg"}]}}""" }
        assertEquals("http://h/movie/1.mkv", s.createVodLink(StalkerApi.VodRef("vod", "77", "0", "0", "", "")))
        assertTrue("movie_id=77" in asked[0]); assertTrue("type=vod&action=create_link&cmd=%2Fmedia%2Ffile_1.mpg" in asked[1])
    }
}
