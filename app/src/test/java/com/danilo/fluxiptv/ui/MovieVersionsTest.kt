package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.Kind
import com.danilo.fluxiptv.data.Stream
import org.junit.Assert.assertEquals
import org.junit.Test

class MovieVersionsTest {
    private fun m(pid: Long, id: String, name: String) =
        Stream(pid, Kind.MOVIE, id, name, null, "c", null, null, 1, 0, null, null, null, null, 0)

    private val order = mapOf(1L to 0, 2L to 1, 3L to 2)
    private fun q(s: Stream) = videoQuality(0, 0, s.name)
    private fun ids(l: List<Stream>) = l.map { "${it.playlistId}:${it.streamId}" }

    @Test fun bestQualityFirst() {
        val opened = m(1, "a", "Dune 2 720p")
        val found = listOf(m(2, "b", "LAT - Dune 2 4K"), m(3, "c", "Dune 2 (2024) 1080p"))
        assertEquals(listOf("2:b", "3:c", "1:a"), ids(CrossCatalog.orderVersions(found, opened, order, ::q)))
    }

    @Test fun sameQualityFollowsMyListsOrder() {
        val opened = m(3, "c", "Dune 2")
        val found = listOf(m(2, "b", "Dune 2"), m(1, "a", "Dune 2"))
        assertEquals(listOf("1:a", "2:b", "3:c"), ids(CrossCatalog.orderVersions(found, opened, order, ::q)))
    }

    @Test fun openedIsAlwaysThereOnce() {
        val opened = m(1, "a", "Dune 2")
        val found = listOf(m(1, "a", "Dune 2"), m(2, "b", "Dune 2"))
        assertEquals(listOf("1:a", "2:b"), ids(CrossCatalog.orderVersions(found, opened, order, ::q)))
        assertEquals(listOf("1:a"), ids(CrossCatalog.orderVersions(emptyList(), opened, order, ::q)))
    }

    @Test fun unknownQualityGoesAfterKnownButBeforeSd() {
        val opened = m(1, "a", "Dune 2 SD")
        val found = listOf(m(2, "b", "Dune 2"), m(3, "c", "Dune 2 720p"))
        assertEquals(listOf("3:c", "2:b", "1:a"), ids(CrossCatalog.orderVersions(found, opened, order, ::q)))
    }

    private fun sr(pid: Long, id: String, name: String) =
        Stream(pid, Kind.SERIES, id, name, null, "c", null, null, 1, 0, null, null, null, null, 0)

    @Test fun bestOfTitleWorksForSeriesToo() {
        val l = listOf(sr(1, "a", "The Bear"), sr(2, "b", "The Bear 4K"), sr(3, "c", "The Bear 1080p"))
        assertEquals("2:b", ids(listOf(CrossCatalog.best(l, ::q)!!)).single())
    }

    @Test fun bestKeepsMyListsOrderOnTies() {
        val l = listOf(sr(2, "b", "The Bear"), sr(1, "a", "The Bear"))
        assertEquals("2:b", ids(listOf(CrossCatalog.best(l, ::q)!!)).single())
    }
}
