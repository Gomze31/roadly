package fr.roadly.core.navigation

import fr.roadly.core.model.TrafficLevel
import fr.roadly.core.model.TrafficSpan
import fr.roadly.core.model.GeoPoint
import fr.roadly.core.data.traffic.*
import org.junit.Assert.*
import org.junit.Test
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import fr.roadly.core.navigation.testing.TestRoutes
import fr.roadly.core.model.RouteProgress

class RouteTrafficTest {
    private val now = 5_000_000L
    private val free = TrafficSpan(10.0, 1000.0, "A620", TrafficLevel.FREE, now)
    private val jam = TrafficSpan(1000.0, 1500.0, "A620", TrafficLevel.CONGESTED, now)
    private val point = GeoPoint(43.6, 1.4)
    private val event = TrafficEvent("jam", TrafficKind.JAM, listOf(point), false, "A620", null, null, now, null, 2200, null)
    private fun hit(at: Double, e: TrafficEvent = event) = TrafficHit(e, at, 0.0, point)

    @Test fun `rerouting switches traffic immediately and losing GPS clears it`() = runBlocking {
        val route = TestRoutes.straight()
        val progress = RouteProgress(route.id, 0, 0.0, 0.0, 1, 200.0, 500.0, 40.0, route.geometry.first(), null)
        val g = NavigationState.Guiding(route, progress, null, null, emptyList(), emptyList(), 0, false, false)
        val states = MutableStateFlow<NavigationState>(g)
        val source = object : TrafficSource {
            override suspend fun events(): List<TrafficEvent> = emptyList()
            override suspend fun measurements(route: List<GeoPoint>) = listOf(
                jam.copy(road = if (route.first() == progress.snapped) "A" else "B", measuredAtMs = System.currentTimeMillis())
            )
        }
        val latest = MutableStateFlow(RouteTraffic())
        val job = launch { routeTraffic(states, source).collect { latest.value = it } }
        try {
            withTimeout(5000L) {
                latest.first { it.spans.singleOrNull()?.road == "A" }
                states.value = g.copy(route = route.copy(id = "new", geometry = route.geometry.reversed()))
                latest.first { it.routeId == "new" && it.spans.singleOrNull()?.road == "B" }
                states.value = g.copy(gpsLost = true)
                latest.first { it.spans.isEmpty() && it.notices.isEmpty() }
                Unit
            }
        } finally {
            job.cancel()
        }
    }

    @Test fun `comparison avoids double counting overlapping traffic sections`() {
        val span = jam.copy(startM = 0.0, endM = 500.0)
        val data = RouteTraffic(spans = listOf(span, span.copy(startM = 300.0, endM = 700.0)))
        assertTrue(trafficSummary(data).contains("700 m"))
        assertFalse(trafficSummary(RouteTraffic()).contains("Fluide"))
    }

    @Test fun `nearby congestion outranks a free section and clears after passing`() {
        fun at(m: Double) = trafficAhead("r", m, listOf(free, jam), emptyList(), now, now)
        assertEquals(900.0, at(100.0).notices.first().distanceM, .01)
        assertEquals("Bouchon · A620", at(1100.0).headline)
        assertTrue(at(1500.0).notices.isEmpty())
    }

    @Test fun `stale traffic and clock skew never imply free flow`() {
        for (stamp in listOf(now - 900001, now + 60001)) {
            val result = trafficAhead("r", 0.0, listOf(free.copy(measuredAtMs = stamp)), listOf(hit(100.0)), stamp, now)
            assertEquals("Trafic indisponible", result.headline)
            assertTrue(result.spans.isEmpty() && result.hits.isEmpty())
        }
    }

    @Test fun `only active incidents ahead survive with queue length separate from distance`() {
        val events = listOf(hit(1.0), hit(200.0), hit(300.0, event.copy(endEpochMs = now)), hit(400.0, event.copy(startEpochMs = now + 1)))
        val result = trafficAhead("r", 50.0, emptyList(), events, now, now)
        assertEquals(150.0, result.notices.single().distanceM, .01)
        assertTrue(result.headline.contains("Bouchon sur"))
    }
}
