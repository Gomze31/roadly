package fr.roadly.core.data.traffic

import fr.roadly.core.model.TrafficLevel
import org.junit.Assert.*
import org.junit.Test

class MetroTrafficTest {
    private val row = """{"datetime":"2026-12-17T19:28:00+01:00","predefinedlocationreference":"10273_D",
        "averagevehiclespeed":23,"traveltimereliability":70,"trafficstatus":"congested",
        "geo_shape":{"geometry":{"type":"LineString","coordinates":[[-1.65156,48.04488],[-1.64886,48.04469]]}}}"""

    @Test fun `Rennes keeps the right direction and reliable speed`() {
        val readings = MetroParser.parse(Metro.RENNES, "[{},$row]")
        val station = readings.single().site
        val path = listOf(station.from, station.to)
        assertTrue(MetroParser.match(path.reversed(), Metro.RENNES, readings).spans.isEmpty())
        val result = MetroParser.match(path, Metro.RENNES, readings)
        assertEquals(23.0, result.speeds.single().kmh, .001)
        assertEquals(TrafficLevel.CONGESTED, result.spans.single().level)
        assertNull(MetroParser.parse(Metro.RENNES, "[$row]".replace(":70,", ":10,")).single().kmh)
    }

    @Test fun `Bordeaux supplies color without invented speed`() {
        val json = """[{"ident":"B","mdate":"2026-12-17T19:28:00+01:00","etat":"DENSE",
            "geo_shape":{"geometry":{"type":"LineString","coordinates":[[-0.601,44.82],[-0.603,44.83]]}}}]"""
        val r = MetroParser.parse(Metro.BORDEAUX, json).single()
        assertEquals(TrafficLevel.HEAVY, r.level)
        assertNull(r.kmh)
        assertTrue(MetroParser.parse(Metro.BORDEAUX, json.replace("DENSE","INCONNU")).isEmpty())
    }
}
