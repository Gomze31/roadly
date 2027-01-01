package fr.roadly.feature.search

import fr.roadly.core.model.*
import org.junit.Assert.*
import org.junit.Test

class ScenicLoopTest {
    @Test fun loopRequiresTwoDistinctStopsWithinBudget() {
        val here = GeoPoint(45.0, 3.0)
        val a = Place("a", "Château", null, GeoPoint(45.05, 3.0), PlaceKind.COORDINATES, "local")
        val b = a.copy(id = "b", point = GeoPoint(45.025, 3.06))
        assertEquals(listOf(a, b), scenicStops(here, listOf(a, a, b), 30))
        assertTrue(scenicStops(here, listOf(a, b), 120).isEmpty())
        assertTrue(scenicStops(here, listOf(a, a), 30).isEmpty())
    }
}
