package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.Tmdb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class VodLangTest {
    @Test fun exactThenDualThenUnknownThenOther() {
        val r = listOf(listOf("Subtitulada"), emptyList(), listOf("Dual"), listOf("Latino")).sortedBy { VodLang.rank(it, VodLang.LAT) }
        assertEquals(listOf(listOf("Latino"), listOf("Dual"), emptyList(), listOf("Subtitulada")), r)
        // «dual» trae español, no dice que tenga subtítulos
        assertEquals(3, VodLang.rank(listOf("Dual"), VodLang.SUB))
        assertEquals(0, VodLang.rank(listOf("Inglés"), null))
    }

    @Test fun theCategoryTellsTheLanguage() {
        assertEquals("Subtitulada", VodLang.ofCategory("PELICULAS SUBTITULADAS 4K"))
        assertEquals("Latino", VodLang.ofCategory("CINE | LATINO"))
        assertEquals("Castellano", VodLang.ofCategory("Estrenos (Castellano)"))
        assertNull(VodLang.ofCategory("LATINO / CASTELLANO"))
        assertNull(VodLang.ofCategory("Cine en casa"))
        assertNull(VodLang.ofCategory("Submarinos"))
    }

    @Test fun creditsOfAnActor() {
        val l = Tmdb.parseCredits("""{"cast":[
            {"id":1,"media_type":"movie","title":"Poco","original_title":"Little","release_date":"2010-01-01","vote_count":5,"genre_ids":[18]},
            {"id":2,"media_type":"tv","name":"Noche","first_air_date":"2001-01-01","vote_count":900,"genre_ids":[10767]},
            {"id":3,"media_type":"tv","name":"Los Soprano","original_name":"The Sopranos","first_air_date":"1999-01-10","vote_count":800,"genre_ids":[18]},
            {"id":3,"media_type":"tv","name":"Los Soprano","original_name":"The Sopranos","first_air_date":"1999-01-10","vote_count":800}]}""")
        assertEquals(listOf(true to Tmdb.Trend(listOf("Los Soprano", "The Sopranos"), 1999), false to Tmdb.Trend(listOf("Poco", "Little"), 2010)), l)
    }
}
