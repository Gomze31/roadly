package fr.roadly.core.navigation

import fr.roadly.core.data.traffic.SpeedSection
import fr.roadly.core.navigation.testing.TestRoutes
import fr.roadly.core.model.RoutePreferences
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.junit.Assert.*
import org.junit.Test

class TrafficDelayTest {
    @Test fun slowZonesRequireRepeatedDirectionalEvidence() {
        val r = TestRoutes.straight()
        val path = RouteGeometry(r.geometry)
        val points = (0..10).map { fr.roadly.core.model.TripPoint(it * 24000L, path.pointAt(it * 50.0), 7.5) }
        assertTrue(habitualSlows(r, List(2) { points }).isEmpty())
        assertTrue(habitualSlows(r, List(3) { points.reversed() }).isEmpty())
        assertEquals(3, habitualSlows(r, List(3) { points }).first().slow)
        val time = java.time.Instant.parse("2026-03-20T06:45:00Z").toEpochMilli()
        assertTrue(fr.roadly.core.common.SunTimes.facingLowSun(43.6, 1.4, time, 90.0))
        assertFalse(fr.roadly.core.common.SunTimes.facingLowSun(43.6, 1.4, time, 270.0))
    }
    @Test fun fuelRangeIsScopedToCurrentVehicleAndExpires() {
        val vehicle = fr.roadly.core.model.VehicleProfile(fr.roadly.core.model.VehicleType.SUV,
            fr.roadly.core.model.FuelType.E10, 7.0, null)
        val r = RangeReading(vehicle, 100, 100L)
        assertEquals(80, r.usefulRange(vehicle, 200L))
        assertNull(r.usefulRange(vehicle.copy(consumptionPer100 = 8.0), 200L))
        assertNull(r.usefulRange(vehicle, 1800101L))
    }

    @Test fun trendCannotCreateNegativeDelayOrAlterEtaInput() {
        val sample = TrafficDelay(40, 1000.0, oldestMs = 1000L,
            sections = listOf(SectionDelay(50.0, 1000.0, 40, 120, 10, 12)))
        assertEquals(0, sample.projectedSeconds)
        assertEquals(40, sample.seconds)
        assertTrue(sample.coverageLabel(5000.0, 2000L).contains("20 %"))
        assertNull(TrafficDelay().projectedSeconds)
    }

    @Test fun detourBalancesDistanceDifficultyAndPrice() {
        check(detourGain(900.0, 660.0, false) == 4)
        check(detourGain(900.0, 660.0, false, extraMeters = 4000.0) == null)
        check(detourGain(900.0, 660.0, false, extraTurns = 6) == null)
        check(detourGain(900.0, 660.0, false, extraCost = 1.5) == null)
        check(detourGain(Double.NaN, 400.0, false) == null)
    }

    private val route = TestRoutes.straight()
    private val tracker = RouteTracker(route)

    @Test fun `stale and impossible measurements ignored and overlapping sections counted once`() {
        val s = SpeedSection(0.0, tracker.totalGeometryM, 18.0, 0)
        val half = tracker.totalGeometryM / 2
        val d = estimateTraffic(tracker, listOf(s, s), half, 1)
        assertEquals(half, d.measuredM, .01)
        assertEquals(half / 5 - 60, d.seconds.toDouble(), .51)
        assertEquals(TrafficDelay(), estimateTraffic(tracker, listOf(s), 0.0, 900001))
        assertEquals(TrafficDelay(), estimateTraffic(tracker, listOf(s.copy(kmh = 0.0)), 0.0, 0))
    }

    @Test fun trendUsesMatchingSectionsOnlyAndNeverChangesDelay() {
        val s = SpeedSection(200.0, tracker.totalGeometryM, 8.0, 120000)
        val old = mapOf((s.fromM to s.toM) to s.copy(atMs = 0, kmh = 70.0))
        val current = estimateTraffic(tracker, listOf(s), 0.0, 120000)
        val trend = estimateTraffic(tracker, listOf(s), 0.0, 120000, old)
        assertEquals(current.seconds, trend.seconds)
        assertNull(current.sections.single().projectedKmh)
        assertEquals(6, trend.sections.single().projectedKmh)
        assertNull(estimateTraffic(tracker, listOf(s), 0.0, 360000, old).sections.single().projectedKmh)
    }

    @Test fun `minimum benefit and toll guard`() {
        assertNull(detourGain(500.0, 321.0, false))
        assertNull(detourGain(7200.0, 6990.0, false))
        assertNull(detourGain(500.0, 200.0, true))
        assertEquals(5, detourGain(500.0, 200.0, false))
    }

    @Test fun `offline drive round trips and resumes ahead of old departure`() {
        val drive = SavedDrive(route, RoutePreferences(), null, 123L)
        assertEquals(drive, Json.decodeFromString<SavedDrive>(Json.encodeToString(drive)))
        val part = remainingRoute(route, route.geometry[4])!!
        assertEquals(route.geometry.last(), part.geometry.last())
        assertEquals(route.geometry[10], part.geometry[part.maneuvers[1].beginShapeIndex])
        assertTrue(part.durationSeconds < route.durationSeconds)
        assertNull(remainingRoute(route, TestRoutes.north(route.geometry[4], 150.0)))
        assertNull(remainingRoute(route, route.geometry.last()))
    }

    @Test fun `typical duration needs repeated journeys and resists outliers`() {
        assertNull(typicalDuration(listOf(12L, 24L)))
        assertEquals(UsualJourney(3, 1200), typicalDuration(listOf(7000L, 1100L, 1200L)))
    }
}
