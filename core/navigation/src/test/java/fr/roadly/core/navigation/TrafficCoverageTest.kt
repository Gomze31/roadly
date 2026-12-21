package fr.roadly.core.navigation

import fr.roadly.core.model.TrafficLevel
import fr.roadly.core.model.TrafficSpan
import org.junit.Assert.assertEquals
import org.junit.Test

class TrafficCoverageTest {
    private fun span(a: Int, b: Int) = TrafficSpan(a.toDouble(), b.toDouble(), "D1", TrafficLevel.FREE, 1)
    @Test fun overlapsAndGaps() {
        val spans = listOf(span(20, 40), span(0, 25), span(50, 90), span(90, 91))
        assertEquals(40.0, measuredAhead(spans, 10.0, 50.0), 0.001)
    }
    @Test fun noCoverage() {
        assertEquals(0.0, measuredAhead(listOf(span(0, 5), span(11, 10)), 10.0, 30.0), 0.001)
    }
}
