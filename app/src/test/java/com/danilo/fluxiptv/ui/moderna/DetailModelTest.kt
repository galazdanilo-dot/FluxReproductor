package com.danilo.fluxiptv.ui.moderna

import com.danilo.fluxiptv.data.XtreamApi
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DetailModelTest {
    private fun ep(id: String, season: Int, n: Int) = XtreamApi.Episode(id, season, n, "Ep $n", null, null, null, null)
    private val seasons = mapOf(1 to listOf(ep("a", 1, 1), ep("b", 1, 2)), 2 to listOf(ep("c", 2, 1)))

    @Test fun nextIsFirstWhenNothingWatched() = assertEquals("a", DetailModel.nextEpisode(seasons, emptyMap())?.id)
    @Test fun nextIsHalfWatched() = assertEquals("b", DetailModel.nextEpisode(seasons, mapOf("ep:a" to 1f, "ep:b" to 0.4f))?.id)
    @Test fun nextAfterFinished() = assertEquals("c", DetailModel.nextEpisode(seasons, mapOf("ep:a" to 1f, "ep:b" to 1f))?.id)
    @Test fun lastStaysWhenAllWatched() = assertEquals("c", DetailModel.nextEpisode(seasons, mapOf("ep:c" to 1f))?.id)
    @Test fun noEpisodes() = assertNull(DetailModel.nextEpisode(emptyMap(), emptyMap()))

    @Test fun movieLabels() {
        assertEquals("▶  Ver ahora", DetailModel.movieLabel(null))
        assertEquals("▶  Continuar 42 %", DetailModel.movieLabel(0.42f))
        assertEquals("▶  Ver de nuevo", DetailModel.movieLabel(1f))
    }

    @Test fun seriesLabels() {
        assertEquals("▶  T2 E1", DetailModel.seriesLabel(ep("c", 2, 1), null))
        assertEquals("▶  Continuar T1 E2", DetailModel.seriesLabel(ep("b", 1, 2), 0.3f))
        assertEquals("▶  Ver episodios", DetailModel.seriesLabel(null, null))
    }

    @Test fun facts() {
        assertEquals("2024 · ★ 8.3 · 2 h 46 min · Ciencia ficción · Aventura",
            DetailModel.facts("2024", 8.3, 166, listOf("Ciencia ficción", "Aventura", "Drama")))
        assertEquals("★ 7.0 · 45 min", DetailModel.facts(null, 7.0, 45, emptyList()))
        assertEquals("", DetailModel.facts(null, null, null, emptyList()))
    }

    @Test fun recentSearches() {
        assertEquals(listOf("colo", "dune"), DetailModel.pushRecent(listOf("dune"), " colo "))
        assertEquals(listOf("dune", "colo"), DetailModel.pushRecent(listOf("colo", "dune"), "Dune"))
        assertEquals(listOf("dune"), DetailModel.pushRecent(listOf("dune"), "d"))
        assertEquals(8, DetailModel.pushRecent((1..8).map { "q$it" }, "nuevo").size)
    }
}
