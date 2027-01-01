package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import java.io.File
import org.junit.Test

class RoadNetworkTest {
    @Test fun tilesIncludeBothSidesOfMeridianAndSouthernHemisphere() {
        check(RoadNetwork.tile(GeoPoint(43.6, 1.44)) == "E0_N40")
        check(RoadNetwork.tile(GeoPoint(44.84, -0.58)) == "W5_N40")
        check(RoadNetwork.tile(GeoPoint(-21.1, 55.5)) == "E55_S25")
    }

    @Test fun toulouseWithLocalData() {
        val path = System.getenv("ROADLY_RD5_TEST")
        org.junit.Assume.assumeTrue(!path.isNullOrBlank())
        val folder = File(requireNotNull(path))
        val profile = File("src/main/assets/brouter/car-vario.brf")
        val json = checkNotNull(RoadNetwork.calculate(folder, profile,
            GeoPoint(43.604103,1.443589), GeoPoint(43.6111,1.4536)))
        val route = checkNotNull(decodeLocalRoute(json, GeoPoint(43.604103,1.443589), GeoPoint(43.6111,1.4536)))
        check(route.maneuvers.size > 2)
        check(route.maneuvers.last().type == fr.roadly.core.model.ManeuverType.ARRIVE)
        check("voicehints" in json)
    }
}
