package fr.roadly.core.data.repository

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.Place
import fr.roadly.core.model.PlaceKind
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TripPreferencesPendingStopsTest {
    private val destination = GeoPoint(45.0, 5.0)
    private val stops = listOf(Place("gpx-via-0", "Début de la trace", null, GeoPoint(44.9, 4.9), PlaceKind.COORDINATES, "gpx"))

    @Test fun `pending stops are handed once to the route screen of their destination`() {
        val trip = TripPreferences()
        trip.setPendingStops(destination, stops)
        assertEquals(stops, trip.takePendingStops(destination))
        assertTrue(trip.takePendingStops(destination).isEmpty())
    }

    @Test fun `another destination gets no stops and the pending ones are forgotten`() {
        val trip = TripPreferences()
        trip.setPendingStops(destination, stops)
        assertTrue(trip.takePendingStops(GeoPoint(48.0, 2.0)).isEmpty())
        assertTrue(trip.takePendingStops(destination).isEmpty())
    }

    @Test fun `nothing pending gives no stops`() {
        assertTrue(TripPreferences().takePendingStops(destination).isEmpty())
    }
}
