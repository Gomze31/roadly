package fr.roadly.core.map

import fr.roadly.core.model.GeoPoint
import org.junit.Test

class RoadGeometryTest {
    @Test fun bendsAndMissingElevation() {
        val a = GeoPoint(45.0, 1.0)
        val b = GeoPoint(45.001, 1.0)
        check(RoadAhead.curvature(listOf(a,b,GeoPoint(45.002,1.0))) == 0.0)
        check(RoadAhead.curvature(listOf(a,b,GeoPoint(45.001,1.001))) > .9)
        check(RoadAhead.grade(listOf(110.0,100.0),100.0,0.0) < -5.0)
        check(RoadAhead.grade(listOf(-32768.0,100.0),100.0,0.0) == 0.0)
        check(RoadAhead.grade(null,null,20.0) == 0.0)
    }
}
