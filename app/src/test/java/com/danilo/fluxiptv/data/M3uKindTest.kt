package com.danilo.fluxiptv.data

import org.junit.Assert.assertEquals
import org.junit.Test

class M3uKindTest {
    private fun k(url: String, name: String = "Canal", group: String = "Varios") = M3uParser.kindOf(url, name, group)

    @Test fun rutasXtreamSiguenIgual() {
        assertEquals(Kind.MOVIE, k("http://h:80/movie/u/p/1.mp4"))
        assertEquals(Kind.SERIES, k("http://h:80/series/u/p/2.mkv"))
        assertEquals(Kind.LIVE, k("http://h:80/u/p/3"))
        assertEquals(Kind.LIVE, k("http://h:80/live/u/p/3.ts"))
        assertEquals(Kind.LIVE, k("http://h/hls/canal.m3u8"))
    }

    @Test fun archivoDeVideoEsPelicula() {
        assertEquals(Kind.MOVIE, k("http://vod-r2.example.us:80/a/b/Atoman.mkv", "Atoman", "ESTRENOS 2025"))
        assertEquals(Kind.MOVIE, k("http://h/x/peli.MP4?token=1"))
        assertEquals(Kind.MOVIE, k("http://h/x/peli.avi"))
    }

    @Test fun archivoConTemporadaEsSerie() {
        assertEquals(Kind.SERIES, k("http://h/x/1234.mkv", "The Boys S01E02", "SERIES"))
        assertEquals(Kind.SERIES, k("http://h/x/1234.mp4", "Dark 1x05"))
    }

    @Test fun categoriaDeSeriesConArchivoEsSerie() {
        assertEquals(Kind.SERIES, k("http://h/x/1234.mkv", "Capítulo 3", "SERIES NETFLIX"))
    }

    @Test fun canalEnVivoConTemporadaEnElNombreSigueEnVivo() {
        assertEquals(Kind.LIVE, k("http://h/u/p/99", "Maratón S01E01", "ENTRETENIMIENTO"))
    }
}
