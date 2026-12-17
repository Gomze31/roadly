package fr.roadly.core.map

import fr.roadly.core.model.*
import org.junit.Assert.*
import org.junit.Test

class TrafficFeaturesTest {
    @Test fun `only the measured part of the actual geometry receives color`() {
        val route = listOf(GeoPoint(43.6, 1.4), GeoPoint(43.61, 1.41), GeoPoint(43.62, 1.405))
        val json = TrafficFeatures.build(route, listOf(TrafficSpan(200.0, 1800.0, "A", TrafficLevel.HEAVY, 1)))
        assertTrue(json.contains("[1.41,43.61]"))
        assertTrue(json.contains(TrafficLevel.HEAVY.color))
        assertFalse(json.contains("[1.4,43.6]"))
        assertEquals(TrafficFeatures.EMPTY, TrafficFeatures.build(route, emptyList()))
    }
}
