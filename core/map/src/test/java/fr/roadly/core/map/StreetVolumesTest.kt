package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import org.junit.Assert.*
import org.junit.Test
import org.maplibre.geojson.*

class StreetVolumesTest {
    private val center = GeoPoint(43.6,1.44)
    private fun road(offset: Double, kind: String = "minor", reverse: Boolean = false): Feature {
        val pts = listOf(1.43,1.45).map { Point.fromLngLat(it,43.6+offset) }
        return Feature.fromGeometry(LineString.fromLngLats(if (reverse) pts.reversed() else pts)).apply {
            addStringProperty("class",kind)
        }
    }

    @Test fun freeDriveKeepsCrossingsAndSeparatesDecks() {
        val bridge = road(0.0).apply { addStringProperty("brunnel","bridge") }
        val tunnel = road(.0001).apply { addStringProperty("brunnel","tunnel") }
        val streets = StreetVolumes.build(listOf(road(0.0),bridge,tunnel,road(0.0,reverse=true),
            road(.03),road(.0003,"rail"),road(.0004,"service")),center).features()!!
        assertEquals(3,streets.size)
        assertTrue(streets[1].getNumberProperty("base").toDouble() > streets[0].getNumberProperty("top").toDouble())
        val ring = (streets.first().geometry() as Polygon).coordinates().single()
        assertEquals(ring.first(),ring.last())
        assertEquals(5.5,(ring[2].latitude()-ring[1].latitude())*111195,0.01)
    }

    @Test fun nearestWinsAndMissingTilesDoNotInventRoads() {
        val close = road(0.0).apply { addNumberProperty("layer",2) }
        val one = StreetVolumes.build(listOf(road(.001),close),center,1).features()!!.single()
        assertEquals(2,one.getNumberProperty("level").toInt())
        assertTrue(StreetVolumes.build(emptyList(),center).features()!!.isEmpty())
    }
}
