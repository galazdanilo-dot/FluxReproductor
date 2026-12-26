package com.danilo.fluxiptv.ui.moderna

import com.danilo.fluxiptv.data.Tmdb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DetailPolishTest {
    private fun t(raw: String, tmdb: String? = null, show: String = "Harry Potter", n: Int = 1) = DetailModel.episodeTitle(show, raw, n, tmdb)

    @Test fun repeatedShowAndMarkAreRemoved() {
        assertEquals("Episodio 1", t("Harry Potter - S01E01 - Episodio 1"))
        assertEquals("El niño que vivió", t("Harry Potter - S01E01 - El niño que vivió"))
        assertEquals("El niño que vivió", t("Harry Potter (2026) S01 E01 El niño que vivió"))
        assertEquals("Episodio 1", t("S01E01"))
        assertEquals("Episodio 1", t(""))
        assertEquals("Piloto", t("Piloto"))
    }
    @Test fun showNameWithoutMark() = assertEquals("Piloto", t("Harry Potter - Piloto"))
    @Test fun episodeNamedLikeTheShowStays() = assertEquals("Harry Potter", t("Harry Potter - S01E01 - Harry Potter"))
    @Test fun numberInFrontIsNotRepeated() = assertEquals("Piloto", t("1. Piloto"))
    @Test fun realNameWhenListHasNone() {
        assertEquals("El niño que vivió", t("Harry Potter - S01E01 - Episodio 1", "El niño que vivió"))
        // TMDB tampoco lo sabe
        assertEquals("Episodio 1", t("S01E01", "Episodio 1"))
        // la lista manda si trae nombre propio
        assertEquals("Piloto", t("Piloto", "Otro"))
    }
    @Test fun plainTitles() {
        assertTrue(DetailModel.plainEpisode("Episodio 12")); assertTrue(DetailModel.plainEpisode("Capítulo 3"))
        assertFalse(DetailModel.plainEpisode("Capítulo final"))
    }
    @Test fun castPhotos() {
        val l = Tmdb.parseCast("""{"cast":[{"name":"Ana Ruiz","character":"Lily","profile_path":"/a.jpg"},{"name":"Bo","character":"","profile_path":null},{"name":""}]}""")
        assertEquals(2, l.size)
        assertEquals("https://image.tmdb.org/t/p/w185/a.jpg", l[0].photo)
        assertEquals("Lily", l[0].role)
        assertEquals(null, l[1].photo)
        assertEquals(null, l[1].role)
    }
}
