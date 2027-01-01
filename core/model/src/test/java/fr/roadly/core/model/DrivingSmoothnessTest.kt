package fr.roadly.core.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class DrivingSmoothnessTest {
    private val trace = (0..60).map { TripPoint(it * 1000L, GeoPoint(43.6, 1.4), 35.0) }

    @Test fun durationAndChanges() {
        assertEquals(100, drivingSmoothness(trace))
        assertEquals(50, drivingSmoothness(trace.mapIndexed { i, p ->
            if (i < 30 && i % 2 == 1) p.copy(speedKmh = 45.0) else p
        }))
    }

    @Test fun insufficientEvidence() {
        assertNull(drivingSmoothness(trace.drop(1)))
        assertNull(drivingSmoothness(trace.map { it.copy(speedKmh = null) }))
        assertNull(drivingSmoothness(trace.map { it.copy(speedKmh = 0.0) }))
        assertNull(drivingSmoothness(trace.map { it.copy(tMs = it.tMs * 15) }))
    }
}
