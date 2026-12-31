package fr.roadly.feature.navigation

import fr.roadly.core.model.*
import fr.roadly.core.navigation.StationAhead
import org.junit.Assert.*
import org.junit.Test

class StationScanTest {
    private val now = 1_800_000_000_000L
    private fun station(distance: Double, age: Long = 0, offset: Double = 20.0): StationAhead {
        val data = FuelStation("id", "Station", null, GeoPoint(45.0, 1.0),
            listOf(FuelPrice(FuelType.E10, 1.7, now - age)), false, emptyList())
        return StationAhead(data, distance, offset, 1.7)
    }
    private val scan = StationScan("a", 100.0, FuelType.E10, listOf(
        station(700.0), station(150.0), station(120.0, age = 700_000_000), station(110.0, offset = 900.0)
    ), now)

    @Test fun nearestValidStationAhead() {
        assertEquals(130.0, scan.nearest("a", 120.0, now)!!.second, 0.1)
        assertEquals(540.0, scan.nearest("a", 260.0, now)!!.second, 0.1)
        assertNull(scan.nearest("a", 810.0, now))
    }

    @Test fun wrongRouteFuelAndExpiredResultsAreIgnored() {
        assertNull(scan.nearest("b", 120.0, now))
        assertNull(scan.nearest("a", 120.0, now + 900_001L))
        assertNull(scan.copy(fuel = FuelType.SP98).nearest("a", 120.0, now))
    }
}
