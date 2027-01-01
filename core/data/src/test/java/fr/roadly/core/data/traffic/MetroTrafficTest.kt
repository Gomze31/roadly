package fr.roadly.core.data.traffic

import fr.roadly.core.model.TrafficLevel
import org.junit.Assert.*
import org.junit.Test

class MetroTrafficTest {
    @Test fun strasbourgKeepsMotorTrafficOnly() {
        val data = """{"ident":17,"name":"Schirmeck17","etat":2,"ts":"2027-01-01T20:15:30+00:00",
            "geo_shape":{"geometry":{"type":"LineString","coordinates":[[7.7229,48.5738],[7.7259,48.5745]]}}}"""
        val entries = MetroParser.parse(Metro.STRASBOURG, "[$data,${data.replace("Schirmeck","Cycl")},${data.replace(":2,",":0,")}]")
        assertEquals(TrafficLevel.HEAVY, entries.single().level)
        assertNull(entries.single().kmh)
    }

    @Test fun nantesRejectsUnknownTrafficAndSpeedsWithoutVehicles() {
        val sample = """{"cha_id":5444,"cha_lib":"Pasteur P1","mf1_hd":"2027-01-01T19:32:00+00:00",
            "mf1_debit":120,"mf1_vit":15,"etat_trafic":"Fluide",
            "geo_shape":{"geometry":{"type":"LineString","coordinates":[[-1.58103,47.21286],[-1.57887,47.21225]]}}}"""
        fun read(s: String) = MetroParser.parse(Metro.NANTES, "[$s]")
        assertEquals(15.0, read(sample).single().kmh!!, .001)
        assertNull(read(sample.replace(":120", ":0")).single().kmh)
        assertTrue(read(sample.replace("Fluide", "Indéterminé")).isEmpty())
    }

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
