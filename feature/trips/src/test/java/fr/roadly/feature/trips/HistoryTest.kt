package fr.roadly.feature.trips

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.TripPoint
import fr.roadly.core.model.Trip
import fr.roadly.core.model.TravelMode
import org.junit.Assert.assertEquals
import org.junit.Test

class HistoryTest {
    private val a = Trip(2, 20, 40, "Gare de Nîmes", 30.0, 5, 0.0, null, true, emptyList())
    private val b = a.copy(id = 1, startedAtEpochMs = 10, destinationName = "Nîmes-Cœur", travelMode = TravelMode.BICYCLE)
    private val index = HistoryIndex(listOf(a, b))

    @Test fun words() = assertEquals(listOf(b), index.select(HistoryFilter("coeur NIMES"), 15))
    @Test fun monthInclusive() = assertEquals(listOf(a), index.select(HistoryFilter(month = true), 20))
    @Test fun combined() = assertEquals(emptyList<Trip>(), index.select(HistoryFilter("gare", TravelMode.BICYCLE), 15))
    @Test fun reset() = assertEquals(listOf(a, b), index.select(HistoryFilter(), 15))

    @Test fun replayMatchesLinearSearch() {
        val points = List(10000) { TripPoint(it.toLong() / 2, GeoPoint(1.0, 2.0), it.toDouble()) }
        for (t in listOf(0L, 10L, 405L, 4999L, 10000L)) {
            assertEquals(points.last { it.tMs <= t }.speedKmh, ReplayViewModel.frameAt(points, t)?.speedKmh)
        }
    }
}
