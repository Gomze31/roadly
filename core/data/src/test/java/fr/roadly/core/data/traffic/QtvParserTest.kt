package fr.roadly.core.data.traffic

import org.junit.Assert.*
import org.junit.Test

class QtvParserTest {
    @Test fun `QTV needs enough actual observations and a usable speed`() {
        fun xml(n: Int, speed: Double) = """
            <siteMeasurements><measurementSiteReference id="A"/>
            <measurementTimeDefault>2026-12-17T19:00:00+01:00</measurementTimeDefault>
            <averageVehicleSpeed numberOfInputValuesUsed="$n"><speed>$speed</speed></averageVehicleSpeed>
            </siteMeasurements>"""
        assertEquals(53.66, QtvParser.parse(xml(10, 53.66)).getValue("A").second, .001)
        assertTrue(QtvParser.parse(xml(0, 60.0) + xml(5, 0.0) + xml(10, 999.0)).isEmpty())
    }
}
