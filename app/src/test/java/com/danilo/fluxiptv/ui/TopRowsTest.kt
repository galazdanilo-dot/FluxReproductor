package com.danilo.fluxiptv.ui

import com.danilo.fluxiptv.data.Stream
import org.junit.Assert.assertEquals
import org.junit.Test

/** Filas de arriba de Películas y Series: Tendencias guarda su lugar mientras llega (nada se corre) */
class TopRowsTest {
    private val none = emptyList<Stream>()
    private fun keys(m: Map<String, Pair<String, List<Stream>?>>) = m.values.map { it.first }

    @Test fun pendingTrendKeepsItsPlace() {
        val m = topRowsOf(trend = null, waitTrend = true, newest = none)
        assertEquals(listOf("Tendencias"), keys(m))
        assertEquals(null, m.values.first().second)
    }
    @Test fun lateTrendWithNothingDoesNotMoveTheRest() {
        // llegó sin nada: la fila sigue en la lista (vacía, sin alto) y las demás conservan su número
        val m = topRowsOf(trend = none, waitTrend = true, newest = none)
        assertEquals(listOf("Tendencias"), keys(m))
        assertEquals(none, m.values.first().second)
    }
    @Test fun withoutKeyThereIsNoTrend() = assertEquals(emptyList<String>(), keys(topRowsOf(null, false, none)))
}
