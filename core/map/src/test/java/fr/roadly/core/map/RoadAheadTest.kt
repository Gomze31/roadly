package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import org.junit.Assert.*
import org.junit.Test

class RoadAheadTest {
    private val a = GeoPoint(0.0, 0.0)
    private val b = GeoPoint(0.001, 0.0)
    private val c = GeoPoint(0.001, 0.001)

    @Test fun followsCornerWithoutExtrapolation() {
        val road = RoadAhead.slice(listOf(a, b, b, c), 0, a, 130.0)
        assertEquals(3, road.size)
        assertEquals(b, road[1])
        assertEquals(130.0, road.zipWithNext().sumOf { it.first.distanceTo(it.second) }, 0.01)
        assertEquals(listOf(b, c), RoadAhead.slice(listOf(a,b,c), 1, b, 300.0))
    }

    @Test fun emptyOrInvalid() {
        assertTrue(RoadAhead.slice(listOf(a,a), 0, a, 30.0).isEmpty())
        assertTrue(RoadAhead.slice(listOf(a,b), -1, a, 30.0).isEmpty())
        assertTrue(RoadAhead.slice(listOf(a,b), 1, b, 30.0).isEmpty())
    }

    @Test fun northWrapAndBoundedPrediction() {
        assertEquals(356.6f, RoadAhead.look(355f, 50.0, listOf(a,b))!!, 0.01f)
        assertEquals(12f, RoadAhead.look(0f, 50.0, listOf(a,c))!!, 0.01f)
        assertEquals(0f, RoadAhead.look(0f, 0.0, listOf(a,c))!!, 0.01f)
        assertEquals(180f, RoadAhead.look(180f, 50.0, listOf(a,b))!!, 0.01f)
        assertNull(RoadAhead.look(null, 50.0, listOf(a,b)))
    }
}
