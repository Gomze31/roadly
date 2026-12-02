package fr.roadly.core.data.repository

import fr.roadly.core.model.MonthStats
import fr.roadly.core.model.TravelMode
import fr.roadly.core.model.Trip
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class TripStatsTest {
    private val paris = ZoneId.of("Europe/Paris")

    private fun at(year: Int, month: Int, day: Int, hour: Int = 12) = LocalDateTime.of(year, month, day, hour, 0).atZone(paris).toInstant().toEpochMilli()

    private fun trip(startedAt: Long, km: Double, fuel: Double?, toll: Double? = null, mode: TravelMode = TravelMode.CAR) =
        Trip(0, startedAt, startedAt + 600_000, "x", km * 1000, 600, 90.0, fuel, true, emptyList(), travelMode = mode, tollEur = toll)

    @Test fun `a trip total adds the toll typed by the user to the estimated fuel`() {
        assertEquals(22.4, trip(0, 100.0, fuel = 10.0, toll = 12.4).totalCostEur!!, 1e-9)
        assertEquals(10.0, trip(0, 100.0, fuel = 10.0).totalCostEur!!, 1e-9)
        assertEquals("péage seul : le carburant reste inconnu, pas zéro", 12.4, trip(0, 100.0, fuel = null, toll = 12.4).totalCostEur!!, 1e-9)
        assertNull(trip(0, 100.0, fuel = null).totalCostEur)
    }

    @Test fun `period totals keep fuel and tolls apart and count trips without a fuel cost`() {
        val s = listOf(
            trip(at(2026, 11, 3), 100.0, fuel = 10.0, toll = 12.4),
            trip(at(2026, 11, 9), 20.0, fuel = null),
            // Trottinette : jamais de coût carburant, ce n'est pas un trajet « sans coût ».
            trip(at(2026, 11, 10), 5.0, fuel = null, mode = TravelMode.ELECTRIC_SCOOTER),
        ).statsSince(0)
        assertEquals(3, s.trips)
        assertEquals(125_000.0, s.distanceM, 1e-6)
        assertEquals(10.0, s.costEur, 1e-9)
        assertEquals(12.4, s.tollEur, 1e-9)
        assertEquals(22.4, s.totalEur, 1e-9)
        assertEquals(1, s.uncosted)
    }

    @Test fun `monthly history groups by calendar month in the phone time zone, newest first`() {
        val months = listOf(
            trip(at(2026, 11, 30, 23), 10.0, fuel = 1.0),
            // 1er décembre 00 h 30 à Paris : encore le 30 novembre en UTC, mais bien décembre pour le conducteur.
            trip(LocalDateTime.of(2026, 12, 1, 0, 30).atZone(paris).toInstant().toEpochMilli(), 20.0, fuel = 2.0, toll = 5.0),
            trip(at(2026, 12, 15), 30.0, fuel = 3.0),
            trip(at(2025, 12, 15), 40.0, fuel = 4.0),
        ).monthlyStats(paris)
        assertEquals(listOf(2026 to 12, 2026 to 11, 2025 to 12), months.map { it.year to it.month })
        val december: MonthStats = months.first()
        assertEquals(2, december.stats.trips)
        assertEquals(50_000.0, december.stats.distanceM, 1e-6)
        assertEquals(5.0, december.stats.costEur, 1e-9)
        assertEquals(5.0, december.stats.tollEur, 1e-9)
    }

    @Test fun `monthly history is limited to the most recent months and is empty without trips`() {
        val trips = (1..12).map { m -> trip(at(2025, m, 10), 1.0, fuel = 1.0) } + (1..6).map { m -> trip(at(2026, m, 10), 1.0, fuel = 1.0) }
        val months = trips.monthlyStats(paris)
        assertEquals(12, months.size)
        assertEquals(2026 to 6, months.first().year to months.first().month)
        assertEquals(2025 to 7, months.last().year to months.last().month)
        assertTrue(emptyList<Trip>().monthlyStats(paris).isEmpty())
    }

    @Test fun `a toll is typed in euros with a comma or a dot, an empty field clears it`() {
        assertEquals(TollInput.Value(12.4), TollInput.parse("12,40"))
        assertEquals(TollInput.Value(12.4), TollInput.parse(" 12.4 € "))
        assertEquals(TollInput.Value(7.0), TollInput.parse("7"))
        assertEquals(TollInput.Clear, TollInput.parse(""))
        assertEquals(TollInput.Clear, TollInput.parse("  "))
        assertEquals("zéro : pas de péage", TollInput.Clear, TollInput.parse("0"))
        assertEquals(TollInput.Invalid, TollInput.parse("douze"))
        assertEquals(TollInput.Invalid, TollInput.parse("-3"))
        assertEquals(TollInput.Invalid, TollInput.parse("1,2,3"))
        assertEquals("au-delà du plafond : faute de frappe probable", TollInput.Invalid, TollInput.parse("5000"))
        assertEquals(TollInput.Invalid, TollInput.parse("NaN"))
    }
}
