package fr.roadly.feature.route

import fr.roadly.core.model.GeoPoint
import fr.roadly.core.model.ManeuverType
import org.junit.Test
import fr.roadly.core.map.decodeLocalRoute

class LocalRouterTest {
    @Test fun offlineGeometryAndManeuversAreChecked() {
        val a = GeoPoint(43.0, 1.0)
        val b = GeoPoint(43.01, 1.01)
        val json = """{"features":[{"geometry":{"type":"LineString","coordinates":[[1,43],[1,43.01],[1.01,43.01]]},"properties":{"total-time":"150","voicehints":[[1,5,0,810,90]],"times":[0,90,150]}}]}"""
        val route = checkNotNull(decodeLocalRoute(json, a, b))
        check(route.maneuvers[1].type == ManeuverType.TURN_RIGHT)
        check(route.maneuvers[1].durationSeconds == 60.0)
        check(decodeLocalRoute(json, b, a) == null)
        check(decodeLocalRoute(json.replace("[1,5,", "[8,5,"), a, b) == null)
        check(decodeLocalRoute("missing segment", a, b) == null)
    }
}
