package fr.roadly.feature.route

import fr.roadly.core.model.GeoPoint
import org.junit.Assert.*
import org.junit.Test

class FlightPathTest {
    private val a = GeoPoint(0.0, 0.0)
    private val b = GeoPoint(0.0, 0.001)
    private val c = GeoPoint(0.0, 0.004)

    @Test fun distanceNotVertexCount() {
        val path = FlightPath(listOf(a, b, b, c))
        assertEquals(a, path.pointAt(0.0))
        assertEquals(c, path.pointAt(path.length))
        assertEquals(0.002, path.pointAt(path.length / 2).lon, 0.000001)
        assertEquals(90.0, path.bearing(path.length), 0.001)
        assertEquals(path.distanceAt(1), path.distanceAt(2), 0.001)
        assertEquals(12_000L, path.durationMs)
    }

    @Test fun longRouteAndDateLine() {
        val path = FlightPath(listOf(GeoPoint(1.0, 179.0), GeoPoint(1.0, -179.0)))
        assertEquals(180.0, kotlin.math.abs(path.pointAt(path.length / 2).lon), 0.00001)
        assertEquals(40_000L, path.durationMs)
        assertTrue(path.zoom < FlightPath(listOf(a, b)).zoom)
    }

    @Test fun headingUsesShortestArcAndCapsRotation() {
        val path = FlightPath(listOf(a, c))
        assertEquals(359.96, path.smoothHeading(359.0, 1.0), 0.0001)
        assertEquals(10.0, path.smoothHeading(0.0, 120.0), 0.0001)
        assertEquals(350.0, path.smoothHeading(0.0, 240.0), 0.0001)
    }

    @Test fun duplicateOnly() {
        val path = FlightPath(listOf(a, a))
        assertEquals(a, path.pointAt(0.0))
        assertTrue(path.bearing(0.0).isFinite())
    }
}
