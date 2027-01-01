package fr.roadly.core.data.traffic

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.TrafficLevel
import org.junit.Assert.*
import org.junit.Test

class TraficolorTest {
    @Test fun diagonalPairsRespectTheDirectionOfTravel() {
        val n88 = listOf(GeoPoint(45.407517,4.384469), GeoPoint(45.410743,4.395916))
        val a61 = listOf(GeoPoint(43.542565,1.503708), GeoPoint(43.558744,1.494218))
        fun selected(route: List<GeoPoint>, prefix: String) = Traficolor.sections(route)
            .map { it.station.id }.single { it.startsWith(prefix) }
        assertEquals("MYL42.Z2", selected(n88, "MYL42.Z"))
        assertEquals("MYL42.Z1", selected(n88.reversed(), "MYL42.Z"))
        assertEquals("M08SF.12", selected(a61, "M08SF.1"))
        assertEquals("M08SF.13", selected(a61.reversed(), "M08SF.1"))
    }

    @Test fun `A620 selects only the direction travelled from packaged index`() {
        val route = listOf(GeoPoint(43.635252, 1.421006), GeoPoint(43.644032, 1.421673))
        assertEquals("MB631.B8", Traficolor.sections(route).single().station.id)
        assertEquals("MB631.A7", Traficolor.sections(route.reversed()).single().station.id)
        assertTrue(Traficolor.sections(route.map { it.copy(lon = it.lon + .01) }).isEmpty())
    }

    @Test fun `index ignores links outside the expected format and picks most recent`() {
        val name = "TraficErato_DataTRT_20261217_190920.xml"
        assertEquals(name, Traficolor.latest("""href="$name" href="TraficErato_DataTRT_20261216_231900.xml" href="../test.xml" """))
        assertNull(Traficolor.latest("service indisponible"))
    }

    @Test fun `unknown and invalid times are never green`() {
        fun sample(level: String, date: String) = """
            <siteMeasurements><measurementSiteReference targetClass="MeasurementSiteRecord" id="MB631.B8" version="1.0"/>
            <measurementTimeDefault>$date</measurementTimeDefault>
            <trafficStatusValue>$level</trafficStatusValue></siteMeasurements>"""
        val time = "2026-12-17T19:09:20+01:00"
        assertEquals(TrafficLevel.HEAVY, Traficolor.parse(sample("heavy", time)).getValue("MB631.B8").level)
        assertTrue(Traficolor.parse(sample("unknown", time) + sample("freeFlow", "??")).isEmpty())
    }
}
