package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.HomeRows
import com.danilo.fluxiptv.data.Tmdb
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Fila «Series nuevas» del Inicio (25/12/2026) */
class NewSeriesTest {
    private val day = 86_400L
    private val air = 1_798_156_800L   // 25/12/2026 00:00 UTC, en segundos

    @Test fun readsTheTmdbPremieres() {
        val json = """{"results":[
            {"name":"Harry Potter","original_name":"Harry Potter","first_air_date":"2026-12-25","genre_ids":[10765]},
            {"name":"La casa","original_name":"The House","first_air_date":"2026-11-02","genre_ids":[]},
            {"name":"Programa de entrevistas","original_name":"Talk","first_air_date":"2026-12-01","genre_ids":[10767]},
            {"name":"Sin fecha","original_name":"X","first_air_date":""}]}"""
        assertEquals(
            listOf(Tmdb.Premiere(listOf("Harry Potter"), air), Tmdb.Premiere(listOf("La casa", "The House"), air - 53 * day)),
            Tmdb.parsePremieres(json))
    }

    @Test fun oldSeriesWithTheSameNameIsNotNew() {
        // la lista no la toca desde antes del estreno: es la antigua
        assertFalse(CrossCatalog.isPremiere("Frasier", added = air - 400 * day, air = air))
        assertFalse(CrossCatalog.isPremiere("Frasier (1993)", added = air + day, air = air))
    }

    @Test fun newSeriesIsAccepted() {
        assertTrue(CrossCatalog.isPremiere("Harry Potter", added = air + 3_600, air = air))
        assertTrue(CrossCatalog.isPremiere("Harry Potter (2026) 4K", added = air, air = air))
        assertTrue(CrossCatalog.isPremiere("Harry Potter (2027)", added = air, air = air))
        // subida unos días antes de la fecha oficial
        assertTrue(CrossCatalog.isPremiere("Harry Potter", added = air - 5 * day, air = air))
        // la lista no informa la fecha
        assertTrue(CrossCatalog.isPremiere("Harry Potter", added = 0, air = air))
    }

    @Test fun rowIsHighOnHomeEvenWithASavedOrder() {
        val v = HomeRows.visible("")
        assertEquals(v.indexOf("cont") + 2, v.indexOf("news"))
        assertEquals(listOf("team", "rec", "cont", "newEp", "news", "trm"), HomeRows.visible("team,rec,cont,trm").take(6))
        // si el usuario la ocultó o la movió, se respeta
        assertFalse("news" in HomeRows.visible("team,-news,cont"))
        assertEquals(listOf("team", "cont", "newEp", "trm", "news"), HomeRows.visible("team,cont,trm,news").take(5))
    }
}
